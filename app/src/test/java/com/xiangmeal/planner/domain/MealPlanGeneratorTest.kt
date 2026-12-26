package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.MealPlanEntity
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.testutil.CELERY
import com.xiangmeal.planner.testutil.FIXTURE_RECIPES
import com.xiangmeal.planner.testutil.FIXTURE_TODAY
import com.xiangmeal.planner.testutil.FakeFamilyMemberDao
import com.xiangmeal.planner.testutil.FakeMealPlanDao
import com.xiangmeal.planner.testutil.FakePantryDao
import com.xiangmeal.planner.testutil.FakeRecipeDao
import com.xiangmeal.planner.testutil.member
import com.xiangmeal.planner.testutil.pantry
import com.xiangmeal.planner.testutil.planItem
import com.xiangmeal.planner.testutil.profile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import kotlin.random.Random

/**
 * 排菜引擎 L2 测试：通过构造函数注入固定种子的 Random，让带随机扰动的选菜结果可复现。
 */
class MealPlanGeneratorTest {

    private val day = FIXTURE_TODAY + 1
    private val planDao = FakeMealPlanDao()
    private val recipeDao = FakeRecipeDao(FIXTURE_RECIPES)
    private val pantryDao = FakePantryDao()
    private val memberDao = FakeFamilyMemberDao(listOf(member()))
    private val recipeById = FIXTURE_RECIPES.associateBy { it.recipe.id }

    private fun generator(seed: Long = 42L) = MealPlanGenerator(
        recipeDao = recipeDao,
        mealPlanDao = planDao,
        familyMemberDao = memberDao,
        pantryDao = pantryDao,
        random = Random(seed)
    )

    private fun lock(date: Long) {
        planDao.plans += MealPlanEntity(dateEpochDay = date, isLocked = true)
    }

    private fun roles(items: List<MealPlanItemEntity>) = items.map { recipeById.getValue(it.recipeId).recipe.dishRole }

    private fun ids(items: List<MealPlanItemEntity>) = items.map { it.recipeId }.toSet()

    private fun hasPork(item: MealPlanItemEntity): Boolean {
        val r = recipeById.getValue(item.recipeId)
        return r.recipe.name.contains("猪") || r.ingredients.any { it.ingredient.name.contains("猪") }
    }

    // ---------- generateForDate ----------

    @Test
    fun `locked day is never regenerated`() = runTest {
        lock(day)
        assertFalse(generator().generateForDate(day, profile()))
        assertEquals(0, planDao.writeCount)
        assertTrue(planDao.items.isEmpty())
    }

    @Test
    fun `existing items are kept unless force is set`() = runTest {
        planDao.items += planItem(day, "BREAKFAST", 109)
        assertTrue(generator().generateForDate(day, profile()))
        assertEquals(listOf(109L), planDao.items.map { it.recipeId })
        assertEquals(0, planDao.writeCount)

        assertTrue(generator().generateForDate(day, profile(), forceRegenerate = true))
        assertTrue(planDao.writeCount > 0)
        assertTrue(planDao.items.size > 1)
        assertTrue(planDao.items.all { it.dateEpochDay == day })
    }

    @Test
    fun `empty recipe library returns false without writing`() = runTest {
        val empty = MealPlanGenerator(FakeRecipeDao(), planDao, memberDao, pantryDao, random = Random(1L))
        assertFalse(empty.generateForDate(day, profile()))
        assertEquals(0, planDao.writeCount)
    }

    @Test
    fun `default combos produce breakfast lunch meat+veg and dinner meat+veg+soup`() = runTest {
        assertTrue(generator().generateForDate(day, profile()))
        val bySlot = planDao.items.associateBy { it.mealType }
        assertEquals(setOf("BREAKFAST", "LUNCH_1", "LUNCH_2", "DINNER_1", "DINNER_2", "DINNER_SOUP"), bySlot.keys)
        assertEquals(listOf("MEAT", "VEG"), roles(listOf(bySlot.getValue("LUNCH_1"), bySlot.getValue("LUNCH_2"))))
        assertEquals(listOf("MEAT", "VEG"), roles(listOf(bySlot.getValue("DINNER_1"), bySlot.getValue("DINNER_2"))))
        assertEquals("SOUP", recipeById.getValue(bySlot.getValue("DINNER_SOUP").recipeId).recipe.dishRole)
        assertEquals("BREAKFAST", recipeById.getValue(bySlot.getValue("BREAKFAST").recipeId).recipe.mealType)
        assertTrue(planDao.items.all { it.dateEpochDay == day })
    }

    @Test
    fun `single combos shrink the slot list`() = runTest {
        generator().generateForDate(day, profile(lunch = MealComboPreset.SINGLE, dinner = MealComboPreset.MEAT_VEG))
        assertEquals(setOf("BREAKFAST", "LUNCH_1", "DINNER_1", "DINNER_2"), planDao.items.map { it.mealType }.toSet())
        assertEquals("MEAT", recipeById.getValue(planDao.items.first { it.mealType == "LUNCH_1" }.recipeId).recipe.dishRole)
    }

    @Test
    fun `servings follow the household multiplier for every slot`() = runTest {
        generator().generateForDate(day, profile())
        val expected = NutritionCalculator.calculateHouseholdTarget(memberDao.members, profile()).servingMultiplier
        assertTrue(planDao.items.isNotEmpty())
        assertTrue(planDao.items.all { it.servings == expected })
    }

    @Test
    fun `recipes served yesterday are not repeated`() = runTest {
        planDao.items += planItem(day - 1, "LUNCH_1", 102)
        planDao.items += planItem(day - 1, "LUNCH_2", 101)
        generator().generateForDate(day, profile())
        val today = ids(planDao.items.filter { it.dateEpochDay == day })
        assertFalse(today.contains(102L))
        assertFalse(today.contains(101L))
    }

    @Test
    fun `lunch and dinner do not repeat dishes when alternatives exist`() = runTest {
        generator().generateForDate(day, profile())
        val lunch = ids(planDao.items.filter { it.mealType.startsWith("LUNCH") })
        val dinner = ids(planDao.items.filter { it.mealType.startsWith("DINNER") })
        assertTrue(lunch.isNotEmpty() && dinner.isNotEmpty())
        assertTrue("lunch=$lunch dinner=$dinner", lunch.intersect(dinner).isEmpty())
    }

    @Test
    fun `avoid tokens are honoured in every slot`() = runTest {
        generator().generateForDate(day, profile(avoid = "猪"))
        assertFalse(planDao.items.filter { it.dateEpochDay == day }.any { hasPork(it) })
        assertEquals(6, planDao.items.size) // 去掉猪肉菜后槽位仍能填满
    }

    @Test
    fun `spice level is a hard constraint in every slot`() = runTest {
        val members = FakeFamilyMemberDao(listOf(member(maxSpice = 0)))
        val gen = MealPlanGenerator(recipeDao, planDao, members, pantryDao, random = Random(42L))
        assertTrue(gen.generateForDate(day, profile(maxSpice = 0)))
        assertTrue(planDao.items.all { recipeById.getValue(it.recipeId).recipe.spiceLevel <= 0 })
    }

    @Test
    fun `avoiding beef should not drop milk or avocado breakfasts`() = runTest {
        // 三款早餐：109 燕麦牛奶碗 / 110 水煮蛋拌燕麦 / 111 牛油果煎蛋燕麦碗；忌「牛」后三款均保留
        val picked = mutableSetOf<Long>()
        repeat(40) { seed ->
            generator(seed.toLong()).generateForDate(day, profile(avoid = "牛"), forceRegenerate = true)
            picked += planDao.items.first { it.mealType == "BREAKFAST" }.recipeId
        }
        assertTrue("picked=$picked", picked.contains(109L))
        assertTrue("picked=$picked", picked.contains(110L))
        assertTrue("picked=$picked", picked.contains(111L))
    }

    @Test
    fun `same seed reproduces the same plan and different seeds explore alternatives`() = runTest {
        generator(7L).generateForDate(day, profile())
        val first = planDao.items.map { it.mealType to it.recipeId }
        generator(7L).generateForDate(day, profile(), forceRegenerate = true)
        assertEquals(first, planDao.items.map { it.mealType to it.recipeId })

        val breakfasts = mutableSetOf<Long>()
        repeat(40) { seed ->
            generator(seed.toLong()).generateForDate(day, profile(), forceRegenerate = true)
            breakfasts += planDao.items.first { it.mealType == "BREAKFAST" }.recipeId
        }
        assertTrue("breakfasts=$breakfasts", breakfasts.size > 1)
    }

    // ---------- adjustPlanForPantry ----------

    @Test
    fun `pantry adjustment is blocked by lock without writing`() = runTest {
        lock(day)
        val result = generator().adjustPlanForPantry(day, profile(), setOf(CELERY))
        assertTrue(result.blockedByLock)
        assertEquals(0, result.matchedIngredientCount)
        assertEquals(0, planDao.writeCount)
    }

    @Test
    fun `pantry ingredient ids unknown to the recipe library are reported`() = runTest {
        val result = generator().adjustPlanForPantry(day, profile(), setOf(CELERY, 999999L))
        assertEquals(setOf(999999L), result.unmatchedIngredientIds)
        assertEquals(1, result.matchedIngredientCount)
    }

    @Test
    fun `fresh pantry stock pushes matching dishes into the plan`() = runTest {
        // 冰箱里只有芹菜且 1 天后到期：命中食材的菜得分明显更高
        val items = listOf(pantry(CELERY, grams = 300.0, expireInDays = 1, today = day))
        generator().adjustPlanForPantry(day, profile(), setOf(CELERY), pantryItems = items)
        val plan = planDao.items.filter { it.dateEpochDay == day }
        assertTrue(plan.any { recipeById.getValue(it.recipeId).ingredients.any { it.ingredient.id == CELERY } })
        assertEquals(setOf("BREAKFAST", "LUNCH_1", "LUNCH_2", "DINNER_1", "DINNER_2", "DINNER_SOUP"), plan.map { it.mealType }.toSet())
    }

    @Test
    fun `pantry adjustment still respects avoid tokens`() = runTest {
        val items = listOf(pantry(CELERY, grams = 300.0, expireInDays = 1, today = day))
        generator().adjustPlanForPantry(day, profile(avoid = "猪"), setOf(CELERY), pantryItems = items)
        assertFalse(planDao.items.any { hasPork(it) })
    }

    @Test
    fun `pantry adjustment without pantry dao falls back to the given items`() = runTest {
        val noPantryDao = MealPlanGenerator(recipeDao, planDao, memberDao, pantryDao = null, random = Random(3L))
        val result = noPantryDao.adjustPlanForPantry(day, profile(), emptySet())
        assertFalse(result.blockedByLock)
        assertTrue(planDao.items.isNotEmpty())
    }

    // ---------- swapSingleMeal ----------

    @Test
    fun `swapping is blocked by lock`() = runTest {
        lock(day)
        assertFalse(generator().swapSingleMeal(day, "LUNCH_1", 102, profile()))
        assertEquals(0, planDao.writeCount)
    }

    @Test
    fun `swapping the breakfast slot keeps a breakfast recipe and changes the dish`() = runTest {
        planDao.items += planItem(day, "BREAKFAST", 109)
        assertTrue(generator().swapSingleMeal(day, "BREAKFAST", 109, profile()))
        val breakfast = planDao.items.filter { it.mealType == "BREAKFAST" }
        assertEquals(1, breakfast.size) // 同一槽位被替换而不是追加
        assertNotEquals(109L, breakfast.single().recipeId)
        assertEquals("BREAKFAST", recipeById.getValue(breakfast.single().recipeId).recipe.mealType)
    }

    @Test
    fun `swapping a soup slot keeps a soup`() = runTest {
        planDao.items += planItem(day, "DINNER_SOUP", 107)
        assertTrue(generator().swapSingleMeal(day, "DINNER_SOUP", 107, profile()))
        val soup = planDao.items.first { it.mealType == "DINNER_SOUP" }
        assertEquals("SOUP", recipeById.getValue(soup.recipeId).recipe.dishRole)
        assertNotEquals(107L, soup.recipeId)
    }

    @Test
    fun `swapping prefers dishes not already planned the same day`() = runTest {
        planDao.items += planItem(day, "LUNCH_2", 101)
        planDao.items += planItem(day, "DINNER_SOUP", 107)
        assertTrue(generator().swapSingleMeal(day, "LUNCH_1", 102, profile()))
        val swapped = planDao.items.first { it.mealType == "LUNCH_1" }
        assertFalse(setOf(101L, 107L, 102L).contains(swapped.recipeId))
    }

    @Test
    fun `swapping honours avoid tokens and spice limit`() = runTest {
        planDao.items += planItem(day, "LUNCH_1", 101)
        assertTrue(generator().swapSingleMeal(day, "LUNCH_1", 101, profile(avoid = "猪", maxSpice = 0)))
        val recipe = recipeById.getValue(planDao.items.first { it.mealType == "LUNCH_1" }.recipeId)
        assertFalse(recipe.ingredients.any { it.ingredient.name.contains("猪") })
        assertTrue(recipe.recipe.spiceLevel <= 0)
    }

    @Test
    fun `swapping returns false without writing when nothing satisfies the constraints`() = runTest {
        planDao.items += planItem(day, "LUNCH_1", 101)
        // 非早餐菜里全部含猪肉或忌口词时无菜可换
        assertFalse(generator().swapSingleMeal(day, "LUNCH_1", 101, profile(avoid = "猪,芹菜,豆腐,番茄,蛋,冬瓜,菜心")))
        assertEquals(0, planDao.writeCount)
        assertEquals(1, planDao.items.size)
    }

    @Test
    fun `swapping keeps the other slots untouched`() = runTest {
        planDao.items += planItem(day, "BREAKFAST", 109)
        planDao.items += planItem(day, "LUNCH_1", 102)
        planDao.items += planItem(day, "DINNER_SOUP", 107)
        generator().swapSingleMeal(day, "LUNCH_1", 102, profile())
        assertEquals(setOf("BREAKFAST", "LUNCH_1", "DINNER_SOUP"), planDao.items.map { it.mealType }.toSet())
        assertEquals(109L, planDao.items.first { it.mealType == "BREAKFAST" }.recipeId)
        assertEquals(107L, planDao.items.first { it.mealType == "DINNER_SOUP" }.recipeId)
    }

    // ---------- selectSpecificMeal ----------

    @Test
    fun `selecting a specific dish is blocked by lock`() = runTest {
        lock(day)
        assertFalse(generator().selectSpecificMeal(day, "LUNCH_1", 102, profile()))
        assertEquals(0, planDao.writeCount)
    }

    @Test
    fun `selecting a specific dish fills the slot with household servings`() = runTest {
        assertTrue(generator().selectSpecificMeal(day, "DINNER_1", 113, profile()))
        val item = planDao.items.first { it.mealType == "DINNER_1" }
        assertEquals(113L, item.recipeId)
        assertEquals(day, item.dateEpochDay)
        val expected = NutritionCalculator.calculateHouseholdTarget(memberDao.members, profile()).servingMultiplier
        assertEquals(expected, item.servings, 1e-9)
        assertTrue(planDao.plans.any { it.dateEpochDay == day })
    }

    @Test
    fun `selecting the same slot twice replaces the previous choice`() = runTest {
        val gen = generator()
        gen.selectSpecificMeal(day, "LUNCH_1", 102, profile())
        gen.selectSpecificMeal(day, "LUNCH_1", 113, profile())
        assertEquals(listOf(113L), planDao.items.filter { it.mealType == "LUNCH_1" }.map { it.recipeId })
    }

    // ---------- 事务边界 ----------

    @Test
    fun `plan writes run inside the transaction callback`() = runTest {
        var writesAtBlockStart = -1
        var writesAtBlockEnd = -1
        val gen = MealPlanGenerator(
            recipeDao, planDao, memberDao, pantryDao,
            runInTransaction = { block -> writesAtBlockStart = planDao.writeCount; block(); writesAtBlockEnd = planDao.writeCount },
            random = Random(42L)
        )
        assertTrue(gen.generateForDate(day, profile()))
        assertEquals(0, writesAtBlockStart)
        assertEquals(planDao.writeCount, writesAtBlockEnd)
        assertTrue(writesAtBlockEnd > 0)
    }
}
