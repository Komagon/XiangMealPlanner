package com.xiangmeal.planner.domain

import com.xiangmeal.planner.ai.AiRecipeIngredient
import com.xiangmeal.planner.ai.AiRecipeSuggestion
import com.xiangmeal.planner.testutil.ingredient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI 推荐菜谱采纳前的本地校验 */
class AiRecipeValidatorTest {

    private val existing = listOf(ingredient(21, name = "芹菜"), ingredient(34, name = "牛肉"))

    private fun suggestion(
        name: String = "芹菜炒牛肉",
        spice: Int = 1,
        steps: String = "1. 牛肉切片 2. 下锅炒香 3. 加芹菜翻炒",
        ingredients: List<AiRecipeIngredient> = listOf(AiRecipeIngredient("芹菜", 150.0), AiRecipeIngredient("牛肉", 100.0))
    ) = AiRecipeSuggestion(name = name, mealType = "LUNCH", dishRole = "MEAT", cuisine = "家常", spiceLevel = spice, cookMinutes = 20, reason = "消耗芹菜", steps = steps, ingredients = ingredients)

    private fun check(s: AiRecipeSuggestion, avoid: String = "", maxSpice: Int = 2) =
        AiRecipeValidator.check(s, AiRecipeValidator.parseAvoidTokens(avoid), maxSpice, existing)

    @Test
    fun `a well-formed suggestion passes and has no unmatched ingredients`() {
        val c = check(suggestion())
        assertTrue(c.isAdoptable)
        assertTrue(c.unmatchedIngredients.isEmpty())
    }

    @Test
    fun `missing steps or ingredients or a blank name block adoption`() {
        assertTrue(check(suggestion(steps = "  ")).issues.any { it.contains("做法") })
        assertTrue(check(suggestion(ingredients = emptyList())).issues.any { it.contains("没有食材") })
        assertTrue(check(suggestion(name = "")).issues.any { it.contains("菜名") })
    }

    @Test
    fun `an ingredient gram outside 0 to 5000 is flagged including a missing value`() {
        assertTrue(check(suggestion(ingredients = listOf(AiRecipeIngredient("芹菜", 0.0)))).issues.any { it.contains("克重") })
        assertTrue(check(suggestion(ingredients = listOf(AiRecipeIngredient("芹菜", 8000.0)))).issues.any { it.contains("克重") })
        assertTrue(check(suggestion(ingredients = listOf(AiRecipeIngredient("芹菜", Double.NaN)))).issues.any { it.contains("克重") })
        assertFalse(check(suggestion(ingredients = listOf(AiRecipeIngredient("芹菜", 5000.0)))).issues.any { it.contains("克重") })
    }

    @Test
    fun `spice above the household limit is rejected with both levels named`() {
        val c = check(suggestion(spice = 3), maxSpice = 1)
        assertFalse(c.isAdoptable)
        assertTrue(c.issues.single().contains("重辣"))
        assertTrue(c.issues.single().contains("微辣"))
        assertTrue(check(suggestion(spice = 2), maxSpice = 2).isAdoptable)
        assertTrue(check(suggestion(spice = 7), maxSpice = 3).issues.any { it.contains("取值异常") })
    }

    @Test
    fun `an avoided ingredient in the dish name or ingredient list blocks adoption`() {
        val byIngredient = check(suggestion(), avoid = "牛肉")
        assertFalse(byIngredient.isAdoptable)
        assertTrue(byIngredient.issues.single().contains("牛肉"))
        val byDishName = check(suggestion(name = "芹菜炒牛肉", ingredients = listOf(AiRecipeIngredient("芹菜", 150.0))), avoid = "牛肉")
        assertFalse(byDishName.isAdoptable)
        assertTrue(check(suggestion(), avoid = "香菜").isAdoptable)
    }

    @Test
    fun `the short-token exception list is respected so milk is not mistaken for beef`() {
        val milkDish = suggestion(name = "纯牛奶炖蛋", ingredients = listOf(AiRecipeIngredient("纯牛奶", 200.0), AiRecipeIngredient("鸡蛋", 50.0)))
        val c = AiRecipeValidator.check(milkDish, listOf("牛"), 2, existing)
        assertTrue(c.isAdoptable)
        assertTrue(c.unmatchedIngredients == listOf("纯牛奶", "鸡蛋"))
    }

    @Test
    fun `ingredients missing from the library are listed for confirmation instead of being created silently`() {
        val c = check(suggestion(ingredients = listOf(AiRecipeIngredient("芹菜", 150.0), AiRecipeIngredient("秋葵", 80.0), AiRecipeIngredient("秋葵", 20.0))))
        assertTrue(c.isAdoptable)
        assertEquals(listOf("秋葵"), c.unmatchedIngredients)
    }

    @Test
    fun `avoid tokens are split on every supported separator`() {
        assertEquals(listOf("牛肉", "香菜", "虾"), AiRecipeValidator.parseAvoidTokens("牛肉、香菜；虾 "))
    }
}
