package com.xiangmeal.planner.domain

import com.xiangmeal.planner.testutil.AVOCADO
import com.xiangmeal.planner.testutil.FIXTURE_RECIPES
import com.xiangmeal.planner.testutil.MILK
import com.xiangmeal.planner.testutil.recipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 硬约束筛选 L1 测试：忌口 + 辣度，筛空不回退。 */
class RecipeFiltersTest {

    private val byId = FIXTURE_RECIPES.associateBy { it.recipe.id }

    @Test
    fun `no avoid tokens and generous spice keeps every candidate in order`() {
        val out = filterHardConstraints(FIXTURE_RECIPES, emptyList(), 5)
        assertEquals(FIXTURE_RECIPES.map { it.recipe.id }, out.map { it.recipe.id })
    }

    @Test
    fun `empty candidate list stays empty`() {
        assertTrue(filterHardConstraints(emptyList(), listOf("猪"), 3).isEmpty())
    }

    @Test
    fun `spice cap removes recipes above the limit`() {
        val out = filterHardConstraints(FIXTURE_RECIPES, emptyList(), 1).map { it.recipe.id }
        assertFalse(out.contains(104L)) // 麻婆豆腐 spice 3
        assertFalse(out.contains(103L)) // 酸豆角炒肉末 spice 2
        assertFalse(out.contains(114L)) // 红烧肉 spice 2
        assertTrue(out.containsAll(listOf(101L, 102L, 105L)))
        assertTrue(filterHardConstraints(FIXTURE_RECIPES, emptyList(), -1).isEmpty())
    }

    @Test
    fun `avoid token matching dish name removes the dish`() {
        val out = filterHardConstraints(FIXTURE_RECIPES, listOf("红烧"), 5).map { it.recipe.id }
        assertFalse(out.contains(114L))
        assertEquals(FIXTURE_RECIPES.size - 1, out.size)
    }

    @Test
    fun `avoid token matching any ingredient name removes the dish`() {
        val out = filterHardConstraints(FIXTURE_RECIPES, listOf("芹菜"), 5).map { it.recipe.id }
        assertFalse(out.contains(101L)) // 清炒芹菜
        assertFalse(out.contains(102L)) // 芹菜炒猪肉（食材含芹菜）
        assertFalse(out.contains(112L)) // 白灼菜心（食材用芹菜占位）
        assertTrue(out.contains(105L))
    }

    @Test
    fun `multiple avoid tokens are unioned`() {
        val out = filterHardConstraints(FIXTURE_RECIPES, listOf("番茄", "冬瓜"), 5).map { it.recipe.id }
        assertFalse(out.contains(105L)) // 紫菜蛋花汤 / 番茄炒蛋
        assertFalse(out.contains(108L))
        assertFalse(out.contains(107L)) // 冬瓜排骨汤
        assertEquals(FIXTURE_RECIPES.size - 3, out.size)
    }

    @Test
    fun `avoid tokens match case insensitively`() {
        val western = recipe(900, name = "Caesar Salad", ingredientIds = listOf(901), ingredientNames = mapOf(901L to "Lettuce"))
        assertTrue(filterHardConstraints(listOf(western), listOf("caesar"), 5).isEmpty())
        assertTrue(filterHardConstraints(listOf(western), listOf("lettuce"), 5).isEmpty())
        assertEquals(1, filterHardConstraints(listOf(western), listOf("beef"), 5).size)
    }

    @Test
    fun `avoid and spice constraints combine with and semantics`() {
        // 同时去掉辣的和含猪肉的
        val out = filterHardConstraints(FIXTURE_RECIPES, listOf("猪里脊"), 1).map { it.recipe.id }
        assertFalse(out.contains(102L)) // 含猪肉
        assertFalse(out.contains(107L))
        assertFalse(out.contains(113L))
        assertFalse(out.contains(104L)) // 太辣
        assertTrue(out.containsAll(listOf(101L, 105L, 106L)))
    }

    @Test
    fun `all candidates filtered out returns empty instead of falling back`() {
        assertTrue(filterHardConstraints(listOf(byId.getValue(114)), listOf("红烧"), 5).isEmpty())
        assertTrue(filterHardConstraints(listOf(byId.getValue(114)), emptyList(), 0).isEmpty())
    }

    @Test
    fun `avoiding beef does not falsely hit milk or avocado while still blocking real beef`() {
        val avoided = filterHardConstraints(FIXTURE_RECIPES, listOf("牛"), 5).map { it.recipe.id }
        assertTrue(avoided.contains(109L)) // 燕麦牛奶碗（纯牛奶）
        assertTrue(avoided.contains(111L)) // 牛油果煎蛋燕麦碗
        assertTrue(avoided.contains(110L)) // 水煮蛋拌燕麦
        val milkOnly = recipe(1, name = "测试", ingredientIds = listOf(MILK), ingredientNames = mapOf(MILK to "纯牛奶"))
        assertFalse(containsAvoidToken(milkOnly, listOf("牛")))
        val avocadoOnly = recipe(2, name = "测试", ingredientIds = listOf(AVOCADO), ingredientNames = mapOf(AVOCADO to "牛油果"))
        assertFalse(containsAvoidToken(avocadoOnly, listOf("牛")))
        val beefDish = recipe(3, name = "小炒黄牛肉", ingredientIds = listOf(902), ingredientNames = mapOf(902L to "牛肉"))
        assertTrue(containsAvoidToken(beefDish, listOf("牛")))
        val milkAndBeef = recipe(4, name = "牛奶炖牛肉", ingredientIds = listOf(MILK, 902), ingredientNames = mapOf(MILK to "纯牛奶", 902L to "牛肉"))
        assertTrue(containsAvoidToken(milkAndBeef, listOf("牛")))
    }
}
