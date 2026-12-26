package com.xiangmeal.planner.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.domain.NutritionFillInput
import com.xiangmeal.planner.domain.NutritionFillRules
import com.xiangmeal.planner.domain.NutritionSourceTags

/**
 * 「补全营养」对话框：按每 100 克手动录入，来源和出处必填。
 * 数值由 NutritionFillRules 校验，不合法时整体拒绝，未填的保持未知。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NutritionFillDialog(
    ingredient: IngredientEntity,
    onDismiss: () -> Unit,
    onSave: (NutritionFillInput) -> Unit
) {
    var calories by remember(ingredient.id) { mutableStateOf(ingredient.caloriesPer100g?.toString().orEmpty()) }
    var protein by remember(ingredient.id) { mutableStateOf(ingredient.proteinPer100g?.toString().orEmpty()) }
    var carbs by remember(ingredient.id) { mutableStateOf(ingredient.carbsPer100g?.toString().orEmpty()) }
    var fat by remember(ingredient.id) { mutableStateOf(ingredient.fatPer100g?.toString().orEmpty()) }
    var fiber by remember(ingredient.id) { mutableStateOf(ingredient.fiberPer100g?.toString().orEmpty()) }
    var sodium by remember(ingredient.id) { mutableStateOf(ingredient.sodiumMgPer100g?.toString().orEmpty()) }
    var source by remember(ingredient.id) { mutableStateOf(if (ingredient.nutritionSource == IngredientEntity.NUTRITION_SOURCE_UNVERIFIED) "" else ingredient.nutritionSource) }
    var reference by remember(ingredient.id) { mutableStateOf(ingredient.nutritionReference.orEmpty()) }
    // 来源标记：留空 = 默认的「已核实」；只能从固定枚举里点选（历史自由填写值不回显为选中）
    var sourceTag by remember(ingredient.id) {
        mutableStateOf(ingredient.nutritionSourceTag.takeIf { NutritionSourceTags.isOption(it) }.orEmpty())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("补全营养：${ingredient.name}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "按每 100 克可食部填写。四项基础营养、来源和出处必填；膳食纤维和钠可以留空（保持未知）。不要填 AI 生成或估计的数字。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                NumberField("热量 (kcal)", calories) { calories = it }
                NumberField("蛋白质 (g)", protein) { protein = it }
                NumberField("碳水 (g)", carbs) { carbs = it }
                NumberField("脂肪 (g)", fat) { fat = it }
                NumberField("膳食纤维 (g，可留空)", fiber) { fiber = it }
                NumberField("钠 (mg，可留空)", sodium) { sodium = it }
                OutlinedTextField(
                    value = source,
                    onValueChange = { source = it },
                    label = { Text("数据来源（如：中国食物成分表）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "来源标记（固定选项，可留空；不选按「${IngredientEntity.NUTRITION_TAG_VERIFIED_DEFAULT}」记录。当前记录：${NutritionFillRules.displayTag(ingredient) ?: "未核实"}）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    NutritionSourceTags.OPTIONS.forEach { option ->
                        FilterChip(
                            selected = sourceTag.trim() == option,
                            onClick = { sourceTag = if (sourceTag.trim() == option) "" else option },
                            shape = RoundedCornerShape(4.dp),
                            label = { Text(option) }
                        )
                    }
                }
                OutlinedTextField(
                    value = reference,
                    onValueChange = { reference = it },
                    label = { Text("具体出处（书名、版本、页码或链接）") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    NutritionFillInput(
                        calories = calories, protein = protein, carbs = carbs, fat = fat,
                        fiber = fiber, sodiumMg = sodium, source = source, reference = reference,
                        sourceTag = sourceTag
                    )
                )
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it) },
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

/** 入口：当日菜单里有营养未知的食材时显示 */
@Composable
fun NutritionFillEntry(
    reviewIngredients: List<IngredientEntity>,
    onFill: (IngredientEntity) -> Unit
) {
    if (reviewIngredients.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "需核实或补全的食材：" + reviewIngredients.joinToString("、") {
                "${it.name}（${it.nutritionState.label}）"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            reviewIngredients.take(3).forEach { ingredient ->
                TextButton(onClick = { onFill(ingredient) }) {
                    Text("核实「${ingredient.name}」")
                }
            }
        }
    }
}
