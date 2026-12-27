package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.MealPlanEntity
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.testutil.CELERY
import com.xiangmeal.planner.testutil.FIXTURE_RECIPES
import com.xiangmeal.planner.testutil.FIXTURE_TODAY
import com.xiangmeal.planner.testutil.FakeFamilyMemberDao
import com.xiangmeal.planner.testutil.FakeMealPlanDao
import com.xiangmeal.planner.testutil.FakePantryLotDao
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
    private val pantryDao = FakePantryLotDao()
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
        // 当天已有菜单时只改锁定位，不能再追加一条同日记录（否则 getPlan 仍返回未锁定的那条）
        planDao.plans.replaceAll { if (it.dateEpochDay == date) it.copy(isLocked = true) else it }
        if (planDao.plans.none { it.dateEpochDay == date }) planDao.plans += MealPlanEntity(dateEpochDay = date, isLocked = true)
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

        val writesBefore = planDao.writeCount
        assertTrue(generator().generateForDate(day, profile(), forceRegenerate = true))
        assertTrue(planDao.writeCount > writesBefore)
        // 强制重排后应正好是默认搭配的 6 个槽位，且原来的手选菜不是唯一内容
        assertEquals(
            setOf("BREAKFAST", "LUNCH_1", "LUNCH_2", "DINNER_1", "DINNER_2", "DINNER_SOUP"),
            planDao.items.map { it.mealType }.toSet()
        )
        assertEquals(6, planDao.items.size)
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
    fun `servings scale linearly with active members for every slot`() = runTest {
        // 期望值按「份量系数 = 各就餐成员系数之和」独立推导：两人就餐 = 单人就餐 × 2，停用成员不计入
        val one = FakeFamilyMemberDao(listOf(member()))
        MealPlanGenerator(recipeDao, planDao, one, pantryDao, random = Random(42L))
            .generateForDate(day, profile())
        val singleServings = planDao.items.map { it.servings }.distinct().single()
        assertTrue("single=$singleServings", singleServings > 0.0)

        val twoWithOnePaused = FakeFamilyMemberDao(listOf(member(), member(), member(isActive = false)))
        MealPlanGenerator(recipeDao, planDao, twoWithOnePaused, pantryDao, random = Random(42L))
            .generateForDate(day, profile(), forceRegenerate = true)
        assertEquals(6, planDao.items.size)
        planDao.items.forEach { assertEquals(singleServings * 2, it.servings, 1e-9) }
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
        assertEquals(0, result.matchedIngredientCount)
        // 没有库存时回退为按搭配生成完整一天：早餐 + 午餐 2 道 + 晚餐 2 道 1 汤
        assertEquals(
            setOf("BREAKFAST", "LUNCH_1", "LUNCH_2", "DINNER_1", "DINNER_2", "DINNER_SOUP"),
            planDao.items.filter { it.dateEpochDay == day }.map { it.mealType }.toSet()
        )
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
    fun `selecting a specific dish fills the slot with the same servings as generation`() = runTest {
        generator().generateForDate(day, profile())
        val generatedServings = planDao.items.first { it.mealType == "LUNCH_1" }.servings
        assertTrue(generator().selectSpecificMeal(day, "DINNER_1", 113, profile()))
        val item = planDao.items.first { it.mealType == "DINNER_1" }
        assertEquals(113L, item.recipeId)
        assertEquals(day, item.dateEpochDay)
        // 手选菜与自动排菜使用同一份量系数，菜单内份量一致
        assertEquals(generatedServings, item.servings, 1e-9)
        assertEquals(6, planDao.items.size)
        assertTrue(planDao.plans.any { it.dateEpochDay == day })
    }

    @Test
    fun `selecting the same slot twice replaces the previous choice`() = runTest {
        val gen = generator()
        gen.selectSpecificMeal(day, "LUNCH_1", 102, profile())
        gen.selectSpecificMeal(day, "LUNCH_1", 113, profile())
        assertEquals(listOf(113L), planDao.items.filter { it.mealType == "LUNCH_1" }.map { it.recipeId })
    }

    @Test
    fun `selecting a dish with avoided ingredient is blocked`() = runTest {
        // 102 = 芹菜炒猪肉（含忌口词「猪」）
        val result = generator().selectSpecificMealChecked(day, "LUNCH_1", 102, profile(avoid = "猪"))
        assertEquals(SelectMealStatus.VIOLATES_AVOID, result.status)
        assertFalse(result.written)
        assertTrue(result.reason.contains("忌口"))
        assertEquals(0, planDao.writeCount)
        assertTrue(planDao.items.isEmpty())
    }

    @Test
    fun `selecting a dish exceeding household spice limit is blocked`() = runTest {
        // 114 = 红烧肉（辣度 2）
        val strictMembers = FakeFamilyMemberDao(listOf(member(maxSpice = 0)))
        val gen = MealPlanGenerator(recipeDao, planDao, strictMembers, pantryDao, random = Random(42L))
        val result = gen.selectSpecificMealChecked(day, "DINNER_1", 114, profile())
        assertEquals(SelectMealStatus.EXCEEDS_SPICE_LIMIT, result.status)
        assertFalse(result.written)
        assertTrue(result.reason.contains("辣度"))
        assertEquals(0, planDao.writeCount)
    }

    @Test
    fun `selecting a non existent recipe returns RECIPE_NOT_FOUND`() = runTest {
        val result = generator().selectSpecificMealChecked(day, "LUNCH_1", 999999L, profile())
        assertEquals(SelectMealStatus.RECIPE_NOT_FOUND, result.status)
        assertFalse(result.written)
        assertEquals(0, planDao.writeCount)
    }

    // ---------- generateForDateDetailed：无法满足条件时的留空报告 ----------

    @Test
    fun `slots with no compliant candidate are reported instead of being filled loosely`() = runTest {
        // 非早餐菜里全部含忌口词：午餐/晚餐 5 个槽位都必须留空，只有早餐（燕麦牛奶碗）可填
        val outcome = generator().generateForDateDetailed(
            day, profile(avoid = "猪,芹菜,豆腐,番茄,蛋,冬瓜,菜心", maxSpice = 0)
        )
        assertTrue(outcome.written)
        assertEquals(listOf("LUNCH_1", "LUNCH_2", "DINNER_1", "DINNER_2", "DINNER_SOUP"), outcome.emptySlots)
        assertEquals(listOf("BREAKFAST"), planDao.items.map { it.mealType })
    }

    @Test
    fun `full plan reports no empty slots and skipped or locked plans report none either`() = runTest {
        assertEquals(emptyList<String>(), generator().generateForDateDetailed(day, profile()).emptySlots)
        assertEquals(GenerationStatus.SKIPPED_EXISTING, generator().generateForDateDetailed(day, profile()).status)
        lock(day)
        val locked = generator().generateForDateDetailed(day, profile(), forceRegenerate = true)
        assertEquals(GenerationStatus.BLOCKED_BY_LOCK, locked.status)
        assertFalse(locked.written)
    }

    @Test
    fun `switching combos reports only the slots that could not be filled`() = runTest {
        val outcome = generator().regenerateMealComboDetailed(day, "DINNER", MealComboPreset.TWO_ONE_SOUP, profile(avoid = "冬瓜,蛋"))
        // 汤类候选只剩 107 冬瓜排骨汤 / 108 紫菜蛋花汤，均被忌口：DINNER_SOUP 留空，两道菜照常
        assertTrue(outcome.written)
        assertEquals(listOf("DINNER_SOUP"), outcome.emptySlots)
        assertEquals(setOf("DINNER_1", "DINNER_2"), planDao.items.map { it.mealType }.toSet())
    }

    // ---------- enforceHardConstraints：忌口 / 辣度变化后处理已有菜单 ----------

    @Test
    fun `violating unlocked dishes are replaced by compliant ones and others stay`() = runTest {
        planDao.items += planItem(day, "BREAKFAST", 109)
        planDao.items += planItem(day, "LUNCH_1", 102)   // 芹菜炒猪肉：含忌口「猪」
        planDao.items += planItem(day, "LUNCH_2", 101)   // 清炒芹菜：合规
        planDao.items += planItem(day, "DINNER_SOUP", 107) // 冬瓜排骨汤：含「猪」
        val report = generator().enforceHardConstraints(day, profile(avoid = "猪"))
        assertEquals(listOf("LUNCH_1", "DINNER_SOUP"), report.replacedSlots)
        assertTrue(report.removedSlots.isEmpty())
        assertTrue(report.lockedViolations.isEmpty())
        val bySlot = planDao.items.associateBy { it.mealType }
        assertEquals(setOf("BREAKFAST", "LUNCH_1", "LUNCH_2", "DINNER_SOUP"), bySlot.keys)
        assertEquals(109L, bySlot.getValue("BREAKFAST").recipeId)
        assertEquals(101L, bySlot.getValue("LUNCH_2").recipeId)
        // 汤位换成唯一不含猪肉的汤：紫菜蛋花汤
        assertEquals(108L, bySlot.getValue("DINNER_SOUP").recipeId)
        val lunch = recipeById.getValue(bySlot.getValue("LUNCH_1").recipeId)
        assertFalse(lunch.recipe.name.contains("猪") || lunch.ingredients.any { it.ingredient.name.contains("猪") })
        assertEquals("LUNCH", lunch.recipe.mealType)
    }

    @Test
    fun `violating dish without compliant replacement is removed from the menu`() = runTest {
        planDao.items += planItem(day, "BREAKFAST", 109)
        planDao.items += planItem(day, "LUNCH_1", 102)
        val report = generator().enforceHardConstraints(day, profile(avoid = "猪,芹菜,豆腐,番茄,蛋,冬瓜,菜心"))
        assertEquals(listOf("LUNCH_1"), report.removedSlots)
        assertTrue(report.replacedSlots.isEmpty())
        assertEquals(listOf("BREAKFAST"), planDao.items.map { it.mealType })
    }

    @Test
    fun `member spice limit lower than the dish replaces the dish`() = runTest {
        planDao.items += planItem(day, "DINNER_1", 114) // 红烧肉，辣度 2
        val strict = FakeFamilyMemberDao(listOf(member(maxSpice = 0)))
        val report = MealPlanGenerator(recipeDao, planDao, strict, pantryDao, random = Random(42L))
            .enforceHardConstraints(day, profile())
        assertEquals(listOf("DINNER_1"), report.replacedSlots)
        val replacement = recipeById.getValue(planDao.items.single { it.mealType == "DINNER_1" }.recipeId)
        assertTrue(replacement.recipe.spiceLevel <= 0)
        assertFalse(replacement.recipe.name.contains("猪"))
    }

    @Test
    fun `locked menu is reported but never modified`() = runTest {
        lock(day)
        planDao.items += planItem(day, "LUNCH_1", 102)
        val report = generator().enforceHardConstraints(day, profile(avoid = "猪"))
        assertEquals(listOf("LUNCH_1"), report.lockedViolations)
        assertFalse(report.hasAction)
        assertEquals(listOf(102L), planDao.items.map { it.recipeId })
        assertEquals(0, planDao.writeCount)
    }

    @Test
    fun `compliant menu is left untouched`() = runTest {
        planDao.items += planItem(day, "BREAKFAST", 109)
        planDao.items += planItem(day, "LUNCH_1", 101)
        val report = generator().enforceHardConstraints(day, profile(avoid = "猪"))
        assertFalse(report.hasAction)
        assertTrue(report.lockedViolations.isEmpty())
        assertEquals(2, planDao.items.size)
        assertEquals(0, planDao.writeCount)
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
