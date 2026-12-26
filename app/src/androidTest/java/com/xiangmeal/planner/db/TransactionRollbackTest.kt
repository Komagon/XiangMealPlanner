package com.xiangmeal.planner.db

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xiangmeal.planner.data.local.AppDatabase
import com.xiangmeal.planner.data.local.entity.MealPlanEntity
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * L3：真实 SQLite 上的事务回滚。数据库层报错时，同一事务里已执行的写入必须一起回滚。
 */
@RunWith(AndroidJUnit4::class)
class TransactionRollbackTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = androidx.room.Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun exceptionInsideTransactionRollsBackEarlierWrites() = runBlocking {
        val dao = db.mealPlanDao()
        dao.insertPlanIgnore(MealPlanEntity(dateEpochDay = 20000L))

        val failed = runCatching {
            db.withTransaction {
                dao.insertPlanIgnore(MealPlanEntity(dateEpochDay = 20001L))
                dao.insertPlanIgnore(MealPlanEntity(dateEpochDay = 20002L))
                error("boom")
            }
        }
        assertTrue(failed.isFailure)
        assertEquals(true, dao.getPlan(20000L) != null)
        assertNull(dao.getPlan(20001L))
        assertNull(dao.getPlan(20002L))
    }

    @Test
    fun successfulTransactionCommitsEveryWrite() = runBlocking {
        val dao = db.mealPlanDao()
        db.withTransaction {
            dao.insertPlanIgnore(MealPlanEntity(dateEpochDay = 20000L))
            dao.insertPlanIgnore(MealPlanEntity(dateEpochDay = 20001L))
        }
        assertEquals(true, dao.getPlan(20000L) != null)
        assertEquals(true, dao.getPlan(20001L) != null)
    }

    @Test
    fun planItemsFollowTheirPlanOnRegeneration() = runBlocking {
        val dao = db.mealPlanDao()
        // meal_plan_items 对 recipes 有外键，先放一道菜
        db.recipeDao().insertRecipe(RecipeEntity(102L, "测试菜", "LUNCH", 0, false, "家常", 10, "", dishRole = "VEG"))
        dao.ensurePlanExists(20000L)
        dao.upsertItems(listOf(MealPlanItemEntity(20000L, "LUNCH_1", 102, 2.0)))
        assertEquals(1, dao.getPlanItems(20000L).size)
        dao.deleteItemsByDate(20000L)
        assertEquals(0, dao.getPlanItems(20000L).size)
        assertTrue(dao.getPlan(20000L) != null) // 删条目不删计划本体，锁状态仍保留
    }
}
