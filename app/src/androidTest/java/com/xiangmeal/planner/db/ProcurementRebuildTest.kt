package com.xiangmeal.planner.db

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xiangmeal.planner.data.local.AppDatabase
import com.xiangmeal.planner.data.local.dao.ShoppingDao
import com.xiangmeal.planner.data.local.dao.ShoppingItemWithIngredient
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import com.xiangmeal.planner.data.local.entity.ShoppingItemEntity
import com.xiangmeal.planner.domain.HomeSummaryRules
import com.xiangmeal.planner.domain.ProcurementEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * L3：真实 SQLite 上的采购清单重算。库存批次变化后清单随之更新；重算事务中途出错时旧清单保持不变。
 */
@RunWith(AndroidJUnit4::class)
class ProcurementRebuildTest {

    private lateinit var db: AppDatabase
    private val today = 20000L
    private val useDay = 20001L

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = androidx.room.Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db.ingredientDao().insert(
            IngredientEntity(21L, "芹菜", "蔬菜", "克", shelfLifeDays = 5, storageType = "冷藏")
        )
        db.recipeDao().insertRecipe(RecipeEntity(101L, "清炒芹菜", "LUNCH", 0, false, "家常", 10, "", dishRole = "VEG"))
        db.recipeDao().insertCrossRefs(listOf(RecipeIngredientCrossRef(101L, 21L, 100.0)))
        db.mealPlanDao().ensurePlanExists(useDay)
        db.mealPlanDao().upsertItems(listOf(MealPlanItemEntity(useDay, "LUNCH_VEG", 101, 2.0))) // 明天用 200 克
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun engine(shoppingDao: ShoppingDao = db.shoppingDao()) = ProcurementEngine(
        mealPlanDao = db.mealPlanDao(),
        recipeDao = db.recipeDao(),
        pantryDao = db.pantryDao(),
        ingredientDao = db.ingredientDao(),
        shoppingDao = shoppingDao,
        runInTransaction = { block -> db.withTransaction { block() } },
        todayProvider = { today }
    )

    private fun rows(): List<ShoppingItemWithIngredient> = runBlocking { db.shoppingDao().observeAllWithIngredient().first() }

    @Test
    fun pantryLotChangesAreReflectedInTheNextRebuild() = runBlocking {
        val engine = engine()
        assertEquals(1, engine.rebuildShoppingList(useDay, 1))
        val empty = rows().single { it.shoppingItem.ingredientId == 21L }.shoppingItem
        assertEquals(200.0, empty.toBuyGrams, 0.0)
        assertEquals(0.0, empty.availableGrams, 0.0)

        // 入库一批 150 克、明天到期（到期当天算可用）→ 只需再买 50 克
        val lotId = db.pantryDao().insert(PantryLotEntity(ingredientId = 21L, gramsAvailable = 150.0, updatedAtEpochDay = today, expireAtEpochDay = useDay))
        assertEquals(1, engine.rebuildShoppingList(useDay, 1))
        val stocked = rows().single { it.shoppingItem.ingredientId == 21L }.shoppingItem
        assertEquals(150.0, stocked.availableGrams, 0.0)
        assertEquals(50.0, stocked.toBuyGrams, 0.0)

        // 删除该批次 → 回到 200 克
        db.pantryDao().delete(lotId)
        assertEquals(1, engine.rebuildShoppingList(useDay, 1))
        assertEquals(200.0, rows().single { it.shoppingItem.ingredientId == 21L }.shoppingItem.toBuyGrams, 0.0)
    }

    @Test
    fun expiredLotInDatabaseIsNotDeducted() = runBlocking {
        db.pantryDao().insert(PantryLotEntity(ingredientId = 21L, gramsAvailable = 150.0, updatedAtEpochDay = today - 6, expireAtEpochDay = today - 1))
        assertEquals(1, engine().rebuildShoppingList(useDay, 1))
        val row = rows().single { it.shoppingItem.ingredientId == 21L }.shoppingItem
        assertEquals(0.0, row.availableGrams, 0.0)
        assertEquals(200.0, row.toBuyGrams, 0.0)
        assertTrue(row.priorityNote.contains("已过期未抵扣"))
    }

    @Test
    fun lotExpiringTodayProducesATomorrowRestockHintWithoutTouchingTheList() = runBlocking {
        val engine = engine()
        // 150 克今天到期：今天仍算可用，明天起不能再抵扣，而明天要用 200 克
        db.pantryDao().insert(PantryLotEntity(ingredientId = 21L, gramsAvailable = 150.0, updatedAtEpochDay = today, expireAtEpochDay = today))
        engine.rebuildShoppingList(useDay, 1)
        val hint = engine.computeTomorrowRestockHints(useDay, 1).single { it.ingredientId == 21L }
        assertEquals(200.0, hint.requiredFromTomorrowGrams, 0.0)
        assertEquals(0.0, hint.availableFromTomorrowGrams, 0.0)
        assertEquals(200.0, hint.shortfallGrams, 0.0)
        assertEquals(200.0, hint.suggestedBuyGrams, 0.0)
        // 提示行只读：清单仍然只有原来那一行，已购标记不变
        assertEquals(1, rows().size)
        assertEquals(50.0, rows().single().shoppingItem.toBuyGrams, 0.0)
    }

    @Test
    fun noRestockHintWhenNothingExpiresTodayOrTheLotIsExpired() = runBlocking {
        val engine = engine()
        // 明天才到期（不是今天到期）→ 不出提示行
        db.pantryDao().insert(PantryLotEntity(ingredientId = 21L, gramsAvailable = 150.0, updatedAtEpochDay = today, expireAtEpochDay = useDay))
        assertTrue(engine.computeTomorrowRestockHints(useDay, 1).isEmpty())
        // 已过期 → 不出提示行
        db.pantryDao().insert(PantryLotEntity(ingredientId = 21L, gramsAvailable = 50.0, updatedAtEpochDay = today - 6, expireAtEpochDay = today - 1))
        assertTrue(engine.computeTomorrowRestockHints(useDay, 1).isEmpty())
    }

    @Test
    fun failedRebuildKeepsThePreviousList() = runBlocking {
        val engine = engine()
        assertEquals(1, engine.rebuildShoppingList(useDay, 1))
        val before = rows().map { it.shoppingItem.ingredientId to it.shoppingItem.toBuyGrams }
        assertEquals(listOf(21L to 200.0), before)

        // 清空后写入失败：真实事务里前面的清空必须一起回滚
        val throwing = object : ShoppingDao {
            private val real = db.shoppingDao()
            override suspend fun upsertAll(items: List<ShoppingItemEntity>) = error("disk full")
            override suspend fun clearAll() = real.clearAll()
            override suspend fun updatePurchased(ingredientId: Long, purchased: Boolean) = real.updatePurchased(ingredientId, purchased)
            override fun observeAllWithIngredient(): Flow<List<ShoppingItemWithIngredient>> = real.observeAllWithIngredient()
            override suspend fun getPurchasedItems(): List<ShoppingItemEntity> = real.getPurchasedItems()
            override suspend fun deletePurchasedItems() = real.deletePurchasedItems()
            override suspend fun getAll(): List<ShoppingItemEntity> = real.getAll()
        }
        val failed = runCatching { engine(throwing).rebuildShoppingList(useDay, 1) }
        assertTrue(failed.isFailure)
        assertEquals(before, rows().map { it.shoppingItem.ingredientId to it.shoppingItem.toBuyGrams })
    }

    @Test
    fun homeTaskSummaryUsesTheSameRowsAndHintsAsTheShoppingPage() = runBlocking {
        val engine = engine()
        // 今天到期 150 克（今天可用，明天不可用），明天菜单需 200 克 → 明天需补买 150 克
        db.pantryDao().insert(
            PantryLotEntity(ingredientId = 21L, gramsAvailable = 150.0, updatedAtEpochDay = today, expireAtEpochDay = today)
        )
        engine.rebuildShoppingList(useDay, 1)
        db.shoppingDao().updatePurchased(21L, true)
        val shopping = rows()
        val pantry = db.pantryDao().observeAllWithIngredient().first()
        val hints = engine.computeTomorrowRestockHints(startDay = useDay, daysAhead = 1, todayEpochDay = today)

        assertEquals(1, hints.size)
        assertEquals(200.0, hints.single().suggestedBuyGrams, 0.0)
        // 首页面板、采购页指标、底部角标共用一个计数函数
        assertEquals(shopping.count { !it.shoppingItem.isPurchased }, HomeSummaryRules.pendingShoppingCount(shopping))
        val summary = HomeSummaryRules.summarize(pantry, shopping, today, hints)
        assertEquals(0, summary.pendingShoppingCount)
        assertEquals(1, summary.tomorrowRestockCount)
        assertEquals(1, summary.expiringSoonCount)
        assertEquals(1, summary.expiresTodayCount)
    }

}
