package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.FoodState
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.IngredientNutritionState

/**
 * 营养来源标记的固定枚举（阶段 C 收尾）：只允许从下列 4 个权威来源中选，不接受自由填写。
 * 不选时按默认的「已核实」记录（[IngredientEntity.NUTRITION_TAG_VERIFIED_DEFAULT]）。
 */
object NutritionSourceTags {
    const val CHINA_FOOD_COMPOSITION = "中国食物成分表"
    const val PACKAGE_LABEL = "包装营养成分表"
    const val BRAND_OFFICIAL = "商家/品牌官方数据"
    const val AUTHORITATIVE_DATABASE = "第三方权威数据库"

    val OPTIONS: List<String> = listOf(
        CHINA_FOOD_COMPOSITION,
        PACKAGE_LABEL,
        BRAND_OFFICIAL,
        AUTHORITATIVE_DATABASE
    )

    fun isOption(tag: String): Boolean = tag.trim() in OPTIONS
}

/** 「补全营养」对话框里的原始输入（每 100 克的文本） */
data class NutritionFillInput(
    val calories: String,
    val protein: String,
    val carbs: String,
    val fat: String,
    val fiber: String,
    val sodiumMg: String,
    /** 来源名称，例如「中国食物成分表」 */
    val source: String,
    /** 具体出处：书名/版本/页码或链接 */
    val reference: String,
    /** 来源标记：可留空（留空按默认的「已核实」记录），或选 [NutritionSourceTags.OPTIONS] 中的固定选项 */
    val sourceTag: String = "",
    // ---- V1.2 新增：可选的基准与溯源字段 ----
    val sourceVersion: String = "",
    val foodCode: String = "",
    val foodState: FoodState = FoodState.UNKNOWN,
    val ediblePortion: String = "",
    val verifiedBy: String = ""
)

/** 校验通过后的营养数值（每 100 克可食部），纤维和钠允许仍为未知 */
data class NutritionFillValues(
    val caloriesPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val fiberPer100g: Double?,
    val sodiumMgPer100g: Double?,
    val ediblePortion: Double? = null
)

/**
 * 手动补全营养的规则：
 * 1. 热量、蛋白质、碳水、脂肪四项必须填且在合理范围内；纤维、钠与可食部比例可以留空（保持未知）。
 * 2. 来源和出处必须填，不能是「未核实」，也不能是 AI 生成、猜测或估计的内容。
 * 3. 任何一项不合法都整体拒绝，不会写入一半。
 * 4. 修改已有营养数值/食物状态/可食部比例时，若未重新走核实流程，必须自动撤回旧的 VERIFIED 状态。
 */
object NutritionFillRules {
    const val CALORIES_MAX = 900.0
    const val MACRO_MAX = 100.0
    const val SODIUM_MAX_MG = 100_000.0

    private val forbiddenSourceTokens = listOf("AI", "ai", "Ai", "生成", "猜", "编造", "估计", "默认", "大概", "未核实", "不知道", "随便")

    fun validate(input: NutritionFillInput): Result<NutritionFillValues> {
        val errors = mutableListOf<String>()
        val calories = parse(input.calories, "热量", 0.0, CALORIES_MAX, "kcal", errors, required = true)
        val protein = parse(input.protein, "蛋白质", 0.0, MACRO_MAX, "g", errors, required = true)
        val carbs = parse(input.carbs, "碳水", 0.0, MACRO_MAX, "g", errors, required = true)
        val fat = parse(input.fat, "脂肪", 0.0, MACRO_MAX, "g", errors, required = true)
        val fiber = parse(input.fiber, "膳食纤维", 0.0, MACRO_MAX, "g", errors, required = false)
        val sodium = parse(input.sodiumMg, "钠", 0.0, SODIUM_MAX_MG, "mg", errors, required = false)
        val ediblePortion = parseEdiblePortion(input.ediblePortion, errors)

        val source = input.source.trim()
        if (source.isEmpty()) {
            errors += "请填写数据来源"
        } else if (forbiddenSourceTokens.any { source.contains(it) }) {
            errors += "来源不能是 AI 生成、猜测或估计的内容，请填写你查到的资料名称"
        }
        val reference = input.reference.trim()
        if (reference.isEmpty()) {
            errors += "请填写具体出处（书名、版本、页码或链接）"
        } else if (forbiddenSourceTokens.any { reference.contains(it) }) {
            errors += "出处不能是 AI 生成、猜测或估计的内容"
        }

        val tag = input.sourceTag.trim()
        if (tag.isNotEmpty()) {
            if (forbiddenSourceTokens.any { tag.contains(it) }) {
                errors += "来源标记不能是未核实、AI 生成、猜测或估计的内容"
            } else if (!NutritionSourceTags.isOption(tag)) {
                errors += "来源标记只能从固定选项中选择（${NutritionSourceTags.OPTIONS.joinToString("、")}），不选则按「${IngredientEntity.NUTRITION_TAG_VERIFIED_DEFAULT}」记录"
            }
        }

        if (errors.isNotEmpty()) return Result.failure(IllegalArgumentException(errors.joinToString("；")))
        return Result.success(NutritionFillValues(calories!!, protein!!, carbs!!, fat!!, fiber, sodium, ediblePortion))
    }

    private fun parseEdiblePortion(text: String, errors: MutableList<String>): Double? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val v = t.toDoubleOrNull()
        if (v == null || !v.isFinite()) {
            errors += "可食部比例不是数字"
            return null
        }
        if (v <= 0.0 || v > 1.0) {
            errors += "可食部比例应在 0（不含）～1（含）之间"
            return null
        }
        return v
    }

    private fun parse(text: String, label: String, min: Double, max: Double, unit: String, errors: MutableList<String>, required: Boolean): Double? {
        val t = text.trim()
        if (t.isEmpty()) {
            if (required) errors += "$label 未填写"
            return null
        }
        val v = t.toDoubleOrNull()
        if (v == null || v.isNaN() || v.isInfinite()) {
            errors += "$label 不是数字"
            return null
        }
        if (v < min || v > max) {
            errors += "$label 应在 ${min.toInt()}～${max.toInt()} $unit 之间"
            return null
        }
        return v
    }

    /** 没有另选标记时按默认的「已核实」记录 */
    fun normalizeSourceTag(tag: String): String =
        tag.trim().ifEmpty { IngredientEntity.NUTRITION_TAG_VERIFIED_DEFAULT }

    /** 展示用的标记：只有已核实的食材才展示，另选过就展示所选标记，否则展示默认的「已核实」 */
    fun displayTag(entity: IngredientEntity): String? =
        if (entity.nutritionState == IngredientNutritionState.VERIFIED) {
            normalizeSourceTag(entity.nutritionSourceTag)
        } else {
            null
        }

    /**
     * 修改食材营养数值/食物状态/可食部后自动撤回旧的 VERIFIED 状态，
     * 防止出现「修改了数值但仍保留旧已核实标记」的假核实风险。
     */
    fun resetVerificationIfChanged(previous: IngredientEntity, updated: IngredientEntity): IngredientEntity {
        if (previous.hasSameNutritionBasis(updated)) return updated
        if (updated.nutritionVerificationStatus != IngredientEntity.NUTRITION_STATUS_VERIFIED) return updated
        return updated.copy(
            nutritionVerificationStatus = IngredientEntity.NUTRITION_STATUS_UNVERIFIED,
            nutritionUpdatedAt = null,
            verifiedBy = null
        )
    }

    /** 把校验通过的数值写回食材：来源与出处一并记录，状态标为已核实，更新时间取当前时间 */
    fun apply(
        entity: IngredientEntity,
        values: NutritionFillValues,
        source: String,
        reference: String,
        nowMillis: Long,
        sourceTag: String = "",
        sourceVersion: String? = null,
        foodCode: String? = null,
        foodState: FoodState = entity.foodStateEnum,
        verifiedBy: String? = null
    ): IngredientEntity =
        entity.copy(
            caloriesPer100g = values.caloriesPer100g,
            proteinPer100g = values.proteinPer100g,
            carbsPer100g = values.carbsPer100g,
            fatPer100g = values.fatPer100g,
            fiberPer100g = values.fiberPer100g ?: entity.fiberPer100g,
            sodiumMgPer100g = values.sodiumMgPer100g ?: entity.sodiumMgPer100g,
            nutritionSource = source.trim(),
            nutritionReference = reference.trim(),
            nutritionVerificationStatus = IngredientEntity.NUTRITION_STATUS_VERIFIED,
            nutritionUpdatedAt = nowMillis,
            nutritionSourceTag = normalizeSourceTag(sourceTag),
            sourceVersion = sourceVersion?.trim()?.ifEmpty { null } ?: entity.sourceVersion,
            foodCode = foodCode?.trim()?.ifEmpty { null } ?: entity.foodCode,
            foodState = foodState.name,
            ediblePortion = values.ediblePortion ?: entity.ediblePortion,
            verifiedBy = verifiedBy?.trim()?.ifEmpty { null } ?: entity.verifiedBy
        )
}
