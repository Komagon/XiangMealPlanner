package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.ShoppingItemEntity
import com.xiangmeal.planner.testutil.FIXTURE_INGREDIENTS
import com.xiangmeal.planner.testutil.FIXTURE_RECIPES
import com.xiangmeal.planner.testutil.FIXTURE_TODAY
import com.xiangmeal.planner.testutil.FakeIngredientDao
import com.xiangmeal.planner.testutil.FakeMealPlanDao
import com.xiangmeal.planner.testutil.FakePantryLotDao
import com.xiangmeal.planner.testutil.FakeRecipeDao
import com.xiangmeal.planner.testutil.FakeShoppingDao
import com.xiangmeal.planner.testutil.RICE_BROWN
import com.xiangmeal.planner.testutil.RICE_WHITE
import com.xiangmeal.planner.testutil.CELERY
import com.xiangmeal.planner.testutil.OAT
import com.xiangmeal.planner.testutil.PORK
import com.xiangmeal.planner.testutil.pantry
import com.xiangmeal.planner.testutil.planItem
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import java.util.Random
import kotlin.math.ceil

/**
 * 采购引擎 L2 测试：按「午餐 67/28、晚餐 52/23 克/人」的主食规格与 50/100 克取整规则手算黄金值。
 * 主食只按「当天 × 餐次 × 最大份数 × 主食系数」算一次，不随菜数翻倍。
 */
class ProcurementEngineTest {

    private val planDao = FakeMealPlanDao()
    private val recipeDao = FakeRecipeDao(FIXTURE_RECIPES)
    private val pantryDao = FakePantryLotDao()
    private val ingredientDao = FakeIngredientDao(FIXTURE_INGREDIENTS)
    private val shoppingDao = FakeShoppingDao()
    private var inTransaction = false
    private var transactionCount = 0

    private fun engine(today: Long = FIXTURE_TODAY) = ProcurementEngine(
        mealPlanDao = planDao,
        recipeDao = recipeDao,
        pantryDao = pantryDao,
        ingredientDao = ingredientDao,
        shoppingDao = shoppingDao,
        runInTransaction = { block -> transactionCount++; inTransaction = true; block(); inTransaction = false },
        todayProvider = { today }
    )

    private fun item(ingredientId: Long): ShoppingItemEntity =
        shoppingDao.items.first { it.ingredientId == ingredientId }

    private fun oneFullDay(servings: Double = 2.0, date: Long = FIXTURE_TODAY + 1) {
        // 101 清炒芹菜（午餐素菜）、102 芹菜炒猪肉（午餐荤菜）、107 冬瓜排骨汤（晚餐汤）
        planDao.items += planItem(date, "LUNCH_MAIN", 102, servings)
        planDao.items += planItem(date, "LUNCH_VEG", 101, servings)
        planDao.items += planItem(date, "DINNER_SOUP", 107, servings)
    }

    // ---------- 「明天需补买」提示行 ----------

    @Test
    fun `a lot expiring today that cannot cover tomorrow produces a restock hint`() = runTest {
        oneFullDay()
        pantryDao.items += pantry(CELERY, 10.0, expireInDays = 0, today = FIXTURE_TODAY)
        val engine = engine()
        engine.rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        val required = item(CELERY).requiredGrams
        val hint = engine.computeTomorrowRestockHints(FIXTURE_TODAY + 1, 1).single { it.ingredientId == CELERY }
        assertEquals(required, hint.requiredFromTomorrowGrams, 1e-9)
        assertEquals(0.0, hint.availableFromTomorrowGrams, 1e-9)
        assertEquals(required, hint.shortfallGrams, 1e-9)
        assertEquals(TomorrowRestockRules.suggestedBuy(required, 5), hint.suggestedBuyGrams, 1e-9)
    }

    @Test
    fun `no hint when tomorrow's own stock covers the demand`() = runTest {
        oneFullDay()
        pantryDao.items += pantry(CELERY, 10.0, expireInDays = 0, today = FIXTURE_TODAY)
        pantryDao.items += pantry(CELERY, 100_000.0, expireInDays = 3, today = FIXTURE_TODAY)
        val engine = engine()
        engine.rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertTrue(engine.computeTomorrowRestockHints(FIXTURE_TODAY + 1, 1).none { it.ingredientId == CELERY })
    }

    @Test
    fun `no hint when nothing is demanded from tomorrow on`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY, "LUNCH_VEG", 101)
        pantryDao.items += pantry(CELERY, 10.0, expireInDays = 0, today = FIXTURE_TODAY)
        val engine = engine()
        assertTrue(engine.computeTomorrowRestockHints(FIXTURE_TODAY + 1, 1).isEmpty())
    }

    @Test
    fun `no hint for an already expired lot`() = runTest {
        oneFullDay()
        pantryDao.items += pantry(CELERY, 10.0, expireInDays = -1, today = FIXTURE_TODAY)
        val engine = engine()
        engine.rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertTrue(engine.computeTomorrowRestockHints(FIXTURE_TODAY + 1, 1).none { it.ingredientId == CELERY })
    }

    @Test
    fun `restock hints do not touch the shopping list or purchased marks`() = runTest {
        oneFullDay()
        pantryDao.items += pantry(CELERY, 10.0, expireInDays = 0, today = FIXTURE_TODAY)
        val engine = engine()
        engine.rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        val before = shoppingDao.items.map { it.ingredientId to it.toBuyGrams to it.isPurchased }
        engine.computeTomorrowRestockHints(FIXTURE_TODAY + 1, 1)
        assertEquals(before, shoppingDao.items.map { it.ingredientId to it.toBuyGrams to it.isPurchased })
    }

    // ---------- 主食规格黄金值 ----------

    @Test
    fun `lunch and dinner for two people need 238g white rice rounded to 300`() = runTest {
        oneFullDay()
        val count = engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(238.0, item(RICE_WHITE).requiredGrams, 1e-9)   // (67+52)×2
        assertEquals(300.0, item(RICE_WHITE).toBuyGrams, 1e-9)     // ceil(238/100)×100
        assertEquals(102.0, item(RICE_BROWN).requiredGrams, 1e-9)   // (28+23)×2
        assertEquals(200.0, item(RICE_BROWN).toBuyGrams, 1e-9)
        assertEquals(5, count) // 米、糙米、芹菜、猪里脊、冬瓜
    }

    @Test
    fun `lunch only for two people needs 134g white and 56g brown`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_MAIN", 105)
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(134.0, item(RICE_WHITE).requiredGrams, 1e-9)   // 67×2
        assertEquals(200.0, item(RICE_WHITE).toBuyGrams, 1e-9)
        assertEquals(56.0, item(RICE_BROWN).requiredGrams, 1e-9)
        assertEquals(100.0, item(RICE_BROWN).toBuyGrams, 1e-9)
    }

    @Test
    fun `dinner only for three people needs 156g white and 69g brown`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "DINNER_SOUP", 107, servings = 3.0)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(156.0, item(RICE_WHITE).requiredGrams, 1e-9)   // 52×3
        assertEquals(200.0, item(RICE_WHITE).toBuyGrams, 1e-9)
        assertEquals(69.0, item(RICE_BROWN).requiredGrams, 1e-9)    // 23×3
        assertEquals(100.0, item(RICE_BROWN).toBuyGrams, 1e-9)
    }

    @Test
    fun `breakfast only triggers no staple rice`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "BREAKFAST_MAIN", 110)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertTrue(shoppingDao.items.none { it.ingredientId == RICE_WHITE || it.ingredientId == RICE_BROWN })
        assertTrue(shoppingDao.items.any { it.ingredientId == OAT })
    }

    @Test
    fun `staple rice scales once per meal using the largest serving not the sum`() = runTest {
        // 两道午餐菜份数分别为 2 和 3：主食按 3 人算（201g），不是 2+3=5 人（335g）
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_MAIN", 102, servings = 2.0)
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101, servings = 3.0)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(201.0, item(RICE_WHITE).requiredGrams, 1e-9)
        assertEquals(300.0, item(RICE_WHITE).toBuyGrams, 1e-9)
    }

    @Test
    fun `rice is added per planned day`() = runTest {
        oneFullDay(date = FIXTURE_TODAY + 1)
        oneFullDay(date = FIXTURE_TODAY + 3)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 3)
        assertEquals(476.0, item(RICE_WHITE).requiredGrams, 1e-9)   // 238×2
        assertEquals(500.0, item(RICE_WHITE).toBuyGrams, 1e-9)
    }

    @Test
    fun `daysAhead only covers the requested window`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_MAIN", 102)
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101)
        planDao.items += planItem(FIXTURE_TODAY + 3, "DINNER_SOUP", 107)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(134.0, item(RICE_WHITE).requiredGrams, 1e-9) // 只有第 1 天的午餐
        // 冬瓜排骨汤排在第 3 天，窗口内不该出现
        assertTrue(shoppingDao.items.none { it.ingredientId == com.xiangmeal.planner.testutil.WINTER_MELON })
        assertEquals(4, shoppingDao.items.size) // 白米、糙米、芹菜、猪里脊
    }

    @Test
    fun `staple ratio scales both meals`() = runTest {
        oneFullDay()
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1, stapleRiceRatio = 0.8)
        assertEquals(190.4, item(RICE_WHITE).requiredGrams, 1e-9)
        assertEquals(200.0, item(RICE_WHITE).toBuyGrams, 1e-9)
        assertEquals(81.6, item(RICE_BROWN).requiredGrams, 1e-9)
        assertEquals(100.0, item(RICE_BROWN).toBuyGrams, 1e-9)
    }

    @Test
    fun `staple ratio is clamped between 0_4 and 1_5`() = runTest {
        oneFullDay()
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1, stapleRiceRatio = 0.1)
        assertEquals(238.0 * 0.4, item(RICE_WHITE).requiredGrams, 1e-9)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1, stapleRiceRatio = 2.0)
        assertEquals(238.0 * 1.5, item(RICE_WHITE).requiredGrams, 1e-9)
        assertEquals(400.0, item(RICE_WHITE).toBuyGrams, 1e-9)
    }

    @Test
    fun `rice inside a recipe should not double count with the staple rice allowance`() = runTest {
        // 106 蛋炒饭含 100g 大米×2 份 = 200g，午餐主食另算 134g；去重后应为 134g
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_MAIN", 106)
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(134.0, item(RICE_WHITE).requiredGrams, 1e-9)
    }

    // ---------- 食材汇总与取整 ----------

    @Test
    fun `recipe ingredients accumulate across dishes and servings`() = runTest {
        // 芹菜：101×2份 + 102×2份 = 400g；猪里脊：102×2份 = 200g
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101)
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_MAIN", 102)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(400.0, item(CELERY).requiredGrams, 1e-9)
        assertEquals(200.0, item(PORK).requiredGrams, 1e-9)
    }

    @Test
    fun `short shelf ingredients round up to 50g and long shelf to 100g`() = runTest {
        // 芹菜保质 5 天 → 50g 步进；燕麦保质 180 天 → 100g 步进
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101, servings = 1.2) // 120g
        planDao.items += planItem(FIXTURE_TODAY + 1, "BREAKFAST_MAIN", 110, servings = 1.2) // 燕麦 120g
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(150.0, item(CELERY).toBuyGrams, 1e-9)
        assertEquals(200.0, item(OAT).toBuyGrams, 1e-9)
    }

    @Test
    fun `priority note reflects shelf life and storage type`() = runTest {
        oneFullDay()
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertTrue(item(PORK).priorityNote.startsWith("易腐鲜食"))
        assertTrue(item(PORK).priorityNote.contains("3 天"))
        assertTrue(item(CELERY).priorityNote.startsWith("短保食材"))
        assertTrue(item(CELERY).priorityNote.contains("冷藏"))
        assertTrue(item(RICE_WHITE).priorityNote.startsWith("耐放常备"))
        assertTrue(item(RICE_WHITE).priorityNote.contains("常温"))
    }

    @Test
    fun `unknown recipe ids and unknown ingredients are skipped`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_MAIN", 99999)
        planDao.items += planItem(FIXTURE_TODAY + 1, "DINNER_SOUP", 107)
        val count = engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(4, count) // 晚餐主食（白米、糙米）+ 冬瓜 + 猪里脊
        assertEquals(count, shoppingDao.items.size)
    }

    @Test
    fun `empty plan yields an empty list but still clears previous items`() = runTest {
        shoppingDao.items += com.xiangmeal.planner.testutil.shoppingItem(RICE_WHITE, 300.0)
        val count = engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(0, count)
        assertTrue(shoppingDao.items.isEmpty())
        assertEquals(listOf("clearAll"), shoppingDao.calls)
    }

    // ---------- 库存抵扣与过期 ----------

    @Test
    fun `pantry stock reduces the amount to buy`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101) // 芹菜 200g
        pantryDao.items += pantry(CELERY, grams = 150.0, expireInDays = 3, today = FIXTURE_TODAY)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(200.0, item(CELERY).requiredGrams, 1e-9)
        assertEquals(150.0, item(CELERY).availableGrams, 1e-9)
        assertEquals(50.0, item(CELERY).toBuyGrams, 1e-9)
    }

    @Test
    fun `fully covered ingredients are left out of the list`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101)
        pantryDao.items += pantry(CELERY, grams = 199.8, expireInDays = 3, today = FIXTURE_TODAY)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertTrue(shoppingDao.items.none { it.ingredientId == CELERY }) // 差额 0.2g ≤ 0.5g 视为已覆盖
    }

    @Test
    fun `expired pantry stock is not deducted and the note says so`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101)
        pantryDao.items += pantry(CELERY, grams = 150.0, expireInDays = -1, today = FIXTURE_TODAY)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1, todayEpochDay = FIXTURE_TODAY)
        assertEquals(0.0, item(CELERY).availableGrams, 1e-9)
        assertEquals(200.0, item(CELERY).toBuyGrams, 1e-9)
        assertTrue(item(CELERY).priorityNote.contains("已过期未抵扣"))
    }

    @Test
    fun `stock expiring today still counts as available`() = runTest {
        // 当前规则：expireAt < today 才算过期，当天到期仍可抵扣
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101)
        pantryDao.items += pantry(CELERY, grams = 150.0, expireInDays = 0, today = FIXTURE_TODAY)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1, todayEpochDay = FIXTURE_TODAY)
        assertEquals(150.0, item(CELERY).availableGrams, 1e-9)
        assertFalse(item(CELERY).priorityNote.contains("已过期"))
    }

    @Test
    fun `stock expiring today is deducted and the shopping row reminds the user it stops counting tomorrow`() = runTest {
        // 需求 200（清炒芹菜 ×2 人）、今天到期 150 → 仍抵扣 150，待买 50；备注提醒今天到期
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101)
        pantryDao.items += pantry(CELERY, grams = 150.0, expireInDays = 0, today = FIXTURE_TODAY)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        val row = item(CELERY)
        assertEquals(150.0, row.availableGrams, 1e-9)
        assertEquals(50.0, row.toBuyGrams, 1e-9)
        assertTrue(row.priorityNote.contains("150克今天到期"))
        assertTrue(row.priorityNote.contains("明天起不能抵扣"))
        assertFalse(row.priorityNote.contains("已过期"))
    }

    @Test
    fun `stock expiring tomorrow does not get the expires-today reminder`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101)
        pantryDao.items += pantry(CELERY, grams = 150.0, expireInDays = 1, today = FIXTURE_TODAY)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertFalse(item(CELERY).priorityNote.contains("今天到期"))
    }

    @Test
    fun `stock expiring today should be treated the same way as deleteExpired does`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101)
        pantryDao.items += pantry(CELERY, grams = 150.0, expireInDays = 0, today = FIXTURE_TODAY)
        pantryDao.deleteExpired(FIXTURE_TODAY) // 边界统一为 < today，当天到期仍保留
        assertEquals(1, pantryDao.items.size)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1, todayEpochDay = FIXTURE_TODAY)
        assertEquals(150.0, item(CELERY).availableGrams, 1e-9)
    }

    @Test
    fun `todayProvider drives the default today when no explicit day is given`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101)
        // 库存在 provider 的「今天」之前一天到期 → 过期；若引擎改用系统时钟则 2024 年的库存同样过期，
        // 所以改用「provider 之前到期、系统时钟之后到期」的样本区分两者
        pantryDao.items += pantry(CELERY, grams = 150.0, expireInDays = -1, today = FIXTURE_TODAY)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(0.0, item(CELERY).availableGrams, 1e-9)
        // 换一个今天：同一条库存未过期
        shoppingDao.items.clear()
        engine(today = FIXTURE_TODAY - 5).rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(150.0, item(CELERY).availableGrams, 1e-9)
    }

    // ---------- 已购买状态与事务 ----------

    @Test
    fun `previously purchased ingredients stay purchased and are excluded from the count`() = runTest {
        oneFullDay()
        shoppingDao.items += com.xiangmeal.planner.testutil.shoppingItem(RICE_WHITE, 300.0, purchased = true)
        val count = engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertTrue(item(RICE_WHITE).isPurchased)
        assertFalse(item(RICE_BROWN).isPurchased)
        assertEquals(4, count)
    }

    @Test
    fun `shopping list writes happen inside a single transaction`() = runTest {
        oneFullDay()
        var writesBeforeBlock = shoppingDao.writeCount
        var writesInsideBlock = -1
        val tx = ProcurementEngine(
            planDao, recipeDao, pantryDao, ingredientDao, shoppingDao,
            runInTransaction = { block -> writesBeforeBlock = shoppingDao.writeCount; block(); writesInsideBlock = shoppingDao.writeCount },
            todayProvider = { FIXTURE_TODAY }
        )
        tx.rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(0, writesBeforeBlock)
        assertEquals(2, writesInsideBlock) // clearAll + upsertAll
        assertEquals(2, writesInsideBlock - writesBeforeBlock)
    }

    // ---------- movePurchasedToPantry ----------

    @Test
    fun `purchased items move into pantry with shelf life from today and are removed from the list`() = runTest {
        shoppingDao.items += com.xiangmeal.planner.testutil.shoppingItem(CELERY, 400.0, purchased = true)
        shoppingDao.items += com.xiangmeal.planner.testutil.shoppingItem(OAT, 200.0, purchased = false)
        val moved = engine().movePurchasedToPantry()
        assertEquals(1, moved)
        assertEquals(1, pantryDao.items.size)
        val celery = pantryDao.items.single()
        assertEquals(CELERY, celery.ingredientId)
        assertEquals(400.0, celery.gramsAvailable, 1e-9)
        assertEquals(FIXTURE_TODAY, celery.updatedAtEpochDay)
        assertEquals(FIXTURE_TODAY + 5, celery.expireAtEpochDay)   // 芹菜保质 5 天
        assertEquals(listOf(OAT), shoppingDao.items.map { it.ingredientId })
    }

    @Test
    fun `nothing to move leaves pantry and list untouched`() = runTest {
        shoppingDao.items += com.xiangmeal.planner.testutil.shoppingItem(OAT, 200.0)
        assertEquals(0, engine().movePurchasedToPantry())
        assertEquals(0, pantryDao.writeCount)
        assertEquals(0, shoppingDao.writeCount)
    }

    @Test
    fun `moving onto fresh stock adds a new lot and keeps the old lot untouched`() = runTest {
        shoppingDao.items += com.xiangmeal.planner.testutil.shoppingItem(OAT, 200.0, purchased = true)
        pantryDao.items += pantry(OAT, grams = 100.0, expireInDays = 10, today = FIXTURE_TODAY, lotId = 7L)
        engine().movePurchasedToPantry()
        // 旧批次原样保留（100g，到期日不变），新入库的是另一条批次（200g，今天 + 180 天）
        assertEquals(2, pantryDao.items.size)
        val oldLot = pantryDao.items.first { it.id == 7L }
        assertEquals(100.0, oldLot.gramsAvailable, 1e-9)
        assertEquals(FIXTURE_TODAY + 10, oldLot.expireAtEpochDay)
        val newLot = pantryDao.items.first { it.id != 7L }
        assertEquals(200.0, newLot.gramsAvailable, 1e-9)
        assertEquals(FIXTURE_TODAY + 180, newLot.expireAtEpochDay)
        val stock = PantryLotRules.aggregate(pantryDao.items, FIXTURE_TODAY).getValue(OAT)
        assertEquals(300.0, stock.gramsAvailable, 1e-9)
        assertEquals(0.0, stock.expiredGrams, 1e-9)
    }

    @Test
    fun `moving onto expired stock keeps it expired and only the new lot is available`() = runTest {
        shoppingDao.items += com.xiangmeal.planner.testutil.shoppingItem(OAT, 200.0, purchased = true)
        pantryDao.items += pantry(OAT, grams = 100.0, expireInDays = -1, today = FIXTURE_TODAY, lotId = 8L)
        engine().movePurchasedToPantry()
        assertEquals(2, pantryDao.items.size)
        assertEquals(100.0, pantryDao.items.first { it.id == 8L }.gramsAvailable, 1e-9)
        val stock = PantryLotRules.aggregate(pantryDao.items, FIXTURE_TODAY).getValue(OAT)
        assertEquals(200.0, stock.gramsAvailable, 1e-9)
        assertEquals(100.0, stock.expiredGrams, 1e-9)
    }

    @Test
    fun `two lots of the same ingredient are summed for the deduction and an expired lot stays out`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101) // 芹菜 200g
        pantryDao.items += pantry(CELERY, grams = 50.0, expireInDays = 1, today = FIXTURE_TODAY)
        pantryDao.items += pantry(CELERY, grams = 100.0, expireInDays = 5, today = FIXTURE_TODAY)
        pantryDao.items += pantry(CELERY, grams = 500.0, expireInDays = -1, today = FIXTURE_TODAY)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(150.0, item(CELERY).availableGrams, 1e-9)   // 50 + 100，过期批次不计
        assertEquals(50.0, item(CELERY).toBuyGrams, 1e-9)
        assertTrue(item(CELERY).priorityNote.contains("已过期未抵扣"))
    }

    @Test
    fun `unknown ingredients in purchased list are skipped but still removed`() = runTest {
        shoppingDao.items += com.xiangmeal.planner.testutil.shoppingItem(77777L, 200.0, purchased = true)
        val moved = engine().movePurchasedToPantry()
        assertEquals(1, moved)
        assertTrue(pantryDao.items.isEmpty())
        assertTrue(shoppingDao.items.isEmpty())
    }

    // ---------- 属性测试 ----------

    @Test
    fun `property - toBuy always covers the gap and follows the rounding step`() = runTest {
        val rng = Random(7L)
        val recipes = FIXTURE_RECIPES.map { it.recipe.id }.toList()
        repeat(300) {
            planDao.items.clear(); shoppingDao.items.clear(); pantryDao.items.clear()
            val days = 1 + rng.nextInt(5)
            repeat(rng.nextInt(6)) {
                planDao.items += planItem(FIXTURE_TODAY + 1 + rng.nextInt(days), "LUNCH_MAIN", recipes[rng.nextInt(recipes.size)], 0.5 + rng.nextInt(6) * 0.5)
            }
            val ratio = rng.nextInt(20) * 0.1
            val count = engine().rebuildShoppingList(FIXTURE_TODAY + 1, days, stapleRiceRatio = ratio)
            assertEquals(count, shoppingDao.items.count { !it.isPurchased })
            shoppingDao.items.forEach { item ->
                assertTrue(item.toBuyGrams > 0)
                assertTrue(item.requiredGrams - item.availableGrams > 0.5)
                assertTrue(item.toBuyGrams >= item.requiredGrams - item.availableGrams)
                val step = if (FIXTURE_INGREDIENTS.first { it.id == item.ingredientId }.shelfLifeDays <= 7) 50.0 else 100.0
                assertEquals(item.toBuyGrams / step, ceil(item.toBuyGrams / step), 1e-9)
            }
        }
    }

    // ---------- 阶段 B 第 4 项：多菜合并、人数、按用菜日分配库存、已购不重复计入 ----------

    @Test
    fun `same ingredient in several dishes and days is merged into one row`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101, servings = 2.0)   // 芹菜 100×2
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_MAIN", 102, servings = 2.0)  // 芹菜 100×2 + 猪里脊 100×2
        planDao.items += planItem(FIXTURE_TODAY + 2, "DINNER_VEG", 112, servings = 1.0)  // 芹菜 100×1
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, daysAhead = 2)
        assertEquals(500.0, item(CELERY).requiredGrams, 1e-9)
        assertEquals(500.0, item(CELERY).toBuyGrams, 1e-9)   // 保质期 5 天 → 50 克取整
        assertEquals(200.0, item(PORK).requiredGrams, 1e-9)
        assertEquals(1, shoppingDao.items.count { it.ingredientId == CELERY })
    }

    @Test
    fun `more eaters scale the requirement proportionally`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101, servings = 2.0)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(200.0, item(CELERY).requiredGrams, 1e-9)
        planDao.items.clear()
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101, servings = 3.0)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(300.0, item(CELERY).requiredGrams, 1e-9)
        assertEquals(300.0, item(CELERY).toBuyGrams, 1e-9)
    }

    @Test
    fun `lot expiring yesterday is not deducted and the note says so`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101, servings = 2.0)   // 明天用 200 克
        pantryDao.items += pantry(CELERY, grams = 200.0, expireInDays = -1, today = FIXTURE_TODAY) // 昨天到期
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(0.0, item(CELERY).availableGrams, 1e-9)
        assertEquals(200.0, item(CELERY).toBuyGrams, 1e-9)
        assertTrue(item(CELERY).priorityNote.contains("已过期未抵扣"))
    }

    @Test
    fun `lot expiring on the use day is deducted and later lots are counted too`() = runTest {
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101, servings = 2.0)   // 明天用 200 克
        pantryDao.items += pantry(CELERY, grams = 150.0, expireInDays = 1, today = FIXTURE_TODAY) // 明天到期
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(150.0, item(CELERY).availableGrams, 1e-9)
        assertEquals(50.0, item(CELERY).toBuyGrams, 1e-9)
        assertFalse(item(CELERY).priorityNote.contains("未抵扣"))
    }

    @Test
    fun `several lots of one ingredient are summed and expired ones stay out`() = runTest {
        // 明天用 200 克；三批：昨天到期 60 克、明天到期 60 克、很久才到期 60 克 → 只抵扣 120 克，还差 80 克 → 买 100 克
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101, servings = 2.0)
        pantryDao.items += pantry(CELERY, grams = 60.0, expireInDays = -1, today = FIXTURE_TODAY, lotId = 1L)
        pantryDao.items += pantry(CELERY, grams = 60.0, expireInDays = 1, today = FIXTURE_TODAY, lotId = 2L)
        pantryDao.items += pantry(CELERY, grams = 60.0, expireInDays = 10, today = FIXTURE_TODAY, lotId = 3L)
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(120.0, item(CELERY).availableGrams, 1e-9)
        assertEquals(100.0, item(CELERY).toBuyGrams, 1e-9)
        assertTrue(item(CELERY).priorityNote.contains("60克 已过期未抵扣"))
    }

    @Test
    fun `item moved to pantry after purchase is not bought again`() = runTest {
        oneFullDay()
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(400.0, item(CELERY).toBuyGrams, 1e-9)   // 101 和 102 各 100 克 × 2 人
        shoppingDao.updatePurchased(CELERY, true)
        assertEquals(1, engine().movePurchasedToPantry())
        assertEquals(1, pantryDao.items.count { it.ingredientId == CELERY && it.gramsAvailable == 400.0 })
        engine().rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertFalse(shoppingDao.items.any { it.ingredientId == CELERY })   // 已入库的 400 克抵掉全部需求，不会再买一次
    }

    @Test
    fun `quantities stay in grams whatever the unit label says`() = runTest {
        val byLabel = FakeIngredientDao(FIXTURE_INGREDIENTS.map { if (it.id == CELERY) it.copy(unitLabel = "把") else it })
        planDao.items += planItem(FIXTURE_TODAY + 1, "LUNCH_VEG", 101, servings = 1.0)
        pantryDao.items += pantry(CELERY, grams = 40.0, expireInDays = -1, today = FIXTURE_TODAY)
        val engine = ProcurementEngine(planDao, recipeDao, pantryDao, byLabel, shoppingDao, runInTransaction = { it() }, todayProvider = { FIXTURE_TODAY })
        engine.rebuildShoppingList(FIXTURE_TODAY + 1, 1)
        assertEquals(100.0, item(CELERY).requiredGrams, 1e-9)   // 数量一律按克计算，不做单位换算
        assertEquals(100.0, item(CELERY).toBuyGrams, 1e-9)
        assertTrue(item(CELERY).priorityNote.contains("40把 已过期未抵扣")) // 单位标签只用于显示
    }
}
