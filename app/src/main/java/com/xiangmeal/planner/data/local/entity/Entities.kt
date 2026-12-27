package com.xiangmeal.planner.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class IngredientNutritionState(val label: String) {
    VERIFIED("已核实"),
    UNVERIFIED_REFERENCE("未核实参考值"),
    ESTIMATED("算法估算值"),
    UNKNOWN("完全未知"),
    INVALID("数据异常")
}

/** 食材营养数据的物理/加工状态基准（每 100g 可食部） */
enum class FoodState(val label: String) {
    RAW("生"),
    COOKED("熟"),
    DRIED("干制"),
    REHYDRATED("复水"),
    PROCESSED("加工"),
    UNKNOWN("未知");

    companion object {
        fun fromStored(raw: String?): FoodState =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: UNKNOWN
    }
}

/**
 * 营养成分（每 100g 可食部、指定食物状态）全部允许为 null：null 表示「营养未知」，任何估算都不得把 null 当作 0。
 * 网页导入、自创菜谱、AI 库存指令新建的食材一律写入 null；种子食材的现有数值查不到出处，
 * 统一标注为「未核实」。
 */
@Entity(tableName = "ingredients")
data class IngredientEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val category: String,
    val unitLabel: String,
    // ---- A. 基础营养指标（8 项）----
    val caloriesPer100g: Double? = null,
    val proteinPer100g: Double? = null,
    val carbsPer100g: Double? = null,
    val fatPer100g: Double? = null,
    val fiberPer100g: Double? = null,
    val sodiumMgPer100g: Double? = null,
    val shelfLifeDays: Int,
    val storageType: String,
    /** 营养数据来源描述，例如「中国食物成分表」；查不到出处时为「未核实」 */
    val nutritionSource: String = NUTRITION_SOURCE_UNVERIFIED,
    /** 来源的具体出处（书名/版本/页码或链接），未知时为 null */
    val nutritionReference: String? = null,
    /** 核实状态：UNVERIFIED（未核实）/ VERIFIED（已核实）/ ESTIMATED（算法估算）/ INVALID（异常） */
    val nutritionVerificationStatus: String = NUTRITION_STATUS_UNVERIFIED,
    /** 营养数据最近一次更新时间（epoch 毫秒），未知时为 null */
    val nutritionUpdatedAt: Long? = null,
    /**
     * 来源标记：手动补全营养时用户另选/填写的信息来源标记（如「中国食物成分表」）。
     * 留空表示没有另选标记，按默认的「已核实」记录与展示。v9 新增，旧数据默认空串。
     */
    @ColumnInfo(defaultValue = "''") val nutritionSourceTag: String = "",
    // ---- v10 新增：脂肪酸细项（2 项）----
    val saturatedFatPer100g: Double? = null,
    val transFatPer100g: Double? = null,
    // ---- v10 新增：矿物质指标（8 项）----
    val calciumMgPer100g: Double? = null,
    val ironMgPer100g: Double? = null,
    val potassiumMgPer100g: Double? = null,
    val magnesiumMgPer100g: Double? = null,
    val zincMgPer100g: Double? = null,
    val phosphorusMgPer100g: Double? = null,
    val iodineUgPer100g: Double? = null,
    val seleniumUgPer100g: Double? = null,
    // ---- v10 新增：维生素指标（10 项）----
    val vitaminAUgRaePer100g: Double? = null,
    val vitaminB1MgPer100g: Double? = null,
    val vitaminB2MgPer100g: Double? = null,
    val vitaminB6MgPer100g: Double? = null,
    val vitaminB12UgPer100g: Double? = null,
    val vitaminCMgPer100g: Double? = null,
    val vitaminDUgPer100g: Double? = null,
    val vitaminEMgPer100g: Double? = null,
    val vitaminKUgPer100g: Double? = null,
    val folateUgPer100g: Double? = null,
    // ---- v10 新增：来源追溯与基准字段（5 项）----
    val sourceVersion: String? = null,
    val foodCode: String? = null,
    @ColumnInfo(defaultValue = "'UNKNOWN'") val foodState: String = FoodState.UNKNOWN.name,
    /** 可食部比例（0 < x <= 1），未知时为 null */
    val ediblePortion: Double? = null,
    /** 人工核实人标识，未人工核实时为 null */
    val verifiedBy: String? = null
) {
    /** 全部 26 项营养素数值快照（用于空值/合法性/变更对比） */
    fun allNutritionValues(): List<Double?> = listOf(
        caloriesPer100g, proteinPer100g, carbsPer100g, fatPer100g,
        saturatedFatPer100g, transFatPer100g, fiberPer100g, sodiumMgPer100g,
        calciumMgPer100g, ironMgPer100g, potassiumMgPer100g, magnesiumMgPer100g,
        zincMgPer100g, phosphorusMgPer100g, iodineUgPer100g, seleniumUgPer100g,
        vitaminAUgRaePer100g, vitaminB1MgPer100g, vitaminB2MgPer100g, vitaminB6MgPer100g,
        vitaminB12UgPer100g, vitaminCMgPer100g, vitaminDUgPer100g, vitaminEMgPer100g,
        vitaminKUgPer100g, folateUgPer100g
    )

    val foodStateEnum: FoodState
        get() = FoodState.fromStored(foodState)

    val nutritionState: IngredientNutritionState
        get() {
            val values = allNutritionValues()
            val hasInvalidNutrient = values.any { it != null && (!it.isFinite() || it < 0.0) }
            val hasInvalidEdiblePortion = ediblePortion != null &&
                (!ediblePortion.isFinite() || ediblePortion <= 0.0 || ediblePortion > 1.0)
            if (
                hasInvalidNutrient ||
                hasInvalidEdiblePortion ||
                nutritionVerificationStatus == NUTRITION_STATUS_INVALID
            ) {
                return IngredientNutritionState.INVALID
            }
            if (values.all { it == null }) return IngredientNutritionState.UNKNOWN
            if (nutritionVerificationStatus == NUTRITION_STATUS_ESTIMATED) {
                return IngredientNutritionState.ESTIMATED
            }

            val requiredValues = listOf(caloriesPer100g, proteinPer100g, carbsPer100g, fatPer100g)
            val source = nutritionSource.trim()
            val reference = nutritionReference?.trim()
            val hasVerifiedProvenance =
                source.isNotEmpty() &&
                    !source.equals("null", ignoreCase = true) &&
                    source != NUTRITION_SOURCE_UNVERIFIED &&
                    !source.contains("AI", ignoreCase = true) &&
                    !source.contains("猜") &&
                    !source.contains("估") &&
                    !reference.isNullOrEmpty() &&
                    !reference.equals("null", ignoreCase = true)

            return if (
                nutritionVerificationStatus == NUTRITION_STATUS_VERIFIED &&
                requiredValues.all { it != null } &&
                hasVerifiedProvenance
            ) {
                IngredientNutritionState.VERIFIED
            } else {
                IngredientNutritionState.UNVERIFIED_REFERENCE
            }
        }

    val isNutritionUnknown: Boolean
        get() = nutritionState == IngredientNutritionState.UNKNOWN

    /**
     * 若相对 [other] 修改了任一营养数值、食物状态或可食部比例，则自动撤回旧的 VERIFIED 核实状态。
     */
    fun hasSameNutritionBasis(other: IngredientEntity): Boolean =
        allNutritionValues() == other.allNutritionValues() &&
            foodState == other.foodState &&
            ediblePortion == other.ediblePortion

    companion object {
        const val NUTRITION_SOURCE_UNVERIFIED = "未核实"
        const val NUTRITION_STATUS_UNVERIFIED = "UNVERIFIED"
        const val NUTRITION_STATUS_VERIFIED = "VERIFIED"
        const val NUTRITION_STATUS_ESTIMATED = "ESTIMATED"
        const val NUTRITION_STATUS_INVALID = "INVALID"
        /** 没有另选来源标记时的默认标记 */
        const val NUTRITION_TAG_VERIFIED_DEFAULT = "已核实"
    }
}

@Entity(tableName = "recipes")
data class RecipeEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val mealType: String, // BREAKFAST, LUNCH, DINNER
    val spiceLevel: Int, // 0..3
    val isCuredOrHighSodium: Boolean,
    val flavorTag: String,
    val cookMinutes: Int,
    val tip: String,
    val cuisine: String = "湘菜",
    val solarTermTags: String = "四季",
    val dishRole: String = "MAIN", // MAIN, MEAT, VEG, SOUP
    val steps: String = ""
)

@Entity(
    tableName = "recipe_ingredients",
    primaryKeys = ["recipeId", "ingredientId"],
    foreignKeys = [
        ForeignKey(
            entity = RecipeEntity::class,
            parentColumns = ["id"],
            childColumns = ["recipeId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = IngredientEntity::class,
            parentColumns = ["id"],
            childColumns = ["ingredientId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("ingredientId")]
)
data class RecipeIngredientCrossRef(
    val recipeId: Long,
    val ingredientId: Long,
    val grams: Double
)

@Entity(tableName = "meal_plans")
data class MealPlanEntity(
    @PrimaryKey val dateEpochDay: Long,
    val isLocked: Boolean = false,
    val confirmedAtMillis: Long? = null
)

@Entity(
    tableName = "meal_plan_items",
    primaryKeys = ["dateEpochDay", "mealType"],
    foreignKeys = [
        ForeignKey(
            entity = MealPlanEntity::class,
            parentColumns = ["dateEpochDay"],
            childColumns = ["dateEpochDay"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = RecipeEntity::class,
            parentColumns = ["id"],
            childColumns = ["recipeId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("recipeId")]
)
data class MealPlanItemEntity(
    val dateEpochDay: Long,
    val mealType: String, // BREAKFAST, LUNCH, DINNER
    val recipeId: Long,
    val servings: Double = 1.0
)

/**
 * 库存批次（v8 起）：同一种食材可以有多条批次，各自记录数量、入库/更新日与到期日，互不覆盖。
 * 数量统一用克保存（界面按食材的 unitLabel 展示），消耗与抵扣按先到期先使用。
 */
@Entity(
    tableName = "pantry_lots",
    foreignKeys = [
        ForeignKey(
            entity = IngredientEntity::class,
            parentColumns = ["id"],
            childColumns = ["ingredientId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("ingredientId")]
)
data class PantryLotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ingredientId: Long,
    val gramsAvailable: Double,
    val updatedAtEpochDay: Long,
    val expireAtEpochDay: Long
)

@Entity(
    tableName = "shopping_items",
    foreignKeys = [
        ForeignKey(
            entity = IngredientEntity::class,
            parentColumns = ["id"],
            childColumns = ["ingredientId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ShoppingItemEntity(
    @PrimaryKey val ingredientId: Long,
    val requiredGrams: Double,
    val availableGrams: Double,
    val toBuyGrams: Double,
    val priorityNote: String,
    val isPurchased: Boolean = false
)

/**
 * 家庭成员 / 就餐人员与每人个性化需求特征表
 */
@Entity(tableName = "family_members")
data class FamilyMemberEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val gender: String = "MALE", // MALE, FEMALE
    val age: Int = 28,
    val heightCm: Double = 171.0,
    val weightKg: Double = 67.0,
    val activityLevel: String = "LOW", // LOW, MODERATE, HIGH
    val fitnessGoal: String = "MAINTAIN", // LOSE, MAINTAIN, GAIN
    val maxSpiceLevel: Int = 2, // 0 清淡, 1 微辣, 2 中辣, 3 重辣
    val limitCuredMeat: Boolean = true,
    val specialNeed: String = "常规均衡", // 如：控糖减脂 / 老人少盐软烂 / 儿童补钙 / 孕妇营养 / 增肌高蛋白 / 胃肠偏弱少辣
    val isActive: Boolean = true,
    /** 孕期阶段：孕早期 / 孕中期 / 孕晚期；空串表示不适用。v7 新增，旧数据默认空串 */
    @ColumnInfo(defaultValue = "''") val pregnancyStage: String = ""
)

/** 孕期阶段选项与营养增量（《中国孕期妇女膳食指南 2022》/ DRIs 2013：孕早期 +0/+0，孕中期 +300 kcal/+15 g，孕晚期 +450 kcal/+30 g） */
object PregnancyStage {
    const val FIRST = "孕早期"
    const val SECOND = "孕中期"
    const val THIRD = "孕晚期"
    val OPTIONS = listOf(FIRST, SECOND, THIRD)
    fun extraKcal(stage: String): Double = when (stage) {
        SECOND -> 300.0
        THIRD -> 450.0
        FIRST -> 0.0
        else -> 300.0 // 旧数据未填阶段：按孕中期取值，界面会提示补全
    }
    fun extraProteinG(stage: String): Double = when (stage) {
        SECOND -> 15.0
        THIRD -> 30.0
        FIRST -> 0.0
        else -> 15.0
    }
    fun label(stage: String): String = if (stage.isBlank()) "孕中期（未填阶段，按孕中期估算）" else stage
}
