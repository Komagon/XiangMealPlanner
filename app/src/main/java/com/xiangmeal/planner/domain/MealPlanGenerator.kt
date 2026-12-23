package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.dao.FamilyMemberDao
import com.xiangmeal.planner.data.local.dao.MealPlanDao
import com.xiangmeal.planner.data.local.dao.RecipeDao
import com.xiangmeal.planner.data.local.dao.RecipeWithIngredients
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.data.preferences.UserProfile
import java.time.LocalDate
import kotlin.math.abs
import kotlin.random.Random

data class PantryAdjustResult(
    val matchedIngredientCount: Int,
    val unmatchedIngredientIds: Set<Long>,
    val blockedByLock: Boolean = false
)

class MealPlanGenerator(
    private val recipeDao: RecipeDao,
    private val mealPlanDao: MealPlanDao,
    private val familyMemberDao: FamilyMemberDao,
    private val runInTransaction: suspend (suspend () -> Unit) -> Unit = { it() }
) {
    /**
     * 自动生成指定日期的三餐均衡食谱：
     * 1) 若当日已锁定且非强制，拒绝覆盖；若已有计划记录且非强制，不重复覆盖（避免因某餐无候选导致切 Tab 重排）
     * 2) 忌口与辣度上限作为硬约束：过滤后为空时留空而不静默回退到含过敏原/过辣菜品
     * 3) 使用 ensurePlanExists + deleteItemsByDate + 事务写入，避免 REPLACE 级联删除并保护锁定状态
     */
    suspend fun generateForDate(
        dateEpochDay: Long,
        fallbackProfile: UserProfile,
        forceRegenerate: Boolean = false
    ): Boolean {
        val existingPlan = mealPlanDao.getPlan(dateEpochDay)
        val existingItems = mealPlanDao.getPlanItems(dateEpochDay)
        if (existingPlan?.isLocked == true) return false
        if (!forceRegenerate && existingItems.isNotEmpty()) return true

        val allRecipes = recipeDao.getAllRecipesWithIngredients()
        if (allRecipes.isEmpty()) return false

        val solarTerm = SolarTermHelper.getSolarTerm(LocalDate.ofEpochDay(dateEpochDay))
        val members = familyMemberDao.getAll()
        val household = NutritionCalculator.calculateHouseholdTarget(members, fallbackProfile)
        val perPersonCalories = household.totalTarget.caloriesKcal / household.activeMemberCount.coerceAtLeast(1)

        val yesterdayRecipeIds = mealPlanDao.getPlanItems(dateEpochDay - 1).map { it.recipeId }.toSet()
        val recentCuredCount = mealPlanDao.getPlanItemsInRange(dateEpochDay - 3, dateEpochDay - 1)
            .count { item -> allRecipes.firstOrNull { it.recipe.id == item.recipeId }?.recipe?.isCuredOrHighSodium == true }
        val avoidHighSodium = household.anyLimitCuredMeat && recentCuredCount >= 1
        val servings = household.servingMultiplier

        val newItems = mutableListOf<MealPlanItemEntity>()

        // 早餐
        pickBestRecipe(
            candidates = allRecipes.filter { it.recipe.mealType == "BREAKFAST" },
            targetCalories = perPersonCalories * 0.25,
            maxSpiceLevel = household.effectiveSpiceLevel,
            avoidIds = yesterdayRecipeIds,
            avoidHighSodium = avoidHighSodium,
            solarTerm = solarTerm,
            specialNeeds = household.specialNeedSummary,
            profile = fallbackProfile
        )?.let {
            newItems.add(MealPlanItemEntity(dateEpochDay, "BREAKFAST", it.recipe.id, servings))
        }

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
            profile = fallbackProfile
        )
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
            profile = fallbackProfile
        )
        newItems.addAll(dinnerItems)

        runInTransaction {
            mealPlanDao.ensurePlanExists(dateEpochDay)
            mealPlanDao.deleteItemsByDate(dateEpochDay)
            if (newItems.isNotEmpty()) {
                mealPlanDao.upsertItems(newItems)
            }
        }
        return true
    }

    /**
     * 根据冰箱现有库存智能调整指定日期的食谱（锁定状态下拒绝修改）
     */
    suspend fun adjustPlanForPantry(
        dateEpochDay: Long,
        fallbackProfile: UserProfile,
        pantryIngredientIds: Set<Long>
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

        val newItems = mutableListOf<MealPlanItemEntity>()
        val usedRecipeIds = mutableSetOf<Long>()

        fun pickByPantry(candidates: List<RecipeWithIngredients>): RecipeWithIngredients? {
            if (candidates.isEmpty()) return null
            // 忌口与辣度上限为硬约束，不回退到不合规菜品
            val notAvoided = if (avoidTokens.isNotEmpty()) {
                candidates.filterNot { containsAvoidToken(it, avoidTokens) }
            } else candidates
            if (notAvoided.isEmpty()) return null

            val spiceOk = notAvoided.filter { it.recipe.spiceLevel <= household.effectiveSpiceLevel }
            if (spiceOk.isEmpty()) return null

            val fresh = spiceOk.filter { it.recipe.id !in usedRecipeIds }.ifEmpty { spiceOk }
            return fresh.maxByOrNull { recipe ->
                val hitCount = recipe.ingredients.count { it.ingredient.id in pantryIngredientIds }
                val ratio = if (recipe.ingredients.isNotEmpty()) hitCount.toDouble() / recipe.ingredients.size else 0.0
                val needBonus = computeSpecialNeedBonus(recipe, household.specialNeedSummary) * 0.05
                val prefBonus = computePreferenceBonus(recipe, fallbackProfile) * 0.04
                hitCount * 10.0 + ratio * 5.0 + needBonus + prefBonus + Random.nextDouble(0.0, 0.5)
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
    ): Boolean {
        if (mealPlanDao.getPlan(dateEpochDay)?.isLocked == true) return false
        val allRecipes = recipeDao.getAllRecipesWithIngredients()
        if (allRecipes.isEmpty()) return false

        val solarTerm = SolarTermHelper.getSolarTerm(LocalDate.ofEpochDay(dateEpochDay))
        val members = familyMemberDao.getAll()
        val household = NutritionCalculator.calculateHouseholdTarget(members, fallbackProfile)
        val perPersonCalories = household.totalTarget.caloriesKcal / household.activeMemberCount.coerceAtLeast(1)
        val otherMealPrefix = if (baseMeal == "LUNCH") "DINNER" else "LUNCH"
        val avoidIds = mealPlanDao.getPlanItems(dateEpochDay)
            .filter { it.mealType.startsWith(otherMealPrefix) }
            .map { it.recipeId }.toSet()

        val slotCount = combo.dishCount + if (combo.includeSoup) 1 else 0
        val ratio = if (baseMeal == "LUNCH") 0.40 else 0.35
        val items = buildComboSlots(
            baseMeal = baseMeal,
            combo = combo,
            allRecipes = allRecipes,
            targetCaloriesPerDish = perPersonCalories * ratio / slotCount.coerceAtLeast(1),
            maxSpiceLevel = household.effectiveSpiceLevel,
            avoidIds = avoidIds,
            avoidHighSodium = household.anyLimitCuredMeat,
            solarTerm = solarTerm,
            dateEpochDay = dateEpochDay,
            servings = household.servingMultiplier,
            specialNeeds = household.specialNeedSummary,
            profile = fallbackProfile
        )

        runInTransaction {
            mealPlanDao.ensurePlanExists(dateEpochDay)
            mealPlanDao.deleteItemsByPrefix(dateEpochDay, "$baseMeal%")
            if (items.isNotEmpty()) {
                mealPlanDao.upsertItems(items)
            }
        }
        return true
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
        profile: UserProfile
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
                profile = profile
            ) ?: pickBestRecipe(
                candidates = mealPool,
                targetCalories = targetCaloriesPerDish,
                maxSpiceLevel = maxSpiceLevel,
                avoidIds = used,
                avoidHighSodium = avoidHighSodium,
                solarTerm = solarTerm,
                specialNeeds = specialNeeds,
                profile = profile
            )
            chosen?.let {
                used.add(it.recipe.id)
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
                profile = profile
            )
            soup?.let {
                used.add(it.recipe.id)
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

        val candidates = when {
            slotKey == "BREAKFAST" -> all.filter { it.recipe.mealType == "BREAKFAST" && it.recipe.id != currentRecipeId }
            slotKey.endsWith("_SOUP") -> all.filter { it.recipe.dishRole == "SOUP" && it.recipe.id != currentRecipeId }
                .ifEmpty { all.filter { it.recipe.mealType != "BREAKFAST" && it.recipe.id != currentRecipeId } }
            else -> all.filter { it.recipe.mealType != "BREAKFAST" && it.recipe.id != currentRecipeId }
        }
        if (candidates.isEmpty()) return false

        val avoidTokens = parseTokens(fallbackProfile.avoidIngredients)
        val notAvoided = if (avoidTokens.isNotEmpty()) {
            candidates.filterNot { containsAvoidToken(it, avoidTokens) }
        } else candidates
        if (notAvoided.isEmpty()) return false

        val members = familyMemberDao.getAll()
        val household = NutritionCalculator.calculateHouseholdTarget(members, fallbackProfile)
        val filtered = notAvoided.filter { it.recipe.spiceLevel <= household.effectiveSpiceLevel }
        if (filtered.isEmpty()) return false

        val sodiumFiltered = if (household.anyLimitCuredMeat) {
            filtered.filter { !it.recipe.isCuredOrHighSodium }.ifEmpty { filtered }
        } else {
            filtered
        }
        val freshPool = sodiumFiltered.filter { it.recipe.id !in sameDayOtherIds }.ifEmpty { sodiumFiltered }
        val next = freshPool.random()
        runInTransaction {
            mealPlanDao.ensurePlanExists(dateEpochDay)
            mealPlanDao.upsertItems(
                listOf(MealPlanItemEntity(dateEpochDay, slotKey, next.recipe.id, household.servingMultiplier))
            )
        }
        return true
    }

    /**
     * 手动指定某个槽位的菜品（锁定状态下拒绝修改）
     */
    suspend fun selectSpecificMeal(
        dateEpochDay: Long,
        slotKey: String,
        recipeId: Long,
        fallbackProfile: UserProfile
    ): Boolean {
        if (mealPlanDao.getPlan(dateEpochDay)?.isLocked == true) return false
        val members = familyMemberDao.getAll()
        val household = NutritionCalculator.calculateHouseholdTarget(members, fallbackProfile)
        runInTransaction {
            mealPlanDao.ensurePlanExists(dateEpochDay)
            mealPlanDao.upsertItems(
                listOf(MealPlanItemEntity(dateEpochDay, slotKey, recipeId, household.servingMultiplier))
            )
        }
        return true
    }

    private fun parseTokens(raw: String): List<String> =
        raw.split("、", ",", "，", " ", ";", "；")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun containsAvoidToken(recipe: RecipeWithIngredients, avoidTokens: List<String>): Boolean {
        if (avoidTokens.isEmpty()) return false
        val nameText = recipe.recipe.name
        return avoidTokens.any { token ->
            nameText.contains(token, ignoreCase = true) ||
                recipe.ingredients.any { it.ingredient.name.contains(token, ignoreCase = true) }
        }
    }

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
                need.contains("增肌") && (recipe.totalProtein >= 22.0 || text.contains("增肌") || text.contains("高蛋白")) -> bonus += 70.0
                need.contains("胃肠") && (recipe.recipe.spiceLevel == 0 && (text.contains("养胃") || text.contains("粥") || text.contains("清淡") || text.contains("炖") || recipe.recipe.dishRole == "SOUP")) -> bonus += 75.0
            }
        }
        return bonus
    }

    /**
     * 核心候选筛选：
     * - 忌口（avoidTokens）与辣度上限（maxSpiceLevel）为硬约束，过滤为空时直接返回 null
     * - 高钠控制（avoidHighSodium）与防重复（avoidIds）为软约束，为空时允许回退
     */
    internal fun pickBestRecipe(
        candidates: List<RecipeWithIngredients>,
        targetCalories: Double,
        maxSpiceLevel: Int,
        avoidIds: Set<Long>,
        avoidHighSodium: Boolean,
        solarTerm: SolarTermInfo,
        specialNeeds: List<String>,
        profile: UserProfile
    ): RecipeWithIngredients? {
        if (candidates.isEmpty()) return null
        val avoidTokens = parseTokens(profile.avoidIngredients)
        val notAvoided = if (avoidTokens.isNotEmpty()) {
            candidates.filterNot { containsAvoidToken(it, avoidTokens) }
        } else candidates
        if (notAvoided.isEmpty()) return null

        val spiceAllowed = notAvoided.filter { it.recipe.spiceLevel <= maxSpiceLevel }
        if (spiceAllowed.isEmpty()) return null

        val sodiumPreferred = if (avoidHighSodium) {
            spiceAllowed.filter { !it.recipe.isCuredOrHighSodium }.ifEmpty { spiceAllowed }
        } else {
            spiceAllowed
        }
        val freshPool = sodiumPreferred.filter { it.recipe.id !in avoidIds }.ifEmpty { sodiumPreferred }

        return freshPool.minByOrNull { recipe ->
            val calDiff = abs(recipe.totalCalories - targetCalories)
            val highProteinBonus = recipe.totalProtein * 2.5
            val seasonalBonus = if (
                SolarTermHelper.matchesRecipe(
                    solarTerm,
                    recipe.recipe.solarTermTags,
                    recipe.recipe.name,
                    recipe.recipe.flavorTag,
                    recipe.recipe.tip
                )
            ) 80.0 else 0.0
            val needBonus = computeSpecialNeedBonus(recipe, specialNeeds)
            val prefBonus = computePreferenceBonus(recipe, profile)
            calDiff - highProteinBonus - seasonalBonus - needBonus - prefBonus + Random.nextDouble(0.0, 95.0)
        }
    }
}
