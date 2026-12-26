package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.dao.RecipeIngredientDetail
import com.xiangmeal.planner.data.local.dao.RecipeWithIngredients
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import com.xiangmeal.planner.data.local.entity.IngredientNutritionState
import com.xiangmeal.planner.data.preferences.ActivityLevel
import com.xiangmeal.planner.data.preferences.Gender
import com.xiangmeal.planner.testutil.ingredient
import com.xiangmeal.planner.testutil.member
import com.xiangmeal.planner.testutil.recipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阶段 B P0-01（A-01/A-02）：食材营养未知（null）不得被当成 0 得出看似精确的结论。
 */
class RecipeNutritionUnknownTest {

    private fun recipeWith(vararg ingredients: com.xiangmeal.planner.data.local.entity.IngredientEntity): RecipeWithIngredients =
        RecipeWithIngredients(
            recipe = RecipeEntity(id = 1, name = "测试菜", mealType = "LUNCH", spiceLevel = 0, isCuredOrHighSodium = false, flavorTag = "家常", cookMinutes = 10, tip = ""),
            ingredients = ingredients.map { ing ->
                RecipeIngredientDetail(RecipeIngredientCrossRef(recipeId = 1, ingredientId = ing.id, grams = 100.0), ing)
            }
        )

    @Test
    fun `unknown ingredient nutrition is flagged and not summed as zero`() {
        val known = ingredient(id = 1, caloriesPer100g = 200.0, proteinPer100g = 20.0)
        val unknown = ingredient(id = 2, unknownNutrition = true)
        val r = recipeWith(known, unknown)
        assertTrue(r.hasUnknownNutrition)
        assertTrue(r.hasIncompleteNutrition)
        assertEquals(200.0, r.verifiedTotalCalories, 1e-9)
        assertEquals(20.0, r.verifiedTotalProtein, 1e-9)
        assertEquals(100.0, r.verifiedTotalSodiumMg, 1e-9)
        assertEquals(0.0, r.unverifiedReferenceCalories, 1e-9)
    }

    @Test
    fun `fully known recipe is not flagged`() {
        val r = recipeWith(ingredient(id = 1, caloriesPer100g = 200.0), ingredient(id = 2, caloriesPer100g = 100.0))
        assertFalse(r.hasUnknownNutrition)
        assertFalse(r.hasIncompleteNutrition)
        assertEquals(300.0, r.verifiedTotalCalories, 1e-9)
        assertEquals(200.0, r.verifiedTotalSodiumMg, 1e-9)
    }

    @Test
    fun `unverified numeric values are kept as references but excluded from verified totals`() {
        val unverified = ingredient(id = 8, caloriesPer100g = 180.0, proteinPer100g = 12.0).copy(
            nutritionVerificationStatus = "UNVERIFIED",
            nutritionSource = "未核实",
            nutritionReference = null
        )
        val verified = ingredient(id = 9, caloriesPer100g = 100.0, proteinPer100g = 8.0)
        val recipe = recipeWith(unverified, verified)

        assertEquals(IngredientNutritionState.UNVERIFIED_REFERENCE, unverified.nutritionState)
        assertTrue(recipe.hasUnverifiedReferenceNutrition)
        assertTrue(recipe.hasIncompleteNutrition)
        assertEquals(100.0, recipe.verifiedTotalCalories, 1e-9)
        assertEquals(8.0, recipe.verifiedTotalProtein, 1e-9)
        assertEquals(180.0, recipe.unverifiedReferenceCalories, 1e-9)
        assertEquals(12.0, recipe.unverifiedReferenceProtein, 1e-9)
        assertEquals(280.0, recipe.estimatedTotalCalories, 1e-9)
    }

    @Test
    fun `a verified flag without complete nutrients and provenance is not trusted`() {
        val partial = ingredient(id = 10).copy(
            carbsPer100g = null,
            nutritionVerificationStatus = "VERIFIED",
            nutritionSource = "可信来源",
            nutritionReference = "可追溯出处"
        )
        val missingProvenance = ingredient(id = 11).copy(
            nutritionVerificationStatus = "VERIFIED",
            nutritionSource = "未核实",
            nutritionReference = null
        )

        assertEquals(IngredientNutritionState.UNVERIFIED_REFERENCE, partial.nutritionState)
        assertEquals(IngredientNutritionState.UNVERIFIED_REFERENCE, missingProvenance.nutritionState)
        assertEquals(0.0, recipeWith(partial, missingProvenance).verifiedTotalCalories, 1e-9)
    }

    @Test
    fun `per dish per serving and per person scale consistently`() {
        // 一道菜 totalCalories 指整道菜（配方克重合计）；份量系数 servings 是「相对标准成人份」的倍数，
        // 单人份 = 整道菜 × 成员份量系数；人数变化只改变总份数，不改变每人的摄入量。
        val dish = recipe(id = 7, calories = 400.0, protein = 30.0)
        val adult = member(name = "成人")
        val child = member(name = "孩子", age = 6, gender = Gender.MALE, weightKg = 20.0)
        val household = NutritionCalculator.calculateHouseholdTarget(listOf(adult, child), com.xiangmeal.planner.data.preferences.UserProfile())
        val adultFactor = NutritionCalculator.estimateMemberPortionFactor(adult)
        val childFactor = NutritionCalculator.estimateMemberPortionFactor(child)
        assertEquals(adultFactor + childFactor, household.servingMultiplier, 1e-9)
        val perPersonAdult = dish.estimatedTotalCalories * adultFactor
        val perPersonChild = dish.estimatedTotalCalories * childFactor
        // 整桌做出来的量 = 整道菜 × 全员份数；分到每个人手里仍按各自份量系数
        assertEquals(dish.estimatedTotalCalories * household.servingMultiplier, perPersonAdult + perPersonChild, 1e-9)
        // 再加一位成人：每人摄入量不变，总用量按新成员的份量系数增加
        val bigger = NutritionCalculator.calculateHouseholdTarget(listOf(adult, child, adult.copy(id = 3, name = "成人2")), com.xiangmeal.planner.data.preferences.UserProfile())
        assertEquals(household.servingMultiplier + adultFactor, bigger.servingMultiplier, 1e-9)
        assertEquals(dish.estimatedTotalCalories * bigger.servingMultiplier, perPersonAdult * 2 + perPersonChild, 1e-9)
        // ActivityLevel 枚举参与家庭目标，确保成员活动量不同也只影响各自的份量系数
        assertTrue(NutritionCalculator.calculateTargetForMember(adult.copy(activityLevel = ActivityLevel.HIGH.name)).caloriesKcal > adult.let { NutritionCalculator.calculateTargetForMember(it).caloriesKcal })
    }
}
