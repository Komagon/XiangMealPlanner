package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.dao.RecipeWithIngredients

/**
 * 排菜共用的硬约束筛选：忌口（菜名或任一食材名包含忌口词，不区分大小写）与辣度上限。
 * 硬约束不回退——筛完为空就返回空列表，由调用方决定是否放弃。
 */
internal fun filterHardConstraints(
    candidates: List<RecipeWithIngredients>,
    avoidTokens: List<String>,
    maxSpice: Int
): List<RecipeWithIngredients> {
    val notAvoided = if (avoidTokens.isEmpty()) candidates else candidates.filterNot { containsAvoidToken(it, avoidTokens) }
    return notAvoided.filter { it.recipe.spiceLevel <= maxSpice }
}

internal fun containsAvoidToken(recipe: RecipeWithIngredients, avoidTokens: List<String>): Boolean {
    if (avoidTokens.isEmpty()) return false
    val nameText = recipe.recipe.name
    return avoidTokens.any { token ->
        nameText.contains(token, ignoreCase = true) ||
            recipe.ingredients.any { it.ingredient.name.contains(token, ignoreCase = true) }
    }
}
