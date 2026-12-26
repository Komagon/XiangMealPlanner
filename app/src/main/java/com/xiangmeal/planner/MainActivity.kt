package com.xiangmeal.planner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.xiangmeal.planner.reminder.NotificationHelper
import com.xiangmeal.planner.ui.MainScreen
import com.xiangmeal.planner.ui.theme.XiangMealTheme
import androidx.compose.foundation.isSystemInDarkTheme
import com.xiangmeal.planner.ui.viewmodel.MainViewModel
import com.xiangmeal.planner.ui.viewmodel.MainViewModelFactory

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        val app = application as XiangMealApp
        MainViewModelFactory(app.applicationContext, app.container)
    }

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 用户拒绝时仍可正常使用应用内食谱与采购清单 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ensureNotificationPermission()
        handleIntent(intent)

        setContent {
            // 跟随系统深色模式（P2-05：主题已定义 SwissDarkColors，此前硬编码 light）
            XiangMealTheme(darkTheme = isSystemInDarkTheme()) {
                MainScreen(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(NotificationHelper.EXTRA_OPEN_TOMORROW, false) == true) {
            viewModel.selectTomorrowPlan()
        }
    }

    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
