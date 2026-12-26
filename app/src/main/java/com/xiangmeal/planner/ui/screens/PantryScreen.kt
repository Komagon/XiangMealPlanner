package com.xiangmeal.planner.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.xiangmeal.planner.ui.ExpiryLabels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.domain.HomeSummaryRules
import com.xiangmeal.planner.domain.LotExpiryStatus
import com.xiangmeal.planner.domain.OnlineRecipeSearchHelper
import com.xiangmeal.planner.domain.PantryLotRules
import com.xiangmeal.planner.domain.RecipeSearchPreset
import com.xiangmeal.planner.ui.theme.SwissMetric
import com.xiangmeal.planner.ui.theme.SwissMetricStrip
import com.xiangmeal.planner.ui.theme.SwissPanel
import com.xiangmeal.planner.ui.theme.SwissSectionHeader
import com.xiangmeal.planner.ui.viewmodel.MainViewModel
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
fun PantryScreen(
    viewModel: MainViewModel,
    openAddOnStart: Boolean = false,
    onOpenAddHandled: () -> Unit = {}
) {
    val pantryItems by viewModel.pantryItems.collectAsState()
    val allIngredients by viewModel.allIngredients.collectAsState()
    val unmatchedPantryNames by viewModel.unmatchedPantryNames.collectAsState()
    val dailyPlanState by viewModel.dailyPlanState.collectAsState()

    var showAddDialog by remember { mutableStateOf(false) }
    var showCleanDialog by remember { mutableStateOf(false) }
    var showOnlineSearchDialog by remember { mutableStateOf(false) }
    var onlineSearchPrefill by remember { mutableStateOf("") }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    val today = remember { LocalDate.now().toEpochDay() }
    // 临期/今天到期/已过期的口径统一在 [HomeSummaryRules]，与首页「今日任务」共用同一套判定
    val homeSummary = remember(pantryItems, today) {
        HomeSummaryRules.summarize(pantryItems, emptyList(), today)
    }
    val expiredCount = homeSummary.expiredCount
    val expiresTodayCount = homeSummary.expiresTodayCount
    val expiringSoonCount = homeSummary.expiringSoonCount

    // 从首页「快速录入库存」跳转过来时，直接打开添加弹窗
    LaunchedEffect(openAddOnStart) {
        if (openAddOnStart) {
            showAddDialog = true
            onOpenAddHandled()
        }
    }

    // 列表变化时剔除已不存在的勾选 ID
    LaunchedEffect(pantryItems) {
        val validIds = pantryItems.map { it.lot.id }.toSet()
        selectedIds = selectedIds.intersect(validIds)
        if (pantryItems.isEmpty()) {
            selectionMode = false
        }
    }

    val allSelected = remember(pantryItems, selectedIds) {
        pantryItems.isNotEmpty() && selectedIds.size == pantryItems.size
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "冰箱与库存",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "管理现有食材并按库存一键调整排菜",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = { showAddDialog = true },
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("添加", maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            SwissMetricStrip(
                metrics = listOf(
                    SwissMetric(value = "${pantryItems.size}", label = "库存批次"),
                    SwissMetric(
                        value = "$expiringSoonCount",
                        label = "临期/过期",
                        accent = expiringSoonCount > 0
                    ),
                    SwissMetric(
                        value = "$expiresTodayCount",
                        label = ExpiryLabels.EXPIRES_TODAY_METRIC,
                        accent = expiresTodayCount > 0
                    ),
                    SwissMetric(
                        value = "${unmatchedPantryNames.size}",
                        label = "待匹配",
                        accent = unmatchedPantryNames.isNotEmpty()
                    )
                )
            )

            Spacer(modifier = Modifier.height(10.dp))
            val aiLoading by viewModel.aiLoading.collectAsState()
            val aiDrafts by viewModel.aiPantryDraftCommands.collectAsState()
            AiPantryAssistantCard(
                aiLoading = aiLoading,
                draftCommands = aiDrafts,
                onParse = { text -> viewModel.parsePantryWithAi(text) },
                onApply = { viewModel.applyAiPantryCommands() },
                onClearDrafts = { viewModel.clearAiPantryDrafts() }
            )
            Spacer(modifier = Modifier.height(10.dp))
            // 按现有食材调整食谱 & 联网搜菜谱
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { viewModel.adjustMealPlanFromPantry() },
                    enabled = pantryItems.isNotEmpty(),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("按库存调食谱", maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        onlineSearchPrefill = unmatchedPantryNames.joinToString(" ").ifBlank {
                            pantryItems.take(3).joinToString(" ") { it.ingredient.name }
                        }
                        showOnlineSearchDialog = true
                    },
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("联网搜菜谱", maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = selectionMode,
                    onClick = {
                        selectionMode = !selectionMode
                        if (!selectionMode) selectedIds = emptySet()
                    },
                    enabled = pantryItems.isNotEmpty(),
                    shape = RoundedCornerShape(4.dp),
                    label = { Text(if (selectionMode) "退出选择" else "单选/多选") }
                )
                if (selectionMode) {
                    OutlinedButton(
                        onClick = {
                            selectedIds = if (allSelected) {
                                emptySet()
                            } else {
                                pantryItems.map { it.lot.id }.toSet()
                            }
                        },
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(if (allSelected) " 取消全选" else " 全选")
                    }
                    Button(
                        onClick = {
                            viewModel.deletePantryLots(selectedIds)
                            selectedIds = emptySet()
                            selectionMode = false
                        },
                        enabled = selectedIds.isNotEmpty(),
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text("删除(${selectedIds.size})")
                    }
                } else {
                    OutlinedButton(
                        onClick = { showCleanDialog = true },
                        enabled = pantryItems.isNotEmpty(),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(if (expiredCount > 0) " 一键清理($expiredCount)" else " 一键清理")
                    }
                }
            }
        }

        item {
            AnimatedVisibility(
                visible = unmatchedPantryNames.isNotEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                SwissPanel(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    borderColor = MaterialTheme.colorScheme.primary
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "本地菜谱库暂无以下食材的匹配菜谱",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = unmatchedPantryNames.joinToString("、"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onlineSearchPrefill = unmatchedPantryNames.joinToString(" ")
                                    showOnlineSearchDialog = true
                                },
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(" 联网搜索并录入")
                            }
                            TextButton(onClick = { viewModel.clearUnmatchedPantryNames() }) {
                                Text("忽略")
                            }
                        }
                    }
                }
            }
        }

        item {
            SwissSectionHeader(
                title = "当前库存清单",
                trailing = if (pantryItems.isEmpty()) "空" else "${pantryItems.size} 项",
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (pantryItems.isEmpty()) {
            item {
                SwissPanel {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Kitchen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "当前库存为空",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "从食材库选择或自定义新食材，也可以在采购清单勾选已购买后一键入库。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Button(
                            onClick = { showAddDialog = true },
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("添加现有食材")
                        }
                    }
                }
            }
        } else {
            items(pantryItems, key = { it.lot.id }) { row ->
                val itemId = row.lot.id
                val isSelected = itemId in selectedIds
                val daysLeft = row.lot.expireAtEpochDay - today
                val expiryStatus = PantryLotRules.expiryStatus(row.lot, today)
                val expireText = ExpiryLabels.lotLabel(expiryStatus, daysLeft)
                // 临期/过期提醒与首页「今日任务」、库存页指标同一口径（临期只算仍有剩余的批次）
                val expireWarning = HomeSummaryRules.isExpiringSoon(row.lot, today) || expiryStatus == LotExpiryStatus.EXPIRED
                val expiresToday = ExpiryLabels.isUrgent(expiryStatus)

                SwissPanel(
                    containerColor = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    borderColor = when {
                        isSelected -> MaterialTheme.colorScheme.primary
                        expiresToday -> MaterialTheme.colorScheme.error
                        expireWarning -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.outline
                    },
                    modifier = Modifier.clickable(enabled = selectionMode) {
                        selectedIds = if (isSelected) selectedIds - itemId else selectedIds + itemId
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selectionMode) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { checked ->
                                    selectedIds = if (checked) selectedIds + itemId else selectedIds - itemId
                                }
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = row.ingredient.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${row.lot.gramsAvailable.roundToInt()}${row.ingredient.unitLabel}",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (expireWarning) {
                                    Icon(
                                        imageVector = Icons.Default.WarningAmber,
                                        contentDescription = if (expiresToday) "今天到期提醒" else "临期或过期提醒",
                                        tint = if (expiresToday) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Text(
                                    text = "${row.ingredient.category} · ${row.ingredient.storageType} · $expireText",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = if (expireWarning) FontWeight.Medium else FontWeight.Normal
                                    ),
                                    color = when {
                                        expiresToday -> MaterialTheme.colorScheme.error
                                        expireWarning -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.secondary
                                    }
                                )
                            }
                            if (expiresToday) {
                                Text(
                                    text = ExpiryLabels.EXPIRES_TODAY_HINT,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        if (!selectionMode) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.addPantryLotGrams(row.lot.id, 100.0)
                                },
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text("+100")
                            }
                            IconButton(onClick = { viewModel.deletePantryLot(itemId) }) {
                                Icon(Icons.Default.Delete, contentDescription = "移除库存")
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    if (showCleanDialog) {
        AlertDialog(
            onDismissRequest = { showCleanDialog = false },
            title = { Text("一键清理库存") },
            text = {
                Text(
                    if (expiredCount > 0) {
                        "检测到 $expiredCount 项已过期/今日到期食材。你可以仅清理过期项，或清空全部 ${pantryItems.size} 项库存（清理后会自动重算采购清单）。"
                    } else {
                        "当前没有已过期食材。如需重新盘点冰箱，可选择清空全部 ${pantryItems.size} 项库存（清理后会自动重算采购清单）。"
                    }
                )
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (expiredCount > 0) {
                        Button(
                            onClick = {
                                viewModel.clearExpiredPantryItems()
                                showCleanDialog = false
                            },
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("仅清理过期项 ($expiredCount)")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.clearAllPantryItems()
                            showCleanDialog = false
                        },
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("清空全部库存 (${pantryItems.size})")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showCleanDialog = false }) { Text("取消") }
            }
        )
    }

    if (showAddDialog) {
        AddPantryDialog(
            ingredients = allIngredients,
            onDismiss = { showAddDialog = false },
            onConfirmExisting = { ingredient, grams ->
                viewModel.addPantryLot(ingredient.id, grams, ingredient.shelfLifeDays)
                showAddDialog = false
            },
            onConfirmCustom = { name, category, unitLabel, grams, shelfLifeDays, storageType ->
                viewModel.addCustomIngredientToPantry(
                    name = name,
                    category = category,
                    unitLabel = unitLabel,
                    grams = grams,
                    shelfLifeDays = shelfLifeDays,
                    storageType = storageType
                )
                showAddDialog = false
            }
        )
    }

    if (showOnlineSearchDialog) {
        OnlineRecipeSearchDialog(
            initialQuery = onlineSearchPrefill,
            planTabLabel = dailyPlanState.selectedTab.label,
            pantryIngredients = pantryItems.map { it.ingredient }.distinct(),
            onDismiss = { showOnlineSearchDialog = false },
            onSaveRecipe = { name, cuisine, mealType, dishRole, cookMinutes, steps, linkedIds, assignToPlan ->
                viewModel.saveCustomRecipeFromOnline(
                    name = name,
                    cuisine = cuisine,
                    mealType = mealType,
                    dishRole = dishRole,
                    cookMinutes = cookMinutes,
                    steps = steps,
                    linkedIngredientIds = linkedIds,
                    assignToCurrentPlan = assignToPlan
                )
                showOnlineSearchDialog = false
            }
        )
    }
}

@Composable
internal fun AddPantryDialog(
    ingredients: List<IngredientEntity>,
    onDismiss: () -> Unit,
    onConfirmExisting: (IngredientEntity, Double) -> Unit,
    onConfirmCustom: (
        name: String,
        category: String,
        unitLabel: String,
        grams: Double,
        shelfLifeDays: Int,
        storageType: String
    ) -> Unit
) {
    var customMode by remember { mutableStateOf(false) }

    // 现有食材库模式状态
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<IngredientEntity?>(ingredients.firstOrNull()) }
    var gramsText by remember { mutableStateOf("250") }

    // 自定义新食材模式状态
    var customName by remember { mutableStateOf("") }
    var customCategory by remember { mutableStateOf("蔬菜") }
    var customUnit by remember { mutableStateOf("克") }
    var customGramsText by remember { mutableStateOf("300") }
    var customShelfDaysText by remember { mutableStateOf("5") }
    var customStorage by remember { mutableStateOf("冷藏") }

    val categories = listOf("蔬菜", "肉禽", "水产", "蛋豆", "菌菇", "干货", "调味", "水果")
    val units = listOf("克", "个", "根", "盒", "袋", "毫升")
    val storages = listOf("冷藏", "冷冻", "常温")

    val filtered = remember(ingredients, query) {
        val trimmed = query.trim()
        ingredients.filter { trimmed.isEmpty() || it.name.contains(trimmed) }.take(8)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加/更新库存食材") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !customMode,
                        onClick = { customMode = false },
                        shape = RoundedCornerShape(4.dp),
                        label = { Text("从库中选择") }
                    )
                    FilterChip(
                        selected = customMode,
                        onClick = { customMode = true },
                        shape = RoundedCornerShape(4.dp),
                        label = { Text("自定义新食材") }
                    )
                }

                if (!customMode) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("搜索食材（如：青椒、鸡蛋、瘦肉）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        filtered.forEach { ing ->
                            val isSelected = selected?.id == ing.id
                            TextButton(
                                onClick = { selected = ing },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Text(
                                        text = "${ing.name}（${ing.category}）",
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = gramsText,
                        onValueChange = { gramsText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("现有数量（${selected?.unitLabel ?: "克"}）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("新食材名称（如：口蘑、腊鸭、板栗）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("分类", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        categories.forEach { cat ->
                            FilterChip(
                                selected = customCategory == cat,
                                onClick = { customCategory = cat },
                                shape = RoundedCornerShape(4.dp),
                                label = { Text(cat) }
                            )
                        }
                    }
                    Text("单位", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        units.forEach { u ->
                            FilterChip(
                                selected = customUnit == u,
                                onClick = { customUnit = u },
                                shape = RoundedCornerShape(4.dp),
                                label = { Text(u) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customGramsText,
                            onValueChange = { customGramsText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("数量（$customUnit）") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = customShelfDaysText,
                            onValueChange = { customShelfDaysText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("保鲜天数") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text("保存方式", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        storages.forEach { st ->
                            FilterChip(
                                selected = customStorage == st,
                                onClick = { customStorage = st },
                                shape = RoundedCornerShape(4.dp),
                                label = { Text(st) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!customMode) {
                        val ing = selected ?: return@Button
                        val grams = gramsText.toDoubleOrNull() ?: 0.0
                        onConfirmExisting(ing, grams)
                    } else {
                        val name = customName.trim()
                        val grams = customGramsText.toDoubleOrNull() ?: 0.0
                        val shelfDays = (customShelfDaysText.toIntOrNull() ?: 5).coerceIn(1, 365)
                        if (name.isNotEmpty() && grams > 0.0) {
                            onConfirmCustom(name, customCategory, customUnit, grams, shelfDays, customStorage)
                        }
                    }
                },
                enabled = if (!customMode) {
                    selected != null && (gramsText.toDoubleOrNull() ?: 0.0) > 0.0
                } else {
                    customName.isNotBlank() && (customGramsText.toDoubleOrNull() ?: 0.0) > 0.0
                },
                shape = RoundedCornerShape(4.dp)
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun OnlineRecipeSearchDialog(
    initialQuery: String,
    planTabLabel: String,
    pantryIngredients: List<IngredientEntity>,
    onDismiss: () -> Unit,
    onSaveRecipe: (
        name: String,
        cuisine: String,
        mealType: String,
        dishRole: String,
        cookMinutes: Int,
        steps: String,
        linkedIngredientIds: List<Long>,
        assignToPlan: Boolean
    ) -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf(initialQuery) }

    // 录入搜到的菜谱到本地库
    var recipeName by remember { mutableStateOf("") }
    var cuisine by remember { mutableStateOf("家常") }
    var mealType by remember { mutableStateOf("LUNCH") }
    var dishRole by remember { mutableStateOf("MEAT") }
    var cookMinutesText by remember { mutableStateOf("20") }
    var steps by remember { mutableStateOf("") }
    var assignToPlan by remember { mutableStateOf(true) }

    val cuisines = listOf("家常", "湘菜", "川菜", "粤菜", "鲁菜", "苏菜", "浙菜", "闽菜", "徽菜")
    val mealOptions = listOf("LUNCH" to "午餐", "DINNER" to "晚餐", "BREAKFAST" to "早餐")
    val roleOptions = listOf("MEAT" to "荤菜", "VEG" to "素菜", "SOUP" to "汤品", "MAIN" to "主食")

    val defaultLinkedIds = remember(searchQuery, pantryIngredients) {
        val tokens = searchQuery.split(" ", "、", ",", "，").map { it.trim() }.filter { it.isNotEmpty() }
        val matched = pantryIngredients.filter { ing -> tokens.any { tok -> ing.name.contains(tok) || tok.contains(ing.name) } }
        matched.map { it.id }
    }
    var selectedIngredientIds by remember { mutableStateOf(defaultLinkedIds.toSet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("联网搜索并录入菜谱") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "输入现有食材名，一键调用系统联网搜索获取做法：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("食材关键词（空格分隔）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RecipeSearchPreset.entries.forEach { preset ->
                        OutlinedButton(
                            onClick = {
                                OnlineRecipeSearchHelper.openWebSearch(context, searchQuery, preset)
                            },
                            enabled = searchQuery.isNotBlank(),
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(preset.label)
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = "找到心仪做法后，可保存到本地菜谱库：",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = recipeName,
                    onValueChange = { recipeName = it },
                    label = { Text("菜谱名称（如：口蘑炒鸡蛋）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    cuisines.forEach { c ->
                        FilterChip(
                            selected = cuisine == c,
                            onClick = { cuisine = c },
                            shape = RoundedCornerShape(4.dp),
                            label = { Text(c) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    mealOptions.forEach { (key, label) ->
                        FilterChip(
                            selected = mealType == key,
                            onClick = { mealType = key },
                            shape = RoundedCornerShape(4.dp),
                            label = { Text(label) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    roleOptions.forEach { (key, label) ->
                        FilterChip(
                            selected = dishRole == key,
                            onClick = { dishRole = key },
                            shape = RoundedCornerShape(4.dp),
                            label = { Text(label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = cookMinutesText,
                    onValueChange = { cookMinutesText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("预计耗时（分钟）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = steps,
                    onValueChange = { steps = it },
                    label = { Text("简要做法（可选，粘贴或简写）") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                if (pantryIngredients.isNotEmpty()) {
                    Text("关联库存食材（用于自动匹配与抵扣）：", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        pantryIngredients.forEach { ing ->
                            val checked = ing.id in selectedIngredientIds
                            FilterChip(
                                selected = checked,
                                onClick = {
                                    selectedIngredientIds = if (checked) {
                                        selectedIngredientIds - ing.id
                                    } else {
                                        selectedIngredientIds + ing.id
                                    }
                                },
                                shape = RoundedCornerShape(4.dp),
                                label = { Text(ing.name) }
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { assignToPlan = !assignToPlan }
                ) {
                    Checkbox(checked = assignToPlan, onCheckedChange = { assignToPlan = it })
                    Text("同时加入「$planTabLabel」", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val mins = (cookMinutesText.toIntOrNull() ?: 20).coerceIn(1, 240)
                    onSaveRecipe(
                        recipeName.trim(),
                        cuisine,
                        mealType,
                        dishRole,
                        mins,
                        steps.trim(),
                        selectedIngredientIds.toList(),
                        assignToPlan
                    )
                },
                enabled = recipeName.isNotBlank(),
                shape = RoundedCornerShape(4.dp)
            ) {
                Text("保存到本地库")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}
