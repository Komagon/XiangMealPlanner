package com.xiangmeal.planner.domain

import com.xiangmeal.planner.ai.AiRecipeIngredient
import com.xiangmeal.planner.ai.AiRecipeSuggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI 推荐菜谱采纳前的编辑草稿：改完必须重新校验，未改的内容原样保留 */
class AiRecipeDraftTest {

    private val names = listOf("芹菜", "牛肉")

    private fun suggestion(spice: Int = 1, ingredients: List<AiRecipeIngredient> = listOf(AiRecipeIngredient("芹菜", 150.0), AiRecipeIngredient("牛肉", 100.0))) =
        AiRecipeSuggestion(
            name = "芹菜炒牛肉", mealType = "LUNCH", dishRole = "MEAT", cuisine = "家常", spiceLevel = spice, cookMinutes = 20,
            reason = "消耗芹菜", steps = "1. 牛肉切片 2. 下锅炒香 3. 加芹菜翻炒", ingredients = ingredients
        )

    private fun revalidate(draft: AiRecipeDraft, base: AiRecipeSuggestion = suggestion(), maxSpice: Int = 2, avoid: String = "") =
        AiRecipeValidator.check(draft.toSuggestion(base), AiRecipeValidator.parseAvoidTokens(avoid), maxSpice, names, exactFirst = true)

    @Test
    fun `an untouched draft reproduces the original suggestion`() {
        val original = suggestion()
        val again = AiRecipeDraft.from(original).toSuggestion(original)
        assertEquals(original.copy(validationIssues = again.validationIssues, unmatchedIngredients = again.unmatchedIngredients), again)
        assertEquals(listOf("150", "100"), AiRecipeDraft.from(original).ingredientGramsText)
    }

    @Test
    fun `an invalid grams text becomes NaN and is reported instead of defaulted`() {
        val draft = AiRecipeDraft.from(suggestion()).updateIngredient(0, gramsText = "大概一碗")
        val edited = draft.toSuggestion(suggestion())
        assertTrue(edited.ingredients[0].grams.isNaN())
        val check = revalidate(draft)
        assertFalse(check.isAdoptable)
        assertTrue(check.issues.any { it.contains("克重异常") })
    }

    @Test
    fun `grams text with a unit suffix is parsed and passes`() {
        assertEquals(120.0, AiRecipeDraft.parseGrams(" 120克 "), 1e-9)
        val draft = AiRecipeDraft.from(suggestion()).updateIngredient(1, gramsText = "80g")
        assertTrue(revalidate(draft).isAdoptable)
    }

    @Test
    fun `lowering the spice level clears the over-limit issue and raising it brings it back`() {
        val tooSpicy = suggestion(spice = 3)
        assertTrue(revalidate(AiRecipeDraft.from(tooSpicy), base = tooSpicy).issues.any { it.contains("辣度") })
        val lowered = AiRecipeDraft.from(tooSpicy).copy(spiceLevel = 1)
        assertTrue(revalidate(lowered, base = tooSpicy).isAdoptable)
        val raised = AiRecipeDraft.from(suggestion()).copy(spiceLevel = 3)
        assertTrue(revalidate(raised).issues.any { it.contains("超过家庭上限") })
    }

    @Test
    fun `removing an avoided ingredient clears the issue and renaming to an avoided one adds it`() {
        val draft = AiRecipeDraft.from(suggestion())
        assertTrue(revalidate(draft, avoid = "芹菜").issues.any { it.contains("忌口") })
        val removed = draft.withIngredientCount(1)
        assertEquals(listOf("芹菜"), removed.ingredientNames)
        // 食材里的牛肉删掉后，忌口命中只剩菜名「芹菜炒牛肉」本身，食材命中消失
        val issues = revalidate(removed, avoid = "牛肉").issues
        assertTrue(issues.none { it.contains("牛肉（忌口") })
        assertEquals(listOf("含忌口食材：牛肉"), issues) // 菜名命中只记忌口词
        val renamed = draft.updateIngredient(0, name = "香菜")
        assertTrue(revalidate(renamed, avoid = "香菜").issues.any { it.contains("香菜") })
    }

    @Test
    fun `renaming an ingredient to a known library name clears the unmatched list and a new name is listed`() {
        val draft = AiRecipeDraft.from(suggestion()).updateIngredient(0, name = " 番茄 ")
        val check = revalidate(draft)
        assertEquals(listOf("番茄"), check.unmatchedIngredients)
        val known = draft.updateIngredient(0, name = "牛肉")
        assertTrue(revalidate(known).unmatchedIngredients.isEmpty())
    }

    @Test
    fun `blank steps or a blank name block adoption after editing`() {
        val blankSteps = AiRecipeDraft.from(suggestion()).copy(steps = "   ")
        assertTrue(revalidate(blankSteps).issues.any { it.contains("做法") })
        val blankName = AiRecipeDraft.from(suggestion()).copy(name = " ")
        assertTrue(revalidate(blankName).issues.any { it.contains("菜名") })
    }

    @Test
    fun `adding and removing ingredient rows keep names and grams aligned`() {
        val base = suggestion()
        val three = AiRecipeDraft.from(base).withIngredientCount(3)
        assertEquals(3, three.ingredientNames.size)
        assertEquals("", three.ingredientNames[2])
        val filled = three.updateIngredient(2, name = "蒜", gramsText = "10")
        assertEquals("蒜", filled.toSuggestion(base).ingredients[2].name)
        assertEquals(10.0, filled.toSuggestion(base).ingredients[2].grams, 1e-9)
        val back = filled.withIngredientCount(1)
        assertEquals(listOf("芹菜"), back.ingredientNames)
        assertEquals(listOf("150"), back.ingredientGramsText)
        assertEquals(back, back.withIngredientCount(0)) // 至少保留一行
    }

    @Test
    fun `meal type and dish role edits are carried into the suggestion`() {
        val edited = AiRecipeDraft.from(suggestion()).copy(mealType = "DINNER", dishRole = "SOUP")
        val s = edited.toSuggestion(suggestion())
        assertEquals("DINNER", s.mealType)
        assertEquals("SOUP", s.dishRole)
        assertEquals("家常", s.cuisine) // 没改的字段保持原值
        assertEquals(20, s.cookMinutes)
    }
}
