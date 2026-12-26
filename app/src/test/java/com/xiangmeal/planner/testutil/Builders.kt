package com.xiangmeal.planner.testutil

import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import com.xiangmeal.planner.data.local.dao.RecipeIngredientDetail
import com.xiangmeal.planner.data.local.dao.RecipeWithIngredients
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.ShoppingItemEntity
import com.xiangmeal.planner.data.preferences.ActivityLevel
import com.xiangmeal.planner.data.preferences.FitnessGoal
import com.xiangmeal.planner.data.preferences.Gender
import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.data.preferences.UserProfile

fun ingredient(
    id: Long,
    name: String = "食材$id",
    shelfLifeDays: Int = 30,
    caloriesPer100g: Double = 100.0,
    proteinPer100g: Double = 10.0,
    category: String = "测试",
    unitLabel: String = "克",
    storageType: String = "冷藏",
    unknownNutrition: Boolean = false
) = if (unknownNutrition) {
    // 营养全部未知的食材（网页导入 / 自创菜谱 / AI 库存指令新建的食材都是这种形态）
    IngredientEntity(
        id = id, name = name, category = category, unitLabel = unitLabel,
        caloriesPer100g = null, proteinPer100g = null, carbsPer100g = null, fatPer100g = null,
        fiberPer100g = null, sodiumMgPer100g = null,
        shelfLifeDays = shelfLifeDays, storageType = storageType
    )
} else {
    IngredientEntity(
        id = id, name = name, category = category, unitLabel = unitLabel,
        caloriesPer100g = caloriesPer100g, proteinPer100g = proteinPer100g,
        carbsPer100g = 20.0, fatPer100g = 5.0, fiberPer100g = 2.0, sodiumMgPer100g = 100.0,
        shelfLifeDays = shelfLifeDays, storageType = storageType,
        nutritionSource = "测试营养数据库", nutritionReference = "测试数据",
        nutritionVerificationStatus = IngredientEntity.NUTRITION_STATUS_VERIFIED
    )
}

/**
 * 构造一份食谱：每种食材固定 100g，营养由 [calories]/[protein] 均摊到各食材的 per100g 上，
 * 因此 totalCalories == calories、totalProtein == protein，方便直接按目标值写断言。
 * [ingredientNames] 可指定食材名（用于忌口匹配）。
 */
fun recipe(
    id: Long,
    role: String = "MEAT",
    spice: Int = 0,
    mealType: String = "LUNCH",
    name: String = "菜$id",
    calories: Double = 300.0,
    protein: Double = 20.0,
    cured: Boolean = false,
    flavorTag: String = "家常",
    tip: String = "",
    solarTermTags: String = "四季",
    ingredientIds: List<Long> = listOf(900L + id),
    ingredientNames: Map<Long, String> = emptyMap()
): RecipeWithIngredients {
    val n = ingredientIds.size
    val details = ingredientIds.map { ingId ->
        RecipeIngredientDetail(
            RecipeIngredientCrossRef(recipeId = id, ingredientId = ingId, grams = 100.0),
            ingredient(
                id = ingId,
                name = ingredientNames[ingId] ?: "食材$ingId",
                caloriesPer100g = if (n == 0) 0.0 else calories / n,
                proteinPer100g = if (n == 0) 0.0 else protein / n
            )
        )
    }
    return RecipeWithIngredients(
        recipe = RecipeEntity(
            id = id, name = name, mealType = mealType, spiceLevel = spice, isCuredOrHighSodium = cured,
            flavorTag = flavorTag, cookMinutes = 20, tip = tip, solarTermTags = solarTermTags, dishRole = role
        ),
        ingredients = details
    )
}

fun member(
    name: String = "测试成员",
    gender: Gender = Gender.MALE,
    age: Int = 28,
    heightCm: Double = 171.0,
    weightKg: Double = 67.0,
    activityLevel: ActivityLevel = ActivityLevel.LOW,
    goal: FitnessGoal = FitnessGoal.MAINTAIN,
    maxSpice: Int = 2,
    limitCured: Boolean = true,
    specialNeed: String = "常规均衡",
    isActive: Boolean = true,
    pregnancyStage: String = ""
) = FamilyMemberEntity(
    id = 0, name = name, gender = gender.name, age = age, heightCm = heightCm, weightKg = weightKg,
    activityLevel = activityLevel.name, fitnessGoal = goal.name, maxSpiceLevel = maxSpice,
    limitCuredMeat = limitCured, specialNeed = specialNeed, isActive = isActive,
    pregnancyStage = pregnancyStage
)

fun profile(
    avoid: String = "",
    maxSpice: Int = 2,
    lunch: MealComboPreset = MealComboPreset.MEAT_VEG,
    dinner: MealComboPreset = MealComboPreset.TWO_ONE_SOUP,
    flavor: String = "",
    cuisine: String = ""
) = UserProfile(
    maxSpiceLevel = maxSpice, avoidIngredients = avoid, lunchCombo = lunch, dinnerCombo = dinner,
    flavorPreferences = flavor, preferredCuisines = cuisine
)

fun pantry(ingredientId: Long, grams: Double, expireInDays: Int, today: Long, lotId: Long = 0L) = PantryLotEntity(
    id = lotId, ingredientId = ingredientId, gramsAvailable = grams, updatedAtEpochDay = today, expireAtEpochDay = today + expireInDays
)

fun planItem(date: Long, mealType: String, recipeId: Long, servings: Double = 2.0) =
    MealPlanItemEntity(dateEpochDay = date, mealType = mealType, recipeId = recipeId, servings = servings)

fun shoppingItem(ingredientId: Long, toBuy: Double, purchased: Boolean = false, required: Double = toBuy, available: Double = 0.0) =
    ShoppingItemEntity(
        ingredientId = ingredientId, requiredGrams = required, availableGrams = available,
        toBuyGrams = toBuy, priorityNote = "", isPurchased = purchased
    )
