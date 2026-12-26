package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.testutil.ingredient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionSummaryRulesTest {

    @Test
    fun `daily summary separates verified reference and unknown ingredient values`() {
        val verified = ingredient(1, caloriesPer100g = 200.0, proteinPer100g = 20.0)
        val reference = ingredient(2, caloriesPer100g = 150.0, proteinPer100g = 10.0).copy(
            nutritionVerificationStatus = IngredientEntity.NUTRITION_STATUS_UNVERIFIED,
            nutritionSource = IngredientEntity.NUTRITION_SOURCE_UNVERIFIED,
            nutritionReference = null
        )
        val unknown = ingredient(3, unknownNutrition = true)

        val result = NutritionSummaryRules.summarize(
            listOf(
                IngredientAmount(verified, 100.0),
                IngredientAmount(verified, 50.0),
                IngredientAmount(reference, 200.0),
                IngredientAmount(unknown, 25.0)
            )
        )

        assertEquals(300.0, result.verified.calories, 1e-9)
        assertEquals(30.0, result.verified.protein, 1e-9)
        assertEquals(300.0, result.unverifiedReference.calories, 1e-9)
        assertEquals(20.0, result.unverifiedReference.protein, 1e-9)
        assertTrue(result.hasIncompleteNutrition)
        assertTrue(result.hasUnverifiedReferenceNutrition)
        assertTrue(result.hasUnknownNutrition)
        assertEquals(listOf(2L), result.unverifiedReferenceIngredients.map { it.id })
        assertEquals(listOf(3L), result.unknownIngredients.map { it.id })
    }
}
