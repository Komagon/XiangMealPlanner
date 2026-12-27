package com.xiangmeal.planner.domain.nutrition

import com.xiangmeal.planner.data.local.entity.FoodState
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.domain.IngredientAmount
import com.xiangmeal.planner.domain.NutritionSummaryRules
import com.xiangmeal.planner.testutil.ingredient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 菜谱营养计算测试（对应技术规范 §6.1–§6.4 与 §13.3）。
 */
class RecipeNutritionCalculatorTest {

    private val delta = 1e-6

    @Test
    fun `single ingredient recipe calculates total and per serving accurately`() {
        val chicken = ingredient(
            id = 1,
            name = "鸡胸肉",
            caloriesPer100g = 133.0,
            proteinPer100g = 24.0
        ).copy(
            fatPer100g = 3.0,
            carbsPer100g = 0.0
        )
        val result = RecipeNutritionCalculator.calculate(
            items = listOf(IngredientAmount(chicken, 200.0)),
            yield = RecipeYield(standardServings = 2.0, rawTotalWeightG = 200.0, cookedTotalWeightG = 160.0)
        )

        assertEquals(RecipeNutritionQuality.COMPLETE, result.quality)
        assertEquals(266.0, result.summary.verified.calories, delta)
        assertEquals(48.0, result.summary.verified.protein, delta)
        assertEquals(133.0, result.perServingVerified.calories, delta)
        assertEquals(24.0, result.perServingVerified.protein, delta)
        assertEquals(0.8, result.yield.effectiveWeightYieldRatio!!, delta)
        assertEquals(80.0, result.yield.perServingCookedWeightG!!, delta)
    }

    @Test
    fun `multi ingredient recipe sums distinct weights correctly`() {
        val rice = ingredient(id = 1, name = "大米", caloriesPer100g = 346.0, proteinPer100g = 7.4)
            .copy(carbsPer100g = 77.9, fatPer100g = 0.8)
        val egg = ingredient(id = 2, name = "鸡蛋", caloriesPer100g = 144.0, proteinPer100g = 13.3)
            .copy(carbsPer100g = 2.8, fatPer100g = 8.8)

        val result = RecipeNutritionCalculator.calculate(
            items = listOf(IngredientAmount(rice, 150.0), IngredientAmount(egg, 50.0)),
            yield = RecipeYield(standardServings = 2.0)
        )

        assertEquals(RecipeNutritionQuality.COMPLETE, result.quality)
        assertEquals(200.0, result.totalRawWeightG, delta)
        assertEquals(591.0, result.summary.verified.calories, delta) // 519 + 72
        assertEquals(295.5, result.perServingVerified.calories, delta)
    }

    @Test
    fun `edible portion scales raw weight for peeled or shelled ingredients`() {
        val shrimp = ingredient(
            id = 3,
            name = "带壳虾",
            caloriesPer100g = 90.0,
            proteinPer100g = 18.0
        ).copy(
            carbsPer100g = 1.0,
            fatPer100g = 1.5,
            ediblePortion = 0.6
        )

        val result = RecipeNutritionCalculator.calculate(
            items = listOf(IngredientAmount(shrimp, 200.0))
        )

        assertEquals(200.0, result.totalRawWeightG, delta)
        assertEquals(120.0, result.totalEdibleWeightG, delta)
        assertEquals(108.0, result.summary.verified.calories, delta) // 1.2 * 90
        assertEquals(21.6, result.summary.verified.protein, delta)
        assertTrue(result.ingredientBreakdowns.first().ediblePortionKnown)
    }

    @Test
    fun `raw and cooked food state mismatch emits warning without inventing factor`() {
        val cookedRice = ingredient(
            id = 4,
            name = "米饭",
            caloriesPer100g = 116.0,
            proteinPer100g = 2.6
        ).copy(
            carbsPer100g = 25.9,
            fatPer100g = 0.3,
            foodState = FoodState.COOKED.name
        )

        val result = RecipeNutritionCalculator.calculateInputs(
            inputs = listOf(
                RecipeIngredientInput(
                    ingredient = cookedRice,
                    rawGrams = 100.0,
                    expectedFoodState = FoodState.RAW
                )
            )
        )

        assertTrue(result.ingredientBreakdowns.first().stateMismatch)
        assertTrue(result.warnings.any { it.contains("未自动换算生熟重量") })
        // 不自行编造换算系数，保留原始输入重量计算
        assertEquals(116.0, result.summary.verified.calories, delta)
    }

    @Test
    fun `extra oil and salt seasonings are included in recipe totals`() {
        val veggie = ingredient(id = 5, name = "青菜", caloriesPer100g = 20.0, proteinPer100g = 1.5)
            .copy(carbsPer100g = 3.0, fatPer100g = 0.2, sodiumMgPer100g = 30.0)
        val oil = ingredient(id = 6, name = "菜籽油", caloriesPer100g = 899.0, proteinPer100g = 0.0)
            .copy(carbsPer100g = 0.0, fatPer100g = 99.9, sodiumMgPer100g = 0.0)
        val salt = ingredient(id = 7, name = "食盐", caloriesPer100g = 0.0, proteinPer100g = 0.0)
            .copy(carbsPer100g = 0.0, fatPer100g = 0.0, sodiumMgPer100g = 38758.0)

        val result = RecipeNutritionCalculator.calculate(
            items = listOf(IngredientAmount(veggie, 300.0)),
            extraSeasonings = listOf(IngredientAmount(oil, 10.0), IngredientAmount(salt, 2.0))
        )

        assertEquals(312.0, result.totalRawWeightG, delta)
        assertEquals(149.9, result.summary.verified.calories, delta) // 60 + 89.9 + 0
        assertEquals(865.16, result.summary.verified.sodiumMg, 1e-2) // 90 + 0 + 775.16
        assertEquals(2, result.ingredientBreakdowns.count { it.isExtraSeasoning })
    }

    @Test
    fun `missing or unverified nutrition classifies quality accurately`() {
        val verified = ingredient(id = 1, name = "A", caloriesPer100g = 100.0)
        val unverified = ingredient(id = 2, name = "B", caloriesPer100g = 150.0).copy(
            nutritionVerificationStatus = IngredientEntity.NUTRITION_STATUS_UNVERIFIED,
            nutritionSource = IngredientEntity.NUTRITION_SOURCE_UNVERIFIED,
            nutritionReference = null
        )
        val unknown = ingredient(id = 3, name = "C", unknownNutrition = true)

        val partial = RecipeNutritionCalculator.calculate(
            listOf(IngredientAmount(verified, 100.0), IngredientAmount(unknown, 100.0))
        )
        assertEquals(RecipeNutritionQuality.PARTIAL, partial.quality)
        assertEquals(100.0, partial.summary.verified.calories, delta)

        val refOnly = RecipeNutritionCalculator.calculate(
            listOf(IngredientAmount(unverified, 100.0))
        )
        assertEquals(RecipeNutritionQuality.REFERENCE_ESTIMATE, refOnly.quality)
        assertEquals(0.0, refOnly.summary.verified.calories, delta)
        assertEquals(150.0, refOnly.estimatedTotal.calories, delta)

        val unknownOnly = RecipeNutritionCalculator.calculate(
            listOf(IngredientAmount(unknown, 100.0))
        )
        assertEquals(RecipeNutritionQuality.NOT_EVALUABLE, unknownOnly.quality)
        assertEquals(0.0, unknownOnly.summary.verified.calories, delta)
    }

    @Test
    fun `cooking retention factor applies only when valid and sourced`() {
        val spinach = ingredient(id = 8, name = "菠菜", caloriesPer100g = 28.0).copy(vitaminCMgPer100g = 32.0)

        val result = RecipeNutritionCalculator.calculate(
            items = listOf(IngredientAmount(spinach, 100.0)),
            retentionFactors = listOf(
                CookingRetentionFactor(NutritionSummaryRules.KEY_VITAMIN_C_MG, 0.7, "USDA Cooking Retention Factors"),
                CookingRetentionFactor(NutritionSummaryRules.KEY_CALORIES, 0.5, "") // 无来源应忽略
            )
        )

        assertEquals(22.4, result.summary.verified.vitaminCMg, delta)
        assertEquals(28.0, result.summary.verified.calories, delta)
        assertTrue(result.warnings.any { it.contains("缺少来源") })
    }

    @Test
    fun `member portions and household procurement scale consistently`() {
        val pork = ingredient(id = 1, name = "猪瘦肉", caloriesPer100g = 143.0, proteinPer100g = 20.3)
            .copy(carbsPer100g = 1.5, fatPer100g = 6.2)
        val items = listOf(IngredientAmount(pork, 200.0))
        val standardServings = 2.0
        val memberFactors = listOf(1.1, 0.9, 0.6) // 成人男、成人女、儿童

        val result = RecipeNutritionCalculator.calculate(items, RecipeYield(standardServings = standardServings))
        val totalProcurement = RecipeNutritionCalculator.calculateHouseholdProcurement(items, standardServings, memberFactors)

        assertEquals(260.0, totalProcurement[1L]!!, delta) // (200 / 2) * (1.1 + 0.9 + 0.6)
        val sumMemberCalories = memberFactors.sumOf { result.memberVerifiedTotals(it).calories }
        assertEquals(result.perServingVerified.calories * memberFactors.sum(), sumMemberCalories, delta)
        assertFalse(result.summary.hasIncompleteNutrition)
    }
}
