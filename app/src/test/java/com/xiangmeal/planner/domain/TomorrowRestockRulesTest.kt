package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.testutil.ingredient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「明天需补买」提示行的纯规则：缺口 = 明天起的需求 - 明天起仍可用的库存 */
class TomorrowRestockRulesTest {

    private val celery: IngredientEntity = ingredient(21, name = "芹菜", shelfLifeDays = 5)
    private val rice: IngredientEntity = ingredient(1, name = "大米", shelfLifeDays = 180)
    private val ingredients = listOf(celery, rice).associateBy { it.id }

    private fun stock(
        ingredientId: Long,
        gramsAvailable: Double,
        expiresTodayGrams: Double,
        expiredGrams: Double = 0.0
    ) = PantryStock(
        ingredientId = ingredientId,
        gramsAvailable = gramsAvailable,
        expiredGrams = expiredGrams,
        expireAtEpochDay = 20000L,
        updatedAtEpochDay = 20000L,
        expiresTodayGrams = expiresTodayGrams
    )

    @Test
    fun `a lot expiring today that cannot cover tomorrow is listed with the shortfall`() {
        val hints = TomorrowRestockRules.compute(
            requiredFromTomorrow = mapOf(21L to 200.0),
            pantry = mapOf(21L to stock(21L, gramsAvailable = 150.0, expiresTodayGrams = 150.0)),
            ingredients = ingredients
        )
        val hint = hints.single()
        assertEquals(21L, hint.ingredientId)
        assertEquals(200.0, hint.requiredFromTomorrowGrams, 1e-9)
        assertEquals(0.0, hint.availableFromTomorrowGrams, 1e-9)
        assertEquals(200.0, hint.shortfallGrams, 1e-9)
        assertEquals(200.0, hint.suggestedBuyGrams, 1e-9) // 保质 5 天 → 取整到 50 克
    }

    @Test
    fun `only the part that expires today is excluded from tomorrow's stock`() {
        val hints = TomorrowRestockRules.compute(
            requiredFromTomorrow = mapOf(21L to 200.0),
            pantry = mapOf(21L to stock(21L, gramsAvailable = 250.0, expiresTodayGrams = 150.0)),
            ingredients = ingredients
        )
        val hint = hints.single()
        assertEquals(100.0, hint.availableFromTomorrowGrams, 1e-9)
        assertEquals(100.0, hint.shortfallGrams, 1e-9)
        assertEquals(100.0, hint.suggestedBuyGrams, 1e-9)
    }

    @Test
    fun `no hint when tomorrow's stock alone is enough`() {
        val hints = TomorrowRestockRules.compute(
            requiredFromTomorrow = mapOf(21L to 200.0),
            pantry = mapOf(21L to stock(21L, gramsAvailable = 400.0, expiresTodayGrams = 150.0)),
            ingredients = ingredients
        )
        assertTrue(hints.isEmpty())
    }

    @Test
    fun `no hint when the lot expiring today has no demand tomorrow`() {
        val hints = TomorrowRestockRules.compute(
            requiredFromTomorrow = emptyMap(),
            pantry = mapOf(21L to stock(21L, gramsAvailable = 150.0, expiresTodayGrams = 150.0)),
            ingredients = ingredients
        )
        assertTrue(hints.isEmpty())
    }

    @Test
    fun `no hint for already expired lots`() {
        val hints = TomorrowRestockRules.compute(
            requiredFromTomorrow = mapOf(21L to 200.0),
            pantry = mapOf(21L to stock(21L, gramsAvailable = 0.0, expiresTodayGrams = 0.0, expiredGrams = 150.0)),
            ingredients = ingredients
        )
        assertTrue(hints.isEmpty())
    }

    @Test
    fun `long shelf life ingredients round up to 100 grams`() {
        val hints = TomorrowRestockRules.compute(
            requiredFromTomorrow = mapOf(1L to 260.0),
            pantry = mapOf(1L to stock(1L, gramsAvailable = 100.0, expiresTodayGrams = 100.0)),
            ingredients = ingredients
        )
        assertEquals(300.0, hints.single().suggestedBuyGrams, 1e-9)
    }

    @Test
    fun `hints are sorted by ingredient id`() {
        val hints = TomorrowRestockRules.compute(
            requiredFromTomorrow = mapOf(1L to 200.0, 21L to 200.0),
            pantry = mapOf(
                1L to stock(1L, gramsAvailable = 50.0, expiresTodayGrams = 50.0),
                21L to stock(21L, gramsAvailable = 50.0, expiresTodayGrams = 50.0)
            ),
            ingredients = ingredients
        )
        assertEquals(listOf(1L, 21L), hints.map { it.ingredientId })
    }
}
