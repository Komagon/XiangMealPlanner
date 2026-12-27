package com.xiangmeal.planner.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xiangmeal.planner.domain.MealSlotRules
import com.xiangmeal.planner.domain.OnboardingRules
import com.xiangmeal.planner.domain.OnboardingStep
import com.xiangmeal.planner.ui.theme.SwissPanel
import com.xiangmeal.planner.ui.theme.SwissSectionHeader
import com.xiangmeal.planner.ui.viewmodel.MainViewModel
import com.xiangmeal.planner.ui.viewmodel.PlanDayTab
import kotlin.math.roundToInt

/**
 * 首启三步引导：建家庭成员 → 录入库存（可跳过）→ 生成第一餐。
 * 全程可跳过；跳过或完成都会写 DataStore 标记位，之后不再出现（判定见 OnboardingRules）。
 * 成员表单与库存录入直接复用「我的 / 库存」页的现有弹窗，不另写一套。
 */
@Composable
fun OnboardingScreen(viewModel: MainViewModel) {
    val members by viewModel.familyMembers.collectAsState()
    val pantryItems by viewModel.pantryItems.collectAsState()
    val allIngredients by viewModel.allIngredients.collectAsState()
    val dailyPlanState by viewModel.dailyPlanState.collectAsState()

    var step by rememberSaveable { mutableStateOf(OnboardingStep.MEMBER) }
    var showMemberDialog by rememberSaveable { mutableStateOf(false) }
    var showPantryDialog by rememberSaveable { mutableStateOf(false) }
    var firstMealRequested by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "欢迎使用膳时记",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "三步完成第一餐排菜，之后不再打扰",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = { viewModel.finishOnboarding() }) {
                Text("跳过引导")
            }
        }

        SwissSectionHeader(
            title = "第 ${step.ordinal + 1} / ${OnboardingStep.entries.size} 步 · ${step.title}",
            trailing = OnboardingStep.entries.joinToString(" · ") {
                if (it == step) "●" else "○"
            }
        )

        when (step) {
            OnboardingStep.MEMBER -> {
                Text(
                    text = "先告诉膳时记家里有谁吃饭。成员的年龄、身高体重与口味会决定每餐的份量、辣度上限与营养目标。",
                    style = MaterialTheme.typography.bodyMedium
                )
                SwissPanel {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (members.isEmpty()) {
                            Text(
                                text = "还没有成员，至少添加 1 位才能进入下一步。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            members.forEach { member ->
                                Text(
                                    text = "· ${member.name}（${member.age} 岁 · ${member.specialNeed}）",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
                Button(
                    onClick = { showMemberDialog = true },
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (members.isEmpty()) "添加家庭成员" else "再添加一位成员", maxLines = 1)
                }
            }

            OnboardingStep.PANTRY -> {
                Text(
                    text = "把冰箱里现有的食材录进来，排菜会优先用掉临期食材，采购清单只补差额。这一步可以跳过，之后在「库存」页随时补录。",
                    style = MaterialTheme.typography.bodyMedium
                )
                SwissPanel {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (pantryItems.isEmpty()) {
                            Text(
                                text = "库存还是空的。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            pantryItems.forEach { row ->
                                Text(
                                    text = "· ${row.ingredient.name} ${row.lot.gramsAvailable.roundToInt()}${row.ingredient.unitLabel}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
                Button(
                    onClick = { showPantryDialog = true },
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("录入库存食材", maxLines = 1)
                }
            }

            OnboardingStep.FIRST_MEAL -> {
                Text(
                    text = "按刚建的成员与库存，生成今天的第一餐。之后在「食谱」页可以换菜、锁定，或按库存重新调整。",
                    style = MaterialTheme.typography.bodyMedium
                )
                Button(
                    onClick = {
                        firstMealRequested = true
                        viewModel.generateFirstMeal()
                    },
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.RestaurantMenu, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (firstMealRequested) "重新生成第一餐" else "生成第一餐", maxLines = 1)
                }
                SwissPanel {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // 只展示点过「生成第一餐」后的今日菜单，避免把启动时预生成的明日菜单误报成第一餐
                        val meals = if (firstMealRequested && dailyPlanState.selectedTab == PlanDayTab.TODAY) {
                            dailyPlanState.meals
                        } else {
                            emptyList()
                        }
                        if (meals.isEmpty()) {
                            Text(
                                text = if (firstMealRequested) {
                                    "正在生成，或当前忌口/辣度下暂无可用菜品，可完成引导后在「食谱」页查看。"
                                } else {
                                    "点上方按钮生成今天的菜单。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            meals.forEach { meal ->
                                Text(
                                    text = "${MealSlotRules.slotLabel(meal.slotKey)} · ${meal.recipe.recipe.name}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (step != OnboardingStep.MEMBER) {
                TextButton(onClick = { step = OnboardingRules.previousStep(step) }) {
                    Text("上一步")
                }
            } else {
                Spacer(modifier = Modifier.width(1.dp))
            }
            when (step) {
                OnboardingStep.MEMBER -> Button(
                    onClick = { step = OnboardingRules.nextStep(step, members.size) },
                    enabled = OnboardingRules.canAdvance(step, members.size),
                    shape = RoundedCornerShape(4.dp)
                ) { Text("下一步", maxLines = 1) }

                OnboardingStep.PANTRY -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { step = OnboardingRules.nextStep(step, members.size) },
                        shape = RoundedCornerShape(4.dp)
                    ) { Text("跳过这步", maxLines = 1) }
                    Button(
                        onClick = { step = OnboardingRules.nextStep(step, members.size) },
                        shape = RoundedCornerShape(4.dp)
                    ) { Text("下一步", maxLines = 1) }
                }

                OnboardingStep.FIRST_MEAL -> Button(
                    onClick = { viewModel.finishOnboarding() },
                    shape = RoundedCornerShape(4.dp)
                ) { Text("完成，开始使用", maxLines = 1) }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }

    if (showMemberDialog) {
        FamilyMemberEditorDialog(
            initial = null,
            onDismiss = { showMemberDialog = false },
            onSave = { member ->
                viewModel.saveFamilyMember(member)
                showMemberDialog = false
            }
        )
    }

    if (showPantryDialog) {
        AddPantryDialog(
            ingredients = allIngredients,
            onDismiss = { showPantryDialog = false },
            onConfirmExisting = { ingredient, grams ->
                viewModel.addPantryLot(ingredient.id, grams, ingredient.shelfLifeDays)
                showPantryDialog = false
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
                showPantryDialog = false
            }
        )
    }
}
