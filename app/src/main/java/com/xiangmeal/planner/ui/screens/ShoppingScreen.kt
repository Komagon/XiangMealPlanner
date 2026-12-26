package com.xiangmeal.planner.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.domain.HomeSummaryRules
import com.xiangmeal.planner.domain.TomorrowRestockHint
import com.xiangmeal.planner.ui.ShareHelper
import com.xiangmeal.planner.ui.theme.SwissMetric
import com.xiangmeal.planner.ui.theme.SwissMetricStrip
import com.xiangmeal.planner.ui.theme.SwissPanel
import com.xiangmeal.planner.ui.theme.SwissSectionHeader
import com.xiangmeal.planner.ui.viewmodel.MainViewModel
import kotlin.math.roundToInt

@Composable
fun ShoppingScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val items by viewModel.shoppingItems.collectAsState()
    val daysAhead by viewModel.shoppingDaysAhead.collectAsState()
    val aiLoading by viewModel.aiLoading.collectAsState()
    val aiInsight by viewModel.aiShoppingInsight.collectAsState()
    val restockHints by viewModel.tomorrowRestockHints.collectAsState()
    val allIngredients by viewModel.allIngredients.collectAsState()
    val ingredientMap = remember(allIngredients) { allIngredients.associateBy { it.id } }

    val grouped = remember(items) { items.groupBy { it.ingredient.category } }
    // 与首页「今日任务」面板、底部采购角标同一口径（HomeSummaryRules.pendingShoppingCount）
    val pendingCount = remember(items) { HomeSummaryRules.pendingShoppingCount(items) }
    val purchasedCount = remember(items) { items.count { it.shoppingItem.isPurchased } }
    val completionTarget = if (items.isEmpty()) 0f else purchasedCount.toFloat() / items.size.toFloat()
    val animatedCompletion by animateFloatAsState(
        targetValue = completionTarget,
        label = "shopping_completion_progress"
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "采购清单",
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                text = "已自动扣减未过期库存，按保质期分级排列",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // 「明天需补买」放在页面顶部、指标条之前，先看到再联系采购（行内容与取整规则不变）
            if (restockHints.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                TomorrowRestockHintPanel(
                    restockHints = restockHints,
                    ingredientMap = ingredientMap
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            SwissMetricStrip(
                metrics = listOf(
                    SwissMetric(pendingCount.toString(), "待采购项", accent = pendingCount > 0),
                    SwissMetric(purchasedCount.toString(), "已勾选"),
                    SwissMetric("${daysAhead}天", "备货周期")
                )
            )
            if (items.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "采购完成进度",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "$purchasedCount / ${items.size}（${(completionTarget * 100).roundToInt()}%）",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    LinearProgressIndicator(
                        progress = { animatedCompletion },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp),
                        color = MaterialTheme.colorScheme.secondary,
                        trackColor = MaterialTheme.colorScheme.outline
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 3).forEach { days ->
                    FilterChip(
                        selected = daysAhead == days,
                        onClick = { viewModel.setShoppingDaysAhead(days) },
                        shape = RoundedCornerShape(4.dp),
                        label = { Text("未来 $days 天", maxLines = 1) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { viewModel.movePurchasedToPantry() },
                    enabled = purchasedCount > 0,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("已买入库 ($purchasedCount)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = { viewModel.rebuildShoppingList() },
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("重算差额", maxLines = 1)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val shareText = ShareHelper.formatShoppingListShareText(
                            items = items,
                            daysAhead = daysAhead,
                            pendingOnly = true
                        )
                        ShareHelper.shareText(context, "分享待购食材清单", shareText)
                    },
                    enabled = pendingCount > 0,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("分享待购", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { viewModel.requestAiShoppingInsight() },
                    enabled = !aiLoading,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (aiLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("AI 采购建议", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        item {
            AnimatedVisibility(
                visible = aiInsight != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                aiInsight?.let { insight ->
                    SwissPanel(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        borderColor = MaterialTheme.colorScheme.secondary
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
                                Text(
                                    text = "AI 采购与保鲜建议",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                TextButton(onClick = { viewModel.clearAiShoppingInsight() }) {
                                    Text("收起")
                                }
                            }
                            Text(
                                text = insight.summary,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (insight.storageTips.isNotEmpty()) {
                                Text(
                                    text = "保鲜与采购：",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                insight.storageTips.forEach { tip ->
                                    Text("· $tip", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (insight.substitutions.isNotEmpty()) {
                                Text(
                                    text = "缺货替代方案：",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                insight.substitutions.forEach { sub ->
                                    Text("· $sub", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (items.isEmpty()) {
            item {
                SwissPanel(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    borderColor = MaterialTheme.colorScheme.secondary
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "库存充足，无需额外采购",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "未来 $daysAhead 天所需食材已备齐；若刚调整了食谱或库存，可点下方重新核算。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = { viewModel.rebuildShoppingList() },
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text("重新核算差额")
                        }
                    }
                }
            }
        } else {
            grouped.forEach { (category, list) ->
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    SwissSectionHeader(
                        title = category,
                        trailing = "${list.size} 项",
                        accent = true
                    )
                }
                items(list, key = { it.shoppingItem.ingredientId }) { row ->
                    val isPurchased = row.shoppingItem.isPurchased
                    val rowAlpha by animateFloatAsState(
                        targetValue = if (isPurchased) 0.55f else 1f,
                        label = "shopping_item_alpha_${row.shoppingItem.ingredientId}"
                    )
                    SwissPanel(
                        modifier = Modifier.graphicsLayer { alpha = rowAlpha }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = isPurchased,
                                    role = Role.Checkbox,
                                    onValueChange = { checked ->
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.toggleShoppingPurchased(row.shoppingItem.ingredientId, checked)
                                    }
                                )
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isPurchased,
                                onCheckedChange = null,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(end = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = row.ingredient.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp),
                                        textDecoration = if (isPurchased) TextDecoration.LineThrough else null
                                    )
                                    Text(
                                        text = "买 ${row.shoppingItem.toBuyGrams.roundToInt()}${row.ingredient.unitLabel}",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        maxLines = 1,
                                        color = if (isPurchased) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    )
                                }
                                Text(
                                    text = "需求 ${row.shoppingItem.requiredGrams.roundToInt()}${row.ingredient.unitLabel} / 现有 ${row.shoppingItem.availableGrams.roundToInt()}${row.ingredient.unitLabel}",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = row.shoppingItem.priorityNote,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 采购页顶部提示：「明天需补买」——今天到期、今天仍算可用，但不够覆盖明天及以后菜单需求的食材 */
@Composable
private fun TomorrowRestockHintPanel(
    restockHints: List<TomorrowRestockHint>,
    ingredientMap: Map<Long, IngredientEntity>
) {
    SwissPanel(
        containerColor = MaterialTheme.colorScheme.errorContainer,
        borderColor = MaterialTheme.colorScheme.error
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "明天需补买",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.error
            )
            Text(
                text = "以下食材今天到期、今天仍可使用，但不够覆盖明天及以后的菜单需求：",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            restockHints.forEach { hint ->
                val ingredient = ingredientMap[hint.ingredientId]
                val name = ingredient?.name ?: "食材 ${hint.ingredientId}"
                val unit = ingredient?.unitLabel ?: "克"
                Text(
                    text = "· $name 建议补买 ${hint.suggestedBuyGrams.toInt()}$unit" +
                        "（明天起需 ${hint.requiredFromTomorrowGrams.toInt()}$unit，明天起可用 ${hint.availableFromTomorrowGrams.toInt()}$unit）",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
