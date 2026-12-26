package com.xiangmeal.planner.domain

import com.xiangmeal.planner.ai.AiRecipeIngredient
import com.xiangmeal.planner.ai.AiRecipeSuggestion

/**
 * AI 推荐菜谱采纳前的可编辑草稿。用户可以改菜名、辣度、餐位、食材名、克数和做法，改完后重新过一遍 [AiRecipeValidator]，
 * 校验结果写回草稿对应的 [AiRecipeSuggestion]，界面据此决定能不能采纳。
 */
data class AiRecipeDraft(
    val name: String,
    val spiceLevel: Int,
    val mealType: String,
    val dishRole: String,
    val steps: String,
    val ingredientNames: List<String>,
    val ingredientGramsText: List<String>
) {
    init {
        require(ingredientNames.size == ingredientGramsText.size) { "食材名与克数行数不一致" }
    }

    fun withIngredientCount(count: Int): AiRecipeDraft {
        val n = count.coerceAtLeast(1)
        return copy(
            ingredientNames = ingredientNames.take(n) + List((n - ingredientNames.size).coerceAtLeast(0)) { "" },
            ingredientGramsText = ingredientGramsText.take(n) + List((n - ingredientGramsText.size).coerceAtLeast(0)) { "" }
        )
    }

    fun updateIngredient(index: Int, name: String? = null, gramsText: String? = null): AiRecipeDraft {
        if (index !in ingredientNames.indices) return this
        return copy(
            ingredientNames = ingredientNames.mapIndexed { i, v -> if (i == index) name ?: v else v },
            ingredientGramsText = ingredientGramsText.mapIndexed { i, v -> if (i == index) gramsText ?: v else v }
        )
    }

    /** 克数文本转成克：空、非数字、非有限值一律记为 NaN，交给校验拦下，不猜默认值 */
    fun toSuggestion(original: AiRecipeSuggestion): AiRecipeSuggestion = original.copy(
        name = name.trim(),
        spiceLevel = spiceLevel,
        mealType = mealType,
        dishRole = dishRole,
        steps = steps,
        ingredients = ingredientNames.mapIndexed { i, ingName ->
            AiRecipeIngredient(
                name = ingName.trim(),
                grams = parseGrams(ingredientGramsText[i]),
                unitLabel = original.ingredients.getOrNull(i)?.unitLabel ?: "克"
            )
        }
    )

    companion object {
        val MEAL_TYPES = listOf("BREAKFAST" to "早餐", "LUNCH" to "午餐", "DINNER" to "晚餐")
        val DISH_ROLES = listOf("MEAT" to "荤菜", "VEG" to "素菜", "SOUP" to "汤", "MAIN" to "主食")

        fun from(suggestion: AiRecipeSuggestion): AiRecipeDraft = AiRecipeDraft(
            name = suggestion.name,
            spiceLevel = suggestion.spiceLevel,
            mealType = suggestion.mealType,
            dishRole = suggestion.dishRole,
            steps = suggestion.steps,
            ingredientNames = suggestion.ingredients.map { it.name },
            ingredientGramsText = suggestion.ingredients.map { if (it.grams.isNaN()) "" else trimNumber(it.grams) }
        )

        fun parseGrams(text: String): Double {
            val v = text.trim().replace("克", "").replace("g", "").replace("G", "").toDoubleOrNull()
            return if (v == null || v.isNaN() || v.isInfinite()) Double.NaN else v
        }

        private fun trimNumber(value: Double): String =
            if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
    }
}
