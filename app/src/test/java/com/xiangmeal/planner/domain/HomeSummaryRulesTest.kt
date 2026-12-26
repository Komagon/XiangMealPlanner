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
    fun `an expiring lot with no grams left still follows the stock page expiry-date count`() {
        val s = HomeSummaryRules.summarize(listOf(lot(1, 0.0, 0)), emptyList(), today)
        assertEquals(1, s.expiringSoonCount)
        // 已用完的批次不标「今天到期」，与库存页 [PantryLotRules.expiryStatus] 一致
        assertEquals(0, s.expiresTodayCount)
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
