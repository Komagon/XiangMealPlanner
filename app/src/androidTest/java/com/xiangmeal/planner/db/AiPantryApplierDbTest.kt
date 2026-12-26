package com.xiangmeal.planner.db

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xiangmeal.planner.ai.AiPantryCommand
import com.xiangmeal.planner.data.local.AppDatabase
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.domain.AiDataRules
import com.xiangmeal.planner.domain.AiPantryApplier
import com.xiangmeal.planner.domain.PantryLotRules
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * L3：真实 SQLite 上的 AI 库存指令执行。增加追加批次、修改保留到期日、新食材营养未知，以及事务回滚。
 */
@RunWith(AndroidJUnit4::class)
class AiPantryApplierDbTest {

    private lateinit var db: AppDatabase
    private val today = 20000L

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = androidx.room.Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db.ingredientDao().insert(IngredientEntity(21L, "芹菜", "蔬菜", "克", shelfLifeDays = 5, storageType = "冷藏"))
        db.pantryDao().insert(PantryLotEntity(ingredientId = 21L, gramsAvailable = 100.0, updatedAtEpochDay = today, expireAtEpochDay = today + 2))
        Unit
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun applier() = AiPantryApplier(db.ingredientDao(), db.pantryDao(), today)

    private suspend fun normalized(vararg cmds: AiPantryCommand) =
        AiDataRules.normalizePantryCommands(cmds.toList(), db.ingredientDao().getAll()).accepted

    @Test
    fun addThenUpdateKeepsExistingExpiryAndUnknownNutritionStaysNull() = runBlocking {
        val outcome = db.withTransaction {
            applier().apply(
                normalized(
                    // 同一批里「增加 1 斤」后面跟了「改成 550」，按后一条指令为准，合并成一条 UPDATE
                    AiPantryCommand("ADD", "芹 菜", 1.0, unitLabel = "斤"),
                    AiPantryCommand("UPDATE", "芹菜", 550.0),
                    AiPantryCommand("ADD", "秋葵", 150.0, shelfLifeDays = 3)
                )
            )
        }
        assertEquals(2, outcome.appliedCount)
        val lots = db.pantryDao().getByIngredient(21L).sortedBy { it.expireAtEpochDay }
        assertEquals(2, lots.size)
        // UPDATE 550 把未过期总量从 100 调到 550：差额作为新批次追加，原批次的克数与到期日都不变
        assertEquals(100.0, lots[0].gramsAvailable, 1e-9)
        assertEquals(today + 2, lots[0].expireAtEpochDay)
        assertEquals(450.0, lots[1].gramsAvailable, 1e-9)
        assertEquals(today + 5, lots[1].expireAtEpochDay)
        assertEquals(550.0, PantryLotRules.aggregate(db.pantryDao().getAll(), today).getValue(21L).gramsAvailable, 1e-9)
        val okra = db.ingredientDao().getAll().first { it.name == "秋葵" }
        assertNull(okra.caloriesPer100g)
        assertNull(okra.proteinPer100g)
        assertEquals(today + 3, db.pantryDao().getByIngredient(okra.id).single().expireAtEpochDay)
    }

    @Test
    fun aFailureAfterApplyingRollsBackEveryWrite() = runBlocking {
        val beforeLots = db.pantryDao().getAll()
        val beforeIngredients = db.ingredientDao().getAll()
        runCatching {
            db.withTransaction {
                applier().apply(
                    normalized(
                        AiPantryCommand("ADD", "芹菜", 200.0),
                        AiPantryCommand("ADD", "新食材", 50.0)
                    )
                )
                error("模拟执行中断")
            }
        }
        assertEquals(beforeLots, db.pantryDao().getAll())
        assertEquals(beforeIngredients, db.ingredientDao().getAll())
    }

    @Test
    fun invalidBatchDoesNotApplyAnyValidSiblingCommand() = runBlocking {
        val beforeLots = db.pantryDao().getAll()
        val beforeIngredients = db.ingredientDao().getAll()

        val outcome = db.withTransaction {
            applier().apply(
                listOf(
                    AiPantryCommand("ADD", "芹菜", 200.0),
                    AiPantryCommand("ADD", "新食材", 50.0),
                    AiPantryCommand("SOMETHING_ELSE", "番茄", 100.0)
                )
            )
        }

        assertEquals(0, outcome.appliedCount)
        assertTrue(outcome.skipped.single().contains("无法识别的操作"))
        assertEquals(beforeLots, db.pantryDao().getAll())
        assertEquals(beforeIngredients, db.ingredientDao().getAll())
    }
}
