package com.xiangmeal.planner.reminder

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.xiangmeal.planner.XiangMealApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * L3：每日提醒 Worker 用真实容器（Room + DataStore）跑一遍「排明日菜 + 算采购清单」。
 */
@RunWith(AndroidJUnit4::class)
class DailyReminderWorkerTest {

    @Test
    fun workerPlansTomorrowAndRebuildsShoppingList() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context.applicationContext as XiangMealApp
        val container = app.container
        val profile = container.userPreferences.userProfileFlow.first()
        assertTrue(profile.reminderEnabled) // 默认开启，否则 Worker 会直接返回 success 而不排菜

        val worker = TestListenableWorkerBuilder<DailyReminderWorker>(context).build()
        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)

        val tomorrow = LocalDate.now().plusDays(1).toEpochDay()
        val items = container.database.mealPlanDao().getPlanItems(tomorrow)
        assertTrue("tomorrow plan is empty", items.isNotEmpty())
        assertTrue(items.all { it.dateEpochDay == tomorrow })
        assertTrue(items.any { it.mealType == "BREAKFAST" })

        val shopping = container.database.shoppingDao().observeAllWithIngredient().first().map { it.shoppingItem }
        assertTrue("shopping list is empty", shopping.isNotEmpty())
        assertTrue("staple rice missing", shopping.any { it.ingredientId == 1L && it.requiredGrams > 0.0 })
        assertTrue("brown rice missing", shopping.any { it.ingredientId == 2L && it.requiredGrams > 0.0 })
    }

    @Test
    fun workerKeepsAnExistingPlanAcrossRuns() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context.applicationContext as XiangMealApp
        val worker = TestListenableWorkerBuilder<DailyReminderWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
        val tomorrow = LocalDate.now().plusDays(1).toEpochDay()
        val first = app.container.database.mealPlanDao().getPlanItems(tomorrow).map { it.mealType to it.recipeId }.sortedWith(compareBy({ it.first }, { it.second }))
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
        val second = app.container.database.mealPlanDao().getPlanItems(tomorrow).map { it.mealType to it.recipeId }.sortedWith(compareBy({ it.first }, { it.second }))
        assertEquals(first, second) // forceRegenerate=false：已有计划不被重复覆盖
    }
}
