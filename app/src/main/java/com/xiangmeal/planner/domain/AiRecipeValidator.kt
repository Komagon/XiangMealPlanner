package com.xiangmeal.planner.domain

import com.xiangmeal.planner.ai.AiRecipeIngredient
import com.xiangmeal.planner.ai.AiRecipeSuggestion
import com.xiangmeal.planner.data.local.entity.IngredientEntity

/**
 * AI 推荐菜谱在采纳前的本地校验。只做检查，不写库：
 * - [issues]：必须拦下的问题（字段缺失、克重异常、步骤缺失、辣度超过家庭上限、含忌口食材），有问题的菜谱不能采纳；
 * - [unmatchedIngredients]：食材库里找不到的食材名。不会静默建库，必须由用户确认后才会作为新食材保存。
 */
data class AiRecipeCheck(
    val issues: List<String>,
    val unmatchedIngredients: List<String>
) {
    val isAdoptable: Boolean get() = issues.isEmpty()
}

object AiRecipeValidator {

    /** 单个食材克重上限（5 公斤），超过视为 AI 数值异常 */
    const val MAX_INGREDIENT_GRAMS = 5000.0

    val SPICE_LABELS = listOf("清淡", "微辣", "中辣", "重辣")

    fun spiceLabel(level: Int): String = SPICE_LABELS[level.coerceIn(0, 3)]

    fun parseAvoidTokens(raw: String): List<String> =
        raw.split("、", ",", "，", " ", ";", "；").map { it.trim() }.filter { it.isNotEmpty() }

    fun check(
        suggestion: AiRecipeSuggestion,
        avoidTokens: List<String>,
        householdMaxSpice: Int,
        existingIngredients: List<IngredientEntity>
    ): AiRecipeCheck = check(
        suggestion,
        avoidTokens,
        householdMaxSpice,
        existingIngredientNames = existingIngredients.map { it.name },
        exactFirst = true
    )

    /**
     * 只凭食材名校验（界面编辑草稿时用）：先按原名精确匹配，再按标准化名匹配，与 [AiDataRules.findByName] 同口径。
     */
    fun check(
        suggestion: AiRecipeSuggestion,
        avoidTokens: List<String>,
        householdMaxSpice: Int,
        existingIngredientNames: List<String>,
        exactFirst: Boolean
    ): AiRecipeCheck {
        val known: (String) -> Boolean = { name ->
            (exactFirst && name in existingIngredientNames) ||
                existingIngredientNames.any { AiDataRules.normalizeName(it) == AiDataRules.normalizeName(name) }
        }
        val issues = mutableListOf<String>()
        if (suggestion.name.isBlank()) issues += "菜名为空"
        if (suggestion.ingredients.isEmpty()) issues += "没有食材"
        if (suggestion.steps.isBlank()) issues += "缺少做法步骤"
        if (suggestion.spiceLevel !in 0..3) {
            issues += "辣度取值异常（${suggestion.spiceLevel}）"
        } else if (suggestion.spiceLevel > householdMaxSpice) {
            issues += "辣度${SPICE_LABELS[suggestion.spiceLevel]}超过家庭上限${SPICE_LABELS[householdMaxSpice.coerceIn(0, 3)]}"
        }
        suggestion.ingredients.filter { it.grams.isNaN() || it.grams <= 0.0 || it.grams > MAX_INGREDIENT_GRAMS }
            .takeIf { it.isNotEmpty() }
            ?.let { bad -> issues += "食材克重异常：" + bad.joinToString("、") { "${it.name}${it.grams}" } }
        if (avoidTokens.isNotEmpty()) {
            val hit = mutableSetOf<String>()
            avoidTokens.forEach { token ->
                if (matchesAvoidToken(suggestion.name, token)) hit += token
                suggestion.ingredients.forEach { ing ->
                    if (matchesAvoidToken(ing.name, token)) hit += "${ing.name}（忌口：$token）"
                }
            }
            if (hit.isNotEmpty()) issues += "含忌口食材：" + hit.joinToString("、")
        }
        val unmatched = suggestion.ingredients
            .filter { !known(it.name) }
            .map { it.name }
            .distinct()
        return AiRecipeCheck(issues, unmatched)
    }
}
