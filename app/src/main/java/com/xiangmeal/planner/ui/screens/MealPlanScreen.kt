package com.xiangmeal.planner.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton

import androidx.compose.runtime.Composable
import com.xiangmeal.planner.data.local.entity.IngredientEntity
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
import com.xiangmeal.planner.data.local.dao.RecipeWithIngredients
import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.domain.AiRecipeValidator
import com.xiangmeal.planner.domain.MealSlotRules
import com.xiangmeal.planner.domain.HomeSummaryRules
import com.xiangmeal.planner.domain.HomeTaskSummary
import com.xiangmeal.planner.domain.NutritionCalculator
import com.xiangmeal.planner.domain.SolarTermHelper
import com.xiangmeal.planner.domain.SolarTermInfo
import com.xiangmeal.planner.ui.ShareHelper
import com.xiangmeal.planner.ui.theme.SwissMetric
import com.xiangmeal.planner.ui.theme.SwissMetricStrip
import com.xiangmeal.planner.ui.theme.SwissPanel
import com.xiangmeal.planner.ui.theme.SwissSectionHeader
import com.xiangmeal.planner.ui.viewmodel.DailyPlanMealDisplay
import com.xiangmeal.planner.ui.viewmodel.MainViewModel
import com.xiangmeal.planner.ui.viewmodel.PlanDayTab
import kotlin.math.roundToInt
import java.time.LocalDate

private val CUISINE_FILTERS = listOf(
    "全部", "湘菜", "川菜", "粤菜", "鲁菜", "苏菜", "浙菜", "闽菜", "徽菜",
    "东北菜", "西北菜", "京津菜", "云贵菜", "素食家常", "轻食健康", "营养家常", "自创私房"
)

@Composable
fun MealPlanScreen(
    viewModel: MainViewModel,
    onOpenPantry: () -> Unit = {},
    onOpenShopping: () -> Unit = {},
    onQuickAddStock: () -> Unit = onOpenPantry
) {
    val context = LocalContext.current
    val state by viewModel.dailyPlanState.collectAsState()
    val allRecipes by viewModel.allRecipes.collectAsState()
    val household = state.householdTarget
    var fillTarget by remember { mutableStateOf<IngredientEntity?>(null) }
    fillTarget?.let { target ->
        NutritionFillDialog(
            ingredient = target,
            onDismiss = { fillTarget = null },
            onSave = { input ->
                viewModel.fillIngredientNutrition(target.id, input)
                fillTarget = null
            }
        )
    }
    val spiceLabel = when (household.effectiveSpiceLevel) {
        0 -> "清淡"
        1 -> "微辣"
        2 -> "中辣"
        else -> "重辣"
    }

    var pickerSlotKey by remember { mutableStateOf<String?>(null) }

    val breakfastMeals = remember(state.meals) { state.meals.filter { it.baseMeal == "BREAKFAST" } }
    val lunchMeals = remember(state.meals) { state.meals.filter { it.baseMeal == "LUNCH" } }
    val dinnerMeals = remember(state.meals) { state.meals.filter { it.baseMeal == "DINNER" } }
    val shortDate = remember(state.date) { String.format("%02d.%02d", state.date.monthValue, state.date.dayOfMonth) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "膳时记",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "${state.date} · 辣度上限：$spiceLabel" +
                            if (household.specialNeedSummary.isNotEmpty()) " · ${household.specialNeedSummary.joinToString(" / ")}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = if (state.isLocked) "已锁定" else "待确认",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (state.isLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            SwissMetricStrip(
                metrics = listOf(
                    SwissMetric(shortDate, state.selectedTab.label, accent = true),
                    SwissMetric("${household.activeMemberCount}人", "就餐人数"),
                    SwissMetric(NutritionCalculator.formatFactor(household.servingMultiplier), "智能份量")
                )
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlanDayTab.entries.forEach { tab ->
                    FilterChip(
                        selected = state.selectedTab == tab,
                        onClick = { viewModel.selectDayTab(tab) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }

        // 今日任务：库存临期提醒、当前采购任务、快速录入库存入口（阶段 C 首页信息组织）
        item {
            val pantryLots by viewModel.pantryItems.collectAsState()
            val shoppingRows by viewModel.shoppingItems.collectAsState()
            val restockHints by viewModel.tomorrowRestockHints.collectAsState()
            val today = remember { LocalDate.now().toEpochDay() }
            val taskSummary = remember(pantryLots, shoppingRows, today, restockHints) {
                HomeSummaryRules.summarize(pantryLots, shoppingRows, today, restockHints)
            }
            TodayTaskPanel(
                summary = taskSummary,
                onOpenPantry = onOpenPantry,
                onOpenShopping = onOpenShopping,
                onQuickAddStock = onQuickAddStock
            )
        }

        // AI 智能推荐菜谱
        item {
            val aiLoading by viewModel.aiLoading.collectAsState()
            val aiSuggestions by viewModel.aiRecipeSuggestions.collectAsState()
            val profile by viewModel.userProfile.collectAsState()
            val libraryIngredients by viewModel.allIngredients.collectAsState()
            AiRecipeAssistantCard(
                aiLoading = aiLoading,
                suggestions = aiSuggestions,
                planTabLabel = state.selectedTab.label,
                onRequest = { req -> viewModel.requestAiRecipeRecommendations(req) },
                onAdopt = { sug, assign, confirmed -> viewModel.adoptAiRecipe(sug, assign, confirmed) },
                onClear = { viewModel.clearAiRecipeSuggestions() },
                avoidTokens = AiRecipeValidator.parseAvoidTokens(profile.avoidIngredients),
                householdMaxSpice = household.effectiveSpiceLevel.coerceIn(0, 3),
                existingIngredientNames = libraryIngredients.map { it.name }
            )
        }

        // 智能菜量与份量推荐
        if (household.comboRecommendationReason.isNotBlank()) {
            item {
                val comboMatches = state.lunchCombo == household.recommendedLunchCombo &&
                    state.dinnerCombo == household.recommendedDinnerCombo
                SwissPanel(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    borderColor = if (comboMatches) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "推荐菜量：午 ${household.recommendedLunchCombo.label} / 晚 ${household.recommendedDinnerCombo.label}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = household.comboRecommendationReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!comboMatches && !state.isLocked) {
                            TextButton(onClick = { viewModel.applyRecommendedCombos() }) {
                                Text("采用推荐菜量并重排")
                            }
                        }
                    }
                }
            }
        }

        // 二十四节气推荐
        item {
            SwissPanel(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                borderColor = MaterialTheme.colorScheme.secondary
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            Icons.Default.Spa,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = "节气 · ${state.solarTerm.name}（${state.solarTerm.season}季）",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Text(
                        text = state.solarTerm.advice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.seasonalRecommendations.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            state.seasonalRecommendations.forEach { rec ->
                                AssistChip(
                                    onClick = {
                                        if (!state.isLocked) {
                                            val targetSlot = when {
                                                rec.recipe.mealType == "BREAKFAST" -> "BREAKFAST"
                                                rec.recipe.dishRole == "SOUP" -> "DINNER_SOUP"
                                                else -> "LUNCH_1"
                                            }
                                            viewModel.selectSpecificMeal(targetSlot, rec.recipe.id, rec.recipe.name)
                                        }
                                    },
                                    label = { Text("${rec.recipe.cuisine} · ${rec.recipe.name}") }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 营养汇总进度
        item {
            SwissPanel {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "全员已核实营养（${household.activeMemberCount}人合计）",
                        style = MaterialTheme.typography.titleSmall
                    )
                    NutrientBar("热量", state.totalCalories, household.totalTarget.caloriesKcal, "kcal")
                    NutrientBar("蛋白质", state.totalProtein, household.totalTarget.proteinGrams, "g")
                    NutrientBar("碳水", state.totalCarbs, household.totalTarget.carbsGrams, "g")
                    NutrientBar("脂肪", state.totalFat, household.totalTarget.fatGrams, "g")
                    NutrientBar("钠上限", state.totalSodiumMg, household.totalTarget.maxSodiumMg, "mg")
                    Text(
                        text = "建议饮水 ${household.totalTarget.waterMl} ml · 控油少盐",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.hasIncompleteNutrition) {
                        Text(
                            text = "以下达成度只计入已核实数据；参考值和未知数据未计入，不能视为完整营养总量。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        if (state.hasUnverifiedReferenceNutrition) {
                            Text(
                                text = "未核实参考值（不计入）：热量 ${state.unverifiedReferenceCalories.roundToInt()} kcal · 蛋白 ${state.unverifiedReferenceProtein.roundToInt()}g · 碳水 ${state.unverifiedReferenceCarbs.roundToInt()}g · 脂肪 ${state.unverifiedReferenceFat.roundToInt()}g",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (state.hasUnknownNutrition) {
                            Text(
                                text = "完全未知营养的食材：" + state.unknownNutritionIngredients.joinToString("、") { it.name },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        NutritionFillEntry(
                            reviewIngredients = state.nutritionReviewIngredients,
                            onFill = { fillTarget = it }
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { viewModel.toggleLockCurrentPlan(!state.isLocked) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (state.isLocked) Icons.Default.LockOpen else Icons.Default.Lock,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.isLocked) "解锁调整" else "锁定食谱", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { viewModel.regenerateCurrentPlan() },
                    enabled = !state.isLocked,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("随机排菜", maxLines = 1)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    val shareText = ShareHelper.formatMealPlanShareText(state)
                    ShareHelper.shareText(context, "分享${state.selectedTab.label}与食材", shareText)
                },
                enabled = state.meals.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Share, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("分享菜单与食材", maxLines = 1)
            }
        }

        // 搭配里应有、却没有候选菜的槽位：说明原因并提供手动选菜入口
        if (state.missingSlots.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                SwissPanel(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    borderColor = MaterialTheme.colorScheme.error
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "以下位置暂无菜品：${state.missingSlots.joinToString("、") { MealSlotRules.slotLabel(it) }}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "在当前忌口食材和辣度上限下没有可选的菜谱，这些位置已留空，不会放入不合规的菜。" +
                                "可以放宽「我的 → 饮食偏好」，或直接手动选菜。",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.missingSlots.take(3).forEach { slotKey ->
                                OutlinedButton(onClick = { pickerSlotKey = slotKey }) {
                                    Text("为${MealSlotRules.slotLabel(slotKey)}选菜")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 早餐
        item {
            Spacer(modifier = Modifier.height(4.dp))
            SwissSectionHeader(
                title = "早餐",
                trailing = "${breakfastMeals.size} 项",
                accent = true
            )
        }
        items(breakfastMeals, key = { it.slotKey + "_" + it.recipe.recipe.id }) { meal ->
            MealRecipeCard(
                meal = meal,
                solarTerm = state.solarTerm,
                locked = state.isLocked,
                onRandomSwap = { viewModel.swapMeal(meal.slotKey, meal.recipe.recipe.id) },
                onPickManually = { pickerSlotKey = meal.slotKey }
            )
        }

        // 午餐
        item {
            Spacer(modifier = Modifier.height(4.dp))
            MealComboHeader(
                title = "午餐",
                meals = lunchMeals,
                selectedCombo = state.lunchCombo,
                memberCount = household.activeMemberCount,
                stapleFactor = household.stapleRiceFactor,
                locked = state.isLocked,
                onSelectCombo = { viewModel.setMealCombo("LUNCH", it) }
            )
        }
        items(lunchMeals, key = { it.slotKey + "_" + it.recipe.recipe.id }) { meal ->
            MealRecipeCard(
                meal = meal,
                solarTerm = state.solarTerm,
                locked = state.isLocked,
                onRandomSwap = { viewModel.swapMeal(meal.slotKey, meal.recipe.recipe.id) },
                onPickManually = { pickerSlotKey = meal.slotKey }
            )
        }

        // 晚餐
        item {
            Spacer(modifier = Modifier.height(4.dp))
            MealComboHeader(
                title = "晚餐",
                meals = dinnerMeals,
                selectedCombo = state.dinnerCombo,
                memberCount = household.activeMemberCount,
                stapleFactor = household.stapleRiceFactor,
                locked = state.isLocked,
                onSelectCombo = { viewModel.setMealCombo("DINNER", it) }
            )
        }
        items(dinnerMeals, key = { it.slotKey + "_" + it.recipe.recipe.id }) { meal ->
            MealRecipeCard(
                meal = meal,
                solarTerm = state.solarTerm,
                locked = state.isLocked,
                onRandomSwap = { viewModel.swapMeal(meal.slotKey, meal.recipe.recipe.id) },
                onPickManually = { pickerSlotKey = meal.slotKey }
            )
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    pickerSlotKey?.let { slotKey ->
        RecipePickerDialog(
            slotKey = slotKey,
            solarTerm = state.solarTerm,
            recipes = allRecipes,
            onDismiss = { pickerSlotKey = null },
            onSelect = { recipe ->
                viewModel.selectSpecificMeal(slotKey, recipe.recipe.id, recipe.recipe.name)
                pickerSlotKey = null
            },
            onRandomPick = {
                val currentId = state.meals.firstOrNull { it.slotKey == slotKey }?.recipe?.recipe?.id ?: -1L
                viewModel.swapMeal(slotKey, currentId)
                pickerSlotKey = null
            }
        )
    }
}

@Composable
private fun MealComboHeader(
    title: String,
    meals: List<DailyPlanMealDisplay>,
    selectedCombo: MealComboPreset,
    memberCount: Int,
    stapleFactor: Double,
    locked: Boolean,
    onSelectCombo: (MealComboPreset) -> Unit
) {
    val soupCount = meals.count { it.slotKey.endsWith("_SOUP") || it.recipe.recipe.dishRole == "SOUP" }
    val dishCount = (meals.size - soupCount).coerceAtLeast(0)
    val countSummary = if (meals.isEmpty()) {
        selectedCombo.label
    } else if (soupCount > 0) {
        "${dishCount}菜 ${soupCount}汤"
    } else {
        "${dishCount}菜"
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SwissSectionHeader(
            title = title,
            trailing = countSummary,
            accent = true
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MealComboPreset.entries.forEach { preset ->
                FilterChip(
                    selected = selectedCombo == preset,
                    onClick = { if (!locked) onSelectCombo(preset) },
                    enabled = !locked,
                    label = { Text(preset.label) }
                )
            }
        }
        if (meals.isNotEmpty()) {
            SwissPanel(
                modifier = Modifier.animateContentSize(),
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${title}菜单与食材对照",
                        style = MaterialTheme.typography.labelLarge
                    )
                    var dishIndex = 0
                    var soupIndex = 0
                    meals.forEachIndexed { idx, meal ->
                        if (idx > 0) {
                            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                        }
                        val isSoup = meal.slotKey.endsWith("_SOUP") || meal.recipe.recipe.dishRole == "SOUP"
                        val tag = if (isSoup) {
                            soupIndex += 1
                            "汤$soupIndex"
                        } else {
                            dishIndex += 1
                            "菜$dishIndex"
                        }
                        val servings = meal.servings.coerceAtLeast(0.5)
                        val roleText = when {
                            isSoup -> "汤品"
                            meal.recipe.recipe.dishRole == "MEAT" -> "荤"
                            meal.recipe.recipe.dishRole == "VEG" -> "素"
                            else -> "主"
                        }
                        val ingredientLine = meal.recipe.ingredients.joinToString("、") {
                            "${it.ingredient.name}${(it.ref.grams * servings).roundToInt()}${it.ingredient.unitLabel}"
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "$tag  ${meal.recipe.recipe.name}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = roleText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = "食材：$ingredientLine",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.onSurface)
                    val whitePerPerson = if (title == "午餐") 67.0 else 52.0
                    val brownPerPerson = if (title == "午餐") 28.0 else 23.0
                    val whiteTotal = (whitePerPerson * stapleFactor).roundToInt()
                    val brownTotal = (brownPerPerson * stapleFactor).roundToInt()
                    Text(
                        text = "主食（${memberCount}人 · 系数 ${NutritionCalculator.formatFactor(stapleFactor)}）：大米 ${whiteTotal}g + 糙米 ${brownTotal}g（共 ${whiteTotal + brownTotal}g 生米）",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun NutrientBar(
    label: String,
    current: Double,
    target: Double,
    unit: String
) {
    val targetProgress = if (target > 0) (current / target).toFloat().coerceIn(0f, 1f) else 0f
    val animatedProgress by animateFloatAsState(targetValue = targetProgress, label = "nutrient_$label")
    val overLimit = current > target * 1.05
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(
                text = "${current.roundToInt()} / ${target.roundToInt()} $unit",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"
                ),
                color = if (overLimit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
            )
        }
        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp),
            color = if (overLimit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
            trackColor = MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
private fun MealRecipeCard(
    meal: DailyPlanMealDisplay,
    solarTerm: SolarTermInfo,
    locked: Boolean,
    onRandomSwap: () -> Unit,
    onPickManually: () -> Unit
) {
    var showSteps by remember { mutableStateOf(false) }
    val recipe = meal.recipe
    val servings = meal.servings.coerceAtLeast(0.5)
    val servingsLabel = NutritionCalculator.formatFactor(servings)
    val roleLabel = when {
        meal.slotKey.endsWith("_SOUP") || recipe.recipe.dishRole == "SOUP" -> "汤品"
        recipe.recipe.dishRole == "MEAT" -> "荤菜"
        recipe.recipe.dishRole == "VEG" -> "素菜"
        else -> "主食"
    }
    val spiceLabel = when (recipe.recipe.spiceLevel) {
        0 -> "清淡"
        1 -> "微辣"
        2 -> "中辣"
        else -> "重辣"
    }
    val isSeasonal = SolarTermHelper.matchesRecipe(
        solarTerm,
        recipe.recipe.solarTermTags,
        recipe.recipe.name,
        recipe.recipe.flavorTag,
        recipe.recipe.tip
    )

    SwissPanel(modifier = Modifier.animateContentSize()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = recipe.recipe.name,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "$roleLabel · ${recipe.recipe.cuisine} · $spiceLabel · ${recipe.recipe.cookMinutes}分钟" +
                            (if (isSeasonal) " · ${solarTerm.name}应季" else "") +
                            (if (recipe.recipe.isCuredOrHighSodium) " · 控盐" else ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (recipe.recipe.isCuredOrHighSodium) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                if (locked) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = "已锁定",
                        tint = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(
                        text = "${servingsLabel}份",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Text(
                text = "已核实部分：${(recipe.verifiedTotalCalories * servings).roundToInt()} kcal · 蛋白 ${(recipe.verifiedTotalProtein * servings).roundToInt()}g · 碳水 ${(recipe.verifiedTotalCarbs * servings).roundToInt()}g · 脂肪 ${(recipe.verifiedTotalFat * servings).roundToInt()}g",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (recipe.hasUnverifiedReferenceNutrition) {
                Text(
                    text = "未核实参考值（不计入已核实合计）：${(recipe.unverifiedReferenceCalories * servings).roundToInt()} kcal · 蛋白 ${(recipe.unverifiedReferenceProtein * servings).roundToInt()}g · 碳水 ${(recipe.unverifiedReferenceCarbs * servings).roundToInt()}g · 脂肪 ${(recipe.unverifiedReferenceFat * servings).roundToInt()}g",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (recipe.hasUnknownNutrition) {
                Text(
                    text = "配方中有完全未知营养的食材；以上数值不完整。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "食材明细（${servingsLabel}份）",
                    style = MaterialTheme.typography.labelLarge
                )
                recipe.ingredients.forEach { detail ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = detail.ingredient.name,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "${(detail.ref.grams * servings).roundToInt()}${detail.ingredient.unitLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (recipe.recipe.steps.isNotBlank()) {
                TextButton(onClick = { showSteps = !showSteps }) {
                    Icon(
                        imageVector = if (showSteps) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null
                    )
                    Text(if (showSteps) "收起做法" else "查看做法")
                }
                AnimatedVisibility(
                    visible = showSteps,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    SwissPanel(containerColor = MaterialTheme.colorScheme.surfaceVariant) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = recipe.recipe.steps,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "贴士：${recipe.recipe.tip}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (!locked) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = onRandomSwap,
                        label = { Text("随机换") },
                        leadingIcon = { Icon(Icons.Default.Shuffle, contentDescription = null) }
                    )
                    AssistChip(
                        onClick = onPickManually,
                        label = { Text("自选菜谱") },
                        leadingIcon = { Icon(Icons.Default.List, contentDescription = null) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RecipePickerDialog(
    slotKey: String,
    solarTerm: SolarTermInfo,
    recipes: List<RecipeWithIngredients>,
    onDismiss: () -> Unit,
    onSelect: (RecipeWithIngredients) -> Unit,
    onRandomPick: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selectedCuisine by remember { mutableStateOf("全部") }
    var onlySeasonal by remember { mutableStateOf(false) }

    val slotLabel = when {
        slotKey == "BREAKFAST" -> "早餐"
        slotKey.endsWith("_SOUP") -> "汤品"
        else -> "菜品"
    }

    val filtered = remember(recipes, slotKey, selectedCuisine, search, onlySeasonal, solarTerm) {
        val query = search.trim()
        recipes.filter { r ->
            val slotMatch = when {
                slotKey == "BREAKFAST" -> r.recipe.mealType == "BREAKFAST"
                slotKey.endsWith("_SOUP") -> r.recipe.dishRole == "SOUP"
                else -> r.recipe.mealType != "BREAKFAST"
            }
            val cuisineMatch = selectedCuisine == "全部" || r.recipe.cuisine == selectedCuisine
            val queryMatch = query.isEmpty() || r.recipe.name.contains(query) || r.recipe.flavorTag.contains(query)
            val seasonalMatch = !onlySeasonal || SolarTermHelper.matchesRecipe(
                solarTerm, r.recipe.solarTermTags, r.recipe.name, r.recipe.flavorTag, r.recipe.tip
            )
            slotMatch && cuisineMatch && queryMatch && seasonalMatch
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(6.dp),
        title = { Text("自选$slotLabel（${filtered.size}）") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("搜索菜名或口味") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = onlySeasonal,
                        onClick = { onlySeasonal = !onlySeasonal },
                        label = { Text("${solarTerm.name}应季") }
                    )
                    CUISINE_FILTERS.forEach { cuisine ->
                        FilterChip(
                            selected = selectedCuisine == cuisine,
                            onClick = { selectedCuisine = cuisine },
                            label = { Text(cuisine) }
                        )
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered, key = { it.recipe.id }) { item ->
                        val spice = listOf("清淡", "微辣", "中辣", "重辣")[item.recipe.spiceLevel.coerceIn(0, 3)]
                        val role = when (item.recipe.dishRole) {
                            "MEAT" -> "荤菜"
                            "VEG" -> "素菜"
                            "SOUP" -> "汤品"
                            else -> "主食"
                        }
                        SwissPanel(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable { onSelect(item) }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "$role · ${item.recipe.cuisine} · ${item.recipe.name}",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "$spice · 已核实 ${item.verifiedTotalCalories.roundToInt()} kcal · 蛋白 ${item.verifiedTotalProtein.roundToInt()}g · ${item.recipe.flavorTag}" +
                                        if (item.hasIncompleteNutrition) " · 营养不完整" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onRandomPick) {
                Icon(Icons.Default.Shuffle, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("随机选择")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/**
 * 首页「今日任务」面板（阶段 C 首页信息组织）：把当天真正要做的事放在首屏顶部。
 * 只展示库存页、采购页已有的口径并跳转过去处理，不新增业务规则、不堆积功能入口。
 */
@Composable
private fun TodayTaskPanel(
    summary: HomeTaskSummary,
    onOpenPantry: () -> Unit,
    onOpenShopping: () -> Unit,
    onQuickAddStock: () -> Unit
) {
    SwissPanel {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "今日任务",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenPantry),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when {
                        summary.expiringSoonCount > 0 && summary.expiredCount > 0 ->
                            "冰箱临期 ${summary.expiringSoonCount} 批（今天到期 ${summary.expiresTodayCount}）/ 已过期 ${summary.expiredCount} 批"
                        summary.expiringSoonCount > 0 ->
                            "冰箱临期 ${summary.expiringSoonCount} 批（今天到期 ${summary.expiresTodayCount}）"
                        summary.expiredCount > 0 -> "冰箱有 ${summary.expiredCount} 批已过期待清理"
                        else -> "冰箱暂无临期或过期食材"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (summary.hasPantryAlert) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (summary.hasPantryAlert) {
                    Text(
                        text = "去处理 →",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenShopping),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (summary.hasShoppingTask) "采购清单待买 ${summary.pendingShoppingCount} 项" else "采购清单已全部备齐",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (summary.hasShoppingTask) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (summary.hasShoppingTask) {
                    Text(
                        text = "去采购 →",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (summary.hasTomorrowRestock) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenShopping),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "明天需补买 ${summary.tomorrowRestockCount} 样（今天到期，不够明天用）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "去采购 →",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Text(
                text = "刚买了菜？点这里快速录入库存 →",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onQuickAddStock)
                    .padding(vertical = 4.dp)
            )
        }
    }
}
