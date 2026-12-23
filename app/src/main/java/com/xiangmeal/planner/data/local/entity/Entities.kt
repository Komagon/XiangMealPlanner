package com.xiangmeal.planner.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "ingredients")
data class IngredientEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val category: String,
    val unitLabel: String,
    val caloriesPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val fiberPer100g: Double,
    val sodiumMgPer100g: Double,
    val shelfLifeDays: Int,
    val storageType: String
)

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

@Entity(
    tableName = "pantry_items",
    foreignKeys = [
        ForeignKey(
            entity = IngredientEntity::class,
            parentColumns = ["id"],
            childColumns = ["ingredientId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class PantryItemEntity(
    @PrimaryKey val ingredientId: Long,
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
    val isActive: Boolean = true
)
