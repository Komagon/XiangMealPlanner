package com.xiangmeal.planner.ui.screens

import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xiangmeal.planner.data.local.dao.RecipeWithIngredients
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.IngredientNutritionState
import com.xiangmeal.planner.data.remote.ImportedRecipeDraft
import com.xiangmeal.planner.data.remote.RecipeWebImporter
import com.xiangmeal.planner.domain.NutritionFillRules
import com.xiangmeal.planner.ui.theme.SwissMetric
import com.xiangmeal.planner.ui.theme.SwissMetricStrip
import com.xiangmeal.planner.ui.theme.SwissPanel
import com.xiangmeal.planner.ui.theme.SwissSectionHeader
import com.xiangmeal.planner.ui.viewmodel.MainViewModel
import kotlin.math.roundToInt

private enum class CatalogMealFilter(val mealType: String, val label: String) {
    BREAKFAST("BREAKFAST", "早餐"),
    LUNCH("LUNCH", "中餐"),
    DINNER("DINNER", "晚餐")
}

@Composable
fun RecipeCatalogScreen(viewModel: MainViewModel) {
    val allRecipes by viewModel.allRecipes.collectAsState()
    val allIngredients by viewModel.allIngredients.collectAsState()
    val dailyPlanState by viewModel.dailyPlanState.collectAsState()
    val webImportLoading by viewModel.webImportLoading.collectAsState()
    val importedDraft by viewModel.importedRecipeDraft.collectAsState()

    var selectedMealIndex by remember { mutableIntStateOf(1) } // 默认展示中餐
    var searchQuery by remember { mutableStateOf("") }
    var selectedCuisine by remember { mutableStateOf("全部") }
    var showAddDialog by remember { mutableStateOf(false) }
    var recipeToDelete by remember { mutableStateOf<RecipeWithIngredients?>(null) }

    val selectedFilter = CatalogMealFilter.entries[selectedMealIndex]

    val breakfastCount = remember(allRecipes) { allRecipes.count { it.recipe.mealType == "BREAKFAST" } }
    val lunchCount = remember(allRecipes) { allRecipes.count { it.recipe.mealType == "LUNCH" } }
    val dinnerCount = remember(allRecipes) { allRecipes.count { it.recipe.mealType == "DINNER" } }
    val customCount = remember(allRecipes) { allRecipes.count { it.recipe.id >= 1000L } }

    val mealScopedRecipes = remember(allRecipes, selectedFilter.mealType) {
        allRecipes.filter { it.recipe.mealType == selectedFilter.mealType }
    }
    val cuisineOptions = remember(mealScopedRecipes) {
        val list = mealScopedRecipes.map { it.recipe.cuisine }.distinct().sorted()
        listOf("全部") + list
    }
    if (selectedCuisine !in cuisineOptions) {
        selectedCuisine = "全部"
    }

    val displayedRecipes = remember(mealScopedRecipes, selectedCuisine, searchQuery) {
        val queryTrimmed = searchQuery.trim()
        mealScopedRecipes.filter { item ->
            val cuisineMatch = selectedCuisine == "全部" || item.recipe.cuisine == selectedCuisine
            val queryMatch = queryTrimmed.isEmpty() ||
                item.recipe.name.contains(queryTrimmed, ignoreCase = true) ||
                item.recipe.cuisine.contains(queryTrimmed, ignoreCase = true) ||
                item.recipe.flavorTag.contains(queryTrimmed, ignoreCase = true) ||
                item.ingredients.any { it.ingredient.name.contains(queryTrimmed, ignoreCase = true) }
            cuisineMatch && queryMatch
        }.sortedWith(compareByDescending<RecipeWithIngredients> { it.recipe.id >= 1000L }.thenBy { it.recipe.name })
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
                        text = "食谱名单",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "按早中晚分类检索，支持自主新增菜谱",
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
                    Text("新增食谱", maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            SwissMetricStrip(
                metrics = listOf(
                    SwissMetric(value = "${allRecipes.size}", label = "收录总数"),
                    SwissMetric(value = "${mealScopedRecipes.size}", label = "${selectedFilter.label}菜谱"),
                    SwissMetric(value = "$customCount", label = "自创菜谱", accent = customCount > 0)
                )
            )

            Spacer(modifier = Modifier.height(10.dp))
            WebRecipeImportCard(
                loading = webImportLoading,
                draft = importedDraft,
                planTabLabel = dailyPlanState.selectedTab.label,
                onImportUrl = { url -> viewModel.importRecipeFromUrl(url) },
                onAdoptDraft = { draft, assignToPlan ->
                    viewModel.adoptImportedRecipe(draft, assignToPlan)
                    selectedMealIndex = CatalogMealFilter.entries
                        .indexOfFirst { it.mealType == draft.mealType }
                        .coerceAtLeast(0)
                },
                onClearDraft = { viewModel.clearImportedRecipeDraft() }
            )

            Spacer(modifier = Modifier.height(10.dp))
            TabRow(
                selectedTabIndex = selectedMealIndex,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                CatalogMealFilter.entries.forEachIndexed { index, tab ->
                    val count = when (tab) {
                        CatalogMealFilter.BREAKFAST -> breakfastCount
                        CatalogMealFilter.LUNCH -> lunchCount
                        CatalogMealFilter.DINNER -> dinnerCount
                    }
                    Tab(
                        selected = selectedMealIndex == index,
                        onClick = { selectedMealIndex = index },
                        text = { Text("${tab.label} ($count)") }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("搜索菜名、菜系、口味或食材") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                cuisineOptions.forEach { cuisine ->
                    FilterChip(
                        selected = selectedCuisine == cuisine,
                        onClick = { selectedCuisine = cuisine },
                        shape = RoundedCornerShape(4.dp),
                        label = { Text(cuisine) }
                    )
                }
            }
        }

        item {
            SwissSectionHeader(
                title = "${selectedFilter.label}名单",
                trailing = "匹配 ${displayedRecipes.size} 道",
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (displayedRecipes.isEmpty()) {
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
                            imageVector = Icons.Default.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "没有找到匹配的${selectedFilter.label}菜谱",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "可重置筛选条件，或点击下方把自创菜式加入名单。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (searchQuery.isNotBlank() || selectedCuisine != "全部") {
                                OutlinedButton(
                                    onClick = {
                                        searchQuery = ""
                                        selectedCuisine = "全部"
                                    },
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text("清空筛选")
                                }
                            }
                            Button(
                                onClick = { showAddDialog = true },
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text("新增食谱")
                            }
                        }
                    }
                }
            }
        } else {
            items(displayedRecipes, key = { it.recipe.id }) { item ->
                CatalogRecipeCard(
                    item = item,
                    planTabLabel = dailyPlanState.selectedTab.label,
                    onAddToCurrentPlan = {
                        val slotKey = when {
                            item.recipe.mealType == "BREAKFAST" -> "BREAKFAST"
                            item.recipe.dishRole == "SOUP" -> "${item.recipe.mealType}_SOUP"
                            else -> "${item.recipe.mealType}_1"
                        }
                        viewModel.selectSpecificMeal(slotKey, item.recipe.id, item.recipe.name)
                    },
                    onDeleteCustom = if (item.recipe.id >= 1000L) {
                        { recipeToDelete = item }
                    } else null
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    if (showAddDialog) {
        AddCustomRecipeDialog(
            defaultMealType = selectedFilter.mealType,
            planTabLabel = dailyPlanState.selectedTab.label,
            existingIngredients = allIngredients,
            onDismiss = { showAddDialog = false },
            onSave = { name, cuisine, mealType, dishRole, spiceLevel, cookMinutes, flavorTag, solarTermTags, tip, steps, ingGrams, newIngs, assignToPlan ->
                viewModel.addCustomRecipe(
                    name = name,
                    cuisine = cuisine,
                    mealType = mealType,
                    dishRole = dishRole,
                    spiceLevel = spiceLevel,
                    cookMinutes = cookMinutes,
                    flavorTag = flavorTag,
                    solarTermTags = solarTermTags,
                    tip = tip,
                    steps = steps,
                    ingredientGrams = ingGrams,
                    newIngredientNames = newIngs,
                    assignToCurrentPlan = assignToPlan
                )
                showAddDialog = false
                selectedMealIndex = CatalogMealFilter.entries.indexOfFirst { it.mealType == mealType }.coerceAtLeast(0)
            }
        )
    }

    recipeToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { recipeToDelete = null },
            title = { Text("删除自创菜谱") },
            text = { Text("确定要删除「${target.recipe.name}」吗？删除后也会从引用该菜谱的食谱计划中移除。") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteCustomRecipe(target.recipe.id, target.recipe.name)
                        recipeToDelete = null
                    },
                    shape = RoundedCornerShape(4.dp)
                ) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { recipeToDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun CatalogRecipeCard(
    item: RecipeWithIngredients,
    planTabLabel: String,
    onAddToCurrentPlan: () -> Unit,
    onDeleteCustom: (() -> Unit)?
) {
    var expanded by remember { mutableStateOf(false) }
    val recipe = item.recipe
    val isCustom = recipe.id >= 1000L
    val roleLabel = when (recipe.dishRole) {
        "MEAT" -> "荤菜"
        "VEG" -> "素菜"
        "SOUP" -> "汤品"
        else -> "主食"
    }
    val spiceLabel = when (recipe.spiceLevel) {
        0 -> "清淡"
        1 -> "微辣"
        2 -> "中辣"
        else -> "重辣"
    }

    SwissPanel(
        modifier = Modifier
            .animateContentSize()
            .clickable { expanded = !expanded },
        borderColor = if (isCustom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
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
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = recipe.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (isCustom) {
                            Text(
                                text = "自创",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Text(
                        text = "${recipe.cuisine} · $roleLabel · $spiceLabel · ${recipe.cookMinutes}分钟",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onDeleteCustom != null) {
                    IconButton(onClick = onDeleteCustom) {
                        Icon(Icons.Default.Delete, contentDescription = "删除自创菜谱")
                    }
                }
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "收起详情" else "展开详情"
                    )
                }
            }

            if (recipe.flavorTag.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(
                        onClick = { expanded = !expanded },
                        shape = RoundedCornerShape(4.dp),
                        label = { Text(recipe.flavorTag) }
                    )
                    if (recipe.solarTermTags.isNotBlank()) {
                        AssistChip(
                            onClick = { expanded = !expanded },
                            shape = RoundedCornerShape(4.dp),
                            label = { Text("节气：${recipe.solarTermTags}") }
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                if (item.ingredients.isNotEmpty()) {
                    Text(
                        "所需食材（单人份参考）：",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = item.ingredients.joinToString("、") {
                            val tag = NutritionFillRules.displayTag(it.ingredient)
                                ?.takeIf { t -> it.ingredient.nutritionSourceTag.isNotBlank() }
                            "${it.ingredient.name} ${it.ref.grams.roundToInt()}${it.ingredient.unitLabel}" +
                                when {
                                    tag != null -> "（$tag）"
                                    it.ingredient.nutritionState != IngredientNutritionState.VERIFIED ->
                                        "（${it.ingredient.nutritionState.label}）"
                                    else -> ""
                                }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (item.hasIncompleteNutrition) {
                    Text(
                        text = "已核实部分：${item.verifiedTotalCalories.roundToInt()} kcal · 蛋白 ${item.verifiedTotalProtein.roundToInt()}g · 碳水 ${item.verifiedTotalCarbs.roundToInt()}g · 脂肪 ${item.verifiedTotalFat.roundToInt()}g",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    if (item.hasUnverifiedReferenceNutrition) {
                        Text(
                            text = "未核实参考值（不计入已核实合计）：${item.unverifiedReferenceCalories.roundToInt()} kcal · 蛋白 ${item.unverifiedReferenceProtein.roundToInt()}g · 碳水 ${item.unverifiedReferenceCarbs.roundToInt()}g · 脂肪 ${item.unverifiedReferenceFat.roundToInt()}g",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (item.hasUnknownNutrition) {
                        Text(
                            text = "配方含完全未知营养的食材，以上数值不完整。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                } else if (item.verifiedTotalCalories > 0.0) {
                    Text(
                        text = "已核实营养：${item.verifiedTotalCalories.roundToInt()} kcal · 蛋白 ${item.verifiedTotalProtein.roundToInt()}g · 碳水 ${item.verifiedTotalCarbs.roundToInt()}g · 脂肪 ${item.verifiedTotalFat.roundToInt()}g",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (recipe.steps.isNotBlank()) {
                    Text(
                        "做法简介：",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = recipe.steps,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (recipe.tip.isNotBlank()) {
                    Text(
                        text = "提示：${recipe.tip}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(
                    onClick = onAddToCurrentPlan,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("加入「$planTabLabel」")
                }
                }
            }
        }
    }
}

@Composable
private fun AddCustomRecipeDialog(
    defaultMealType: String,
    planTabLabel: String,
    existingIngredients: List<IngredientEntity>,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        cuisine: String,
        mealType: String,
        dishRole: String,
        spiceLevel: Int,
        cookMinutes: Int,
        flavorTag: String,
        solarTermTags: String,
        tip: String,
        steps: String,
        ingredientGrams: List<Pair<Long, Double>>,
        newIngredientNames: List<Pair<String, Double>>,
        assignToPlan: Boolean
    ) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var cuisine by remember { mutableStateOf("自创私房") }
    var mealType by remember { mutableStateOf(defaultMealType) }
    var dishRole by remember { mutableStateOf(if (defaultMealType == "BREAKFAST") "MAIN" else "MEAT") }
    var spiceLevel by remember { mutableIntStateOf(1) }
    var cookMinutesText by remember { mutableStateOf("20") }
    var flavorTag by remember { mutableStateOf("家常自创") }
    var solarTermTags by remember { mutableStateOf("四季") }
    var tip by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf("") }
    var assignToPlan by remember { mutableStateOf(false) }

    // 勾选现有食材并记录克数
    var ingredientSearch by remember { mutableStateOf("") }
    val selectedIngGrams = remember { mutableStateMapOf<Long, String>() }

    // 快速输入尚未收录的新食材（每行或逗号分隔，可选）
    var newIngInput by remember { mutableStateOf("") }

    val cuisines = listOf("自创私房", "湘菜", "川菜", "粤菜", "鲁菜", "苏菜", "浙菜", "闽菜", "徽菜", "家常")
    val mealOptions = listOf("BREAKFAST" to "早餐", "LUNCH" to "中餐", "DINNER" to "晚餐")
    val roleOptions = listOf("MAIN" to "主食", "MEAT" to "荤菜", "VEG" to "素菜", "SOUP" to "汤品")
    val spiceOptions = listOf(0 to "清淡", 1 to "微辣", 2 to "中辣", 3 to "重辣")

    val filteredIngredients = remember(existingIngredients, ingredientSearch) {
        val query = ingredientSearch.trim()
        existingIngredients.filter {
            query.isEmpty() || it.name.contains(query, ignoreCase = true)
        }.take(10)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自主添加新食谱") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("菜谱名称 *（如：外婆紫苏焖鸭）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("所属餐次", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    mealOptions.forEach { (key, label) ->
                        FilterChip(
                            selected = mealType == key,
                            onClick = { mealType = key },
                            shape = RoundedCornerShape(4.dp),
                            label = { Text(label) }
                        )
                    }
                }

                Text("菜品角色", style = MaterialTheme.typography.labelMedium)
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

                Text("菜系归属", style = MaterialTheme.typography.labelMedium)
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

                Text("辣度等级", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    spiceOptions.forEach { (level, label) ->
                        FilterChip(
                            selected = spiceLevel == level,
                            onClick = { spiceLevel = level },
                            shape = RoundedCornerShape(4.dp),
                            label = { Text(label) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = cookMinutesText,
                        onValueChange = { cookMinutesText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("耗时（分钟）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = flavorTag,
                        onValueChange = { flavorTag = it },
                        label = { Text("口味标签") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = solarTermTags,
                    onValueChange = { solarTermTags = it },
                    label = { Text("适宜节气（默认：四季）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Text("选择已有食材（点击勾选，可修改用量）", style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(
                    value = ingredientSearch,
                    onValueChange = { ingredientSearch = it },
                    label = { Text("搜索食材库") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    filteredIngredients.forEach { ing ->
                        val isPicked = selectedIngGrams.containsKey(ing.id)
                        FilterChip(
                            selected = isPicked,
                            onClick = {
                                if (isPicked) {
                                    selectedIngGrams.remove(ing.id)
                                } else {
                                    selectedIngGrams[ing.id] = "150"
                                }
                            },
                            shape = RoundedCornerShape(4.dp),
                            label = { Text(ing.name) }
                        )
                    }
                }
                if (selectedIngGrams.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        selectedIngGrams.entries.toList().forEach { (ingId, gramsStr) ->
                            val ing = existingIngredients.firstOrNull { it.id == ingId } ?: return@forEach
                            OutlinedTextField(
                                value = gramsStr,
                                onValueChange = { selectedIngGrams[ingId] = it.filter { ch -> ch.isDigit() || ch == '.' } },
                                label = { Text("${ing.name} 用量（${ing.unitLabel}）") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = newIngInput,
                    onValueChange = { newIngInput = it },
                    label = { Text("新增未收录食材（逗号分隔，如：紫苏、仔鸭）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = steps,
                    onValueChange = { steps = it },
                    label = { Text("做法步骤（可选）") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tip,
                    onValueChange = { tip = it },
                    label = { Text("小贴士（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { assignToPlan = !assignToPlan }
                ) {
                    Checkbox(checked = assignToPlan, onCheckedChange = { assignToPlan = it })
                    Text("保存后同时加入「$planTabLabel」", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val ingPairs = selectedIngGrams.map { (id, text) ->
                        id to (text.toDoubleOrNull() ?: 150.0)
                    }
                    val newIngPairs = newIngInput
                        .split("、", ",", "，", " ")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .map { it to 150.0 }
                    val mins = (cookMinutesText.toIntOrNull() ?: 20).coerceIn(1, 300)
                    onSave(
                        name.trim(),
                        cuisine,
                        mealType,
                        dishRole,
                        spiceLevel,
                        mins,
                        flavorTag,
                        solarTermTags,
                        tip,
                        steps,
                        ingPairs,
                        newIngPairs,
                        assignToPlan
                    )
                },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(4.dp)
            ) {
                Text("保存食谱")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun WebRecipeImportCard(
    loading: Boolean,
    draft: ImportedRecipeDraft?,
    planTabLabel: String,
    onImportUrl: (String) -> Unit,
    onAdoptDraft: (ImportedRecipeDraft, Boolean) -> Unit,
    onClearDraft: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var expanded by remember { mutableStateOf(false) }
    var siteUrl by remember { mutableStateOf("") }
    var siteKeyword by remember { mutableStateOf("") }

    SwissPanel(
        modifier = Modifier.animateContentSize(),
        borderColor = if (draft != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Language,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = "第三方菜谱网站导入与搜索",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "粘贴任意菜谱网页链接即可解析导入或站内搜索",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded || draft != null) "收起" else "展开")
                }
            }

            AnimatedVisibility(
                visible = expanded || draft != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = siteUrl,
                        onValueChange = { siteUrl = it },
                        label = { Text("粘贴第三方菜谱网站或具体菜谱页链接") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    val pasted = clipboard.getText()?.text?.trim().orEmpty()
                                    if (pasted.isNotEmpty()) {
                                        siteUrl = pasted
                                    } else {
                                        Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            ) {
                                Icon(Icons.Default.ContentPaste, contentDescription = "粘贴链接")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = siteKeyword,
                        onValueChange = { siteKeyword = it },
                        label = { Text("站内搜索关键词（可选，如：番茄牛腩）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onImportUrl(siteUrl) },
                            enabled = !loading && siteUrl.isNotBlank(),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (loading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Text("导入该链接")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val normalized = RecipeWebImporter.normalizeUrl(siteUrl)
                                val searchQuery = RecipeWebImporter.buildSiteSearchQuery(siteUrl, siteKeyword)
                                val launched = runCatching {
                                    if (searchQuery != null) {
                                        context.startActivity(
                                            Intent(Intent.ACTION_WEB_SEARCH).apply {
                                                putExtra(SearchManager.QUERY, searchQuery)
                                            }
                                        )
                                    } else {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
                                    }
                                }.isSuccess
                                if (!launched) {
                                    Toast.makeText(context, "未找到可用的浏览器或搜索应用", Toast.LENGTH_SHORT).show()
                                }
                            },
                            enabled = siteUrl.isNotBlank() && RecipeWebImporter.extractHost(siteUrl) != null,
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (siteKeyword.isBlank()) "打开网站" else "站内搜索", maxLines = 1)
                        }
                    }

                    draft?.let { parsed ->
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                        SwissPanel(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${parsed.name} · ${parsed.cookMinutes}分钟",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "来源：${parsed.siteName} · ${parsed.cuisine}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                if (parsed.ingredients.isNotEmpty()) {
                                    Text(
                                        text = "识别食材：" + parsed.ingredients.joinToString("、") {
                                            "${it.first}${it.second.roundToInt()}g"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (parsed.steps.isNotBlank()) {
                                    Text(
                                        text = parsed.steps.take(180) + if (parsed.steps.length > 180) "..." else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { onAdoptDraft(parsed, true) },
                                        shape = RoundedCornerShape(4.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("加入$planTabLabel")
                                    }
                                    OutlinedButton(
                                        onClick = { onAdoptDraft(parsed, false) },
                                        shape = RoundedCornerShape(4.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("仅存名单")
                                    }
                                }
                                TextButton(
                                    onClick = onClearDraft,
                                    modifier = Modifier.align(Alignment.End)
                                ) {
                                    Text("取消预览")
                                }
                            }
                        }
                    }

                    Text(
                        text = "提示：支持自动解析含 Schema.org Recipe 数据的菜谱详情页，其它站点会自动提取标题与简介；若目标站点限制抓取，可直接用「站内搜索」查找后再粘贴具体菜谱链接导入。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
