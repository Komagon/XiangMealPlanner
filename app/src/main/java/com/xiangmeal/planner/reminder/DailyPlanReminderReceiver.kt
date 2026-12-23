package com.xiangmeal.planner.reminder

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.xiangmeal.planner.XiangMealApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class DailyPlanReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) {
            val pendingResult = goAsync()
            val app = context.applicationContext as XiangMealApp
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val profile = app.container.userPreferences.userProfileFlow.first()
                    ReminderScheduler.scheduleDaily(
                        context = context,
                        hour = profile.reminderHour,
                        minute = profile.reminderMinute,
                        enabled = profile.reminderEnabled
                    )
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        // 重型排菜/清单/通知逻辑交给 WorkManager，避免 BroadcastReceiver 10s 超时
        ReminderScheduler.enqueueImmediate(context)
    }
}
