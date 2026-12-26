package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.testutil.FIXTURE_INGREDIENTS
import com.xiangmeal.planner.testutil.FIXTURE_RECIPES
import com.xiangmeal.planner.testutil.FIXTURE_TODAY
import com.xiangmeal.planner.testutil.FakeFamilyMemberDao
import com.xiangmeal.planner.testutil.FakeIngredientDao
import com.xiangmeal.planner.testutil.FakeMealPlanDao
import com.xiangmeal.planner.testutil.FakePantryLotDao
import com.xiangmeal.planner.testutil.FakeRecipeDao
import com.xiangmeal.planner.testutil.FakeShoppingDao
import com.xiangmeal.planner.testutil.member
import com.xiangmeal.planner.testutil.pantry
import com.xiangmeal.planner.testutil.planItem
import com.xiangmeal.planner.testutil.profile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 代替 Kotest 属性测试：用固定种子的 Random 生成几百组输入，循环校验不变量。
 * 失败信息里带迭代序号，便于用同一组输入复现。
 */
class PropertyTests {

    private val recipeById = FIXTURE_RECIPES.associateBy { it.recipe.id }
    private val day = FIXTURE_TODAY + 1

    private fun expectedSlots(lunch: MealComboPreset, dinner: MealComboPreset): Set<String> {
        val slots = mutableSetOf("BREAKFAST")
        fun roles(combo: MealComboPreset) = when (combo) {
            MealComboPreset.SINGLE -> 1
            MealComboPreset.THREE_ONE_SOUP -> 3
            else -> 2
        }
        val lunchRoles = roles(lunch)
        val dinnerRoles = roles(dinner)
        repeat(lunchRoles) { slots += "LUNCH_${it + 1}" }
        repeat(dinnerRoles) { slots += "DINNER_${it + 1}" }
        if (lunch.includeSoup) slots += "LUNCH_SOUP"
        if (dinner.includeSoup) slots += "DINNER_SOUP"
        return slots
    }

    @Test
    fun `generated plans keep their invariants across 400 randomized inputs`() = runTest {
        val rng = Random(20261225L)
        val ingredientNames = FIXTURE_INGREDIENTS.map { it.name }.distinct()
        repeat(400) { iteration ->
            val avoid = ingredientNames.filter { rng.nextInt(4) == 0 }.take(3)
            val maxSpice = rng.nextInt(0, 4)
            val lunch = MealComboPreset.entries[rng.nextInt(MealComboPreset.entries.size)]
            val dinner = MealComboPreset.entries[rng.nextInt(MealComboPreset.entries.size)]
            val members = FakeFamilyMemberDao(listOf(member(maxSpice = maxSpice, limitCured = rng.nextBoolean())))
            val profile = profile(avoid = avoid.joinToString(","), maxSpice = maxSpice, lunch = lunch, dinner = dinner)
            val planDao = FakeMealPlanDao()
            val generator = MealPlanGenerator(FakeRecipeDao(FIXTURE_RECIPES), planDao, members, FakePantryLotDao(), random = rng)

            assertTrue("#$iteration generate", generator.generateForDate(day, profile))

            val slots = planDao.items.map { it.mealType }.toSet()
            assertTrue("#$iteration unexpected slots $slots", slots.all { it in expectedSlots(lunch, dinner) })
            if (avoid.isEmpty()) {
                assertEquals("#$iteration slots", expectedSlots(lunch, dinner), slots)
            }
            val multiplier = NutritionCalculator.calculateHouseholdTarget(members.members, profile).servingMultiplier
            for (item in planDao.items) {
                val recipe = recipeById.getValue(item.recipeId)
                assertEquals("#$iteration date", day, item.dateEpochDay)
                assertEquals("#$iteration servings", multiplier, item.servings, 1e-9)
                assertTrue("#$iteration spice ${recipe.recipe.name}", recipe.recipe.spiceLevel <= maxSpice)
                val names = listOf(recipe.recipe.name) + recipe.ingredients.map { it.ingredient.name }
                for (token in avoid) {
                    assertTrue("#$iteration avoid $token in ${recipe.recipe.name}", names.none { it.contains(token) })
                }
                if (item.mealType == "BREAKFAST") {
                    assertEquals("#$iteration breakfast", "BREAKFAST", recipe.recipe.mealType)
                } else {
                    assertTrue("#$iteration non-breakfast slot", recipe.recipe.mealType != "BREAKFAST")
                }
                if (item.mealType.endsWith("_SOUP")) {
                    assertEquals("#$iteration soup", "SOUP", recipe.recipe.dishRole)
                }
            }
            assertEquals("#$iteration unique slots", planDao.items.size, slots.size)
        }
    }

    @Test
    fun `shopping list quantities stay consistent across 400 randomized plans and pantries`() = runTest {
        val rng = Random(1234L)
        val ingredientById = FIXTURE_INGREDIENTS.associateBy { it.id }
        repeat(400) { iteration ->
            val planDao = FakeMealPlanDao()
            val shoppingDao = FakeShoppingDao()
            val pantryDao = FakePantryLotDao()
            val daysAhead = rng.nextInt(1, 5)
            for (offset in 0 until daysAhead + 1) { // 多排一天，确认窗口外的菜不计入
                for (recipe in FIXTURE_RECIPES.shuffled(rng).take(rng.nextInt(1, 5))) {
                    planDao.items += planItem(day + offset, "LUNCH_${rng.nextInt(5)}", recipe.recipe.id, servings = rng.nextDouble(0.8, 2.2))
                }
            }
            // 每种食材 0~3 条批次，到期日各不相同（含已过期批次），验证多批次按食材汇总后抵扣
            val pantryItems = FIXTURE_INGREDIENTS.filter { rng.nextInt(3) == 0 }.flatMap { ing ->
                List(rng.nextInt(1, 4)) { pantry(ing.id, grams = rng.nextDouble(0.0, 250.0), expireInDays = rng.nextInt(-1, 20), today = day) }
            }
            pantryDao.items += pantryItems

            val engine = ProcurementEngine(
                planDao, FakeRecipeDao(FIXTURE_RECIPES), pantryDao, FakeIngredientDao(FIXTURE_INGREDIENTS), shoppingDao,
                runInTransaction = { block -> block() },
                todayProvider = { day }
            )
            engine.rebuildShoppingList(day, daysAhead)

            val inWindow = planDao.items.filter { it.dateEpochDay in day until day + daysAhead }
            val expected = mutableMapOf<Long, Double>()
            for (item in inWindow) {
                for (ref in recipeById.getValue(item.recipeId).ingredients) {
                    expected[ref.ref.ingredientId] = (expected[ref.ref.ingredientId] ?: 0.0) + ref.ref.grams * item.servings
                }
            }
            val hasLunchOrDinner = inWindow.isNotEmpty()
            for (row in shoppingDao.items) {
                assertTrue("#$iteration negative toBuy ${row.ingredientId}", row.toBuyGrams >= 0.0)
                assertTrue("#$iteration negative available ${row.ingredientId}", row.availableGrams >= 0.0)
                assertTrue("#$iteration negative required ${row.ingredientId}", row.requiredGrams >= 0.0)
                // 清单只列出「需求 - 可用 > 0.5g」的食材，且购买量按保质期取整到 50/100g
                assertTrue("#$iteration listed although stocked ${row.ingredientId}", row.requiredGrams - row.availableGrams > 0.5)
                assertTrue("#$iteration nothing to buy ${row.ingredientId}", row.toBuyGrams > 0.0)
                val step = if (ingredientById.getValue(row.ingredientId).shelfLifeDays <= 7) 50.0 else 100.0
                assertEquals("#$iteration step ${row.ingredientId}", 0.0, row.toBuyGrams % step, 1e-9)
                assertTrue("#$iteration too little ${row.ingredientId}", row.toBuyGrams >= row.requiredGrams - row.availableGrams)
                if (row.ingredientId !in setOf(1L, 2L)) { // 大米/糙米由主食规则另算
                    assertEquals("#$iteration required ${row.ingredientId}", expected[row.ingredientId] ?: 0.0, row.requiredGrams, 1e-6)
                }
            }
            for ((id, grams) in expected) {
                val stocked = pantryItems.filter { it.ingredientId == id && it.expireAtEpochDay >= day }.sumOf { it.gramsAvailable }
                // 抵扣量 = 该食材未过期批次之和（到期当天算可用），与需求多少无关
                shoppingDao.items.firstOrNull { it.ingredientId == id }?.let { row ->
                    assertEquals("#$iteration available $id", stocked, row.availableGrams, 1e-6)
                }
                if (id !in setOf(1L, 2L) && grams - stocked > 0.5) {
                    assertTrue("#$iteration missing ingredient $id", shoppingDao.items.any { it.ingredientId == id })
                }
            }
            val riceInPantry = pantryItems.any { it.ingredientId in setOf(1L, 2L) && it.expireAtEpochDay >= day && it.gramsAvailable > 0.0 }
            if (hasLunchOrDinner && !riceInPantry) {
                assertTrue("#$iteration rice missing", shoppingDao.items.any { it.ingredientId == 1L && it.requiredGrams > 0.0 })
            }
            assertEquals("#$iteration rows unique", shoppingDao.items.size, shoppingDao.items.map { it.ingredientId }.toSet().size)
        }
    }

}
