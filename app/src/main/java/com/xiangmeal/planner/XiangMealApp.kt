package com.xiangmeal.planner

import android.app.Application
import com.xiangmeal.planner.data.local.SeedDataLoader
import com.xiangmeal.planner.di.AppContainer
import com.xiangmeal.planner.domain.NutritionCalculator
import com.xiangmeal.planner.reminder.NotificationHelper
import com.xiangmeal.planner.reminder.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

class XiangMealApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannel(this)

        appScope.launch {
            SeedDataLoader.populateIfNeeded(this@XiangMealApp, container.database, container.userPreferences)
            val profile = container.userPreferences.userProfileFlow.first()
            val today = LocalDate.now().toEpochDay()
            val daysAhead = profile.shoppingDaysAhead.coerceIn(1, 3)
            container.mealPlanGenerator.generateForDate(today, profile)
            for (i in 1..daysAhead) {
                container.mealPlanGenerator.generateForDate(today + i, profile)
            }
            val members = container.database.familyMemberDao().getAll()
            val household = NutritionCalculator.calculateHouseholdTarget(members, profile)
            val riceRatio = if (household.servingMultiplier > 0.0) {
                household.stapleRiceFactor / household.servingMultiplier
            } else 1.0
            container.procurementEngine.rebuildShoppingList(
                startDay = today + 1,
                daysAhead = daysAhead,
                stapleRiceRatio = riceRatio
            )
            ReminderScheduler.scheduleDaily(
                context = this@XiangMealApp,
                hour = profile.reminderHour,
                minute = profile.reminderMinute,
                enabled = profile.reminderEnabled
            )
        }
    }
}
