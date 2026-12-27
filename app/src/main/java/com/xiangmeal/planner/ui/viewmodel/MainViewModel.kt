package com.xiangmeal.planner.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.xiangmeal.planner.ai.AiPantryCommand
import com.xiangmeal.planner.domain.AiDataRules
import com.xiangmeal.planner.domain.AiPantryApplier
import com.xiangmeal.planner.domain.AiPantryDraftGate
import com.xiangmeal.planner.domain.AiRecipeValidator
import com.xiangmeal.planner.ai.AiProviderPreset
import com.xiangmeal.planner.ai.AiRecipeSuggestion
import com.xiangmeal.planner.ai.AiShoppingInsight
import com.xiangmeal.planner.data.backup.BackupFormat
import com.xiangmeal.planner.data.local.SeedDataLoader
import com.xiangmeal.planner.data.local.dao.PantryLotWithIngredient
import com.xiangmeal.planner.data.local.dao.RecipeWithIngredients
import com.xiangmeal.planner.data.local.dao.ShoppingItemWithIngredient
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.domain.PantryStock
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.data.preferences.UserProfile
import com.xiangmeal.planner.data.remote.ImportedRecipeDraft
import com.xiangmeal.planner.data.remote.RecipeWebImporter
import com.xiangmeal.planner.di.AppContainer
import com.xiangmeal.planner.domain.GenerationStatus
import com.xiangmeal.planner.domain.HardConstraintReport
import com.xiangmeal.planner.domain.HouseholdNutritionTarget
import com.xiangmeal.planner.domain.MealGenerationOutcome
import com.xiangmeal.planner.domain.MealSlotRules
import com.xiangmeal.planner.domain.OnboardingRules
import com.xiangmeal.planner.domain.OnboardingVisibility

import com.xiangmeal.planner.domain.NutritionCalculator
import com.xiangmeal.planner.domain.NutritionFillInput
import com.xiangmeal.planner.domain.NutritionFillRules
import com.xiangmeal.planner.domain.IngredientAmount
import com.xiangmeal.planner.domain.NutritionSummaryRules
import com.xiangmeal.planner.domain.StapleRiceSpec
import com.xiangmeal.planner.domain.SolarTermHelper
import com.xiangmeal.planner.domain.ThemeMode
import com.xiangmeal.planner.domain.TomorrowRestockHint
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
import kotlinx.coroutines.withContext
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
    val unverifiedReferenceCalories: Double = 0.0,
    val unverifiedReferenceProtein: Double = 0.0,
    val unverifiedReferenceCarbs: Double = 0.0,
    val unverifiedReferenceFat: Double = 0.0,
    val unverifiedReferenceSodiumMg: Double = 0.0,
    /** 当日菜单营养状态不完整；正式统计只包含已核实值 */
    val hasIncompleteNutrition: Boolean = false,
    val hasUnknownNutrition: Boolean = false,
    val hasUnverifiedReferenceNutrition: Boolean = false,
    /** 需要补充或核实的食材（去重） */
    val nutritionReviewIngredients: List<IngredientEntity> = emptyList(),
    val unknownNutritionIngredients: List<IngredientEntity> = emptyList(),
    val unverifiedReferenceNutritionIngredients: List<IngredientEntity> = emptyList(),
    /** 搭配里应有、但当前没有菜品的槽位（通常是忌口/辣度上限下没有候选菜），界面要说明原因 */
    val missingSlots: List<String> = emptyList()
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
        viewModelScope.launch {
            // 老用户升级（无标记位但已有成员）：一次性封存为已完成，永不打扰，
            // 也避免日后成员被删空时引导突然冒出来。全新安装无成员，不封存。
            val completed = container.userPreferences.onboardingCompletedFlow.first()
            val memberCount = container.database.familyMemberDao().getAll().size
            if (OnboardingRules.shouldSealAsCompleted(completed, memberCount)) {
                container.userPreferences.setOnboardingCompleted(true)
            }
        }
    }
    private val _statusMessage = MutableStateFlow<String?>(null)
    private val _unmatchedPantryNames = MutableStateFlow<List<String>>(emptyList())
    private val _aiLoading = MutableStateFlow(false)
    private val _aiRecipeSuggestions = MutableStateFlow<List<AiRecipeSuggestion>>(emptyList())
    private val _aiPantryDraftCommands = MutableStateFlow<List<AiPantryCommand>>(emptyList())
    // 草稿闸门：指令执行时从闸门取走，重复点击/重复调用不会把同一批指令累加两次（A-05）
    private val aiPantryDraftGate = AiPantryDraftGate()
    private val _aiShoppingInsight = MutableStateFlow<AiShoppingInsight?>(null)
    private val _webImportLoading = MutableStateFlow(false)
    private val _importedRecipeDraft = MutableStateFlow<ImportedRecipeDraft?>(null)
    // 备份导入待确认：解析校验通过后暂存，用户在摘要对话框确认才整包覆盖
    private val _pendingBackupImport = MutableStateFlow<BackupFormat.BackupData?>(null)
    private val _backupBusy = MutableStateFlow(false)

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
    val pendingBackupImport: StateFlow<BackupFormat.BackupData?> = _pendingBackupImport
    val backupBusy: StateFlow<Boolean> = _backupBusy

    val userProfile: StateFlow<UserProfile> = container.userPreferences.userProfileFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserProfile())

    val familyMembers: StateFlow<List<FamilyMemberEntity>> = container.database.familyMemberDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * 首启引导是否展示：标记位与成员数都读出后才判定，读出前为 LOADING（不闪现引导）。
     * 直接 combine DAO 而非 familyMembers，避免其初始空列表把老用户误判成全新安装。
     */
    val onboardingVisibility: StateFlow<OnboardingVisibility> = combine(
        container.userPreferences.onboardingCompletedFlow,
        container.database.familyMemberDao().observeAll()
    ) { completed, members ->
        OnboardingRules.visibility(completed, members.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OnboardingVisibility.LOADING)

    val allRecipes: StateFlow<List<RecipeWithIngredients>> =
        container.database.recipeDao().observeAllRecipesWithIngredients()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allIngredients: StateFlow<List<IngredientEntity>> = container.database.ingredientDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pantryItems: StateFlow<List<PantryLotWithIngredient>> = container.database.pantryDao().observeAllWithIngredient()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val shoppingItems: StateFlow<List<ShoppingItemWithIngredient>> = container.database.shoppingDao().observeAllWithIngredient()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // 「明天需补买」提示行：随采购清单重算一起刷新，只读提示，不影响已购标记与入库
    private val _tomorrowRestockHints = MutableStateFlow<List<TomorrowRestockHint>>(emptyList())
    val tomorrowRestockHints: StateFlow<List<TomorrowRestockHint>> = _tomorrowRestockHints

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val dailyPlanState: StateFlow<DailyPlanUiState> = _selectedDayTab.flatMapLatest { tab ->
        val date = LocalDate.now().plusDays(tab.offsetDays)
        val epochDay = date.toEpochDay()
        val solarTerm = SolarTermHelper.getSolarTerm(date)
        val recipesAndIngredients = combine(allRecipes, allIngredients) { recipes, ingredients ->
            recipes to ingredients
        }
        combine(
            container.database.mealPlanDao().observePlan(epochDay),
            container.database.mealPlanDao().observePlanItems(epochDay),
            recipesAndIngredients,
            familyMembers,
            userProfile
        ) { plan, items, recipeData, members, profile ->
            val recipes = recipeData.first
            val ingredientRecords = recipeData.second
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
            val usedIngredients = linkedMapOf<Long, Pair<IngredientEntity, Double>>()
            fun addIngredient(ingredient: IngredientEntity, grams: Double) {
                if (grams <= 0.0) return
                val previous = usedIngredients[ingredient.id]
                usedIngredients[ingredient.id] = ingredient to ((previous?.second ?: 0.0) + grams)
            }
            for (meal in resolved) {
                meal.recipe.ingredients.forEach { detail ->
                    val isMealWithDefaultRice = meal.baseMeal == "LUNCH" || meal.baseMeal == "DINNER"
                    val isRice = detail.ingredient.id == StapleRiceSpec.WHITE_RICE_ID ||
                        detail.ingredient.id == StapleRiceSpec.BROWN_RICE_ID
                    if (!isMealWithDefaultRice || !isRice) {
                        addIngredient(detail.ingredient, detail.ref.grams * meal.servings)
                    }
                }
            }
            val ingredientById = ingredientRecords.associateBy { it.id }
            var missingStapleNutrition = false
            listOf(
                StapleRiceSpec.WHITE_RICE_ID to stapleWhiteGrams,
                StapleRiceSpec.BROWN_RICE_ID to stapleBrownGrams
            ).forEach { (ingredientId, grams) ->
                if (grams > 0.0) {
                    val ingredient = ingredientById[ingredientId]
                    if (ingredient == null) missingStapleNutrition = true else addIngredient(ingredient, grams)
                }
            }
            val nutritionSummary = NutritionSummaryRules.summarize(
                usedIngredients.values.map { (ingredient, grams) -> IngredientAmount(ingredient, grams) }
            )
            val hasUnknownNutrition = missingStapleNutrition || nutritionSummary.hasUnknownNutrition
            val hasUnverifiedReferenceNutrition = nutritionSummary.hasUnverifiedReferenceNutrition
            val hasIncompleteNutrition = hasUnknownNutrition || hasUnverifiedReferenceNutrition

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
                totalCalories = nutritionSummary.verified.calories,
                totalProtein = nutritionSummary.verified.protein,
                totalCarbs = nutritionSummary.verified.carbs,
                totalFat = nutritionSummary.verified.fat,
                totalSodiumMg = nutritionSummary.verified.sodiumMg,
                unverifiedReferenceCalories = nutritionSummary.unverifiedReference.calories,
                unverifiedReferenceProtein = nutritionSummary.unverifiedReference.protein,
                unverifiedReferenceCarbs = nutritionSummary.unverifiedReference.carbs,
                unverifiedReferenceFat = nutritionSummary.unverifiedReference.fat,
                unverifiedReferenceSodiumMg = nutritionSummary.unverifiedReference.sodiumMg,
                hasIncompleteNutrition = hasIncompleteNutrition,
                hasUnknownNutrition = hasUnknownNutrition,
                hasUnverifiedReferenceNutrition = hasUnverifiedReferenceNutrition,
                nutritionReviewIngredients = (nutritionSummary.unknownIngredients + nutritionSummary.unverifiedReferenceIngredients).distinctBy { it.id },
                unknownNutritionIngredients = nutritionSummary.unknownIngredients,
                unverifiedReferenceNutritionIngredients = nutritionSummary.unverifiedReferenceIngredients,
                missingSlots = if (plan == null) emptyList() else MealSlotRules.expectedSlotsForDay(profile)
                    .filterNot { expected -> resolved.any { it.slotKey == expected } }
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
            val outcome = container.mealPlanGenerator.regenerateMealComboDetailed(epochDay, baseMeal, combo, updated)
            if (!outcome.written) {
                _statusMessage.value = generationFailureMessage(outcome, "当前食谱", "调整搭配")
                return@launch
            }
            rebuildShoppingList()
            val label = if (baseMeal == "LUNCH") "午餐" else "晚餐"
            _statusMessage.value = "${label}已切换为「${combo.label}」，采购清单已更新" + emptySlotNotice(outcome)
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
            val outcome = container.mealPlanGenerator.generateForDateDetailed(epochDay, updated, forceRegenerate = true)
            if (!outcome.written) {
                _statusMessage.value = generationFailureMessage(outcome, _selectedDayTab.value.label, "调整")
                return@launch
            }
            rebuildShoppingList()
            _statusMessage.value = "已按人数与成员饮食特征切换为：午「${updated.lunchCombo.label}」/ 晚「${updated.dinnerCombo.label}」" + emptySlotNotice(outcome)
        }
    }

    fun regenerateCurrentPlan() {
        viewModelScope.launch {
            val tab = _selectedDayTab.value
            val epochDay = LocalDate.now().plusDays(tab.offsetDays).toEpochDay()
            val outcome = container.mealPlanGenerator.generateForDateDetailed(epochDay, userProfile.first(), forceRegenerate = true)
            if (!outcome.written) {
                _statusMessage.value = generationFailureMessage(outcome, tab.label, "重新生成")
                return@launch
            }
            rebuildShoppingList()
            _statusMessage.value = "已按当前节气、搭配与人数重新生成${tab.label}" + emptySlotNotice(outcome)
        }
    }

    /** 引导首次展示时把标记位从 null 写为 false：中途杀进程后下次启动继续引导，而不是被当老用户封存 */
    fun markOnboardingStarted() {
        viewModelScope.launch {
            if (container.userPreferences.onboardingCompletedFlow.first() == null) {
                container.userPreferences.setOnboardingCompleted(false)
            }
        }
    }

    /** 跳过或完成引导：写标记位为 true，之后不再出现 */
    fun finishOnboarding() {
        viewModelScope.launch {
            container.userPreferences.setOnboardingCompleted(true)
        }
    }

    /** 引导第三步：切到今日并按当前成员/库存重新生成第一餐，同步采购清单 */
    fun generateFirstMeal() {
        _selectedDayTab.value = PlanDayTab.TODAY
        viewModelScope.launch {
            val epochDay = LocalDate.now().toEpochDay()
            val outcome = container.mealPlanGenerator.generateForDateDetailed(
                epochDay, userProfile.first(), forceRegenerate = true
            )
            if (!outcome.written) {
                _statusMessage.value = generationFailureMessage(outcome, PlanDayTab.TODAY.label, "生成")
                return@launch
            }
            rebuildShoppingList()
            _statusMessage.value = "第一餐已生成，采购清单已同步" + emptySlotNotice(outcome)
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
            val result = container.mealPlanGenerator.selectSpecificMealChecked(epochDay, slotKey, recipeId, userProfile.first())
            if (!result.written) {
                _statusMessage.value = result.reason.ifBlank { "未能加入菜品，请检查菜单锁定状态或饮食限制" }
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

    /** 外观切换：立即保存并生效（跟随系统 / 浅色 / 深色） */
    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            val current = userProfile.first()
            if (current.themeMode == mode) return@launch
            container.userPreferences.saveProfile(current.copy(themeMode = mode))
            _statusMessage.value = "外观已切换为「${mode.label}」"
        }
    }

    fun rebuildShoppingList() {
        viewModelScope.launch {
            val tomorrow = LocalDate.now().plusDays(1).toEpochDay()
            val ratio = computeStapleRiceRatio()
            container.procurementEngine.rebuildShoppingList(
                startDay = tomorrow,
                daysAhead = _shoppingDaysAhead.value,
                stapleRiceRatio = ratio
            )
            _tomorrowRestockHints.value = runCatching {
                container.procurementEngine.computeTomorrowRestockHints(
                    startDay = tomorrow,
                    daysAhead = _shoppingDaysAhead.value,
                    stapleRiceRatio = ratio
                )
            }.getOrElse { emptyList() }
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

    /** 录入库存：每次录入都是一条新批次（到期日 = 今天 + 保质期），同一种食材已有的批次不被覆盖 */
    fun addPantryLot(ingredientId: Long, grams: Double, shelfLifeDays: Int) {
        if (grams <= 0.0) return
        viewModelScope.launch {
            val today = LocalDate.now().toEpochDay()
            container.database.pantryDao().insert(
                PantryLotEntity(
                    ingredientId = ingredientId,
                    gramsAvailable = grams,
                    updatedAtEpochDay = today,
                    expireAtEpochDay = today + shelfLifeDays
                )
            )
            rebuildShoppingList()
        }
    }

    /** 调整某一批次的数量（正数为补货、负数为消耗）；到期日保持不变，减到 0 及以下时删除该批次 */
    fun addPantryLotGrams(lotId: Long, deltaGrams: Double) {
        if (deltaGrams == 0.0) return
        viewModelScope.launch {
            val pantryDao = container.database.pantryDao()
            val lot = pantryDao.getAll().firstOrNull { it.id == lotId } ?: return@launch
            val newGrams = lot.gramsAvailable + deltaGrams
            if (newGrams <= 0.0) {
                pantryDao.delete(lotId)
            } else {
                pantryDao.updateGrams(lotId, newGrams, LocalDate.now().toEpochDay())
            }
            rebuildShoppingList()
        }
    }

    fun deletePantryLot(lotId: Long) {
        viewModelScope.launch {
            container.database.pantryDao().delete(lotId)
            rebuildShoppingList()
            _statusMessage.value = "已移除该批次库存并重算采购清单"
        }
    }

    fun deletePantryLots(lotIds: Set<Long>) {
        if (lotIds.isEmpty()) return
        viewModelScope.launch {
            container.database.pantryDao().deleteByIds(lotIds.toList())
            rebuildShoppingList()
            _statusMessage.value = "已批量移除 ${lotIds.size} 个批次并重算采购清单"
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
            container.database.pantryDao().insert(
                PantryLotEntity(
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
            val pantryIds = currentPantry.map { it.ingredientId }.toSet() // 多批次按食材去重 // 多批次按食材去重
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

            val assignNotice = if (assignToCurrentPlan) {
                addDishToPlanWithoutOverwrite(nextId, mealType, dishRole, cleanedName)
            } else null
            rebuildShoppingList()
            _statusMessage.value = if (assignToCurrentPlan) {
                assignNotice ?: "已保存「$cleanedName」并加入${_selectedDayTab.value.label}"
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
            // 同名菜谱（忽略大小写与空白）已存在时不重复创建，直接沿用已有菜谱，避免重试/AI 重复推荐产生重复菜谱
            val existingRecipe = recipeDao.getAllRecipesWithIngredients()
                .firstOrNull { AiDataRules.normalizeName(it.recipe.name) == AiDataRules.normalizeName(cleanedName) }
                ?.recipe
            if (existingRecipe != null) {
                val assignNotice = if (assignToCurrentPlan) {
                    addDishToPlanWithoutOverwrite(existingRecipe.id, mealType, dishRole, existingRecipe.name)
                } else null
                _statusMessage.value = if (assignToCurrentPlan) {
                    assignNotice ?: "菜谱库已有「${existingRecipe.name}」，已直接加入${_selectedDayTab.value.label}"
                } else {
                    "菜谱库已有「${existingRecipe.name}」，未重复创建"
                }
                return@launch
            }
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

            val assignNotice = if (assignToCurrentPlan) {
                addDishToPlanWithoutOverwrite(nextRecipeId, mealType, dishRole, cleanedName)
            } else null

            rebuildShoppingList()
            _statusMessage.value = if (assignToCurrentPlan) {
                assignNotice ?: "已新增「$cleanedName」并加入${_selectedDayTab.value.label}"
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
            _statusMessage.value = "已保存成员「${member.name}」，人数与采购量已同步" + enforcementNotice(lastConstraintReport)
        }
    }

    fun toggleFamilyMemberActive(member: FamilyMemberEntity, active: Boolean) {
        viewModelScope.launch {
            container.database.familyMemberDao().setActive(member.id, active)
            syncServingsAcrossUpcomingPlans()
            _statusMessage.value = (if (active) "已将「${member.name}」加入本次就餐计划" else "已暂停「${member.name}」参与本次就餐") +
                enforcementNotice(lastConstraintReport)
        }
    }

    fun deleteFamilyMember(member: FamilyMemberEntity) {
        viewModelScope.launch {
            container.database.familyMemberDao().delete(member.id)
            syncServingsAcrossUpcomingPlans()
            _statusMessage.value = "已移除成员「${member.name}」" + enforcementNotice(lastConstraintReport)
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
        // 成员的辣度上限 / 特殊需求变了，已有菜单里不合规的菜也要处理
        lastConstraintReport = enforceHardConstraintsOnUpcomingPlans(profile)
        rebuildShoppingList()
    }

    /** 最近一次成员/忌口变化触发的硬约束处理结果，供调用方拼提示用 */
    private var lastConstraintReport: HardConstraintReport = HardConstraintReport()

    /**
     * 让今天起 4 天的已有菜单继续满足忌口/辣度硬约束（不合规的菜换成合规菜，换不到就移出；已锁定日期只报告不改）。
     */
    private suspend fun enforceHardConstraintsOnUpcomingPlans(profile: UserProfile): HardConstraintReport {
        val today = LocalDate.now().toEpochDay()
        var merged = HardConstraintReport()
        for (offset in 0L..3L) {
            val report = container.mealPlanGenerator.enforceHardConstraints(today + offset, profile)
            merged = HardConstraintReport(
                lockedViolations = merged.lockedViolations + report.lockedViolations,
                replacedSlots = merged.replacedSlots + report.replacedSlots,
                removedSlots = merged.removedSlots + report.removedSlots
            )
        }
        return merged
    }

    private fun enforcementNotice(report: HardConstraintReport?): String {
        if (report == null || (!report.hasAction && report.lockedViolations.isEmpty())) return ""
        val parts = mutableListOf<String>()
        if (report.replacedSlots.isNotEmpty()) parts += "已把 ${report.replacedSlots.size} 道含忌口食材或超过辣度上限的菜换成合规菜"
        if (report.removedSlots.isNotEmpty()) {
            parts += report.removedSlots.joinToString("、") { MealSlotRules.slotLabel(it) } + "没有合规替代菜，已移出菜单，请手动选菜"
        }
        if (report.lockedViolations.isNotEmpty()) {
            parts += "已锁定的日期里仍有 ${report.lockedViolations.size} 道不合规的菜，解锁后重新生成即可"
        }
        return "；" + parts.joinToString("，")
    }

    /** 把因忌口/辣度上限留空的槽位转成原因说明；没有留空返回空字符串 */
    private fun emptySlotNotice(outcome: MealGenerationOutcome): String =
        if (outcome.emptySlots.isEmpty()) "" else emptySlotNotice(outcome.emptySlots)

    private fun emptySlotNotice(emptySlots: List<String>): String =
        "；${emptySlots.joinToString("、") { MealSlotRules.slotLabel(it) }}没有符合忌口/辣度上限的候选菜，已留空，可放宽饮食偏好或手动选菜"

    private fun generationFailureMessage(outcome: MealGenerationOutcome, subject: String, verb: String): String = when (outcome.status) {
        GenerationStatus.BLOCKED_BY_LOCK -> "$subject 已锁定，请先解锁后再$verb"
        GenerationStatus.LIBRARY_EMPTY -> "菜谱库为空，无法$verb，请先导入或添加菜谱"
        else -> "未能$verb$subject"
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
                val tab = _selectedDayTab.value
                val epochDay = LocalDate.now().plusDays(tab.offsetDays).toEpochDay()
                val outcome = container.mealPlanGenerator.generateForDateDetailed(epochDay, updated, forceRegenerate = true)
                if (outcome.written) {
                    rebuildShoppingList()
                    _statusMessage.value = "已保存个性化饮食偏好，并重新排好${tab.label}" + emptySlotNotice(outcome)
                    return@launch
                }
                // 当前日已锁定（或菜谱库为空）不能重新生成，其余日期的已有菜单仍要满足新的忌口/辣度
                val report = enforceHardConstraintsOnUpcomingPlans(updated)
                rebuildShoppingList()
                _statusMessage.value = "已保存个性化饮食偏好。${generationFailureMessage(outcome, tab.label, "重新生成")}" +
                    enforcementNotice(report)
                return@launch
            }
            val report = enforceHardConstraintsOnUpcomingPlans(updated)
            rebuildShoppingList()
            _statusMessage.value = "已保存个性化饮食偏好" + enforcementNotice(report) + "，下次排菜将自动生效"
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
            val outcome = container.mealPlanGenerator.generateForDateDetailed(epochDay, defaults, forceRegenerate = true)
            rebuildShoppingList()
            _statusMessage.value = "已恢复默认设置（自创菜谱、冰箱库存与 AI 接口配置已保留）" +
                if (outcome.written) emptySlotNotice(outcome) else "；${generationFailureMessage(outcome, _selectedDayTab.value.label, "重新生成")}"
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
                "${it.ingredient.name}${it.lot.gramsAvailable.toInt()}${it.ingredient.unitLabel}"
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
                // 采纳前逐道做本地校验：字段/克重/步骤、忌口、辣度上限；未匹配食材标出来等用户确认
                val avoidTokens = AiRecipeValidator.parseAvoidTokens(profile.avoidIngredients)
                val maxSpice = household.effectiveSpiceLevel.coerceIn(0, 3)
                val existingIngredients = container.database.ingredientDao().getAll()
                val checked = list.map { suggestion ->
                    val check = AiRecipeValidator.check(suggestion, avoidTokens, maxSpice, existingIngredients)
                    suggestion.copy(validationIssues = check.issues, unmatchedIngredients = check.unmatchedIngredients)
                }
                _aiRecipeSuggestions.value = checked
                val blocked = checked.count { it.validationIssues.isNotEmpty() }
                _statusMessage.value = when {
                    list.isEmpty() -> "AI 未返回有效菜谱，请换个描述试试"
                    blocked > 0 -> "AI 已生成 ${list.size} 道推荐菜谱，其中 $blocked 道未通过校验，不能采纳（原因见卡片）"
                    else -> "AI 已生成 ${list.size} 道推荐菜谱"
                }
            }.onFailure { err ->
                _aiRecipeSuggestions.value = emptyList()
                _statusMessage.value = "AI 推荐失败：${err.message}"
            }
        }
    }

    /**
     * 采纳 AI 推荐菜谱。[confirmedNewIngredients] 为 false 且存在未匹配食材时拒绝保存，让用户先确认。
     * 保存前再按当前家庭资料校验一次，防止界面状态与家庭设置不一致。
     */
    fun adoptAiRecipe(suggestion: AiRecipeSuggestion, assignToCurrentPlan: Boolean, confirmedNewIngredients: Boolean = false) {
        viewModelScope.launch {
        val profile = userProfile.first()
        val check = AiRecipeValidator.check(
            suggestion,
            AiRecipeValidator.parseAvoidTokens(profile.avoidIngredients),
            dailyPlanState.value.householdTarget.effectiveSpiceLevel.coerceIn(0, 3),
            container.database.ingredientDao().getAll()
        )
        if (!check.isAdoptable) {
            _statusMessage.value = "「${suggestion.name}」未通过校验，不能采纳：" + check.issues.joinToString("；")
            return@launch
        }
        if (check.unmatchedIngredients.isNotEmpty() && !confirmedNewIngredients) {
            _statusMessage.value = "「${suggestion.name}」含食材库没有的食材：${check.unmatchedIngredients.joinToString("、")}，请先确认是否新建"
            return@launch
        }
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
    }

    /**
     * 手动补全一种食材的营养（每 100 克）。数值必须带来源与出处，校验不通过整体拒绝；通过的写成「已核实」并记录更新时间。
     */
    fun fillIngredientNutrition(ingredientId: Long, input: NutritionFillInput) {
        viewModelScope.launch {
            val values = NutritionFillRules.validate(input).getOrElse { error ->
                _statusMessage.value = "营养信息未保存：" + (error.message ?: "填写有误")
                return@launch
            }
            val dao = container.database.ingredientDao()
            val entity = dao.getById(ingredientId)
            if (entity == null) {
                _statusMessage.value = "营养信息未保存：找不到这种食材"
                return@launch
            }
            val updated = NutritionFillRules.apply(
                entity = entity,
                values = values,
                source = input.source,
                reference = input.reference,
                nowMillis = System.currentTimeMillis(),
                sourceTag = input.sourceTag,
                sourceVersion = input.sourceVersion,
                foodCode = input.foodCode,
                foodState = input.foodState,
                verifiedBy = input.verifiedBy
            )
            dao.update(updated)
            _statusMessage.value = "已补全「${entity.name}」的营养信息（来源：${input.source.trim()}，标记：${updated.nutritionSourceTag}）"
        }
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
                "${it.ingredient.name}${it.lot.gramsAvailable.toInt()}${it.ingredient.unitLabel}"
            }
            val result = container.aiApiClient.parsePantryCommands(profile, cleaned, pantrySummary)
            _aiLoading.value = false
            result.onSuccess { list ->
                // 名称优先关联食材库、单位换算成克、同一食材合并；无法执行的指令逐条说明原因，不静默入库
                val normalized = AiDataRules.normalizePantryCommands(list, container.database.ingredientDao().getAll())
                if (normalized.rejected.isNotEmpty()) {
                    _aiPantryDraftCommands.value = emptyList()
                    aiPantryDraftGate.clearDraft()
                    _statusMessage.value =
                        "库存指令校验失败，未创建可执行草稿：" + normalized.rejected.joinToString("；")
                    return@onSuccess
                }
                _aiPantryDraftCommands.value = normalized.accepted
                aiPantryDraftGate.setDraft(normalized.accepted)
                _statusMessage.value = when {
                    normalized.accepted.isEmpty() -> "未识别出库存变动，请换个说法"
                    else -> "已识别 ${normalized.accepted.size} 项库存变更，请检查预览后确认执行"
                }
            }.onFailure { err ->
                _aiPantryDraftCommands.value = emptyList()
                aiPantryDraftGate.clearDraft()
                _statusMessage.value = "AI 解析库存失败：${err.message}"
            }
        }
    }

    /**
     * 执行当前待确认的库存草稿。只执行闸门里的草稿，取走即清空：
     * 同一批指令无论被调用多少次都只执行一次，上一批还在执行时直接提示稍后再试。
     */
    fun applyAiPantryCommands() {
        viewModelScope.launch {
            val commands = aiPantryDraftGate.tryTake()
            if (commands == null) {
                _statusMessage.value = if (_aiPantryDraftCommands.value.isEmpty()) "没有待执行的库存变更" else "上一批库存指令还在执行，请稍后再试"
                return@launch
            }
            try {
                _aiPantryDraftCommands.value = emptyList()
                val outcome = container.database.withTransaction {
                    AiPantryApplier(
                        ingredientDao = container.database.ingredientDao(),
                        pantryDao = container.database.pantryDao(),
                        todayEpochDay = LocalDate.now().toEpochDay()
                    ).apply(commands)
                }
                if (outcome.appliedCount == 0 && outcome.skipped.isNotEmpty()) {
                    _statusMessage.value = "库存变更未执行：" + outcome.skipped.joinToString("；")
                } else {
                    rebuildShoppingList()
                    val skippedNote = if (outcome.skipped.isEmpty()) "" else "；" + outcome.skipped.joinToString("；")
                    _statusMessage.value = "已按 AI 指令更新 ${outcome.appliedCount} 项冰箱库存并重算采购清单$skippedNote"
                }
            } finally {
                aiPantryDraftGate.release()
            }
        }
    }

    fun clearAiPantryDrafts() {
        _aiPantryDraftCommands.value = emptyList()
        aiPantryDraftGate.clearDraft()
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
                "${it.ingredient.name}${it.lot.gramsAvailable.toInt()}${it.ingredient.unitLabel}"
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

    /**
     * 把新菜（自创 / 联网 / AI 推荐）加入当前菜单但不覆盖已有菜品：
     * - 汤类占用该餐的汤位，原来的汤被替换并在提示里说明
     * - 其他菜落到该餐第一个空位，没有空位就顺延加一道
     * - 早餐位已有菜时，非汤菜改为加入午餐第一个空位，原早餐保留
     * 菜单已锁定时不写入，返回锁定提示。
     */
    private suspend fun addDishToPlanWithoutOverwrite(recipeId: Long, mealType: String, dishRole: String, recipeName: String): String {
        val tab = _selectedDayTab.value
        val epochDay = LocalDate.now().plusDays(tab.offsetDays).toEpochDay()
        val existing = container.database.mealPlanDao().getPlanItems(epochDay)
        val effectiveMeal = if (mealType == "DINNER") "DINNER" else if (mealType == "LUNCH") "LUNCH" else "BREAKFAST"
        val targetMeal = if (effectiveMeal == "BREAKFAST" && dishRole != "SOUP" && existing.any { it.mealType == "BREAKFAST" }) "LUNCH" else effectiveMeal
        val slotKey = MealSlotRules.resolveAppendSlot(existing.map { it.mealType }, targetMeal, dishRole)
        val replacedName = if (slotKey.endsWith("_SOUP")) {
            existing.firstOrNull { it.mealType == slotKey }
                ?.let { item -> container.database.recipeDao().getRecipeName(item.recipeId) }
        } else null
        val result = container.mealPlanGenerator.selectSpecificMealChecked(epochDay, slotKey, recipeId, userProfile.first())
        if (!result.written) return "已保存「$recipeName」，但未能加入菜单：${result.reason}"
        val where = MealSlotRules.slotLabel(slotKey)
        val movedNote = if (targetMeal != effectiveMeal) "（早餐位已有菜，未覆盖，改为加入午餐）" else ""
        return if (replacedName != null) {
            "已保存「$recipeName」并替换了$where「$replacedName」，原汤不再保留"
        } else {
            "已保存「$recipeName」并加入$where$movedNote"
        }
    }


    // ---- P0 备份与恢复（SAF 文件选择器在设置页，读写走 ContentResolver） ----

    /** 导出备份 JSON 到用户选定的文件。aiApiKey 不进备份文件。 */
    fun exportBackup(uri: Uri) {
        if (_backupBusy.value) return
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                val pkg = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
                val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkg.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pkg.versionCode.toLong()
                }
                val json = container.backupRepository.exportJson(
                    appVersionName = pkg.versionName ?: "",
                    appVersionCode = versionCode
                )
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("无法打开所选文件")
                }
                _statusMessage.value = "备份已导出（不含 AI API Key，换机后需重新填写）"
            } catch (e: Exception) {
                _statusMessage.value = "备份导出失败：${e.message ?: "未知错误"}"
            } finally {
                _backupBusy.value = false
            }
        }
    }

    /** 读取并全量校验备份文件；通过后暂存，等待用户在摘要对话框确认覆盖。 */
    fun prepareBackupImport(uri: Uri) {
        if (_backupBusy.value) return
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                val text = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        input.readBytes().toString(Charsets.UTF_8)
                    } ?: error("无法打开所选文件")
                }
                _pendingBackupImport.value = container.backupRepository.parseAndValidate(text)
            } catch (e: BackupFormat.BackupException) {
                _statusMessage.value = e.message
            } catch (e: Exception) {
                _statusMessage.value = "备份读取失败：${e.message ?: "未知错误"}"
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun cancelBackupImport() {
        _pendingBackupImport.value = null
    }

    /** 用户确认后整包覆盖导入（事务回滚保护），随后补种检查并按新设置重排提醒。 */
    fun confirmBackupImport() {
        val data = _pendingBackupImport.value ?: return
        if (_backupBusy.value) return
        viewModelScope.launch {
            _backupBusy.value = true
            try {
                container.backupRepository.importData(data)
                _pendingBackupImport.value = null
                // 种子补齐检查 + 至少一位默认成员；提醒按导入后的设置重排
                runCatching {
                    SeedDataLoader.populateIfNeeded(appContext, container.database, container.userPreferences)
                }
                val profile = container.userPreferences.userProfileFlow.first()
                ReminderScheduler.scheduleDaily(
                    appContext, profile.reminderHour, profile.reminderMinute, profile.reminderEnabled
                )
                _statusMessage.value = "备份已恢复：${data.summary.familyMemberCount} 位成员、" +
                    "${data.summary.pantryLotCount} 个库存批次、${data.summary.customRecipeCount} 道私房菜"
            } catch (e: Exception) {
                _statusMessage.value = "备份恢复失败，原数据未改动：${e.message ?: "未知错误"}"
            } finally {
                _backupBusy.value = false
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    companion object {
        private const val LUNCH_WHITE_RICE_G = 67.0
        private const val DINNER_WHITE_RICE_G = 52.0
        private const val LUNCH_BROWN_RICE_G = 28.0
        private const val DINNER_BROWN_RICE_G = 23.0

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
