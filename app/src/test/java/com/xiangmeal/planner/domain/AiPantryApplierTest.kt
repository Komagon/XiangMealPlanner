package com.xiangmeal.planner.domain

import com.xiangmeal.planner.ai.AiPantryCommand
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.testutil.FakeIngredientDao
import com.xiangmeal.planner.testutil.FakePantryLotDao
import com.xiangmeal.planner.testutil.ingredient
import com.xiangmeal.planner.testutil.pantry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI 库存指令写库：增加追加批次、修改保留到期日、删除、新食材营养未知 */
class AiPantryApplierTest {

    private val today = 20000L
    private val ingredientDao = FakeIngredientDao(listOf(ingredient(21, name = "芹菜"), ingredient(34, name = "燕麦片")))
    private val pantryDao = FakePantryLotDao()

    private suspend fun applier() = AiPantryApplier(ingredientDao, pantryDao, today)

    private fun normalized(action: String, name: String, grams: Double, shelfLife: Int = 5) =
        AiDataRules.normalizePantryCommands(
            listOf(AiPantryCommand(action = action, name = name, grams = grams, shelfLifeDays = shelfLife)), ingredientDao.items
        ).accepted.single()

    private fun lots(id: Long) = pantryDao.items.filter { it.ingredientId == id }.sortedBy { it.expireAtEpochDay }

    // ---------- ADD ----------

    @Test
    fun `ADD appends a new lot and leaves existing lots and their expiry untouched`() = runTest {
        pantryDao.insert(pantry(21, 100.0, 2, today))
        val before = lots(21).single()
        applier().apply(listOf(normalized("ADD", "芹菜", 200.0, shelfLife = 7)))
        val after = lots(21)
        assertEquals(2, after.size)
        assertEquals(before.copy(id = after.first().id), after.first())
        assertEquals(200.0, after.last().gramsAvailable, 1e-9)
        assertEquals(today + 7, after.last().expireAtEpochDay)
        assertEquals(300.0, PantryLotRules.aggregate(pantryDao.items, today).getValue(21L).gramsAvailable, 1e-9)
    }

    @Test
    fun `ADD for an unknown ingredient creates it with unknown nutrition`() = runTest {
        val outcome = applier().apply(listOf(normalized("ADD", "秋葵", 150.0)))
        assertEquals(1, outcome.appliedCount)
        val created: IngredientEntity = ingredientDao.items.first { it.name == "秋葵" }
        assertNull(created.caloriesPer100g)
        assertNull(created.proteinPer100g)
        assertNull(created.sodiumMgPer100g)
        assertEquals("克", created.unitLabel)
        assertEquals(150.0, lots(created.id).single().gramsAvailable, 1e-9)
    }

    // ---------- UPDATE ----------

    @Test
    fun `UPDATE to a larger total only appends the difference and keeps existing expiry dates`() = runTest {
        pantryDao.insert(pantry(21, 100.0, 2, today))
        pantryDao.insert(pantry(21, 50.0, 9, today))
        applier().apply(listOf(normalized("UPDATE", "芹菜", 200.0, shelfLife = 30)))
        val after = lots(21)
        assertEquals(3, after.size)
        assertEquals(100.0, after[0].gramsAvailable, 1e-9)
        assertEquals(today + 2, after[0].expireAtEpochDay)
        assertEquals(50.0, after[1].gramsAvailable, 1e-9)
        assertEquals(today + 9, after[1].expireAtEpochDay)
        assertEquals(50.0, after[2].gramsAvailable, 1e-9)
        assertEquals(today + 30, after[2].expireAtEpochDay)
    }

    @Test
    fun `UPDATE to a smaller total reduces the earliest-expiring lots first and never goes negative`() = runTest {
        pantryDao.insert(pantry(21, 100.0, 2, today))
        pantryDao.insert(pantry(21, 50.0, 9, today))
        applier().apply(listOf(normalized("UPDATE", "芹菜", 30.0)))
        val after = lots(21)
        assertEquals(1, after.size)
        assertEquals(30.0, after.single().gramsAvailable, 1e-9)
        assertEquals(today + 9, after.single().expireAtEpochDay)
    }

    @Test
    fun `explicit DELETE clears every lot of the ingredient`() = runTest {
        pantryDao.insert(pantry(21, 100.0, 2, today))
        pantryDao.insert(pantry(21, 50.0, 9, today))
        applier().apply(listOf(normalized("DELETE", "芹菜", 0.0)))
        assertTrue(lots(21).isEmpty())
    }

    @Test
    fun `UPDATE ignores expired lots so expired stock is never revived`() = runTest {
        val expired = pantry(21, 80.0, -3, today)
        pantryDao.insert(expired)
        pantryDao.insert(pantry(21, 100.0, 4, today))
        applier().apply(listOf(normalized("UPDATE", "芹菜", 100.0)))
        val after = lots(21)
        assertEquals(2, after.size)
        assertEquals(80.0, after.first { it.expireAtEpochDay == today - 3 }.gramsAvailable, 1e-9)
        assertEquals(100.0, after.first { it.expireAtEpochDay == today + 4 }.gramsAvailable, 1e-9)
    }

    @Test
    fun `applying the same UPDATE twice is idempotent`() = runTest {
        pantryDao.insert(pantry(21, 100.0, 2, today))
        val cmd = normalized("UPDATE", "芹菜", 200.0)
        applier().apply(listOf(cmd))
        applier().apply(listOf(cmd))
        assertEquals(200.0, PantryLotRules.aggregate(pantryDao.items, today).getValue(21L).gramsAvailable, 1e-9)
    }

    @Test
    fun `UPDATE on an unknown ingredient creates it with the given total`() = runTest {
        applier().apply(listOf(normalized("UPDATE", "秋葵", 120.0)))
        val created = ingredientDao.items.first { it.name == "秋葵" }
        assertEquals(120.0, lots(created.id).single().gramsAvailable, 1e-9)
        assertNull(created.caloriesPer100g)
    }

    // ---------- DELETE ----------

    @Test
    fun `DELETE removes every lot and an unknown name is reported as skipped`() = runTest {
        pantryDao.insert(pantry(21, 100.0, 2, today))
        pantryDao.insert(pantry(21, 50.0, 9, today))
        val outcome = applier().apply(listOf(normalized("DELETE", "芹菜", 0.0), normalized("DELETE", "香菜", 0.0)))
        assertTrue(lots(21).isEmpty())
        assertEquals(1, outcome.appliedCount)
        assertEquals(1, outcome.skipped.size)
        assertTrue(outcome.skipped.single().contains("香菜"))
    }

    @Test
    fun `an unrecognised action is skipped instead of writing`() = runTest {
        pantryDao.insert(pantry(21, 100.0, 2, today))
        val before = pantryDao.items.toList()
        val outcome = applier().apply(
            listOf(
                AiPantryCommand(action = "ADD", name = "芹菜", grams = 10.0),
                AiPantryCommand(action = "MERGE", name = "芹菜", grams = 10.0)
            )
        )
        assertEquals(0, outcome.appliedCount)
        assertEquals(before, pantryDao.items)
        assertEquals(1, outcome.skipped.size)
    }
}
