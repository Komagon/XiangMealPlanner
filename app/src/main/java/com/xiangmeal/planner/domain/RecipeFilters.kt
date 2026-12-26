package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.dao.RecipeWithIngredients

/**
 * 容易产生中文子串误伤的短忌口词及其常见无关搭配。
 * 匹配前先剥离这些无害词组，既保留对真正过敏原/忌口词的拦截（如「牛奶炖牛肉」仍命中「牛」），
 * 又避免「牛」误伤「纯牛奶」「牛油果」等食材。
 */
private val AVOID_TOKEN_EXCEPTIONS: Map<String, List<String>> = mapOf(
    "牛" to listOf("纯牛奶", "牛奶", "牛油果", "牛蒡", "牛肝菌"),
    "猪" to listOf("猪肚菌"),
    "羊" to listOf("羊肚菌"),
    "鸡" to listOf("鸡腿菇", "鸡枞菌", "鸡毛菜"),
    "鱼" to listOf("鱼腥草"),
    "蛋" to listOf("蛋黄果"),
    "奶" to listOf("奶油果", "椰奶", "豆奶", "杏仁奶", "燕麦奶"),
    "豆" to listOf("豆蔻")
)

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

internal fun matchesAvoidToken(text: String, token: String): Boolean {
    val exceptions = AVOID_TOKEN_EXCEPTIONS[token]
    var normalized = text
    if (!exceptions.isNullOrEmpty()) {
        for (safePhrase in exceptions) {
            normalized = normalized.replace(safePhrase, "", ignoreCase = true)
        }
    }
    return normalized.contains(token, ignoreCase = true)
}

internal fun containsAvoidToken(recipe: RecipeWithIngredients, avoidTokens: List<String>): Boolean {
    if (avoidTokens.isEmpty()) return false
    val nameText = recipe.recipe.name
    return avoidTokens.any { token ->
        matchesAvoidToken(nameText, token) ||
            recipe.ingredients.any { matchesAvoidToken(it.ingredient.name, token) }
    }
}
