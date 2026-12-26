package com.xiangmeal.planner.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xiangmeal.planner.data.local.AppDatabase
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 库存批次 DAO 在真库上的实测：多批次、FEFO 扣减、到期当天的清理边界、级联删除 */
@RunWith(AndroidJUnit4::class)
class PantryLotDaoTest {

    private lateinit var db: AppDatabase
    private val today = 20000L

    private fun lot(ingredientId: Long, grams: Double, expireInDays: Long) =
        PantryLotEntity(ingredientId = ingredientId, gramsAvailable = grams, updatedAtEpochDay = today, expireAtEpochDay = today + expireInDays)

    private fun ingredient(id: Long, name: String) = IngredientEntity(
        id = id, name = name, category = "蔬菜", unitLabel = "克",
        caloriesPer100g = null, proteinPer100g = null, carbsPer100g = null, fatPer100g = null,
        fiberPer100g = null, sodiumMgPer100g = null, shelfLifeDays = 5, storageType = "冷藏"
    )

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        db.ingredientDao().insert(ingredient(1, "芹菜"))
        db.ingredientDao().insert(ingredient(2, "番茄"))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun twoLotsOfOneIngredientDoNotOverwriteEachOther() = runBlocking {
        val dao = db.pantryDao()
        val first = dao.insert(lot(1, 100.0, expireInDays = 5))
        val second = dao.insert(lot(1, 50.0, expireInDays = 2))
        assertTrue(first != second)
        val lots = dao.getAll()
        assertEquals(listOf(50.0, 100.0), lots.map { it.gramsAvailable })   // 临期排序：先到期的在前
        assertEquals(listOf(today + 2, today + 5), lots.map { it.expireAtEpochDay })
        val withIngredient = dao.observeAllWithIngredient().first()
        assertEquals(listOf("芹菜", "芹菜"), withIngredient.map { it.ingredient.name })
    }

    @Test
    fun consumeFefoUsesTheEarliestLotFirstAndKeepsExpiry() = runBlocking {
        val dao = db.pantryDao()
        dao.insert(lot(1, 100.0, expireInDays = 6))
        val soon = dao.insert(lot(1, 50.0, expireInDays = 1))
        dao.insert(lot(1, 30.0, expireInDays = 3))
        val consumed = dao.consumeFefo(1, 70.0, today)
        assertEquals(70.0, consumed, 1e-9)
        val lots = dao.getAll()
        assertEquals(listOf(10.0, 100.0), lots.map { it.gramsAvailable })   // 30g 批次剩 10g，100g 批次不动
        assertEquals(listOf(today + 3, today + 6), lots.map { it.expireAtEpochDay })
        assertTrue(lots.none { it.id == soon })
    }

    @Test
    fun consumeFefoNeverMakesStockNegative() = runBlocking {
        val dao = db.pantryDao()
        dao.insert(lot(1, 40.0, expireInDays = 2))
        dao.insert(lot(1, 500.0, expireInDays = -1))   // 过期批次不参与
        assertEquals(40.0, dao.consumeFefo(1, 100.0, today), 1e-9)
        assertEquals(0.0, dao.consumeFefo(1, 10.0, today), 1e-9)
        val left = dao.getAll()
        assertEquals(1, left.size)                       // 过期批次原样保留，等用户清理
        assertEquals(500.0, left.single().gramsAvailable, 1e-9)
    }

    @Test
    fun deleteExpiredKeepsLotsExpiringToday() = runBlocking {
        val dao = db.pantryDao()
        dao.insert(lot(1, 10.0, expireInDays = 0))
        dao.insert(lot(1, 20.0, expireInDays = -1))
        dao.insert(lot(2, 30.0, expireInDays = 4))
        assertEquals(1, dao.deleteExpired(today))
        assertEquals(listOf(10.0, 30.0), dao.getAll().map { it.gramsAvailable })
    }

    @Test
    fun updateGramsAndDeleteWorkOnOneLotOnly() = runBlocking {
        val dao = db.pantryDao()
        val a = dao.insert(lot(1, 10.0, expireInDays = 3))
        val b = dao.insert(lot(1, 20.0, expireInDays = 3))
        dao.updateGrams(a, 60.0, today + 1)
        dao.delete(b)
        val left = dao.getByIngredient(1).single()
        assertEquals(60.0, left.gramsAvailable, 1e-9)
        assertEquals(today + 3, left.expireAtEpochDay)
        assertEquals(today + 1, left.updatedAtEpochDay)
    }

    @Test
    fun deletingAnIngredientRemovesItsLots() = runBlocking {
        val dao = db.pantryDao()
        dao.insert(lot(1, 10.0, expireInDays = 3))
        dao.insert(lot(2, 20.0, expireInDays = 3))
        // Room 打开数据库时已开启外键，直接按主键删除食材，验证批次随之级联删除
        db.openHelper.writableDatabase.execSQL("DELETE FROM ingredients WHERE id = 1")
        assertEquals(listOf(2L), dao.getAll().map { it.ingredientId })
    }
}
