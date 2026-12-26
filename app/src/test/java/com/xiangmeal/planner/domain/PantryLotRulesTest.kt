package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 批次库存规则：多批次汇总、到期当天口径、先到期先使用 */
class PantryLotRulesTest {

    private val today = 20000L

    private fun lot(id: Long, ingredientId: Long = 21L, grams: Double, expireInDays: Long, updatedAt: Long = today) =
        PantryLotEntity(id = id, ingredientId = ingredientId, gramsAvailable = grams, updatedAtEpochDay = updatedAt, expireAtEpochDay = today + expireInDays)

    // ---------- 汇总 ----------

    @Test
    fun `lots of one ingredient are summed and the nearest expiry is kept`() {
        val lots = listOf(lot(1, grams = 100.0, expireInDays = 5), lot(2, grams = 50.0, expireInDays = 2), lot(3, ingredientId = 34L, grams = 30.0, expireInDays = 20))
        val stock = PantryLotRules.aggregate(lots, today).getValue(21L)
        assertEquals(150.0, stock.gramsAvailable, 1e-9)
        assertEquals(today + 2, stock.expireAtEpochDay)
        assertEquals(0.0, stock.expiredGrams, 1e-9)
        assertEquals(30.0, PantryLotRules.aggregate(lots, today).getValue(34L).gramsAvailable, 1e-9)
    }

    @Test
    fun `a lot expiring today is available and one expired yesterday is not`() {
        val lots = listOf(lot(1, grams = 10.0, expireInDays = 0), lot(2, grams = 20.0, expireInDays = -1), lot(3, grams = 40.0, expireInDays = 1))
        assertTrue(PantryLotRules.isAvailable(lots[0], today))
        assertFalse(PantryLotRules.isExpired(lots[0], today))
        assertTrue(PantryLotRules.isExpired(lots[1], today))
        assertFalse(PantryLotRules.isAvailable(lots[1], today))
        val stock = PantryLotRules.aggregate(lots, today).getValue(21L)
        assertEquals(50.0, stock.gramsAvailable, 1e-9)   // 10 + 40
        assertEquals(20.0, stock.expiredGrams, 1e-9)
        assertEquals(today, stock.expireAtEpochDay)
    }

    @Test
    fun `an ingredient with only expired lots still appears with zero available`() {
        val stock = PantryLotRules.aggregate(listOf(lot(1, grams = 20.0, expireInDays = -3)), today).getValue(21L)
        assertEquals(0.0, stock.gramsAvailable, 1e-9)
        assertEquals(20.0, stock.expiredGrams, 1e-9)
        assertEquals(Long.MAX_VALUE, stock.expireAtEpochDay)
    }

    @Test
    fun `zero and empty lots are ignored`() {
        assertTrue(PantryLotRules.aggregate(listOf(lot(1, grams = 0.0, expireInDays = 1)), today).isEmpty())
        assertTrue(PantryLotRules.aggregate(emptyList(), today).isEmpty())
    }

    // ---------- FEFO ----------

    @Test
    fun `consumption uses the earliest expiring lot first and never goes negative`() {
        val lots = listOf(
            lot(1, grams = 100.0, expireInDays = 6),
            lot(2, grams = 50.0, expireInDays = 1),
            lot(3, grams = 30.0, expireInDays = 3),
            lot(4, grams = 999.0, expireInDays = -1)   // 过期批次不可用
        )
        // 先扣批次 2（50g 全部扣空），再扣批次 3（剩 10g），批次 1 不动
        val plan = PantryLotRules.planFefo(lots, 21L, 70.0, today)
        assertEquals(70.0, plan.consumedGrams, 1e-9)
        assertEquals(listOf(2L), plan.deletedLotIds)
        assertEquals(1, plan.updatedLots.size)
        val lot3 = plan.updatedLots.single()
        assertEquals(3L, lot3.id)
        assertEquals(10.0, lot3.gramsAvailable, 1e-9)
        assertEquals(today + 3, lot3.expireAtEpochDay)   // 到期日保持不变
        assertEquals(today, lot3.updatedAtEpochDay)
        assertFalse(plan.updatedLots.any { it.id == 1L })
    }

    @Test
    fun `consuming more than available only takes what is there`() {
        val lots = listOf(lot(1, grams = 40.0, expireInDays = 2), lot(2, grams = 25.0, expireInDays = 4), lot(3, grams = 500.0, expireInDays = -1))
        val plan = PantryLotRules.planFefo(lots, 21L, 100.0, today)
        assertEquals(65.0, plan.consumedGrams, 1e-9)
        assertEquals(listOf(1L, 2L), plan.deletedLotIds)
        assertTrue(plan.updatedLots.isEmpty())
    }

    @Test
    fun `consuming exactly one lot deletes it and leaves later lots alone`() {
        val plan = PantryLotRules.planFefo(listOf(lot(1, grams = 40.0, expireInDays = 2), lot(2, grams = 10.0, expireInDays = 9)), 21L, 40.0, today)
        assertEquals(40.0, plan.consumedGrams, 1e-9)
        assertEquals(listOf(1L), plan.deletedLotIds)
        assertTrue(plan.updatedLots.isEmpty())
    }

    @Test
    fun `zero or negative consumption and unknown ingredients do nothing`() {
        val lots = listOf(lot(1, grams = 40.0, expireInDays = 2))
        for (grams in listOf(0.0, -5.0)) {
            val plan = PantryLotRules.planFefo(lots, 21L, grams, today)
            assertEquals(0.0, plan.consumedGrams, 1e-9)
            assertTrue(plan.updatedLots.isEmpty() && plan.deletedLotIds.isEmpty())
        }
        val other = PantryLotRules.planFefo(lots, 34L, 10.0, today)
        assertEquals(0.0, other.consumedGrams, 1e-9)
    }

    @Test
    fun `lots with the same expiry are consumed in id order`() {
        val plan = PantryLotRules.planFefo(listOf(lot(9, grams = 10.0, expireInDays = 2), lot(4, grams = 10.0, expireInDays = 2)), 21L, 15.0, today)
        assertEquals(listOf(4L), plan.deletedLotIds)
        assertEquals(5.0, plan.updatedLots.single().gramsAvailable, 1e-9)
        assertEquals(9L, plan.updatedLots.single().id)
    }

    // ---------- 今天到期未用完的标注 ----------

    @Test
    fun `a lot expiring today with grams left is marked as expiring today`() {
        val lot = lot(1, grams = 80.0, expireInDays = 0)
        assertEquals(LotExpiryStatus.EXPIRES_TODAY, PantryLotRules.expiryStatus(lot, today))
    }

    @Test
    fun `a lot expiring today that is used up is not marked`() {
        val lot = lot(1, grams = 0.0, expireInDays = 0)
        assertEquals(LotExpiryStatus.FRESH, PantryLotRules.expiryStatus(lot, today))
    }

    @Test
    fun `a lot expiring tomorrow is not marked as expiring today`() {
        val lot = lot(1, grams = 80.0, expireInDays = 1)
        assertEquals(LotExpiryStatus.FRESH, PantryLotRules.expiryStatus(lot, today))
    }

    @Test
    fun `an expired lot keeps the expired status and is never marked as expiring today`() {
        val lot = lot(1, grams = 80.0, expireInDays = -1)
        assertEquals(LotExpiryStatus.EXPIRED, PantryLotRules.expiryStatus(lot, today))
    }

    @Test
    fun `stock summary counts only grams of lots expiring today and still counts them as available`() {
        val lots = listOf(
            lot(1, grams = 80.0, expireInDays = 0),
            lot(2, grams = 200.0, expireInDays = 4),
            lot(3, grams = 50.0, expireInDays = -2)
        )
        val stock = PantryLotRules.aggregate(lots, today).getValue(21L)
        assertEquals(280.0, stock.gramsAvailable, 1e-9)
        assertEquals(80.0, stock.expiresTodayGrams, 1e-9)
        assertEquals(50.0, stock.expiredGrams, 1e-9)
    }
}
