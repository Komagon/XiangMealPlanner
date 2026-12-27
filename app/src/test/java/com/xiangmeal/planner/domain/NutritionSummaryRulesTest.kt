package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.IngredientNutritionState
import com.xiangmeal.planner.testutil.ingredient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionSummaryRulesTest {

    @Test
    fun `daily summary separates verified reference estimated invalid and unknown ingredient values`() {
        val verified = ingredient(1, caloriesPer100g = 200.0, proteinPer100g = 20.0).copy(
            calciumMgPer100g = 50.0
        )
        val reference = ingredient(2, caloriesPer100g = 150.0, proteinPer100g = 10.0).copy(
            nutritionVerificationStatus = IngredientEntity.NUTRITION_STATUS_UNVERIFIED,
            nutritionSource = IngredientEntity.NUTRITION_SOURCE_UNVERIFIED,
            nutritionReference = null
        )
        val estimated = ingredient(3, caloriesPer100g = 100.0, proteinPer100g = 5.0).copy(
            nutritionVerificationStatus = IngredientEntity.NUTRITION_STATUS_ESTIMATED,
            nutritionSource = "算法估算",
            nutritionReference = null
        )
        val invalid = ingredient(4, caloriesPer100g = -10.0)
        val unknown = ingredient(5, unknownNutrition = true)

        assertEquals(IngredientNutritionState.ESTIMATED, estimated.nutritionState)
        assertEquals(IngredientNutritionState.INVALID, invalid.nutritionState)
        assertEquals(IngredientNutritionState.UNKNOWN, unknown.nutritionState)

        val result = NutritionSummaryRules.summarize(
            listOf(
                IngredientAmount(verified, 100.0),
                IngredientAmount(verified, 50.0),
                IngredientAmount(reference, 200.0),
                IngredientAmount(estimated, 100.0),
                IngredientAmount(invalid, 100.0),
                IngredientAmount(unknown, 25.0)
            )
        )

        assertEquals(300.0, result.verified.calories, 1e-9)
        assertEquals(30.0, result.verified.protein, 1e-9)
        assertEquals(75.0, result.verified.calciumMg, 1e-9)
        assertEquals(300.0, result.unverifiedReference.calories, 1e-9)
        assertEquals(20.0, result.unverifiedReference.protein, 1e-9)
        assertEquals(100.0, result.estimated.calories, 1e-9)
        assertEquals(5.0, result.estimated.protein, 1e-9)
        assertTrue(result.hasIncompleteNutrition)
        assertTrue(result.hasUnverifiedReferenceNutrition)
        assertTrue(result.hasEstimatedNutrition)
        assertTrue(result.hasInvalidNutrition)
        assertTrue(result.hasUnknownNutrition)
        assertEquals(listOf(2L), result.unverifiedReferenceIngredients.map { it.id })
        assertEquals(listOf(3L), result.estimatedIngredients.map { it.id })
        assertEquals(listOf(4L), result.invalidIngredients.map { it.id })
        assertEquals(listOf(5L), result.unknownIngredients.map { it.id })
    }

    @Test
    fun `verified coverage distinguishes missing micronutrient fields from zero`() {
        val verifiedOnlyMacro = ingredient(10, caloriesPer100g = 100.0, proteinPer100g = 10.0).copy(
            calciumMgPer100g = null,
            vitaminCMgPer100g = 30.0
        )
        val result = NutritionSummaryRules.summarize(listOf(IngredientAmount(verifiedOnlyMacro, 100.0)))

        assertTrue(result.isVerifiedComplete(NutritionSummaryRules.KEY_CALORIES))
        assertTrue(result.isVerifiedComplete(NutritionSummaryRules.KEY_VITAMIN_C_MG))
        assertFalse(result.isVerifiedComplete(NutritionSummaryRules.KEY_CALCIUM_MG))
        assertEquals(0.0, result.verifiedCoverage[NutritionSummaryRules.KEY_CALCIUM_MG]!!.weightRatio, 1e-9)
    }

    @Test
    fun `invalid edible portion flags ingredient as invalid`() {
        val badPortion = ingredient(20, caloriesPer100g = 100.0).copy(ediblePortion = 1.5)
        assertEquals(IngredientNutritionState.INVALID, badPortion.nutritionState)
    }
}
