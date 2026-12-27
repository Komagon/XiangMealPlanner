package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.dao.FamilyMemberDao
import com.xiangmeal.planner.data.local.dao.MealPlanDao
import com.xiangmeal.planner.data.local.dao.PantryLotDao
import com.xiangmeal.planner.data.local.dao.RecipeDao
import com.xiangmeal.planner.data.local.dao.RecipeWithIngredients
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.data.preferences.UserProfile
import com.xiangmeal.planner.domain.nutrition.FoodGroup
import com.xiangmeal.planner.domain.nutrition.FoodGroupClassifier
import java.time.LocalDate
import kotlin.math.abs
import kotlin.random.Random

/** 一次自动排菜的结果：emptySlots 是因忌口/辣度上限没有候选菜而留空的槽位 */
data class MealGenerationOutcome(
    val status: GenerationStatus,
    val emptySlots: List<String> = emptyList()
) {
    val written: Boolean get() = status == GenerationStatus.WRITTEN
    val blockedByLock: Boolean get() = status == GenerationStatus.BLOCKED_BY_LOCK
}

enum class GenerationStatus { WRITTEN, SKIPPED_EXISTING, BLOCKED_BY_LOCK, LIBRARY_EMPTY }

enum class SelectMealStatus {
    SELECTED,
    BLOCKED_BY_LOCK,
    RECIPE_NOT_FOUND,
    VIOLATES_AVOID,
    EXCEEDS_SPICE_LIMIT
}

/** 手动选菜硬约束校验结果（防止绕过过敏/忌口与家庭辣度上限） */
data class SelectMealResult(
    val status: SelectMealStatus,
    val reason: String = ""
) {
    val written: Boolean get() = status == SelectMealStatus.SELECTED
}

/** 对已有菜单重新套用忌口/辣度硬约束后的处理报告 */
data class HardConstraintReport(
    /** 已锁定日期里仍含忌口/超辣食材的槽位，未改动，需用户解锁后处理 */
    val lockedViolations: List<String> = emptyList(),
    val replacedSlots: List<String> = emptyList(),
    /** 找不到合规替代菜而被移除的槽位 */
    val removedSlots: List<String> = emptyList()
) {
    val hasAction: Boolean get() = replacedSlots.isNotEmpty() || removedSlots.isNotEmpty()
}

data class PantryAdjustResult(
    val matchedIngredientCount: Int,
    val unmatchedIngredientIds: Set<Long>,
    val blockedByLock: Boolean = false
)

class MealPlanGenerator(
    private val recipeDao: RecipeDao,
    private val mealPlanDao: MealPlanDao,
    private val familyMemberDao: FamilyMemberDao,
    private val pantryDao: PantryLotDao? = null,
    private val runInTransaction: suspend (suspend () -> Unit) -> Unit = { it() },
    private val random: Random = Random.Default
) {
    /**
     * 自动生成指定日期的三餐均衡食谱：
     * 1) 若当日已锁定且非强制，拒绝覆盖；若已有计划记录且非强制，不重复覆盖（避免因某餐无候选导致切 Tab 重排）
     * 2) 忌口与辣度上限作为硬约束：过滤后为空时留空而不静默回退到含过敏原/过辣菜品
     * 3) 有未过期库存时优先消耗临期食材；节气权重高于随机扰动权重
     * 4) 软约束纳入食物类别结构优化（深色蔬菜、全谷物、豆/坚果、周鱼类频率）
     * 5) 使用 ensurePlanExists + deleteItemsByDate + 事务写入，避免 REPLACE 级联删除并保护锁定状态
     */
    suspend fun generateForDate(
        dateEpochDay: Long,
        fallbackProfile: UserProfile,
        forceRegenerate: Boolean = false
    ): Boolean {
        val status = generateForDateDetailed(dateEpochDay, fallbackProfile, forceRegenerate).status
        return status == GenerationStatus.WRITTEN || status == GenerationStatus.SKIPPED_EXISTING
    }

    /**
     * 与 [generateForDate] 相同，但把「哪些槽位因硬约束没有候选菜而留空」报告给调用方，
     * 用于界面明确说明原因，而不是把部分留空说成「已重新生成」。
     */
    suspend fun generateForDateDetailed(
        dateEpochDay: Long,
        fallbackProfile: UserProfile,
        forceRegenerate: Boolean = false
    ): MealGenerationOutcome {
        val existingPlan = mealPlanDao.getPlan(dateEpochDay)
        val existingItems = mealPlanDao.getPlanItems(dateEpochDay)
        if (existingPlan?.isLocked == true) return MealGenerationOutcome(GenerationStatus.BLOCKED_BY_LOCK)
        if (!forceRegenerate && existingItems.isNotEmpty()) return MealGenerationOutcome(GenerationStatus.SKIPPED_EXISTING)

        val allRecipes = recipeDao.getAllRecipesWithIngredients()
        if (allRecipes.isEmpty()) return MealGenerationOutcome(GenerationStatus.LIBRARY_EMPTY)

        val solarTerm = SolarTermHelper.getSolarTerm(LocalDate.ofEpochDay(dateEpochDay))
        val members = familyMemberDao.getAll()
        val household = NutritionCalculator.calculateHouseholdTarget(members, fallbackProfile)
        val perPersonCalories = household.totalTarget.caloriesKcal / household.activeMemberCount.coerceAtLeast(1)

        val yesterdayRecipeIds = mealPlanDao.getPlanItems(dateEpochDay - 1).map { it.recipeId }.toSet()
        val avoidHighSodium = shouldAvoidHighSodium(dateEpochDay, allRecipes, household)
        val recentFishDays = countRecentFishDays(dateEpochDay, allRecipes)
        val pantryMap = loadActivePantryMap(dateEpochDay)
        val servings = household.servingMultiplier
        val selectedGroups = mutableSetOf<FoodGroup>()

        val newItems = mutableListOf<MealPlanItemEntity>()
        val emptySlots = mutableListOf<String>()

        // 早餐
        pickBestRecipe(
            candidates = allRecipes.filter { it.recipe.mealType == "BREAKFAST" },
            targetCalories = perPersonCalories * 0.25,
            maxSpiceLevel = household.effectiveSpiceLevel,
            avoidIds = yesterdayRecipeIds,
            avoidHighSodium = avoidHighSodium,
            solarTerm = solarTerm,
            specialNeeds = household.specialNeedSummary,
            profile = fallbackProfile,
            pantryMap = pantryMap,
            referenceEpochDay = dateEpochDay,
            selectedGroups = selectedGroups,
            recentFishDays = recentFishDays
        )?.let {
            newItems.add(MealPlanItemEntity(dateEpochDay, "BREAKFAST", it.recipe.id, servings))
            selectedGroups.addAll(recipeFoodGroups(it))
        } ?: emptySlots.add("BREAKFAST")

        // 午餐（按搭配生成）
        val lunchUsed = mutableSetOf<Long>()
        val lunchItems = buildComboSlots(
            baseMeal = "LUNCH",
            combo = fallbackProfile.lunchCombo,
            allRecipes = allRecipes,
            targetCaloriesPerDish = perPersonCalories * 0.40 / (fallbackProfile.lunchCombo.dishCount + if (fallbackProfile.lunchCombo.includeSoup) 1 else 0),
            maxSpiceLevel = household.effectiveSpiceLevel,
            avoidIds = yesterdayRecipeIds + lunchUsed,
            avoidHighSodium = avoidHighSodium,
            solarTerm = solarTerm,
            dateEpochDay = dateEpochDay,
            servings = servings,
            specialNeeds = household.specialNeedSummary,
            profile = fallbackProfile,
            pantryMap = pantryMap,
            selectedGroups = selectedGroups,
            recentFishDays = recentFishDays
        )
        emptySlots.addAll(MissingSlotHelper.missing("LUNCH", fallbackProfile.lunchCombo, lunchItems))
        lunchUsed.addAll(lunchItems.map { it.recipeId })
        newItems.addAll(lunchItems)

        // 晚餐（按搭配生成，尽量避开午餐已选菜）
        val dinnerItems = buildComboSlots(
            baseMeal = "DINNER",
            combo = fallbackProfile.dinnerCombo,
            allRecipes = allRecipes,
            targetCaloriesPerDish = perPersonCalories * 0.35 / (fallbackProfile.dinnerCombo.dishCount + if (fallbackProfile.dinnerCombo.includeSoup) 1 else 0),
            maxSpiceLevel = household.effectiveSpiceLevel,
            avoidIds = yesterdayRecipeIds + lunchUsed,
            avoidHighSodium = avoidHighSodium,
            solarTerm = solarTerm,
            dateEpochDay = dateEpochDay,
            servings = servings,
            specialNeeds = household.specialNeedSummary,
            profile = fallbackProfile,
            pantryMap = pantryMap,
            selectedGroups = selectedGroups,
            recentFishDays = recentFishDays
        )
        emptySlots.addAll(MissingSlotHelper.missing("DINNER", fallbackProfile.dinnerCombo, dinnerItems))
        newItems.addAll(dinnerItems)

        runInTransaction {
            mealPlanDao.ensurePlanExists(dateEpochDay)
            mealPlanDao.deleteItemsByDate(dateEpochDay)
            if (newItems.isNotEmpty()) {
                mealPlanDao.upsertItems(newItems)
            }
        }
        return MealGenerationOutcome(GenerationStatus.WRITTEN, emptySlots)
    }

    /**
     * 用户改了忌口/辣度上限/成员饮食特征后，对已有菜单重新套用硬约束：
     * - 忌口食材、超过家庭辣度上限的菜必须离开未锁定的菜单：能换成合规的菜就换，换不到就移除
     * - 已锁定的日期不改动，只报告仍不合规的槽位，由用户解锁后处理
     * 其余槽位（手选菜、已合规的菜）一律保持不动。
     */
    suspend fun enforceHardConstraints(dateEpochDay: Long, fallbackProfile: UserProfile): HardConstraintReport {
        val items = mealPlanDao.getPlanItems(dateEpochDay)
        if (items.isEmpty()) return HardConstraintReport()
        val locked = mealPlanDao.getPlan(dateEpochDay)?.isLocked == true
        val all = recipeDao.getAllRecipesWithIngredients()
        val recipeMap = all.associateBy { it.recipe.id }
        val avoidTokens = parseTokens(fallbackProfile.avoidIngredients)
        val members = familyMemberDao.getAll()
        val household = NutritionCalculator.calculateHouseholdTarget(members, fallbackProfile)
        val maxSpice = household.effectiveSpiceLevel

        val violations = items.filter { item ->
            val recipe = recipeMap[item.recipeId] ?: return@filter false
            containsAvoidToken(recipe, avoidTokens) || recipe.recipe.spiceLevel > maxSpice
        }
        if (violations.isEmpty()) return HardConstraintReport()
        if (locked) return HardConstraintReport(lockedViolations = violations.map { it.mealType })

        val replaced = mutableListOf<String>()
        val removed = mutableListOf<String>()
        var keptOtherIds = items.filter { it !in violations }.map { it.recipeId }.toSet()
        for (item in violations) {
            val replacement = pickReplacement(
                dateEpochDay = dateEpochDay,
                slotKey = item.mealType,
                currentRecipeId = item.recipeId,
                fallbackProfile = fallbackProfile,
                allRecipes = all,
                sameDayOtherIds = keptOtherIds,
                household = household,
                avoidTokens = avoidTokens
            )
            if (replacement != null) {
                keptOtherIds += replacement.recipe.id
                runInTransaction {
                    mealPlanDao.upsertItems(
                        listOf(MealPlanItemEntity(dateEpochDay, item.mealType, replacement.recipe.id, household.servingMultiplier))
                    )
                }
                replaced += item.mealType
            } else {
                runInTransaction { mealPlanDao.deleteItem(dateEpochDay, item.mealType) }
                removed += item.mealType
            }
        }
        return HardConstraintReport(replacedSlots = replaced, removedSlots = removed)
    }

    /**
     * 根据冰箱现有库存智能调整指定日期的食谱（锁定状态下拒绝修改），优先消耗临期未过期食材
     */
    suspend fun adjustPlanForPantry(
        dateEpochDay: Long,
        fallbackProfile: UserProfile,
        pantryIngredientIds: Set<Long>,
        pantryItems: List<PantryLotEntity>? = null
    ): PantryAdjustResult {
        if (mealPlanDao.getPlan(dateEpochDay)?.isLocked == true) {
            return PantryAdjustResult(0, emptySet(), blockedByLock = true)
        }
        val allRecipes = recipeDao.getAllRecipesWithIngredients()
        if (allRecipes.isEmpty()) return PantryAdjustResult(0, pantryIngredientIds)

        val matchedIdsAcrossLibrary = allRecipes.flatMap { r -> r.ingredients.map { it.ingredient.id } }.toSet()
        val unmatchedIds = pantryIngredientIds.filter { it !in matchedIdsAcrossLibrary }.toSet()

        val members = familyMemberDao.getAll()
        val household = NutritionCalculator.calculateHouseholdTarget(members, fallbackProfile)
        val servings = household.servingMultiplier
        val avoidTokens = parseTokens(fallbackProfile.avoidIngredients)

        val activePantryMap = PantryLotRules.aggregate(pantryItems ?: pantryDao?.getAll().orEmpty(), dateEpochDay)

        val newItems = mutableListOf<MealPlanItemEntity>()
        val usedRecipeIds = mutableSetOf<Long>()

        fun pickByPantry(candidates: List<RecipeWithIngredients>): RecipeWithIngredients? {
            if (candidates.isEmpty()) return null
            val spiceOk = filterHardConstraints(candidates, avoidTokens, household.effectiveSpiceLevel)
            if (spiceOk.isEmpty()) return null

            val fresh = spiceOk.filter { it.recipe.id !in usedRecipeIds }.ifEmpty { spiceOk }
            return fresh.maxByOrNull { recipe ->
                val hitIds = if (activePantryMap.isNotEmpty()) {
                    recipe.ingredients.filter { it.ingredient.id in activePantryMap }
                } else {
                    recipe.ingredients.filter { it.ingredient.id in pantryIngredientIds }
                }
                val hitCount = hitIds.size
                val ratio = if (recipe.ingredients.isNotEmpty()) hitCount.toDouble() / recipe.ingredients.size else 0.0
                val expiryBonus = hitIds.sumOf { detail ->
                    val item = activePantryMap[detail.ingredient.id] ?: return@sumOf 0.0
                    val daysLeft = item.expireAtEpochDay - dateEpochDay
                    when {
                        daysLeft <= 1 -> 18.0
                        daysLeft <= 3 -> 10.0
                        daysLeft <= 7 -> 4.0
                        else -> 0.0
                    }
                }
                val needBonus = computeSpecialNeedBonus(recipe, household.specialNeedSummary) * 0.05
                val prefBonus = computePreferenceBonus(recipe, fallbackProfile) * 0.04
                hitCount * 10.0 + ratio * 5.0 + expiryBonus + needBonus + prefBonus + random.nextDouble(0.0, 0.5)
            }
        }

        pickByPantry(allRecipes.filter { it.recipe.mealType == "BREAKFAST" })?.let {
            usedRecipeIds.add(it.recipe.id)
            newItems.add(MealPlanItemEntity(dateEpochDay, "BREAKFAST", it.recipe.id, servings))
        }

        val mealPool = allRecipes.filter { it.recipe.mealType != "BREAKFAST" }
        val meats = mealPool.filter { it.recipe.dishRole == "MEAT" }
        val veggies = mealPool.filter { it.recipe.dishRole == "VEG" }
        val soups = mealPool.filter { it.recipe.dishRole == "SOUP" }

        fun fillMeal(baseMeal: String, combo: MealComboPreset) {
            val roles = when (combo) {
                MealComboPreset.SINGLE -> listOf("MEAT")
                MealComboPreset.MEAT_VEG -> listOf("MEAT", "VEG")
                MealComboPreset.TWO_ONE_SOUP -> listOf("MEAT", "VEG")
                MealComboPreset.THREE_ONE_SOUP -> listOf("MEAT", "MEAT", "VEG")
            }
            roles.forEachIndexed { idx, role ->
                val pool = when (role) {
                    "MEAT" -> meats.ifEmpty { mealPool }
                    "VEG" -> veggies.ifEmpty { mealPool }
                    else -> mealPool
                }
                (pickByPantry(pool) ?: pickByPantry(mealPool))?.let {
                    usedRecipeIds.add(it.recipe.id)
                    newItems.add(MealPlanItemEntity(dateEpochDay, "${baseMeal}_${idx + 1}", it.recipe.id, servings))
                }
            }
            if (combo.includeSoup) {
                (pickByPantry(soups.ifEmpty { mealPool }) ?: pickByPantry(mealPool))?.let {
                    usedRecipeIds.add(it.recipe.id)
                    newItems.add(MealPlanItemEntity(dateEpochDay, "${baseMeal}_SOUP", it.recipe.id, servings))
                }
            }
        }

        fillMeal("LUNCH", fallbackProfile.lunchCombo)
        fillMeal("DINNER", fallbackProfile.dinnerCombo)

        runInTransaction {
            mealPlanDao.ensurePlanExists(dateEpochDay)
            mealPlanDao.deleteItemsByDate(dateEpochDay)
            if (newItems.isNotEmpty()) {
                mealPlanDao.upsertItems(newItems)
            }
        }

        val matchedCount = pantryIngredientIds.size - unmatchedIds.size
        return PantryAdjustResult(matchedCount, unmatchedIds)
    }

    /**
     * 单独切换午餐或晚餐的「几菜一汤 / 荤素搭配」，立即刷新该餐槽位（锁定状态下拒绝修改）
     */
    suspend fun regenerateMealCombo(
        dateEpochDay: Long,
        baseMeal: String,
        combo: MealComboPreset,
        fallbackProfile: UserProfile
    ): Boolean = regenerateMealComboDetailed(dateEpochDay, baseMeal, combo, fallbackProfile).written

    /** 与 [regenerateMealCombo] 相同，并报告因硬约束留空的槽位 */
    suspend fun regenerateMealComboDetailed(
        dateEpochDay: Long,
        baseMeal: String,
        combo: MealComboPreset,
        fallbackProfile: UserProfile
    ): MealGenerationOutcome {
        if (mealPlanDao.getPlan(dateEpochDay)?.isLocked == true) return MealGenerationOutcome(GenerationStatus.BLOCKED_BY_LOCK)
        val allRecipes = recipeDao.getAllRecipesWithIngredients()
        if (allRecipes.isEmpty()) return MealGenerationOutcome(GenerationStatus.LIBRARY_EMPTY)

        val solarTerm = SolarTermHelper.getSolarTerm(LocalDate.ofEpochDay(dateEpochDay))
        val members = familyMemberDao.getAll()
        val household = NutritionCalculator.calculateHouseholdTarget(members, fallbackProfile)
        val perPersonCalories = household.totalTarget.caloriesKcal / household.activeMemberCount.coerceAtLeast(1)
        val otherMealPrefix = if (baseMeal == "LUNCH") "DINNER" else "LUNCH"
        val avoidIds = mealPlanDao.getPlanItems(dateEpochDay)
            .filter { it.mealType.startsWith(otherMealPrefix) }
            .map { it.recipeId }.toSet()
        val avoidHighSodium = shouldAvoidHighSodium(dateEpochDay, allRecipes, household)
        val recentFishDays = countRecentFishDays(dateEpochDay, allRecipes)
        val pantryMap = loadActivePantryMap(dateEpochDay)

        val slotCount = combo.dishCount + if (combo.includeSoup) 1 else 0
        val ratio = if (baseMeal == "LUNCH") 0.40 else 0.35
        val items = buildComboSlots(
            baseMeal = baseMeal,
            combo = combo,
            allRecipes = allRecipes,
            targetCaloriesPerDish = perPersonCalories * ratio / slotCount.coerceAtLeast(1),
            maxSpiceLevel = household.effectiveSpiceLevel,
            avoidIds = avoidIds,
            avoidHighSodium = avoidHighSodium,
            solarTerm = solarTerm,
            dateEpochDay = dateEpochDay,
            servings = household.servingMultiplier,
            specialNeeds = household.specialNeedSummary,
            profile = fallbackProfile,
            pantryMap = pantryMap,
            recentFishDays = recentFishDays
        )

        runInTransaction {
            mealPlanDao.ensurePlanExists(dateEpochDay)
            mealPlanDao.deleteItemsByPrefix(dateEpochDay, "$baseMeal%")
            if (items.isNotEmpty()) {
                mealPlanDao.upsertItems(items)
            }
        }
        return MealGenerationOutcome(GenerationStatus.WRITTEN, MissingSlotHelper.missing(baseMeal, combo, items))
    }

    private fun buildComboSlots(
        baseMeal: String,
        combo: MealComboPreset,
        allRecipes: List<RecipeWithIngredients>,
        targetCaloriesPerDish: Double,
        maxSpiceLevel: Int,
        avoidIds: Set<Long>,
        avoidHighSodium: Boolean,
        solarTerm: SolarTermInfo,
        dateEpochDay: Long,
        servings: Double,
        specialNeeds: List<String>,
        profile: UserProfile,
        pantryMap: Map<Long, PantryStock>,
        selectedGroups: MutableSet<FoodGroup> = mutableSetOf(),
        recentFishDays: Int = 0
    ): List<MealPlanItemEntity> {
        val mealPool = allRecipes.filter { it.recipe.mealType == "LUNCH" || it.recipe.mealType == "DINNER" }
        val meats = mealPool.filter { it.recipe.dishRole == "MEAT" }
        val veggies = mealPool.filter { it.recipe.dishRole == "VEG" }
        val soups = mealPool.filter { it.recipe.dishRole == "SOUP" }

        val picked = mutableListOf<MealPlanItemEntity>()
        val used = avoidIds.toMutableSet()

        val desiredRoles = when (combo) {
            MealComboPreset.SINGLE -> listOf("MEAT")
            MealComboPreset.MEAT_VEG -> listOf("MEAT", "VEG")
            MealComboPreset.TWO_ONE_SOUP -> listOf("MEAT", "VEG")
            MealComboPreset.THREE_ONE_SOUP -> listOf("MEAT", "MEAT", "VEG")
        }

        desiredRoles.forEachIndexed { idx, role ->
            val preferredPool = when (role) {
                "MEAT" -> meats.ifEmpty { mealPool }
                "VEG" -> veggies.ifEmpty { mealPool }
                else -> mealPool
            }
            val chosen = pickBestRecipe(
                candidates = preferredPool,
                targetCalories = targetCaloriesPerDish,
                maxSpiceLevel = maxSpiceLevel,
                avoidIds = used,
                avoidHighSodium = avoidHighSodium,
                solarTerm = solarTerm,
                specialNeeds = specialNeeds,
                profile = profile,
                pantryMap = pantryMap,
                referenceEpochDay = dateEpochDay,
                selectedGroups = selectedGroups,
                recentFishDays = recentFishDays
            ) ?: pickBestRecipe(
                candidates = mealPool,
                targetCalories = targetCaloriesPerDish,
                maxSpiceLevel = maxSpiceLevel,
                avoidIds = used,
                avoidHighSodium = avoidHighSodium,
                solarTerm = solarTerm,
                specialNeeds = specialNeeds,
                profile = profile,
                pantryMap = pantryMap,
                referenceEpochDay = dateEpochDay,
                selectedGroups = selectedGroups,
                recentFishDays = recentFishDays
            )
            chosen?.let {
                used.add(it.recipe.id)
                selectedGroups.addAll(recipeFoodGroups(it))
                picked.add(MealPlanItemEntity(dateEpochDay, "${baseMeal}_${idx + 1}", it.recipe.id, servings))
            }
        }

        if (combo.includeSoup) {
            val soup = pickBestRecipe(
                candidates = soups.ifEmpty { mealPool },
                targetCalories = targetCaloriesPerDish,
                maxSpiceLevel = maxSpiceLevel,
                avoidIds = used,
                avoidHighSodium = avoidHighSodium,
                solarTerm = solarTerm,
                specialNeeds = specialNeeds,
                profile = profile,
                pantryMap = pantryMap,
                referenceEpochDay = dateEpochDay,
                selectedGroups = selectedGroups,
                recentFishDays = recentFishDays
            )
            soup?.let {
                used.add(it.recipe.id)
                selectedGroups.addAll(recipeFoodGroups(it))
                picked.add(MealPlanItemEntity(dateEpochDay, "${baseMeal}_SOUP", it.recipe.id, servings))
            }
        }
        return picked
    }

    /**
     * 随机替换单个槽位（锁定状态下拒绝修改；忌口与辣度上限为硬约束；优先避开当天已选的其他菜）
     */
    suspend fun swapSingleMeal(
        dateEpochDay: Long,
        slotKey: String,
        currentRecipeId: Long,
        fallbackProfile: UserProfile
    ): Boolean {
        if (mealPlanDao.getPlan(dateEpochDay)?.isLocked == true) return false
        val all = recipeDao.getAllRecipesWithIngredients()
        val sameDayOtherIds = mealPlanDao.getPlanItems(dateEpochDay)
            .filter { it.mealType != slotKey }
            .map { it.recipeId }
            .toSet()

        val members = familyMemberDao.getAll()
        val household = NutritionCalculator.calculateHouseholdTarget(members, fallbackProfile)
        val next = pickReplacement(
            dateEpochDay = dateEpochDay,
            slotKey = slotKey,
            currentRecipeId = currentRecipeId,
            fallbackProfile = fallbackProfile,
            allRecipes = all,
            sameDayOtherIds = sameDayOtherIds,
            household = household,
            avoidTokens = null
        ) ?: return false
        runInTransaction {
            mealPlanDao.ensurePlanExists(dateEpochDay)
            mealPlanDao.upsertItems(
                listOf(MealPlanItemEntity(dateEpochDay, slotKey, next.recipe.id, household.servingMultiplier))
            )
        }
        return true
    }

    /**
     * 为一个槽位挑合规的替代菜：忌口与辣度上限为硬约束（过滤后为空返回 null，不回退），
     * 高钠控制与「避开当天其他菜」为软约束。
     */
    private suspend fun pickReplacement(
        dateEpochDay: Long,
        slotKey: String,
        currentRecipeId: Long,
        fallbackProfile: UserProfile,
        allRecipes: List<RecipeWithIngredients>,
        sameDayOtherIds: Set<Long>,
        household: HouseholdNutritionTarget?,
        avoidTokens: List<String>?
    ): RecipeWithIngredients? {
        val candidates = when {
            slotKey == "BREAKFAST" -> allRecipes.filter { it.recipe.mealType == "BREAKFAST" && it.recipe.id != currentRecipeId }
            slotKey.endsWith("_SOUP") -> allRecipes.filter { it.recipe.dishRole == "SOUP" && it.recipe.id != currentRecipeId }
                .ifEmpty { allRecipes.filter { it.recipe.mealType != "BREAKFAST" && it.recipe.id != currentRecipeId } }
            else -> allRecipes.filter { it.recipe.mealType != "BREAKFAST" && it.recipe.id != currentRecipeId }
        }
        if (candidates.isEmpty()) return null

        val tokens = avoidTokens ?: parseTokens(fallbackProfile.avoidIngredients)
        val target = household ?: NutritionCalculator.calculateHouseholdTarget(familyMemberDao.getAll(), fallbackProfile)
        val filtered = filterHardConstraints(candidates, tokens, target.effectiveSpiceLevel)
        if (filtered.isEmpty()) return null

        val sodiumFiltered = if (target.anyLimitCuredMeat) {
            filtered.filter { !it.recipe.isCuredOrHighSodium }.ifEmpty { filtered }
        } else {
            filtered
        }
        val freshPool = sodiumFiltered.filter { it.recipe.id !in sameDayOtherIds }.ifEmpty { sodiumFiltered }
        return freshPool.random(random)
    }

    /**
     * 手动指定某个槽位的菜品（与自动排菜共用相同的硬约束校验：锁定、忌口/过敏、家庭辣度上限）。
     */
    suspend fun selectSpecificMealChecked(
        dateEpochDay: Long,
        slotKey: String,
        recipeId: Long,
        fallbackProfile: UserProfile
    ): SelectMealResult {
        if (mealPlanDao.getPlan(dateEpochDay)?.isLocked == true) {
            return SelectMealResult(SelectMealStatus.BLOCKED_BY_LOCK, "当天食谱已锁定，请先解锁后再调整")
        }
        val recipe = recipeDao.getAllRecipesWithIngredients().firstOrNull { it.recipe.id == recipeId }
            ?: return SelectMealResult(SelectMealStatus.RECIPE_NOT_FOUND, "未找到该菜谱")

        val members = familyMemberDao.getAll()
        val household = NutritionCalculator.calculateHouseholdTarget(members, fallbackProfile)
        val avoidTokens = parseTokens(fallbackProfile.avoidIngredients)
        if (containsAvoidToken(recipe, avoidTokens)) {
            return SelectMealResult(
                SelectMealStatus.VIOLATES_AVOID,
                "「${recipe.recipe.name}」包含忌口/过敏食材，已拦截"
            )
        }
        if (recipe.recipe.spiceLevel > household.effectiveSpiceLevel) {
            return SelectMealResult(
                SelectMealStatus.EXCEEDS_SPICE_LIMIT,
                "「${recipe.recipe.name}」超过家庭辣度上限，已拦截"
            )
        }

        runInTransaction {
            mealPlanDao.ensurePlanExists(dateEpochDay)
            mealPlanDao.upsertItems(
                listOf(MealPlanItemEntity(dateEpochDay, slotKey, recipeId, household.servingMultiplier))
            )
        }
        return SelectMealResult(SelectMealStatus.SELECTED)
    }

    /**
     * 向后兼容入口：委托给 [selectSpecificMealChecked]，确保所有调用方都经过硬约束校验。
     */
    suspend fun selectSpecificMeal(
        dateEpochDay: Long,
        slotKey: String,
        recipeId: Long,
        fallbackProfile: UserProfile
    ): Boolean = selectSpecificMealChecked(dateEpochDay, slotKey, recipeId, fallbackProfile).written

    private suspend fun shouldAvoidHighSodium(
        dateEpochDay: Long,
        allRecipes: List<RecipeWithIngredients>,
        household: HouseholdNutritionTarget
    ): Boolean {
        if (!household.anyLimitCuredMeat) return false
        val recentCuredCount = mealPlanDao.getPlanItemsInRange(dateEpochDay - 3, dateEpochDay - 1)
            .count { item ->
                allRecipes.firstOrNull { it.recipe.id == item.recipeId }?.recipe?.isCuredOrHighSodium == true
            }
        return recentCuredCount >= 1
    }

    private suspend fun countRecentFishDays(
        dateEpochDay: Long,
        allRecipes: List<RecipeWithIngredients>
    ): Int {
        val recipeById = allRecipes.associateBy { it.recipe.id }
        val recentItems = mealPlanDao.getPlanItemsInRange(dateEpochDay - 6, dateEpochDay - 1)
        return recentItems.filter { item ->
            val recipe = recipeById[item.recipeId] ?: return@filter false
            FoodGroup.FISH in recipeFoodGroups(recipe)
        }.map { it.dateEpochDay }.toSet().size
    }

    private fun recipeFoodGroups(recipe: RecipeWithIngredients): Set<FoodGroup> =
        recipe.ingredients.flatMapTo(mutableSetOf()) { FoodGroupClassifier.classify(it.ingredient) }

    private fun computeFoodGroupBonus(
        recipe: RecipeWithIngredients,
        selectedGroups: Set<FoodGroup>,
        recentFishDays: Int
    ): Double {
        val groups = recipeFoodGroups(recipe)
        var bonus = 0.0
        if (FoodGroup.DARK_VEGETABLES in groups && FoodGroup.DARK_VEGETABLES !in selectedGroups) {
            bonus += DARK_VEG_BONUS
        }
        if (FoodGroup.WHOLE_GRAINS in groups && FoodGroup.WHOLE_GRAINS !in selectedGroups) {
            bonus += WHOLE_GRAIN_BONUS
        }
        if ((FoodGroup.SOY in groups || FoodGroup.NUTS in groups) &&
            FoodGroup.SOY !in selectedGroups && FoodGroup.NUTS !in selectedGroups
        ) {
            bonus += SOY_NUTS_BONUS
        }
        if (FoodGroup.FISH in groups && recentFishDays < 2 && FoodGroup.FISH !in selectedGroups) {
            bonus += WEEKLY_FISH_BONUS
        }
        return bonus
    }

    private suspend fun loadActivePantryMap(referenceEpochDay: Long): Map<Long, PantryStock> {
        return PantryLotRules.aggregate(pantryDao?.getAll().orEmpty(), referenceEpochDay)
    }

    private fun computePantryExpiryBonus(
        recipe: RecipeWithIngredients,
        pantryMap: Map<Long, PantryStock>,
        referenceEpochDay: Long
    ): Double {
        if (pantryMap.isEmpty()) return 0.0
        var bonus = 0.0
        for (detail in recipe.ingredients) {
            val item = pantryMap[detail.ingredient.id] ?: continue
            val daysLeft = item.expireAtEpochDay - referenceEpochDay
            if (daysLeft < 0) continue
            bonus += when {
                daysLeft <= 1 -> PANTRY_URGENT_BONUS
                daysLeft <= 3 -> PANTRY_SOON_BONUS
                daysLeft <= 7 -> PANTRY_WEEK_BONUS
                else -> PANTRY_STOCK_BONUS
            }
        }
        return bonus.coerceAtMost(PANTRY_BONUS_CAP)
    }

    private fun parseTokens(raw: String): List<String> =
        raw.split("、", ",", "，", " ", ";", "；")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun computePreferenceBonus(recipe: RecipeWithIngredients, profile: UserProfile): Double {
        var bonus = 0.0
        val preferredCuisines = parseTokens(profile.preferredCuisines)
        if (preferredCuisines.isNotEmpty() && preferredCuisines.any { recipe.recipe.cuisine.contains(it, ignoreCase = true) }) {
            bonus += 60.0
        }
        val flavorTokens = parseTokens(profile.flavorPreferences)
        if (flavorTokens.isNotEmpty()) {
            val text = "${recipe.recipe.name} ${recipe.recipe.flavorTag} ${recipe.recipe.tip}"
            if (flavorTokens.any { text.contains(it, ignoreCase = true) }) {
                bonus += 70.0
            }
        }
        return bonus
    }

    private fun computeSpecialNeedBonus(recipe: RecipeWithIngredients, specialNeeds: List<String>): Double {
        if (specialNeeds.isEmpty()) return 0.0
        val text = "${recipe.recipe.name} ${recipe.recipe.flavorTag} ${recipe.recipe.tip} ${recipe.recipe.cuisine}"
        var bonus = 0.0
        for (need in specialNeeds) {
            when {
                need.contains("控糖") && (text.contains("控糖") || text.contains("低升糖") || text.contains("轻食") || text.contains("低脂") || recipe.recipe.dishRole == "VEG") -> bonus += 65.0
                need.contains("老人") && (recipe.recipe.spiceLevel == 0 && (text.contains("软") || text.contains("粥") || text.contains("蒸") || text.contains("炖") || text.contains("清淡") || recipe.recipe.dishRole == "SOUP")) -> bonus += 75.0
                need.contains("儿童") && (recipe.recipe.spiceLevel == 0 && (text.contains("儿童") || text.contains("补钙") || text.contains("虾") || text.contains("蛋") || text.contains("排骨"))) -> bonus += 75.0
                need.contains("孕妇") && (recipe.recipe.spiceLevel <= 1 && (text.contains("高蛋白") || text.contains("叶酸") || text.contains("鱼") || text.contains("牛") || text.contains("菠菜") || text.contains("虾"))) -> bonus += 70.0
                need.contains("增肌") && (recipe.estimatedTotalProtein >= 22.0 || text.contains("增肌") || text.contains("高蛋白")) -> bonus += 70.0
                need.contains("胃肠") && (recipe.recipe.spiceLevel == 0 && (text.contains("养胃") || text.contains("粥") || text.contains("清淡") || text.contains("炖") || recipe.recipe.dishRole == "SOUP")) -> bonus += 75.0
            }
        }
        return bonus
    }

    /**
     * 核心候选筛选：
     * - 第一层硬约束：忌口（avoidTokens）与辣度上限（maxSpiceLevel），过滤为空时直接返回 null
     * - 第二层软约束：高钠控制、防重复、热量接近、节气、临期库存、食物结构（深色蔬菜/全谷物/豆坚果/周鱼类）、偏好
     */
    internal fun pickBestRecipe(
        candidates: List<RecipeWithIngredients>,
        targetCalories: Double,
        maxSpiceLevel: Int,
        avoidIds: Set<Long>,
        avoidHighSodium: Boolean,
        solarTerm: SolarTermInfo,
        specialNeeds: List<String>,
        profile: UserProfile,
        pantryMap: Map<Long, PantryStock> = emptyMap(),
        referenceEpochDay: Long = 0L,
        selectedGroups: Set<FoodGroup> = emptySet(),
        recentFishDays: Int = 0
    ): RecipeWithIngredients? {
        if (candidates.isEmpty()) return null
        val avoidTokens = parseTokens(profile.avoidIngredients)
        val spiceAllowed = filterHardConstraints(candidates, avoidTokens, maxSpiceLevel)
        if (spiceAllowed.isEmpty()) return null

        val sodiumPreferred = if (avoidHighSodium) {
            spiceAllowed.filter { !it.recipe.isCuredOrHighSodium }.ifEmpty { spiceAllowed }
        } else {
            spiceAllowed
        }
        val freshPool = sodiumPreferred.filter { it.recipe.id !in avoidIds }.ifEmpty { sodiumPreferred }

        return freshPool.minByOrNull { recipe ->
            val calDiff = abs(recipe.estimatedTotalCalories - targetCalories)
            val highProteinBonus = recipe.estimatedTotalProtein * 2.5
            val seasonalBonus = if (
                SolarTermHelper.matchesRecipe(
                    solarTerm,
                    recipe.recipe.solarTermTags,
                    recipe.recipe.name,
                    recipe.recipe.flavorTag,
                    recipe.recipe.tip
                )
            ) SEASONAL_BONUS else 0.0
            val pantryExpiryBonus = computePantryExpiryBonus(recipe, pantryMap, referenceEpochDay)
            val foodGroupBonus = computeFoodGroupBonus(recipe, selectedGroups, recentFishDays)
            val needBonus = computeSpecialNeedBonus(recipe, specialNeeds)
            val prefBonus = computePreferenceBonus(recipe, profile)
            calDiff - highProteinBonus - seasonalBonus - pantryExpiryBonus - foodGroupBonus - needBonus - prefBonus +
                random.nextDouble(0.0, RANDOM_JITTER_MAX)
        }
    }

    /** 比对搭配应有槽位与实际生成结果，返回留空的槽位键 */
    private object MissingSlotHelper {
        fun missing(baseMeal: String, combo: MealComboPreset, produced: List<MealPlanItemEntity>): List<String> {
            val present = produced.map { it.mealType }.toSet()
            return MealSlotRules.expectedSlots(baseMeal, combo).filterNot { it in present }
        }
    }

    companion object {
        // 节气权重必须明显大于随机扰动上限
        private const val SEASONAL_BONUS = 100.0
        private const val RANDOM_JITTER_MAX = 40.0

        // 未过期库存的消耗激励（按距过期天数分级）
        private const val PANTRY_URGENT_BONUS = 45.0 // 0~1 天临期
        private const val PANTRY_SOON_BONUS = 30.0   // 2~3 天临期
        private const val PANTRY_WEEK_BONUS = 12.0   // 4~7 天内
        private const val PANTRY_STOCK_BONUS = 4.0   // 7 天以上常备
        private const val PANTRY_BONUS_CAP = 120.0

        // V1.2 食物结构软约束激励（依据 DG 2022 每日/每周目标）
        private const val DARK_VEG_BONUS = 25.0
        private const val WHOLE_GRAIN_BONUS = 20.0
        private const val SOY_NUTS_BONUS = 18.0
        private const val WEEKLY_FISH_BONUS = 30.0
    }
}
