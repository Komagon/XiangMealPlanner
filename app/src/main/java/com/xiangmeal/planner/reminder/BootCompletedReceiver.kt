package com.xiangmeal.planner.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.xiangmeal.planner.XiangMealApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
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
    }
}
