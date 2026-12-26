package com.xiangmeal.planner.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.xiangmeal.planner.ai.AiPantryCommand
import com.xiangmeal.planner.ai.AiProviderPreset
import com.xiangmeal.planner.ai.AiRecipeSuggestion
import com.xiangmeal.planner.ai.AiShoppingInsight
import com.xiangmeal.planner.data.local.dao.PantryItemWithIngredient
import com.xiangmeal.planner.data.local.dao.RecipeWithIngredients
import com.xiangmeal.planner.data.local.dao.ShoppingItemWithIngredient
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.PantryItemEntity
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.data.preferences.UserProfile
import com.xiangmeal.planner.data.remote.ImportedRecipeDraft
import com.xiangmeal.planner.data.remote.RecipeWebImporter
import com.xiangmeal.planner.di.AppContainer
import com.xiangmeal.planner.domain.HouseholdNutritionTarget
import com.xiangmeal.planner.domain.NutritionCalculator
import com.xiangmeal.planner.domain.SolarTermHelper
import com.xiangmeal.planner.domain.SolarTermInfo
import com.xiangmeal.planner.reminder.NotificationHelper
import com.xiangmeal.planner.reminder.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class PlanDayTab(val label: String, val offsetDays: Long) {
    TODAY("今日食谱", 0),
    TOMORROW("明日规划", 1)
}

data class DailyPlanMealDisplay(
    val slotKey: String,
    val baseMeal: String, // BREAKFAST, LUNCH, DINNER
    val recipe: RecipeWithIngredients,
    val servings: Double
)

data class DailyPlanUiState(
    val selectedTab: PlanDayTab = PlanDayTab.TOMORROW,
    val date: LocalDate = LocalDate.now().plusDays(1),
    val isLocked: Boolean = false,
    val lunchCombo: MealComboPreset = MealComboPreset.MEAT_VEG,
    val dinnerCombo: MealComboPreset = MealComboPreset.TWO_ONE_SOUP,
    val meals: List<DailyPlanMealDisplay> = emptyList(),
    val solarTerm: SolarTermInfo = SolarTermHelper.getSolarTerm(LocalDate.now().plusDays(1)),
    val seasonalRecommendations: List<RecipeWithIngredients> = emptyList(),
    val householdTarget: HouseholdNutritionTarget = NutritionCalculator.calculateHouseholdTarget(emptyList(), UserProfile()),
    val totalCalories: Double = 0.0,
    val totalProtein: Double = 0.0,
    val totalCarbs: Double = 0.0,
    val totalFat: Double = 0.0,
    val totalSodiumMg: Double = 0.0,
    /** 当日菜单里有食材营养未知，合计只是已知部分，界面必须提示「含未知数据」 */
    val hasUnknownNutrition: Boolean = false
)

class MainViewModel(
    private val appContext: Context,
    private val container: AppContainer
) : ViewModel() {

    private val _selectedDayTab = MutableStateFlow(PlanDayTab.TOMORROW)
    private val _shoppingDaysAhead = MutableStateFlow(1)

    init {
        viewModelScope.launch {
            val initialDays = container.userPreferences.userProfileFlow.first().shoppingDaysAhead.coerceIn(1, 3)
            _shoppingDaysAhead.value = initialDays
        }
    }
    private val _statusMessage = MutableStateFlow<String?>(null)
    private val _unmatchedPantryNames = MutableStateFlow<List<String>>(emptyList())
    private val _aiLoading = MutableStateFlow(false)
    private val _aiRecipeSuggestions = MutableStateFlow<List<AiRecipeSuggestion>>(emptyList())
    private val _aiPantryDraftCommands = MutableStateFlow<List<AiPantryCommand>>(emptyList())
    private val _aiShoppingInsight = MutableStateFlow<AiShoppingInsight?>(null)
    private val _webImportLoading = MutableStateFlow(false)
    private val _importedRecipeDraft = MutableStateFlow<ImportedRecipeDraft?>(null)

    val selectedDayTab: StateFlow<PlanDayTab> = _selectedDayTab
    val shoppingDaysAhead: StateFlow<Int> = _shoppingDaysAhead
    val statusMessage: StateFlow<String?> = _statusMessage
    val unmatchedPantryNames: StateFlow<List<String>> = _unmatchedPantryNames
    val aiLoading: StateFlow<Boolean> = _aiLoading
    val aiRecipeSuggestions: StateFlow<List<AiRecipeSuggestion>> = _aiRecipeSuggestions
    val aiPantryDraftCommands: StateFlow<List<AiPantryCommand>> = _aiPantryDraftCommands
    val aiShoppingInsight: StateFlow<AiShoppingInsight?> = _aiShoppingInsight
    val webImportLoading: StateFlow<Boolean> = _webImportLoading
    val importedRecipeDraft: StateFlow<ImportedRecipeDraft?> = _importedRecipeDraft

    val userProfile: StateFlow<UserProfile> = container.userPreferences.userProfileFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserProfile())

    val familyMembers: StateFlow<List<FamilyMemberEntity>> = container.database.familyMemberDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allRecipes: StateFlow<List<RecipeWithIngredients>> =
        container.database.recipeDao().observeAllRecipesWithIngredients()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allIngredients: StateFlow<List<IngredientEntity>> = container.database.ingredientDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pantryItems: StateFlow<List<PantryItemWithIngredient>> = container.database.pantryDao().observeAllWithIngredient()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val shoppingItems: StateFlow<List<ShoppingItemWithIngredient>> = container.database.shoppingDao().observeAllWithIngredient()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val dailyPlanState: StateFlow<DailyPlanUiState> = _selectedDayTab.flatMapLatest { tab ->
        val date = LocalDate.now().plusDays(tab.offsetDays)
        val epochDay = date.toEpochDay()
        val solarTerm = SolarTermHelper.getSolarTerm(date)
        combine(
            container.database.mealPlanDao().observePlan(epochDay),
            container.database.mealPlanDao().observePlanItems(epochDay),
            allRecipes,
            familyMembers,
            userProfile
        ) { plan, items, recipes, members, profile ->
            val recipeMap = recipes.associateBy { it.recipe.id }
            val resolved = items.sortedBy { slotSortKey(it.mealType) }
                .mapNotNull { item ->
                    val base = when {
                        item.mealType.startsWith("LUNCH") -> "LUNCH"
                        item.mealType.startsWith("DINNER") -> "DINNER"
                        else -> "BREAKFAST"
                    }
                    recipeMap[item.recipeId]?.let {
                        DailyPlanMealDisplay(item.mealType, base, it, item.servings)
                    }
                }
            val household = NutritionCalculator.calculateHouseholdTarget(members, profile)
            val seasonal = recipes.filter { r ->
                SolarTermHelper.matchesRecipe(
                    solarTerm,
                    r.recipe.solarTermTags,
                    r.recipe.name,
                    r.recipe.flavorTag,
                    r.recipe.tip
                ) && r.recipe.spiceLevel <= household.effectiveSpiceLevel
            }.take(4)

            val hasLunch = resolved.any { it.baseMeal == "LUNCH" }
            val hasDinner = resolved.any { it.baseMeal == "DINNER" }
            val stapleFactor = household.stapleRiceFactor
            val stapleWhiteGrams = (if (hasLunch) LUNCH_WHITE_RICE_G * stapleFactor else 0.0) +
                (if (hasDinner) DINNER_WHITE_RICE_G * stapleFactor else 0.0)
            val stapleBrownGrams = (if (hasLunch) LUNCH_BROWN_RICE_G * stapleFactor else 0.0) +
                (if (hasDinner) DINNER_BROWN_RICE_G * stapleFactor else 0.0)
            val stapleCalories = stapleWhiteGrams * WHITE_RICE_KCAL_PER_G + stapleBrownGrams * BROWN_RICE_KCAL_PER_G
            val stapleProtein = stapleWhiteGrams * WHITE_RICE_PROTEIN_PER_G + stapleBrownGrams * BROWN_RICE_PROTEIN_PER_G
            val stapleCarbs = stapleWhiteGrams * WHITE_RICE_CARBS_PER_G + stapleBrownGrams * BROWN_RICE_CARBS_PER_G
            val stapleFat = stapleWhiteGrams * WHITE_RICE_FAT_PER_G + stapleBrownGrams * BROWN_RICE_FAT_PER_G
            val stapleSodium = stapleWhiteGrams * WHITE_RICE_SODIUM_MG_PER_G + stapleBrownGrams * BROWN_RICE_SODIUM_MG_PER_G

            var sumCalories = stapleCalories
            var sumProtein = stapleProtein
            var sumCarbs = stapleCarbs
            var sumFat = stapleFat
            var sumSodium = stapleSodium
            var hasUnknownNutrition = false
            for (meal in resolved) {
                val factor = meal.servings
                sumCalories += meal.recipe.totalCalories * factor
                sumProtein += meal.recipe.totalProtein * factor
                sumCarbs += meal.recipe.totalCarbs * factor
                sumFat += meal.recipe.totalFat * factor
                sumSodium += meal.recipe.totalSodiumMg * factor
                if (meal.recipe.hasUnknownNutrition) hasUnknownNutrition = true
            }

            DailyPlanUiState(
                selectedTab = tab,
                date = date,
                isLocked = plan?.isLocked ?: false,
                lunchCombo = profile.lunchCombo,
                dinnerCombo = profile.dinnerCombo,
                meals = resolved,
                solarTerm = solarTerm,
                seasonalRecommendations = seasonal,
                householdTarget = household,
                totalCalories = sumCalories,
                totalProtein = sumProtein,
                totalCarbs = sumCarbs,
                totalFat = sumFat,
                totalSodiumMg = sumSodium,
                hasUnknownNutrition = hasUnknownNutrition
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DailyPlanUiState())

    private fun slotSortKey(slotKey: String): Int = when {
        slotKey == "BREAKFAST" -> 0
        slotKey == "LUNCH_1" || slotKey == "LUNCH" -> 10
        slotKey == "LUNCH_2" -> 11
        slotKey == "LUNCH_3" -> 12
        slotKey == "LUNCH_SOUP" -> 19
        slotKey == "DINNER_1" || slotKey == "DINNER" -> 20
        slotKey == "DINNER_2" -> 21
        slotKey == "DINNER_3" -> 22
        slotKey == "DINNER_SOUP" -> 29
        else -> 99
    }

    fun selectDayTab(tab: PlanDayTab) {
        _selectedDayTab.value = tab
        viewModelScope.launch {
            val epochDay = LocalDate.now().plusDays(tab.offsetDays).toEpochDay()
            container.mealPlanGenerator.generateForDate(epochDay, userProfile.first())
        }
    }

    fun selectTomorrowPlan() {
        selectDayTab(PlanDayTab.TOMORROW)
    }

    fun setMealCombo(baseMeal: String, combo: MealComboPreset) {
        viewModelScope.launch {
            val current = userProfile.first()
            val updated = if (baseMeal == "LUNCH") current.copy(lunchCombo = combo) else current.copy(dinnerCombo = combo)
            container.userPreferences.saveProfile(updated)
            val epochDay = LocalDate.now().plusDays(_selectedDayTab.value.offsetDays).toEpochDay()
            val changed = container.mealPlanGenerator.regenerateMealCombo(epochDay, baseMeal, combo, updated)
            if (!changed) {
                _statusMessage.value = "当前食谱已锁定，请先解锁后再调整"
                return@launch
            }
            rebuildShoppingList()
            val label = if (baseMeal == "LUNCH") "午餐" else "晚餐"
            _statusMessage.value = "${label}已切换为「${combo.label}」，采购清单已更新"
        }
    }

    fun applyRecommendedCombos() {
        viewModelScope.launch {
            val members = container.database.familyMemberDao().getAll()
            val current = userProfile.first()
            val household = NutritionCalculator.calculateHouseholdTarget(members, current)
            val updated = current.copy(
                lunchCombo = household.recommendedLunchCombo,
                dinnerCombo = household.recommendedDinnerCombo
            )
            container.userPreferences.saveProfile(updated)
            val epochDay = LocalDate.now().plusDays(_selectedDayTab.value.offsetDays).toEpochDay()
            val changed = container.mealPlanGenerator.generateForDate(epochDay, updated, forceRegenerate = true)
            if (!changed) {
                _statusMessage.value = "当前食谱已锁定，请先解锁后再调整"
                return@launch
            }
            rebuildShoppingList()
            _statusMessage.value = "已按人数与成员饮食特征切换为：午「${updated.lunchCombo.label}」/ 晚「${updated.dinnerCombo.label}」"
        }
    }

    fun regenerateCurrentPlan() {
        viewModelScope.launch {
            val tab = _selectedDayTab.value
            val epochDay = LocalDate.now().plusDays(tab.offsetDays).toEpochDay()
            val changed = container.mealPlanGenerator.generateForDate(epochDay, userProfile.first(), forceRegenerate = true)
            if (!changed) {
                _statusMessage.value = "${tab.label}已锁定，请先解锁后再重新生成"
                return@launch
            }
            rebuildShoppingList()
            _statusMessage.value = "已按当前节气、搭配与人数重新生成${tab.label}"
        }
    }

    fun swapMeal(slotKey: String, currentRecipeId: Long) {
        viewModelScope.launch {
            val tab = _selectedDayTab.value
            val epochDay = LocalDate.now().plusDays(tab.offsetDays).toEpochDay()
            val changed = container.mealPlanGenerator.swapSingleMeal(epochDay, slotKey, currentRecipeId, userProfile.first())
            if (!changed) {
                _statusMessage.value = "未能替换：可能已锁定，或当前无符合忌口/辣度的候选菜"
                return@launch
            }
            rebuildShoppingList()
            _statusMessage.value = "已随机更换该道菜并同步待购清单"
        }
    }

    fun selectSpecificMeal(slotKey: String, recipeId: Long, recipeName: String) {
        viewModelScope.launch {
            val tab = _selectedDayTab.value
            val epochDay = LocalDate.now().plusDays(tab.offsetDays).toEpochDay()
            val changed = container.mealPlanGenerator.selectSpecificMeal(epochDay, slotKey, recipeId, userProfile.first())
            if (!changed) {
                _statusMessage.value = "${tab.label}已锁定，请先解锁后再加入菜品"
                return@launch
            }
            rebuildShoppingList()
            _statusMessage.value = "已选入「$recipeName」，采购清单已同步"
        }
    }

    fun toggleLockCurrentPlan(lock: Boolean) {
        viewModelScope.launch {
            val tab = _selectedDayTab.value
            val epochDay = LocalDate.now().plusDays(tab.offsetDays).toEpochDay()
            container.database.mealPlanDao().ensurePlanExists(epochDay)
            container.database.mealPlanDao().updateLockState(
                dateEpochDay = epochDay,
                locked = lock,
                confirmedAt = if (lock) System.currentTimeMillis() else null
            )
            rebuildShoppingList()
            _statusMessage.value = if (lock) "已锁定${tab.label}，采购清单已同步" else "已解锁，可继续调整菜谱"
        }
    }

    fun setShoppingDaysAhead(days: Int) {
        val clamped = days.coerceIn(1, 3)
        _shoppingDaysAhead.value = clamped
        viewModelScope.launch {
            container.userPreferences.saveShoppingDaysAhead(clamped)
            val profile = userProfile.first()
            val tomorrow = LocalDate.now().plusDays(1).toEpochDay()
            for (i in 0 until clamped) {
                container.mealPlanGenerator.generateForDate(tomorrow + i, profile)
            }
            rebuildShoppingList()
        }
    }

    private suspend fun computeStapleRiceRatio(): Double {
        val members = container.database.familyMemberDao().getAll()
        val profile = userProfile.first()
        val household = NutritionCalculator.calculateHouseholdTarget(members, profile)
        return if (household.servingMultiplier > 0.0) {
            household.stapleRiceFactor / household.servingMultiplier
        } else 1.0
    }

    fun rebuildShoppingList() {
        viewModelScope.launch {
            val tomorrow = LocalDate.now().plusDays(1).toEpochDay()
            container.procurementEngine.rebuildShoppingList(
                startDay = tomorrow,
                daysAhead = _shoppingDaysAhead.value,
                stapleRiceRatio = computeStapleRiceRatio()
            )
        }
    }

    fun toggleShoppingPurchased(ingredientId: Long, purchased: Boolean) {
        viewModelScope.launch {
            container.database.shoppingDao().updatePurchased(ingredientId, purchased)
        }
    }

    fun movePurchasedToPantry() {
        viewModelScope.launch {
            val count = container.procurementEngine.movePurchasedToPantry()
            rebuildShoppingList()
            _statusMessage.value = if (count > 0) "已将 $count 项食材入库到冰箱清单" else "请先勾选已购买的食材"
        }
    }

    fun upsertPantryItem(ingredientId: Long, grams: Double, shelfLifeDays: Int) {
        viewModelScope.launch {
            val today = LocalDate.now().toEpochDay()
            if (grams <= 0.0) {
                container.database.pantryDao().delete(ingredientId)
            } else {
                container.database.pantryDao().upsert(
                    PantryItemEntity(
                        ingredientId = ingredientId,
                        gramsAvailable = grams,
                        updatedAtEpochDay = today,
                        expireAtEpochDay = today + shelfLifeDays
                    )
                )
            }
            rebuildShoppingList()
        }
    }

    fun deletePantryItem(ingredientId: Long) {
        viewModelScope.launch {
            container.database.pantryDao().delete(ingredientId)
            rebuildShoppingList()
            _statusMessage.value = "已移除该项库存并重算采购清单"
        }
    }

    fun deletePantryItems(ingredientIds: Set<Long>) {
        if (ingredientIds.isEmpty()) return
        viewModelScope.launch {
            container.database.pantryDao().deleteByIds(ingredientIds.toList())
            rebuildShoppingList()
            _statusMessage.value = "已批量移除 ${ingredientIds.size} 项库存并重算采购清单"
        }
    }

    fun clearExpiredPantryItems() {
        viewModelScope.launch {
            val today = LocalDate.now().toEpochDay()
            val removed = container.database.pantryDao().deleteExpired(today)
            rebuildShoppingList()
            _statusMessage.value = if (removed > 0) "已清理 $removed 项已过期食材" else "当前没有已过期食材"
        }
    }

    fun clearAllPantryItems() {
        viewModelScope.launch {
            container.database.pantryDao().clearAll()
            _unmatchedPantryNames.value = emptyList()
            rebuildShoppingList()
            _statusMessage.value = "已清空全部库存并重算采购清单"
        }
    }

    fun clearUnmatchedPantryNames() {
        _unmatchedPantryNames.value = emptyList()
    }

    fun addCustomIngredientToPantry(
        name: String,
        category: String,
        unitLabel: String,
        grams: Double,
        shelfLifeDays: Int,
        storageType: String
    ) {
        val cleaned = name.trim()
        if (cleaned.isEmpty() || grams <= 0.0) return
        viewModelScope.launch {
            val existing = container.database.ingredientDao().getAll()
                .firstOrNull { it.name.equals(cleaned, ignoreCase = true) }
            val today = LocalDate.now().toEpochDay()
            val targetId = if (existing != null) {
                existing.id
            } else {
                val maxId = container.database.ingredientDao().getMaxId() ?: 0L
                val nextId = maxOf(maxId + 1L, 1000L)
                container.database.ingredientDao().insert(
                    IngredientEntity(
                        id = nextId,
                        name = cleaned,
                        category = category,
                        unitLabel = unitLabel,
                        // 新建食材没有营养数据：写 null 表示「营养未知」，不得写 0 冒充
                        caloriesPer100g = null,
                        proteinPer100g = null,
                        carbsPer100g = null,
                        fatPer100g = null,
                        fiberPer100g = null,
                        sodiumMgPer100g = null,
                        shelfLifeDays = shelfLifeDays.coerceIn(1, 365),
                        storageType = storageType
                    )
                )
                nextId
            }
            container.database.pantryDao().upsert(
                PantryItemEntity(
                    ingredientId = targetId,
                    gramsAvailable = grams,
                    updatedAtEpochDay = today,
                    expireAtEpochDay = today + shelfLifeDays.coerceIn(1, 365)
                )
            )
            rebuildShoppingList()
            _statusMessage.value = if (existing != null) {
                "已更新库存「${existing.name}」，可直接按库存调整食谱"
            } else {
                "已新增自定义食材「$cleaned」并加入库存"
            }
        }
    }

    fun adjustMealPlanFromPantry() {
        viewModelScope.launch {
            val currentPantry = container.database.pantryDao().getAll()
            if (currentPantry.isEmpty()) {
                _statusMessage.value = "冰箱暂无库存，请先添加食材"
                return@launch
            }
            val tab = _selectedDayTab.value
            val epochDay = LocalDate.now().plusDays(tab.offsetDays).toEpochDay()
            val pantryIds = currentPantry.map { it.ingredientId }.toSet()
            val result = container.mealPlanGenerator.adjustPlanForPantry(
                dateEpochDay = epochDay,
                fallbackProfile = userProfile.first(),
                pantryIngredientIds = pantryIds,
                pantryItems = currentPantry
            )
            if (result.blockedByLock) {
                _statusMessage.value = "${tab.label}已锁定，请先解锁后再按库存调整"
                return@launch
            }
            val allIngMap = container.database.ingredientDao().getAll().associateBy { it.id }
            val unmatchedNames = result.unmatchedIngredientIds
                .mapNotNull { allIngMap[it]?.name }
            _unmatchedPantryNames.value = unmatchedNames
            rebuildShoppingList()
            _statusMessage.value = if (unmatchedNames.isEmpty()) {
                "已按库存 ${result.matchedIngredientCount} 项食材优化${tab.label}"
            } else {
                "已调整${tab.label}；「${unmatchedNames.joinToString("、")}」暂无本地菜谱，可联网搜索"
            }
        }
    }

    fun saveCustomRecipeFromOnline(
        name: String,
        cuisine: String,
        mealType: String,
        dishRole: String,
        cookMinutes: Int,
        steps: String,
        linkedIngredientIds: List<Long>,
        assignToCurrentPlan: Boolean
    ) {
        val cleanedName = name.trim()
        if (cleanedName.isEmpty()) return
        viewModelScope.launch {
            val recipeDao = container.database.recipeDao()
            val nextId = maxOf((recipeDao.getMaxId() ?: 0L) + 1L, 1000L)
            recipeDao.insertRecipe(
                RecipeEntity(
                    id = nextId,
                    name = cleanedName,
                    mealType = mealType,
                    spiceLevel = 1,
                    isCuredOrHighSodium = false,
                    flavorTag = "联网收藏",
                    cookMinutes = cookMinutes.coerceIn(1, 240),
                    tip = "根据现有库存联网搜索并保存到本地菜谱库",
                    cuisine = cuisine,
                    solarTermTags = "四季",
                    dishRole = dishRole,
                    steps = steps.ifBlank { "做法已收藏，可结合搜索结果自由调整调味与火候。" }
                )
            )
            if (linkedIngredientIds.isNotEmpty()) {
                val refs = linkedIngredientIds.distinct().map { ingId ->
                    RecipeIngredientCrossRef(
                        recipeId = nextId,
                        ingredientId = ingId,
                        grams = 150.0
                    )
                }
                recipeDao.insertCrossRefs(refs)
                val matchedNames = container.database.ingredientDao().getAll()
                    .filter { it.id in linkedIngredientIds }
                    .map { it.name }
                    .toSet()
                _unmatchedPantryNames.value = _unmatchedPantryNames.value.filterNot { it in matchedNames }
            }

            if (assignToCurrentPlan) {
                val tab = _selectedDayTab.value
                val epochDay = LocalDate.now().plusDays(tab.offsetDays).toEpochDay()
                val slotKey = resolveSlotKey(mealType, dishRole)
                container.mealPlanGenerator.selectSpecificMeal(
                    dateEpochDay = epochDay,
                    slotKey = slotKey,
                    recipeId = nextId,
                    fallbackProfile = userProfile.first()
                )
            }
            rebuildShoppingList()
            _statusMessage.value = if (assignToCurrentPlan) {
                "已保存「$cleanedName」并加入${_selectedDayTab.value.label}"
            } else {
                "已保存「$cleanedName」到本地菜谱库"
            }
        }
    }

    fun addCustomRecipe(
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
        assignToCurrentPlan: Boolean
    ) {
        val cleanedName = name.trim()
        if (cleanedName.isEmpty()) return
        viewModelScope.launch {
            val ingredientDao = container.database.ingredientDao()
            val recipeDao = container.database.recipeDao()
            val nextRecipeId = maxOf((recipeDao.getMaxId() ?: 0L) + 1L, 1000L)

            recipeDao.insertRecipe(
                RecipeEntity(
                    id = nextRecipeId,
                    name = cleanedName,
                    mealType = mealType,
                    spiceLevel = spiceLevel.coerceIn(0, 3),
                    isCuredOrHighSodium = false,
                    flavorTag = flavorTag.trim().ifBlank { "自创私房" },
                    cookMinutes = cookMinutes.coerceIn(1, 300),
                    tip = tip.trim().ifBlank { "由你自主添加的未收录/自创菜式" },
                    cuisine = cuisine,
                    solarTermTags = solarTermTags.trim().ifBlank { "四季" },
                    dishRole = dishRole,
                    steps = steps.trim().ifBlank { "按个人口味调整调味与火候即可出锅。" }
                )
            )

            val resolvedRefs = mutableListOf<RecipeIngredientCrossRef>()
            val existingById = ingredientGrams.distinctBy { it.first }
            existingById.forEach { (ingId, grams) ->
                resolvedRefs.add(RecipeIngredientCrossRef(nextRecipeId, ingId, grams.coerceAtLeast(1.0)))
            }

            if (newIngredientNames.isNotEmpty()) {
                val currentAll = ingredientDao.getAll().toMutableList()
                var nextIngId = maxOf((ingredientDao.getMaxId() ?: 0L) + 1L, 1000L)
                newIngredientNames.forEach { (rawName, grams) ->
                    val ingName = rawName.trim()
                    if (ingName.isEmpty()) return@forEach
                    val existing = currentAll.firstOrNull { it.name.equals(ingName, ignoreCase = true) }
                    val ingId = if (existing != null) {
                        existing.id
                    } else {
                        val created = IngredientEntity(
                            id = nextIngId++,
                            name = ingName,
                            category = "蔬菜",
                            unitLabel = "克",
                            // 自创菜谱里新加的食材营养未知：写 null，界面显示「营养未知」
                            caloriesPer100g = null,
                            proteinPer100g = null,
                            carbsPer100g = null,
                            fatPer100g = null,
                            fiberPer100g = null,
                            sodiumMgPer100g = null,
                            shelfLifeDays = 5,
                            storageType = "冷藏"
                        )
                        ingredientDao.insert(created)
                        currentAll.add(created)
                        created.id
                    }
                    if (resolvedRefs.none { it.ingredientId == ingId }) {
                        resolvedRefs.add(RecipeIngredientCrossRef(nextRecipeId, ingId, grams.coerceAtLeast(1.0)))
                    }
                }
            }

            if (resolvedRefs.isNotEmpty()) {
                recipeDao.insertCrossRefs(resolvedRefs)
            }

            if (assignToCurrentPlan) {
                val tab = _selectedDayTab.value
                val epochDay = LocalDate.now().plusDays(tab.offsetDays).toEpochDay()
                val slotKey = resolveSlotKey(mealType, dishRole)
                container.mealPlanGenerator.selectSpecificMeal(
                    dateEpochDay = epochDay,
                    slotKey = slotKey,
                    recipeId = nextRecipeId,
                    fallbackProfile = userProfile.first()
                )
            }

            rebuildShoppingList()
            _statusMessage.value = if (assignToCurrentPlan) {
                "已新增「$cleanedName」并加入${_selectedDayTab.value.label}"
            } else {
                "已新增「$cleanedName」到食谱名单"
            }
        }
    }

    fun deleteCustomRecipe(recipeId: Long, recipeName: String) {
        if (recipeId < 1000L) return
        viewModelScope.launch {
            container.database.recipeDao().deleteRecipe(recipeId)
            rebuildShoppingList()
            _statusMessage.value = "已删除自创菜谱「$recipeName」"
        }
    }

    fun saveFamilyMember(member: FamilyMemberEntity) {
        viewModelScope.launch {
            container.database.familyMemberDao().upsert(member)
            syncServingsAcrossUpcomingPlans()
            _statusMessage.value = "已保存成员「${member.name}」，人数与采购量已同步"
        }
    }

    fun toggleFamilyMemberActive(member: FamilyMemberEntity, active: Boolean) {
        viewModelScope.launch {
            container.database.familyMemberDao().setActive(member.id, active)
            syncServingsAcrossUpcomingPlans()
            _statusMessage.value = if (active) "已将「${member.name}」加入本次就餐计划" else "已暂停「${member.name}」参与本次就餐"
        }
    }

    fun deleteFamilyMember(member: FamilyMemberEntity) {
        viewModelScope.launch {
            container.database.familyMemberDao().delete(member.id)
            syncServingsAcrossUpcomingPlans()
            _statusMessage.value = "已移除成员「${member.name}」"
        }
    }

    private suspend fun syncServingsAcrossUpcomingPlans() {
        val members = container.database.familyMemberDao().getAll()
        val profile = userProfile.first()
        val household = NutritionCalculator.calculateHouseholdTarget(members, profile)
        val today = LocalDate.now().toEpochDay()
        for (offset in 0L..3L) {
            container.database.mealPlanDao().updateServingsForDate(today + offset, household.servingMultiplier)
        }
        rebuildShoppingList()
    }

    fun savePersonalPreferences(
        avoidIngredients: String,
        flavorPreferences: String,
        preferredCuisines: String,
        regenerateCurrent: Boolean = true
    ) {
        viewModelScope.launch {
            val updated = userProfile.first().copy(
                avoidIngredients = avoidIngredients.trim(),
                flavorPreferences = flavorPreferences.trim(),
                preferredCuisines = preferredCuisines.trim()
            )
            container.userPreferences.saveProfile(updated)
            if (regenerateCurrent) {
                val epochDay = LocalDate.now().plusDays(_selectedDayTab.value.offsetDays).toEpochDay()
                container.mealPlanGenerator.generateForDate(epochDay, updated, forceRegenerate = true)
                rebuildShoppingList()
            }
            _statusMessage.value = if (regenerateCurrent) {
                "已保存个性化饮食偏好，并重新排好${_selectedDayTab.value.label}"
            } else {
                "已保存个性化饮食偏好，下次排菜将自动生效"
            }
        }
    }

    fun resetAllSettings() {
        viewModelScope.launch {
            container.userPreferences.resetToDefaults()
            val defaults = UserProfile()
            ReminderScheduler.scheduleDaily(
                context = appContext,
                hour = defaults.reminderHour,
                minute = defaults.reminderMinute,
                enabled = defaults.reminderEnabled
            )
            val epochDay = LocalDate.now().plusDays(_selectedDayTab.value.offsetDays).toEpochDay()
            container.mealPlanGenerator.generateForDate(epochDay, defaults, forceRegenerate = true)
            rebuildShoppingList()
            _statusMessage.value = "已恢复默认设置（自创菜谱、冰箱库存与 AI 接口配置已保留）"
        }
    }

    fun saveReminderSettings(enabled: Boolean, hour: Int, minute: Int) {
        viewModelScope.launch {
            val updated = userProfile.first().copy(
                reminderEnabled = enabled,
                reminderHour = hour.coerceIn(0, 23),
                reminderMinute = minute.coerceIn(0, 59)
            )
            container.userPreferences.saveProfile(updated)
            ReminderScheduler.scheduleDaily(
                context = appContext,
                hour = updated.reminderHour,
                minute = updated.reminderMinute,
                enabled = updated.reminderEnabled
            )
            _statusMessage.value = "提前一天提醒设置已保存"
        }
    }

    fun sendTestReminder() {
        viewModelScope.launch {
            // 测试提醒不重置或覆盖用户的采购清单备货天数，直接读取当前待买项数
            val missingCount = shoppingItems.value.count { !it.shoppingItem.isPurchased }
            NotificationHelper.showTomorrowReminder(appContext, missingCount)
            _statusMessage.value = "已发送测试提醒通知"
        }
    }

    fun saveAiSettings(
        enabled: Boolean,
        provider: AiProviderPreset,
        baseUrl: String,
        apiKey: String,
        model: String
    ) {
        viewModelScope.launch {
            val updated = userProfile.first().copy(
                aiEnabled = enabled,
                aiProvider = provider,
                aiBaseUrl = baseUrl.trim(),
                aiApiKey = apiKey.trim(),
                aiModel = model.trim()
            )
            container.userPreferences.saveProfile(updated)
            _statusMessage.value = if (enabled) "AI 大模型配置已保存到本地" else "已关闭 AI 增强功能（离线排菜不受影响）"
        }
    }

    fun saveAndTestAiConnection(
        enabled: Boolean,
        provider: AiProviderPreset,
        baseUrl: String,
        apiKey: String,
        model: String
    ) {
        viewModelScope.launch {
            val updated = userProfile.first().copy(
                aiEnabled = enabled,
                aiProvider = provider,
                aiBaseUrl = baseUrl.trim(),
                aiApiKey = apiKey.trim(),
                aiModel = model.trim()
            )
            container.userPreferences.saveProfile(updated)
            _aiLoading.value = true
            val result = container.aiApiClient.testConnection(updated)
            _aiLoading.value = false
            _statusMessage.value = result.fold(
                onSuccess = { "AI 接口连接成功（模型回复：$it）" },
                onFailure = { "连接失败：${it.message}" }
            )
        }
    }

    fun testAiConnection() {
        viewModelScope.launch {
            val profile = userProfile.first()
            _aiLoading.value = true
            val result = container.aiApiClient.testConnection(profile)
            _aiLoading.value = false
            _statusMessage.value = result.fold(
                onSuccess = { "AI 接口连接成功（模型回复：$it）" },
                onFailure = { "连接失败：${it.message}" }
            )
        }
    }

    fun requestAiRecipeRecommendations(userRequest: String) {
        viewModelScope.launch {
            val profile = userProfile.first()
            if (!profile.isAiConfigured) {
                _statusMessage.value = "请先在「我的 → AI 大模型设置」开启并配置接口信息"
                return@launch
            }
            _aiLoading.value = true
            val state = dailyPlanState.value
            val household = state.householdTarget
            val spiceLabel = listOf("清淡", "微辣", "中辣", "重辣")[household.effectiveSpiceLevel.coerceIn(0, 3)]
            val householdSummary = "${household.activeMemberCount}人就餐，辣度上限：$spiceLabel" +
                if (household.specialNeedSummary.isNotEmpty()) "，特殊需求：${household.specialNeedSummary.joinToString("、")}" else ""
            val pantrySummary = pantryItems.value.joinToString("、") {
                "${it.ingredient.name}${it.pantryItem.gramsAvailable.toInt()}${it.ingredient.unitLabel}"
            }
            val result = container.aiApiClient.recommendRecipes(
                profile = profile,
                userRequest = userRequest.trim(),
                householdSummary = householdSummary,
                pantrySummary = pantrySummary,
                solarTermName = state.solarTerm.name
            )
            _aiLoading.value = false
            result.onSuccess { list ->
                _aiRecipeSuggestions.value = list
                _statusMessage.value = if (list.isEmpty()) "AI 未返回有效菜谱，请换个描述试试" else "AI 已生成 ${list.size} 道推荐菜谱"
            }.onFailure { err ->
                _statusMessage.value = "AI 推荐失败：${err.message}"
            }
        }
    }

    fun adoptAiRecipe(suggestion: AiRecipeSuggestion, assignToCurrentPlan: Boolean) {
        val newIngPairs = suggestion.ingredients.map { it.name to it.grams }
        addCustomRecipe(
            name = suggestion.name,
            cuisine = suggestion.cuisine,
            mealType = suggestion.mealType,
            dishRole = suggestion.dishRole,
            spiceLevel = suggestion.spiceLevel,
            cookMinutes = suggestion.cookMinutes,
            flavorTag = "AI推荐",
            solarTermTags = dailyPlanState.value.solarTerm.name,
            tip = suggestion.reason,
            steps = suggestion.steps,
            ingredientGrams = emptyList(),
            newIngredientNames = newIngPairs,
            assignToCurrentPlan = assignToCurrentPlan
        )
        _aiRecipeSuggestions.value = _aiRecipeSuggestions.value.filterNot { it.name == suggestion.name }
    }

    fun clearAiRecipeSuggestions() {
        _aiRecipeSuggestions.value = emptyList()
    }

    fun parsePantryWithAi(naturalInput: String) {
        val cleaned = naturalInput.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            val profile = userProfile.first()
            if (!profile.isAiConfigured) {
                _statusMessage.value = "请先在「我的 → AI 大模型设置」开启并配置接口信息"
                return@launch
            }
            _aiLoading.value = true
            val pantrySummary = pantryItems.value.joinToString("、") {
                "${it.ingredient.name}${it.pantryItem.gramsAvailable.toInt()}${it.ingredient.unitLabel}"
            }
            val result = container.aiApiClient.parsePantryCommands(profile, cleaned, pantrySummary)
            _aiLoading.value = false
            result.onSuccess { list ->
                _aiPantryDraftCommands.value = list
                _statusMessage.value = if (list.isEmpty()) "未识别出库存变动，请换个说法" else "已识别 ${list.size} 项库存变更，请确认执行"
            }.onFailure { err ->
                _statusMessage.value = "AI 解析库存失败：${err.message}"
            }
        }
    }

    fun applyAiPantryCommands(commands: List<AiPantryCommand>) {
        if (commands.isEmpty()) return
        viewModelScope.launch {
            val ingredientDao = container.database.ingredientDao()
            val pantryDao = container.database.pantryDao()
            val today = LocalDate.now().toEpochDay()
            var appliedCount = 0

            container.database.withTransaction {
                val allIngs = ingredientDao.getAll().toMutableList()
                val currentPantryMap = pantryDao.getAll().associateBy { it.ingredientId }.toMutableMap()
                var nextIngId = maxOf((ingredientDao.getMaxId() ?: 0L) + 1L, 1000L)

                commands.forEach { cmd ->
                    val existing = allIngs.firstOrNull { it.name.equals(cmd.name, ignoreCase = true) }
                    when (cmd.action.uppercase()) {
                        "DELETE" -> {
                            if (existing != null) {
                                pantryDao.delete(existing.id)
                                currentPantryMap.remove(existing.id)
                                appliedCount++
                            }
                        }
                        "ADD", "UPDATE" -> {
                            val targetId = if (existing != null) {
                                existing.id
                            } else {
                                val created = IngredientEntity(
                                    id = nextIngId++,
                                    name = cmd.name,
                                    category = cmd.category,
                                    unitLabel = cmd.unitLabel,
                                    // AI 库存指令新建的食材营养未知：写 null，不把 AI 内容当可信营养数据
                                    caloriesPer100g = null,
                                    proteinPer100g = null,
                                    carbsPer100g = null,
                                    fatPer100g = null,
                                    fiberPer100g = null,
                                    sodiumMgPer100g = null,
                                    shelfLifeDays = cmd.shelfLifeDays.coerceIn(1, 365),
                                    storageType = cmd.storageType
                                )
                                ingredientDao.insert(created)
                                allIngs.add(created)
                                created.id
                            }
                            val currentGrams = currentPantryMap[targetId]?.gramsAvailable ?: 0.0
                            val newGrams = if (cmd.action.equals("ADD", ignoreCase = true)) {
                                currentGrams + cmd.grams.coerceAtLeast(0.0)
                            } else {
                                cmd.grams.coerceAtLeast(0.0)
                            }
                            if (newGrams <= 0.0) {
                                pantryDao.delete(targetId)
                                currentPantryMap.remove(targetId)
                            } else {
                                val updatedItem = PantryItemEntity(
                                    ingredientId = targetId,
                                    gramsAvailable = newGrams,
                                    updatedAtEpochDay = today,
                                    expireAtEpochDay = today + cmd.shelfLifeDays.coerceIn(1, 365)
                                )
                                pantryDao.upsert(updatedItem)
                                currentPantryMap[targetId] = updatedItem
                            }
                            appliedCount++
                        }
                    }
                }
            }
            _aiPantryDraftCommands.value = emptyList()
            rebuildShoppingList()
            _statusMessage.value = "已按 AI 指令更新 $appliedCount 项冰箱库存并重算采购清单"
        }
    }

    fun clearAiPantryDrafts() {
        _aiPantryDraftCommands.value = emptyList()
    }

    fun requestAiShoppingInsight() {
        viewModelScope.launch {
            val profile = userProfile.first()
            if (!profile.isAiConfigured) {
                _statusMessage.value = "请先在「我的 → AI 大模型设置」开启并配置接口信息"
                return@launch
            }
            _aiLoading.value = true
            val shoppingSummary = shoppingItems.value.filter { !it.shoppingItem.isPurchased }.joinToString("、") {
                "${it.ingredient.name} ${it.shoppingItem.toBuyGrams.toInt()}${it.ingredient.unitLabel}"
            }
            val pantrySummary = pantryItems.value.joinToString("、") {
                "${it.ingredient.name}${it.pantryItem.gramsAvailable.toInt()}${it.ingredient.unitLabel}"
            }
            val result = container.aiApiClient.optimizeShoppingList(
                profile = profile,
                daysAhead = _shoppingDaysAhead.value,
                shoppingSummary = shoppingSummary,
                pantrySummary = pantrySummary
            )
            _aiLoading.value = false
            result.onSuccess { insight ->
                _aiShoppingInsight.value = insight
                _statusMessage.value = "已生成 AI 采购与保鲜建议"
            }.onFailure { err ->
                _statusMessage.value = "AI 采购分析失败：${err.message}"
            }
        }
    }

    fun clearAiShoppingInsight() {
        _aiShoppingInsight.value = null
    }

    fun importRecipeFromUrl(rawUrl: String) {
        viewModelScope.launch {
            _webImportLoading.value = true
            val result = RecipeWebImporter.importFromUrl(rawUrl)
            _webImportLoading.value = false
            result.onSuccess { draft ->
                _importedRecipeDraft.value = draft
                _statusMessage.value = "已解析「${draft.name}」（共 ${draft.ingredients.size} 项食材），请确认保存"
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "网页菜谱导入失败"
            }
        }
    }

    fun clearImportedRecipeDraft() {
        _importedRecipeDraft.value = null
    }

    fun adoptImportedRecipe(draft: ImportedRecipeDraft, assignToCurrentPlan: Boolean) {
        addCustomRecipe(
            name = draft.name,
            cuisine = draft.cuisine,
            mealType = draft.mealType,
            dishRole = draft.dishRole,
            spiceLevel = 1,
            cookMinutes = draft.cookMinutes,
            flavorTag = "网页导入",
            solarTermTags = "四季",
            tip = draft.tip.ifBlank { "导入自 ${draft.siteName}" },
            steps = draft.steps,
            ingredientGrams = emptyList(),
            newIngredientNames = draft.ingredients,
            assignToCurrentPlan = assignToCurrentPlan
        )
        _importedRecipeDraft.value = null
    }

    private fun resolveSlotKey(mealType: String, dishRole: String): String = when {
        mealType == "BREAKFAST" -> "BREAKFAST"
        dishRole == "SOUP" -> "${mealType}_SOUP"
        else -> "${mealType}_1"
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    companion object {
        private const val LUNCH_WHITE_RICE_G = 67.0
        private const val DINNER_WHITE_RICE_G = 52.0
        private const val LUNCH_BROWN_RICE_G = 28.0
        private const val DINNER_BROWN_RICE_G = 23.0

        // 大米/糙米每1g营养参考（每100g约 346/348 kcal, 蛋白 7.4/7.7g, 碳水 77.9/76.2g, 脂肪 0.8/2.4g, 钠 4/5mg）
        private const val WHITE_RICE_KCAL_PER_G = 3.46
        private const val BROWN_RICE_KCAL_PER_G = 3.48
        private const val WHITE_RICE_PROTEIN_PER_G = 0.074
        private const val BROWN_RICE_PROTEIN_PER_G = 0.077
        private const val WHITE_RICE_CARBS_PER_G = 0.779
        private const val BROWN_RICE_CARBS_PER_G = 0.762
        private const val WHITE_RICE_FAT_PER_G = 0.008
        private const val BROWN_RICE_FAT_PER_G = 0.024
        private const val WHITE_RICE_SODIUM_MG_PER_G = 0.04
        private const val BROWN_RICE_SODIUM_MG_PER_G = 0.05
    }
}

class MainViewModelFactory(
    private val appContext: Context,
    private val container: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(MainViewModel::class.java)) {
            "Unknown ViewModel class: ${modelClass.name}"
        }
        return MainViewModel(appContext, container) as T
    }
}
