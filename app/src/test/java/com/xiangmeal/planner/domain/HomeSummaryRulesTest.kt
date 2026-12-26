package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.dao.PantryLotWithIngredient
import com.xiangmeal.planner.data.local.dao.ShoppingItemWithIngredient
import com.xiangmeal.planner.testutil.ingredient
import com.xiangmeal.planner.testutil.pantry
import com.xiangmeal.planner.testutil.shoppingItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首页「今日任务」汇总口径：与库存页、采购页保持同一套判定 */
class HomeSummaryRulesTest {

    private val today = 20_000L
    private val greens = ingredient(id = 28, name = "上海青")
    private val tomato = ingredient(id = 29, name = "番茄")

    private fun lot(id: Long, grams: Double, expireInDays: Int, ing: com.xiangmeal.planner.data.local.entity.IngredientEntity = greens) =
        PantryLotWithIngredient(lot = pantry(ing.id, grams, expireInDays, today, lotId = id), ingredient = ing)

    private fun shop(id: Long, purchased: Boolean) =
        ShoppingItemWithIngredient(shoppingItem = shoppingItem(id, toBuy = 100.0, purchased = purchased), ingredient = greens)

    @Test
    fun `empty pantry and shopping list produce all zeros`() {
        val s = HomeSummaryRules.summarize(emptyList(), emptyList(), today)
        assertEquals(0, s.expiringSoonCount)
        assertEquals(0, s.expiresTodayCount)
        assertEquals(0, s.expiredCount)
        assertEquals(0, s.pendingShoppingCount)
        assertFalse(s.hasPantryAlert)
        assertFalse(s.hasShoppingTask)
    }

    @Test
    fun `a lot expiring today is both expiring soon and expires today`() {
        val s = HomeSummaryRules.summarize(listOf(lot(1, 150.0, 0)), emptyList(), today)
        assertEquals(1, s.expiringSoonCount)
        assertEquals(1, s.expiresTodayCount)
        assertEquals(0, s.expiredCount)
        assertTrue(s.hasPantryAlert)
    }

    @Test
    fun `lots expiring within two days count as expiring soon but not expires today`() {
        val s = HomeSummaryRules.summarize(
            listOf(lot(1, 100.0, 1), lot(2, 100.0, 2, tomato)),
            emptyList(),
            today
        )
        assertEquals(2, s.expiringSoonCount)
        assertEquals(0, s.expiresTodayCount)
        assertEquals(0, s.expiredCount)
        assertTrue(s.hasPantryAlert)
    }

    @Test
    fun `a lot expiring three or more days out is not an alert`() {
        val s = HomeSummaryRules.summarize(listOf(lot(1, 100.0, 3), lot(2, 100.0, 10, tomato)), emptyList(), today)
        assertEquals(0, s.expiringSoonCount)
        assertEquals(0, s.expiresTodayCount)
        assertEquals(0, s.expiredCount)
        assertFalse(s.hasPantryAlert)
    }

    @Test
    fun `an expired lot counts as expired but not expiring soon or expires today`() {
        val s = HomeSummaryRules.summarize(listOf(lot(1, 100.0, -1)), emptyList(), today)
        assertEquals(0, s.expiringSoonCount)
        assertEquals(0, s.expiresTodayCount)
        assertEquals(1, s.expiredCount)
        assertTrue(s.hasPantryAlert)
    }

    @Test
    fun `a lot with no grams left is not an expiry alert, same as the stock page row`() {
        val usedUp = lot(1, 0.0, 0)
        val s = HomeSummaryRules.summarize(listOf(usedUp), emptyList(), today)
        // 已用完的批次不算临期、不算今天到期、不提醒（库存页行提醒与首页面板共用 isExpiringSoon）
        assertEquals(0, s.expiringSoonCount)
        assertEquals(0, s.expiresTodayCount)
        assertFalse(s.hasPantryAlert)
        assertFalse(HomeSummaryRules.isExpiringSoon(usedUp.lot, today))
        // 但已过期的空批次仍计入已过期，与原判定一致
        val expiredUsedUp = lot(2, 0.0, -1)
        assertEquals(1, HomeSummaryRules.summarize(listOf(expiredUsedUp), emptyList(), today).expiredCount)
    }

    @Test
    fun `expiry flags match PantryLotRules for every boundary`() {
        val cases = listOf(
            lot(1, 100.0, -1),
            lot(2, 100.0, 0),
            lot(3, 100.0, 1),
            lot(4, 100.0, 2),
            lot(5, 100.0, 3),
            lot(6, 0.0, 0),
            lot(7, 0.0, 2),
            lot(8, 0.0, -2)
        )
        val s = HomeSummaryRules.summarize(cases, emptyList(), today)
        assertEquals(cases.count { PantryLotRules.isAvailable(it.lot, today) && it.lot.expireAtEpochDay - today <= 2 }, s.expiringSoonCount)
        assertEquals(cases.count { PantryLotRules.expiryStatus(it.lot, today) == LotExpiryStatus.EXPIRES_TODAY }, s.expiresTodayCount)
        assertEquals(cases.count { PantryLotRules.expiryStatus(it.lot, today) == LotExpiryStatus.EXPIRED }, s.expiredCount)
        // 今天到期且仍有剩余的批次，必然也被算作临期
        assertTrue(s.expiringSoonCount >= s.expiresTodayCount)
    }

    @Test
    fun `pending shopping count is the same function used by home badge and shopping page`() {
        val rows = listOf(shop(28, purchased = false), shop(29, purchased = true), shop(30, purchased = false))
        assertEquals(2, HomeSummaryRules.pendingShoppingCount(rows))
        assertEquals(HomeSummaryRules.pendingShoppingCount(rows), HomeSummaryRules.summarize(emptyList(), rows, today).pendingShoppingCount)
    }

    @Test
    fun `tomorrow restock hints drive the home panel count with the same list as the shopping page`() {
        val hints = listOf(
            TomorrowRestockHint(21L, requiredFromTomorrowGrams = 200.0, availableFromTomorrowGrams = 100.0, shortfallGrams = 100.0, suggestedBuyGrams = 100.0),
            TomorrowRestockHint(22L, requiredFromTomorrowGrams = 80.0, availableFromTomorrowGrams = 30.0, shortfallGrams = 50.0, suggestedBuyGrams = 50.0)
        )
        val s = HomeSummaryRules.summarize(emptyList(), emptyList(), today, restockHints = hints)
        assertEquals(hints.size, s.tomorrowRestockCount)
        assertTrue(s.hasTomorrowRestock)
        assertEquals(0, HomeSummaryRules.summarize(emptyList(), emptyList(), today).tomorrowRestockCount)
    }

    @Test
    fun `pending shopping counts only unpurchased items`() {
        val s = HomeSummaryRules.summarize(
            emptyList(),
            listOf(shop(28, purchased = false), shop(29, purchased = true), shop(30, purchased = false)),
            today
        )
        assertEquals(2, s.pendingShoppingCount)
        assertTrue(s.hasShoppingTask)
    }

    @Test
    fun `all purchased leaves no shopping task`() {
        val s = HomeSummaryRules.summarize(emptyList(), listOf(shop(28, purchased = true)), today)
        assertEquals(0, s.pendingShoppingCount)
        assertFalse(s.hasShoppingTask)
    }
}
