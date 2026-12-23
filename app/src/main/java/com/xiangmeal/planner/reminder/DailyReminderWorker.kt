package com.xiangmeal.planner.reminder

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.xiangmeal.planner.XiangMealApp
import com.xiangmeal.planner.data.local.SeedDataLoader
import com.xiangmeal.planner.domain.NutritionCalculator
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/**
 * 可靠的每日提醒 Worker：
 * 1) 在 Doze / 厂商省电 / 强停后重启场景下由 WorkManager 兜底执行
 * 2) 负责排明日食谱、按用户持久化的备货天数与控糖主食系数重算采购清单
 * 3) 发送通知后自动预约下一次提醒
 */
class DailyReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? XiangMealApp ?: return Result.failure()
        return runCatching {
            SeedDataLoader.populateIfNeeded(applicationContext, app.container.database, app.container.userPreferences)
            val profile = app.container.userPreferences.userProfileFlow.first()
            if (!profile.reminderEnabled) return@runCatching Result.success()

            val tomorrow = LocalDate.now().plusDays(1).toEpochDay()
            val daysAhead = profile.shoppingDaysAhead.coerceIn(1, 3)
            for (i in 0 until daysAhead) {
                app.container.mealPlanGenerator.generateForDate(tomorrow + i, profile, forceRegenerate = false)
            }

            val members = app.container.database.familyMemberDao().getAll()
            val household = NutritionCalculator.calculateHouseholdTarget(members, profile)
            val riceRatio = if (household.servingMultiplier > 0.0) {
                household.stapleRiceFactor / household.servingMultiplier
            } else 1.0

            val missingCount = app.container.procurementEngine.rebuildShoppingList(
                startDay = tomorrow,
                daysAhead = daysAhead,
                stapleRiceRatio = riceRatio
            )
            NotificationHelper.showTomorrowReminder(applicationContext, missingCount)

            ReminderScheduler.scheduleDaily(
                context = applicationContext,
                hour = profile.reminderHour,
                minute = profile.reminderMinute,
                enabled = profile.reminderEnabled
            )
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }
}
