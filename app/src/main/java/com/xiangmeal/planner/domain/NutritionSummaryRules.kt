package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.IngredientNutritionState

data class IngredientAmount(
    val ingredient: IngredientEntity,
    val grams: Double
)

data class NutritionTotals(
    val calories: Double = 0.0,
    val protein: Double = 0.0,
    val carbs: Double = 0.0,
    val fat: Double = 0.0,
    val fiber: Double = 0.0,
    val sodiumMg: Double = 0.0
)

data class NutritionSummary(
    val verified: NutritionTotals,
    val unverifiedReference: NutritionTotals,
    val unknownIngredients: List<IngredientEntity>,
    val unverifiedReferenceIngredients: List<IngredientEntity>
) {
    val hasUnknownNutrition: Boolean get() = unknownIngredients.isNotEmpty()
    val hasUnverifiedReferenceNutrition: Boolean get() = unverifiedReferenceIngredients.isNotEmpty()
    val hasIncompleteNutrition: Boolean
        get() = hasUnknownNutrition || hasUnverifiedReferenceNutrition
}

object NutritionSummaryRules {
    fun summarize(amounts: Iterable<IngredientAmount>): NutritionSummary {
        val verified = MutableTotals()
        val reference = MutableTotals()
        val unknownIngredients = linkedMapOf<Long, IngredientEntity>()
        val unverifiedIngredients = linkedMapOf<Long, IngredientEntity>()

        amounts.forEach { amount ->
            val grams = amount.grams
            if (!grams.isFinite() || grams <= 0.0) return@forEach

            val ingredient = amount.ingredient
            val totals = when (ingredient.nutritionState) {
                IngredientNutritionState.VERIFIED -> verified
                IngredientNutritionState.UNVERIFIED_REFERENCE -> {
                    unverifiedIngredients[ingredient.id] = ingredient
                    reference
                }
                IngredientNutritionState.UNKNOWN -> {
                    unknownIngredients[ingredient.id] = ingredient
                    null
                }
            } ?: return@forEach

            val factor = grams / 100.0
            totals.calories += contribution(ingredient.caloriesPer100g, factor)
            totals.protein += contribution(ingredient.proteinPer100g, factor)
            totals.carbs += contribution(ingredient.carbsPer100g, factor)
            totals.fat += contribution(ingredient.fatPer100g, factor)
            totals.fiber += contribution(ingredient.fiberPer100g, factor)
            totals.sodiumMg += contribution(ingredient.sodiumMgPer100g, factor)
        }

        return NutritionSummary(
            verified = verified.toTotals(),
            unverifiedReference = reference.toTotals(),
            unknownIngredients = unknownIngredients.values.toList(),
            unverifiedReferenceIngredients = unverifiedIngredients.values.toList()
        )
    }

    private fun contribution(per100g: Double?, factor: Double): Double =
        per100g?.takeIf { it.isFinite() && it >= 0.0 }?.times(factor) ?: 0.0

    private class MutableTotals {
        var calories = 0.0
        var protein = 0.0
        var carbs = 0.0
        var fat = 0.0
        var fiber = 0.0
        var sodiumMg = 0.0

        fun toTotals() = NutritionTotals(calories, protein, carbs, fat, fiber, sodiumMg)
    }
}
