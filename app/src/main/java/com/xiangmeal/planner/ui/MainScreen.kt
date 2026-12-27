package com.xiangmeal.planner.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Badge
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xiangmeal.planner.domain.HomeSummaryRules
import com.xiangmeal.planner.domain.OnboardingVisibility
import com.xiangmeal.planner.ui.screens.MealPlanScreen
import com.xiangmeal.planner.ui.screens.OnboardingScreen
import com.xiangmeal.planner.ui.screens.PantryScreen
import com.xiangmeal.planner.ui.screens.ProfileSettingsScreen
import com.xiangmeal.planner.ui.screens.RecipeCatalogScreen
import com.xiangmeal.planner.ui.screens.ShoppingScreen
import com.xiangmeal.planner.ui.viewmodel.MainViewModel

private data class BottomNavTab(val label: String, val icon: ImageVector)

@Composable
fun MainScreen(viewModel: MainViewModel) {
    val tabs = remember {
        listOf(
            BottomNavTab("食谱", Icons.Default.RestaurantMenu),
            BottomNavTab("名单", Icons.Default.MenuBook),
            BottomNavTab("采购", Icons.Default.ShoppingCart),
            BottomNavTab("库存", Icons.Default.Kitchen),
            BottomNavTab("我的", Icons.Default.Person)
        )
    }
    var currentIndex by rememberSaveable { mutableIntStateOf(0) }
    // 首页「快速录入库存」入口：跳到库存页并直接打开添加弹窗
    var pantryAddRequested by remember { mutableStateOf(false) }
    val statusMessage by viewModel.statusMessage.collectAsState()
    val shoppingItems by viewModel.shoppingItems.collectAsState()
    val pendingShoppingCount = remember(shoppingItems) {
        // 与首页面板、采购页同一口径
        HomeSummaryRules.pendingShoppingCount(shoppingItems)
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val onboardingVisibility by viewModel.onboardingVisibility.collectAsState()

    // 首启引导闸门：标记位与成员数未读出前只显示加载，避免老用户闪现引导；
    // 展示时先落「已开始」标记，中途退出下次继续；跳过/完成后标记为已完成，不再出现。
    when (onboardingVisibility) {
        OnboardingVisibility.LOADING -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }
        OnboardingVisibility.SHOW -> {
            LaunchedEffect(Unit) { viewModel.markOnboardingStarted() }
            OnboardingScreen(viewModel = viewModel)
            return
        }
        OnboardingVisibility.HIDDEN -> Unit
    }

    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column {
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    tabs.forEachIndexed { index, tab ->
                        val isShoppingWithBadge = index == 2 && pendingShoppingCount > 0
                        NavigationBarItem(
                            selected = currentIndex == index,
                            onClick = { currentIndex = index },
                            modifier = if (isShoppingWithBadge) {
                                Modifier.semantics {
                                    contentDescription = "采购，待购 $pendingShoppingCount 项"
                                }
                            } else {
                                Modifier
                            },
                            icon = {
                                if (isShoppingWithBadge) {
                                    BadgedBox(
                                        badge = {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.primary,
                                                contentColor = MaterialTheme.colorScheme.onPrimary
                                            ) {
                                                Text(
                                                    text = if (pendingShoppingCount > 99) "99+" else "$pendingShoppingCount",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontFeatureSettings = "tnum"
                                                    )
                                                )
                                            }
                                        }
                                    ) {
                                        Icon(tab.icon, contentDescription = null)
                                    }
                                } else {
                                    Icon(tab.icon, contentDescription = tab.label)
                                }
                            },
                            label = {
                                Text(
                                    text = tab.label,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (currentIndex == index) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            Crossfade(
                targetState = currentIndex,
                animationSpec = tween(durationMillis = 180),
                label = "main_tab_crossfade"
            ) { index ->
                when (index) {
                    0 -> MealPlanScreen(
                        viewModel = viewModel,
                        onOpenPantry = { currentIndex = 3 },
                        onOpenShopping = { currentIndex = 2 },
                        onQuickAddStock = {
                            pantryAddRequested = true
                            currentIndex = 3
                        }
                    )
                    1 -> RecipeCatalogScreen(viewModel)
                    2 -> ShoppingScreen(viewModel)
                    3 -> PantryScreen(
                        viewModel = viewModel,
                        openAddOnStart = pantryAddRequested,
                        onOpenAddHandled = { pantryAddRequested = false }
                    )
                    else -> ProfileSettingsScreen(viewModel)
                }
            }
        }
    }
}
