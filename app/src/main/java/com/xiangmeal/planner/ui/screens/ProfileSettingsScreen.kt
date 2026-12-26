package com.xiangmeal.planner.ui.screens

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.xiangmeal.planner.data.backup.BackupRepository
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.preferences.ActivityLevel
import com.xiangmeal.planner.data.preferences.FitnessGoal
import com.xiangmeal.planner.data.preferences.Gender
import com.xiangmeal.planner.domain.NutritionCalculator
import com.xiangmeal.planner.domain.ThemeMode
import com.xiangmeal.planner.data.local.entity.PregnancyStage
import com.xiangmeal.planner.domain.SPECIAL_NEED_OPTIONS
import com.xiangmeal.planner.ui.theme.SwissMetric
import com.xiangmeal.planner.ui.theme.SwissMetricStrip
import com.xiangmeal.planner.ui.theme.SwissPanel
import com.xiangmeal.planner.ui.theme.SwissSectionHeader
import com.xiangmeal.planner.ui.viewmodel.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val COMMON_AVOID_OPTIONS = listOf(
    "香菜", "芹菜", "蒜", "海鲜", "虾", "花生", "牛肉", "羊肉", "腊肉", "茄子", "酸菜"
)

private val FLAVOR_PREF_OPTIONS = listOf(
    "清淡鲜香", "酸辣开胃", "家常下饭", "酸甜鲜嫩", "温润暖胃", "清爽低卡", "咸甜下饭", "素食鲜香"
)

private val CUISINE_PREF_OPTIONS = listOf(
    "湘菜", "川菜", "粤菜", "鲁菜", "苏菜", "浙菜", "闽菜", "徽菜",
    "东北菜", "西北菜", "京津菜", "云贵菜", "素食家常", "轻食健康", "营养家常", "自创私房"
)

@Composable
fun ProfileSettingsScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val members by viewModel.familyMembers.collectAsState()
    val savedProfile by viewModel.userProfile.collectAsState()
    val household = NutritionCalculator.calculateHouseholdTarget(members, savedProfile)

    val appVersionInfo = remember(context) {
        runCatching {
            val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkg.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkg.versionCode.toLong()
            }
            "v${pkg.versionName ?: "1.0.0"} (Build $code)"
        }.getOrDefault("v1.0.0 (Build 1)")
    }

    var editingMember by remember { mutableStateOf<FamilyMemberEntity?>(null) }
    var showMemberDialog by remember { mutableStateOf(false) }

    // 个性化饮食偏好状态
    var avoidText by remember { mutableStateOf(savedProfile.avoidIngredients) }
    var selectedFlavors by remember {
        mutableStateOf(
            savedProfile.flavorPreferences.split(",", "，", "、", " ")
                .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        )
    }
    var selectedCuisines by remember {
        mutableStateOf(
            savedProfile.preferredCuisines.split(",", "，", "、", " ")
                .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        )
    }

    var reminderEnabled by remember { mutableStateOf(savedProfile.reminderEnabled) }
    var reminderHourText by remember { mutableStateOf(savedProfile.reminderHour.toString()) }
    var reminderMinuteText by remember { mutableStateOf(savedProfile.reminderMinute.toString()) }

    var showResetDialog by remember { mutableStateOf(false) }
    var showGuideDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showCopyrightDialog by remember { mutableStateOf(false) }

    // P0 备份与恢复：SAF 文件选择器，不申请存储权限
    val backupBusy by viewModel.backupBusy.collectAsState()
    val pendingBackupImport by viewModel.pendingBackupImport.collectAsState()
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) viewModel.exportBackup(uri) }
    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.prepareBackupImport(uri) }

    LaunchedEffect(savedProfile) {
        avoidText = savedProfile.avoidIngredients
        selectedFlavors = savedProfile.flavorPreferences.split(",", "，", "、", " ")
            .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        selectedCuisines = savedProfile.preferredCuisines.split(",", "，", "、", " ")
            .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        reminderEnabled = savedProfile.reminderEnabled
        reminderHourText = savedProfile.reminderHour.toString()
        reminderMinuteText = savedProfile.reminderMinute.toString()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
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
                        text = "个性化设置与成员",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "管理就餐人数、忌口偏好、提醒及应用信息",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = {
                        editingMember = null
                        showMemberDialog = true
                    },
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("添加人", maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            SwissMetricStrip(
                metrics = listOf(
                    SwissMetric(value = "${household.activeMemberCount}", label = "就餐人数"),
                    SwissMetric(
                        value = NutritionCalculator.formatFactor(household.servingMultiplier),
                        label = "智能份量系数",
                        accent = true
                    ),
                    SwissMetric(
                        value = "${household.totalTarget.caloriesKcal.roundToInt()}",
                        label = "日需总千卡"
                    )
                )
            )
        }

        item {
            val spiceText = listOf("清淡", "微辣", "中辣", "重辣")[household.effectiveSpiceLevel.coerceIn(0, 3)]
            SwissPanel(containerColor = MaterialTheme.colorScheme.surfaceVariant) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "全员辣度上限：$spiceText  ·  蛋白 ${household.totalTarget.proteinGrams.roundToInt()}g  ·  碳水 ${household.totalTarget.carbsGrams.roundToInt()}g  ·  脂肪 ${household.totalTarget.fatGrams.roundToInt()}g",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (household.specialNeedSummary.isNotEmpty()) {
                        Text(
                            text = "特殊需求兼顾：${household.specialNeedSummary.joinToString("、")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        item {
            SwissSectionHeader(
                title = "就餐成员档案",
                trailing = "${members.size} 位成员"
            )
        }

        items(members, key = { it.id }) { member ->
            val mTarget = NutritionCalculator.calculateTargetForMember(member)
            val mFactor = NutritionCalculator.estimateMemberPortionFactor(member)
            val spiceName = listOf("清淡", "微辣", "中辣", "重辣")[member.maxSpiceLevel.coerceIn(0, 3)]
            val genderName = if (member.gender == Gender.FEMALE.name) "女" else "男"
            val goalName = runCatching { FitnessGoal.valueOf(member.fitnessGoal).label }.getOrDefault("均衡维持")

            SwissPanel(
                modifier = Modifier.graphicsLayer { alpha = if (member.isActive) 1f else 0.78f },
                containerColor = if (member.isActive) {
                    MaterialTheme.colorScheme.surface
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                borderColor = if (member.isActive) {
                    MaterialTheme.colorScheme.outline
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                }
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = member.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = (if (member.isActive) member.specialNeed else "已暂停") +
                                        if (member.pregnancyStage.isNotBlank()) "（${member.pregnancyStage}）" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = if (member.isActive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Text(
                                text = "$genderName · ${member.age}岁 · ${member.heightCm.roundToInt()}cm · ${member.weightKg.roundToInt()}kg · $goalName",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = member.isActive,
                            onCheckedChange = { checked -> viewModel.toggleFamilyMemberActive(member, checked) }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${mTarget.caloriesKcal.roundToInt()} kcal · 份量系数 ${NutritionCalculator.formatFactor(mFactor)} · 辣度≤$spiceName" +
                                if (member.limitCuredMeat) " · 控钠" else "",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                editingMember = member
                                showMemberDialog = true
                            }
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = "编辑成员")
                        }
                        if (members.size > 1) {
                            IconButton(onClick = { viewModel.deleteFamilyMember(member) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除成员")
                            }
                        }
                    }
                    // 计算依据与未核实之处原样展示，避免把经验规则当成精确结论
                    if (mTarget.basisNote.isNotBlank()) {
                        Text(
                            text = "计算依据：${mTarget.basisNote}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 个性化饮食偏好模块（忌口、口味爱好、菜系选择）
        item {
            SwissSectionHeader(
                title = "个性化饮食偏好",
                trailing = "忌口与菜系"
            )
            Spacer(modifier = Modifier.height(8.dp))
            SwissPanel {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "排菜时会自动避开忌口食材，并优先推荐符合口味与菜系偏好的菜谱",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = avoidText,
                        onValueChange = { avoidText = it },
                        label = { Text("忌口 / 不吃食材（逗号分隔，如：香菜,海鲜）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        COMMON_AVOID_OPTIONS.forEach { itemName ->
                            val currentTokens = avoidText.split(",", "，", "、", " ")
                                .map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
                            val selected = itemName in currentTokens
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    if (selected) {
                                        currentTokens.removeAll { it == itemName }
                                    } else {
                                        currentTokens.add(itemName)
                                    }
                                    avoidText = currentTokens.joinToString(",")
                                },
                                shape = RoundedCornerShape(4.dp),
                                label = { Text(itemName) }
                            )
                        }
                    }

                    Text("口味爱好（可多选）", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FLAVOR_PREF_OPTIONS.forEach { flavor ->
                            val isSelected = flavor in selectedFlavors
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedFlavors = if (isSelected) selectedFlavors - flavor else selectedFlavors + flavor
                                },
                                shape = RoundedCornerShape(4.dp),
                                label = { Text(flavor) }
                            )
                        }
                    }

                    Text(
                        text = if (selectedCuisines.isEmpty()) "偏好菜系（未选择则全菜系均衡推荐）" else "偏好菜系（已选 ${selectedCuisines.size} 个）",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CUISINE_PREF_OPTIONS.forEach { cuisine ->
                            val isSelected = cuisine in selectedCuisines
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedCuisines = if (isSelected) selectedCuisines - cuisine else selectedCuisines + cuisine
                                },
                                shape = RoundedCornerShape(4.dp),
                                label = { Text(cuisine) }
                            )
                        }
                    }

                    Button(
                        onClick = {
                            viewModel.savePersonalPreferences(
                                avoidIngredients = avoidText,
                                flavorPreferences = selectedFlavors.joinToString(","),
                                preferredCuisines = selectedCuisines.joinToString(","),
                                regenerateCurrent = true
                            )
                        },
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("保存偏好并重新排菜")
                    }
                }
            }
        }

        // AI 大模型接口配置（OpenAI 兼容 & 本地 Ollama）
        item {
            val aiLoading by viewModel.aiLoading.collectAsState()
            AiSettingsCard(
                savedProfile = savedProfile,
                aiLoading = aiLoading,
                onSave = { enabled, provider, baseUrl, apiKey, model ->
                    viewModel.saveAiSettings(enabled, provider, baseUrl, apiKey, model)
                },
                onSaveAndTest = { enabled, provider, baseUrl, apiKey, model ->
                    viewModel.saveAndTestAiConnection(enabled, provider, baseUrl, apiKey, model)
                }
            )
        }

        // 提前一天提醒设置
        // 外观：默认跟随系统，也可手动指定浅色 / 深色（阶段 C 收尾）
        item {
            SwissSectionHeader(
                title = "外观",
                trailing = savedProfile.themeMode.label
            )
            Spacer(modifier = Modifier.height(8.dp))
            SwissPanel {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "默认跟随系统深浅色；也可以固定为浅色或深色，选择后立即生效并记住。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = savedProfile.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                shape = RoundedCornerShape(4.dp),
                                label = { Text(mode.label, maxLines = 1) }
                            )
                        }
                    }
                }
            }
        }

        item {
            val parsedHour = reminderHourText.toIntOrNull()
            val parsedMinute = reminderMinuteText.toIntOrNull()
            val hourError = if (reminderHourText.isBlank() || parsedHour == null || parsedHour !in 0..23) {
                "请输入 0–23"
            } else null
            val minuteError = if (reminderMinuteText.isBlank() || parsedMinute == null || parsedMinute !in 0..59) {
                "请输入 0–59"
            } else null
            val reminderFormValid = hourError == null && minuteError == null

            SwissSectionHeader(
                title = "备菜提醒",
                trailing = if (reminderEnabled) "已开启" else "已关闭"
            )
            Spacer(modifier = Modifier.height(8.dp))
            SwissPanel {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("提前一天提醒", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Switch(checked = reminderEnabled, onCheckedChange = { reminderEnabled = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = reminderHourText,
                            onValueChange = { reminderHourText = it.filter(Char::isDigit).take(2) },
                            label = { Text("小时 (0-23)") },
                            isError = hourError != null,
                            supportingText = hourError?.let { msg ->
                                { Text(msg, color = MaterialTheme.colorScheme.error) }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = reminderMinuteText,
                            onValueChange = { reminderMinuteText = it.filter(Char::isDigit).take(2) },
                            label = { Text("分钟 (0-59)") },
                            isError = minuteError != null,
                            supportingText = minuteError?.let { msg ->
                                { Text(msg, color = MaterialTheme.colorScheme.error) }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Text(
                        text = "提示：国产安卓手机建议开启自启动与无限制省电，避免定时提醒被延迟。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            if (reminderFormValid) {
                                viewModel.saveReminderSettings(
                                    enabled = reminderEnabled,
                                    hour = parsedHour!!,
                                    minute = parsedMinute!!
                                )
                            }
                        },
                        enabled = reminderFormValid,
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("保存提醒设置", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { viewModel.sendTestReminder() },
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("立即发送一条测试提醒", maxLines = 1)
                    }
                }
            }
        }


        // P0 备份与恢复（换机/重装不丢家庭数据；备份不含 AI API Key）
        item {
            SwissSectionHeader(
                title = "备份与恢复",
                trailing = if (backupBusy) "处理中…" else "本地文件"
            )
            Spacer(modifier = Modifier.height(8.dp))
            SwissPanel {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    SettingsActionRow(
                        icon = Icons.Default.Backup,
                        title = "导出备份",
                        subtitle = "成员、库存、菜单、私房菜与设置存为一个 JSON 文件（不含 AI API Key）",
                        onClick = {
                            if (!backupBusy) {
                                exportBackupLauncher.launch(BackupRepository.suggestedFileName())
                            }
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsActionRow(
                        icon = Icons.Default.Restore,
                        title = "从备份恢复",
                        subtitle = "选择备份文件，校验通过后确认摘要再整包覆盖当前数据",
                        onClick = {
                            if (!backupBusy) {
                                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            }
                        }
                    )
                }
            }
        }

        // 设置初始化 + 关于膳时记（快速上手指南、版本号、版本更新、版权声明）
        item {
            SwissSectionHeader(
                title = "系统与帮助",
                trailing = appVersionInfo
            )
            Spacer(modifier = Modifier.height(8.dp))
            SwissPanel {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    SettingsActionRow(
                        icon = Icons.Default.HelpOutline,
                        title = "快速上手指南",
                        subtitle = "5 步了解如何建档案、调食谱、管库存与买菜",
                        onClick = { showGuideDialog = true }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsActionRow(
                        icon = Icons.Default.RestartAlt,
                        title = "设置初始化",
                        subtitle = "恢复忌口、口味、菜系、搭配及提醒为默认值",
                        onClick = { showResetDialog = true }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsActionRow(
                        icon = Icons.Default.SystemUpdate,
                        title = "版本号与版本更新",
                        subtitle = "当前版本 $appVersionInfo · 点击查看更新说明",
                        onClick = { showUpdateDialog = true }
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    SettingsActionRow(
                        icon = Icons.Default.Info,
                        title = "版权声明与数据说明",
                        subtitle = "© 2026 膳时记 · 离线本地存储",
                        onClick = { showCopyrightDialog = true }
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showMemberDialog) {
        FamilyMemberEditorDialog(
            initial = editingMember,
            onDismiss = { showMemberDialog = false },
            onSave = { member ->
                viewModel.saveFamilyMember(member)
                showMemberDialog = false
            }
        )
    }


    pendingBackupImport?.let { pending ->
        val summary = pending.summary
        val exportedAtText = remember(summary.exportedAtEpochMillis) {
            if (summary.exportedAtEpochMillis > 0) {
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                    .format(Date(summary.exportedAtEpochMillis))
            } else {
                "未知时间"
            }
        }
        AlertDialog(
            onDismissRequest = { viewModel.cancelBackupImport() },
            title = { Text("确认从备份恢复？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("备份导出时间：$exportedAtText" +
                        if (summary.appVersionName.isNotBlank()) "（App v${summary.appVersionName}）" else "")
                    Text(
                        "含 ${summary.familyMemberCount} 位成员、${summary.pantryLotCount} 个库存批次、" +
                            "${summary.customRecipeCount} 道私房菜、${summary.mealPlanCount} 天菜单记录。"
                    )
                    Text(
                        "恢复将覆盖当前全部家庭数据（成员、库存、菜单、采购、私房菜与设置），" +
                            "种子菜谱不受影响，本机 AI API Key 保留不动。此操作不可撤销。",
                        color = MaterialTheme.colorScheme.error
                    )
                    OutlinedButton(
                        onClick = { exportBackupLauncher.launch(BackupRepository.suggestedFileName()) },
                        enabled = !backupBusy,
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("先导出当前数据留底（可选）")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmBackupImport() },
                    enabled = !backupBusy,
                    shape = RoundedCornerShape(4.dp)
                ) { Text("确认覆盖恢复") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelBackupImport() }) { Text("取消") }
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("确认恢复默认设置？") },
            text = {
                Text("将重置忌口、口味爱好、偏好菜系、默认午/晚餐搭配与提醒时间（19:00），并重新生成当前食谱。你的自创菜谱、冰箱库存与 AI 接口配置不会被删除。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.resetAllSettings()
                        showResetDialog = false
                    },
                    shape = RoundedCornerShape(4.dp)
                ) { Text("确认初始化") }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("取消") }
            }
        )
    }

    if (showGuideDialog) {
        AlertDialog(
            onDismissRequest = { showGuideDialog = false },
            title = { Text("膳时记 · 5 步快速上手") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("1. 【我的】添加就餐成员与健康需求，设置忌口、口味及偏好菜系。")
                    Text("2. 【库存】录入家里现有食材；可点击「按库存调食谱」，库里没有的菜可一键「联网搜索并录入」。")
                    Text("3. 【食谱】切换今日/明日，查看节气与智能菜量推荐，支持随机换、自选菜谱、锁定与分享。")
                    Text("4. 【采购】按未来 1/2/3 天自动算差额、扣库存，支持分享代买和已购一键入库。")
                    Text("5. 【名单】按早/中/晚浏览全部 154 道菜谱，并可自主新增自创或未收录的菜式。")
                }
            },
            confirmButton = {
                Button(
                    onClick = { showGuideDialog = false },
                    shape = RoundedCornerShape(4.dp)
                ) { Text("知道了") }
            }
        )
    }

    if (showUpdateDialog) {
        AlertDialog(
            onDismissRequest = { showUpdateDialog = false },
            title = { Text("版本信息与更新") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("当前版本：$appVersionInfo", fontWeight = FontWeight.Bold)
                    Text("最近更新内容：", fontWeight = FontWeight.Medium)
                    Text("· 应用更名为「膳时记」，上线扁平化自适应矢量图标")
                    Text("· 内置菜谱扩充至 71 种食材、154 道菜谱（八大菜系各 14 道，覆盖全国 15 类地域与人群风格）")
                    Text("· 新增「食谱名单」模块，支持自主新增与删除自创菜谱")
                    Text("· 支持个体化份量系数、控糖主食系数与智能菜量推荐")
                    Text("· 新增忌口过滤、口味与菜系偏好及设置初始化功能")
                    Text("· 全面采用 Swiss 平面网格视觉规范重构界面与数据展示")
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "提示：本应用为离线本地版，未接入云端自动更新服务器；后续可通过安装新版 APK 或在 Android Studio 重新构建升级。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showUpdateDialog = false },
                    shape = RoundedCornerShape(4.dp)
                ) { Text("关闭") }
            }
        )
    }

    if (showCopyrightDialog) {
        AlertDialog(
            onDismissRequest = { showCopyrightDialog = false },
            title = { Text("版权声明与数据说明") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("© 2026 膳时记（XiangMealPlanner）", fontWeight = FontWeight.Bold)
                    Text("1. 隐私与存储：不使用 AI 时，家庭档案、库存、偏好设置与自创菜谱保存在设备本地（Room / DataStore），离线功能可继续使用。AI 是可选功能；仅在启用并主动调用时，相关请求会发送到你配置的模型服务地址。菜谱建议可能发送家庭人数、辣度/特殊需求、忌口、口味与菜系偏好、库存和本次输入；库存解析发送库存概况与本次描述；采购建议发送待购清单、库存和备货天数。应用不经自有服务器中转；第三方服务商的数据处理依其隐私政策。请勿输入完成任务不需要的个人信息。")
                    Text("2. 联网搜索说明：「联网搜菜谱」仅在你主动点击时通过系统原生搜索拉起默认浏览器或搜索应用。")
                    Text("3. 营养与分量声明：内置营养目标基于 Mifflin-St Jeor 公式，并参考《中国居民膳食指南（2022）》与 WHO 常见饮食建议简化估算，仅供日常家庭排菜参考，不构成医疗或临床营养处方。")
                    Text("4. 版权说明：本应用代码、界面与原创图标设计供个人学习与家庭日常使用；如需商用或再分发，请确保遵守相关开源依赖协议（AndroidX / Kotlin / Material 3 等）。")
                }
            },
            confirmButton = {
                Button(
                    onClick = { showCopyrightDialog = false },
                    shape = RoundedCornerShape(4.dp)
                ) { Text("已了解") }
            }
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FamilyMemberEditorDialog(
    initial: FamilyMemberEntity?,
    onDismiss: () -> Unit,
    onSave: (FamilyMemberEntity) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var gender by remember { mutableStateOf(initial?.gender ?: Gender.MALE.name) }
    var ageText by remember { mutableStateOf((initial?.age ?: 28).toString()) }
    var heightText by remember { mutableStateOf((initial?.heightCm ?: 168.0).roundToInt().toString()) }
    var weightText by remember { mutableStateOf((initial?.weightKg ?: 62.0).roundToInt().toString()) }
    var activity by remember { mutableStateOf(initial?.activityLevel ?: ActivityLevel.LOW.name) }
    var goal by remember { mutableStateOf(initial?.fitnessGoal ?: FitnessGoal.MAINTAIN.name) }
    var spiceSlider by remember { mutableFloatStateOf((initial?.maxSpiceLevel ?: 1).toFloat()) }
    var limitCured by remember { mutableStateOf(initial?.limitCuredMeat ?: true) }
    var specialNeed by remember { mutableStateOf(initial?.specialNeed ?: "常规均衡") }
    var pregnancyStage by remember { mutableStateOf(initial?.pregnancyStage ?: "") }
    var showErrors by remember { mutableStateOf(false) }

    val parsedAge = ageText.toIntOrNull()
    val parsedHeight = heightText.toDoubleOrNull()
    val parsedWeight = weightText.toDoubleOrNull()

    val nameError = if (showErrors && name.isBlank()) "请填写成员称呼" else null
    val ageError = if ((showErrors || ageText.isNotBlank()) && (parsedAge == null || parsedAge !in 1..105)) "1–105" else null
    val heightError = if ((showErrors || heightText.isNotBlank()) && (parsedHeight == null || parsedHeight !in 60.0..220.0)) "60–220" else null
    val weightError = if ((showErrors || weightText.isNotBlank()) && (parsedWeight == null || parsedWeight !in 10.0..180.0)) "10–180" else null
    val memberFormValid = name.isNotBlank() &&
        parsedAge != null && parsedAge in 1..105 &&
        parsedHeight != null && parsedHeight in 60.0..220.0 &&
        parsedWeight != null && parsedWeight in 10.0..180.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加就餐成员" else "编辑成员需求") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("称呼 *（如：妈妈、宝宝、室友）") },
                    isError = nameError != null,
                    supportingText = nameError?.let { msg ->
                        { Text(msg, color = MaterialTheme.colorScheme.error) }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Gender.entries.forEach { g ->
                        FilterChip(
                            selected = gender == g.name,
                            onClick = { gender = g.name },
                            shape = RoundedCornerShape(4.dp),
                            label = { Text(g.label) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = ageText,
                        onValueChange = { ageText = it.filter(Char::isDigit).take(3) },
                        label = { Text("年龄") },
                        isError = ageError != null,
                        supportingText = ageError?.let { msg ->
                            { Text(msg, color = MaterialTheme.colorScheme.error) }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { heightText = it.filter(Char::isDigit).take(3) },
                        label = { Text("身高cm") },
                        isError = heightError != null,
                        supportingText = heightError?.let { msg ->
                            { Text(msg, color = MaterialTheme.colorScheme.error) }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { weightText = it.filter(Char::isDigit).take(3) },
                        label = { Text("体重kg") },
                        isError = weightError != null,
                        supportingText = weightError?.let { msg ->
                            { Text(msg, color = MaterialTheme.colorScheme.error) }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                Text("活动水平", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ActivityLevel.entries.forEach { level ->
                        FilterChip(
                            selected = activity == level.name,
                            onClick = { activity = level.name },
                            shape = RoundedCornerShape(4.dp),
                            label = { Text(level.label) }
                        )
                    }
                }
                Text("饮食目标", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FitnessGoal.entries.forEach { g ->
                        FilterChip(
                            selected = goal == g.name,
                            onClick = { goal = g.name },
                            shape = RoundedCornerShape(4.dp),
                            label = { Text(g.label) }
                        )
                    }
                }
                Text("需求特征（每人可单独选择）", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SPECIAL_NEED_OPTIONS.forEach { option ->
                        FilterChip(
                            selected = specialNeed == option,
                            onClick = { specialNeed = option },
                            shape = RoundedCornerShape(4.dp),
                            label = { Text(option) }
                        )
                    }
                }
                if (specialNeed.contains("孕妇")) {
                    Text("孕期阶段（决定热量与蛋白质增量）", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PregnancyStage.OPTIONS.forEach { stage ->
                            FilterChip(
                                selected = pregnancyStage == stage,
                                onClick = { pregnancyStage = stage },
                                shape = RoundedCornerShape(4.dp),
                                label = { Text(stage) }
                            )
                        }
                    }
                    if (pregnancyStage.isBlank()) {
                        Text("未选择时按孕中期估算，建议补全", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                val spiceName = listOf("清淡不辣", "微辣", "中辣", "重辣")[spiceSlider.roundToInt().coerceIn(0, 3)]
                Text("个人辣度上限：$spiceName", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = spiceSlider,
                    onValueChange = { spiceSlider = it },
                    valueRange = 0f..3f,
                    steps = 2
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("控制腊味与高钠菜", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = limitCured, onCheckedChange = { limitCured = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    showErrors = true
                    if (memberFormValid) {
                        onSave(
                            FamilyMemberEntity(
                                id = initial?.id ?: 0L,
                                name = name.trim(),
                                gender = gender,
                                age = parsedAge!!,
                                heightCm = parsedHeight!!,
                                weightKg = parsedWeight!!,
                                activityLevel = activity,
                                fitnessGoal = goal,
                                maxSpiceLevel = spiceSlider.roundToInt().coerceIn(0, 3),
                                limitCuredMeat = limitCured,
                                specialNeed = specialNeed,
                                isActive = initial?.isActive ?: true,
                                pregnancyStage = if (specialNeed.contains("孕妇")) pregnancyStage else ""
                            )
                        )
                    }
                },
                shape = RoundedCornerShape(4.dp)
            ) {
                Text("保存成员", maxLines = 1)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
