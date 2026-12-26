package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.dao.IngredientDao
import com.xiangmeal.planner.data.local.dao.MealPlanDao
import com.xiangmeal.planner.data.local.dao.PantryLotDao
import com.xiangmeal.planner.data.local.dao.RecipeDao
import com.xiangmeal.planner.data.local.dao.ShoppingDao
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.data.local.entity.ShoppingItemEntity
import java.time.LocalDate

object StapleRiceSpec {
    const val WHITE_RICE_ID = 1L // 大米
    const val BROWN_RICE_ID = 2L // 糙米

    // 每人每餐生米参考克重（约 70% 大米 + 30% 糙米）
    const val LUNCH_WHITE_PER_PERSON = 67.0
    const val LUNCH_BROWN_PER_PERSON = 28.0
    const val DINNER_WHITE_PER_PERSON = 52.0
    const val DINNER_BROWN_PER_PERSON = 23.0
}

class ProcurementEngine(
    private val mealPlanDao: MealPlanDao,
    private val recipeDao: RecipeDao,
    private val pantryDao: PantryLotDao,
    private val ingredientDao: IngredientDao,
    private val shoppingDao: ShoppingDao,
    private val runInTransaction: suspend (suspend () -> Unit) -> Unit = { it() },
    private val todayProvider: () -> Long = { LocalDate.now().toEpochDay() }
) {

    /**
     * 汇总 [startDay, endDay] 的食谱需求 + 按人数与控糖主食系数统一计算的主食（大米/糙米）。
     * 清单重算与「明天需补买」提示共用这一份需求口径。
     */
    private suspend fun requiredGramsByIngredient(
        startDay: Long,
        endDay: Long,
        stapleRiceRatio: Double
    ): MutableMap<Long, Double> {
        val planItems = mealPlanDao.getPlanItemsInRange(startDay, endDay)
        val recipeMap = recipeDao.getAllRecipesWithIngredients().associateBy { it.recipe.id }
        val requiredByIngredient = mutableMapOf<Long, Double>()
        for (item in planItems) {
            val recipe = recipeMap[item.recipeId] ?: continue
            val isLunchOrDinner = item.mealType.startsWith("LUNCH") || item.mealType.startsWith("DINNER")
            for (detail in recipe.ingredients) {
                val id = detail.ingredient.id
                // 午/晚餐大米和糙米由下方统一主食规则按人数核算一次，避免与含米菜谱（如蛋炒饭）双重累加
                if (isLunchOrDinner && (id == StapleRiceSpec.WHITE_RICE_ID || id == StapleRiceSpec.BROWN_RICE_ID)) {
                    continue
                }
                requiredByIngredient[id] = (requiredByIngredient[id] ?: 0.0) + detail.ref.grams * item.servings
            }
        }

        val normalizedRiceRatio = stapleRiceRatio.coerceIn(0.4, 1.5)
        // 中晚餐主食按「当天 × 餐次 × 就餐人数 × 主食系数」统一计算一次，绝不随菜数翻倍
        val byDay = planItems.groupBy { it.dateEpochDay }
        for ((_, dayItems) in byDay) {
            val lunchServings = dayItems.filter { it.mealType.startsWith("LUNCH") }
                .maxOfOrNull { it.servings } ?: 0.0
            if (lunchServings > 0.0) {
                val effectiveLunch = lunchServings * normalizedRiceRatio
                requiredByIngredient[StapleRiceSpec.WHITE_RICE_ID] =
                    (requiredByIngredient[StapleRiceSpec.WHITE_RICE_ID] ?: 0.0) + StapleRiceSpec.LUNCH_WHITE_PER_PERSON * effectiveLunch
                requiredByIngredient[StapleRiceSpec.BROWN_RICE_ID] =
                    (requiredByIngredient[StapleRiceSpec.BROWN_RICE_ID] ?: 0.0) + StapleRiceSpec.LUNCH_BROWN_PER_PERSON * effectiveLunch
            }

            val dinnerServings = dayItems.filter { it.mealType.startsWith("DINNER") }
                .maxOfOrNull { it.servings } ?: 0.0
            if (dinnerServings > 0.0) {
                val effectiveDinner = dinnerServings * normalizedRiceRatio
                requiredByIngredient[StapleRiceSpec.WHITE_RICE_ID] =
                    (requiredByIngredient[StapleRiceSpec.WHITE_RICE_ID] ?: 0.0) + StapleRiceSpec.DINNER_WHITE_PER_PERSON * effectiveDinner
                requiredByIngredient[StapleRiceSpec.BROWN_RICE_ID] =
                    (requiredByIngredient[StapleRiceSpec.BROWN_RICE_ID] ?: 0.0) + StapleRiceSpec.DINNER_BROWN_PER_PERSON * effectiveDinner
            }
        }

        return requiredByIngredient
    }

    /**
     * 汇总 [startDay, startDay + daysAhead - 1] 的食谱需求 + 按人数与控糖主食系数统一计算的主食（大米/糙米），
     * 同一食材在多道菜、多天的需求合并成一行，单位统一为克；需求量 = 菜谱克数 × 份数（份数随就餐人数变化）。
     *
     * 待采购量 = max(需求量 - 可用库存, 0)，再按保质期取整到 50/100 克。可用库存 = 该食材未过期批次之和（到期当天算可用，
     * 以 [todayEpochDay] 判断），已过期批次不抵扣，只在备注里提示。
     * 已勾选「已购买」但尚未入库的项目保持原样（标记保留、不计入待买数量），其抵扣规则待确认，本次不改。
     * 清单在事务内原子更新。
     */
    suspend fun rebuildShoppingList(
        startDay: Long,
        daysAhead: Int,
        stapleRiceRatio: Double = 1.0,
        todayEpochDay: Long = todayProvider()
    ): Int {
        val endDay = startDay + (daysAhead - 1).coerceAtLeast(0)
        val ingredientMap = ingredientDao.getAll().associateBy { it.id }
        // 批次按食材汇总：未过期批次才计入可用量，过期批次单独记数用于提示
        val pantryMap = PantryLotRules.aggregate(pantryDao.getAll(), todayEpochDay)
        val requiredByIngredient = requiredGramsByIngredient(startDay, endDay, stapleRiceRatio)
        val shoppingItems = mutableListOf<ShoppingItemEntity>()
        val previousPurchased = shoppingDao.getPurchasedItems().map { it.ingredientId }.toSet()

        for ((ingredientId, requiredGrams) in requiredByIngredient) {
            val ingredient = ingredientMap[ingredientId] ?: continue
            val pantryStock = pantryMap[ingredientId]
            val available = pantryStock?.gramsAvailable ?: 0.0
            val diff = requiredGrams - available
            if (diff <= 0.5) continue

            val suggestedBuy = TomorrowRestockRules.suggestedBuy(diff, ingredient.shelfLifeDays)

            val baseNote = when {
                ingredient.shelfLifeDays <= 3 -> "易腐鲜食·建议当天购买（保质约 ${ingredient.shelfLifeDays} 天）"
                ingredient.shelfLifeDays <= 7 -> "短保食材·可提前1-2天备好（${ingredient.storageType}）"
                else -> "耐放常备·可按周一次买足（${ingredient.storageType}）"
            }
            val expiredNote = if (pantryStock != null && pantryStock.expiredGrams > 0.0) {
                " · 库内 ${pantryStock.expiredGrams.toInt()}${ingredient.unitLabel} 已过期未抵扣"
            } else {
                ""
            }
            // 今天到期但还有剩余的库存：今天仍算可用，明天起不能再抵扣，提醒尽快用掉或补买
            val expiresTodayNote = if (pantryStock != null && pantryStock.expiresTodayGrams > 0.0) {
                " · 库内 ${pantryStock.expiresTodayGrams.toInt()}${ingredient.unitLabel}今天到期，今天仍可抵扣，明天起不能抵扣，请尽快用掉或补买"
            } else {
                ""
            }

            shoppingItems.add(
                ShoppingItemEntity(
                    ingredientId = ingredientId,
                    requiredGrams = requiredGrams,
                    availableGrams = available,
                    toBuyGrams = suggestedBuy,
                    priorityNote = baseNote + expiredNote + expiresTodayNote,
                    isPurchased = ingredientId in previousPurchased
                )
            )
        }

        runInTransaction {
            shoppingDao.clearAll()
            if (shoppingItems.isNotEmpty()) {
                shoppingDao.upsertAll(shoppingItems)
            }
        }
        return shoppingItems.count { !it.isPurchased }
    }

    /**
     * 「明天需补买」提示行：今天到期、当天仍算可用，但不足以覆盖明天及以后菜单需求的食材。
     * 缺口 = 明天起的需求 - 明天起仍可用的库存（= 未过期库存 - 今天到期的部分）。
     * 只读提示，不写入 shopping_items，不影响已购标记与入库逻辑。
     */
    suspend fun computeTomorrowRestockHints(
        startDay: Long,
        daysAhead: Int,
        stapleRiceRatio: Double = 1.0,
        todayEpochDay: Long = todayProvider()
    ): List<TomorrowRestockHint> {
        val endDay = startDay + (daysAhead - 1).coerceAtLeast(0)
        val fromDay = maxOf(startDay, todayEpochDay + 1)
        if (fromDay > endDay) return emptyList()
        val requiredFromTomorrow = requiredGramsByIngredient(fromDay, endDay, stapleRiceRatio)
        val pantryMap = PantryLotRules.aggregate(pantryDao.getAll(), todayEpochDay)
        val ingredientMap = ingredientDao.getAll().associateBy { it.id }
        return TomorrowRestockRules.compute(requiredFromTomorrow, pantryMap, ingredientMap)
    }

    /**
     * 将已勾选“已购买”的清单项在事务内原子入库：每项作为一条新批次（到期日 = 今天 + 保质期），已有批次不变。
     */
    suspend fun movePurchasedToPantry(): Int {
        var movedCount = 0
        runInTransaction {
            val purchased = shoppingDao.getPurchasedItems()
            if (purchased.isEmpty()) return@runInTransaction

            val today = todayProvider()
            val ingredientMap = ingredientDao.getAll().associateBy { it.id }

            for (item in purchased) {
                val ingredient = ingredientMap[item.ingredientId] ?: continue
                // 已购买食材入库为一条新批次：不改旧批次的数量和到期日，过期批次留在原处等用户清理
                pantryDao.insert(
                    PantryLotEntity(
                        ingredientId = item.ingredientId,
                        gramsAvailable = item.toBuyGrams,
                        updatedAtEpochDay = today,
                        expireAtEpochDay = today + ingredient.shelfLifeDays
                    )
                )
            }
            shoppingDao.deletePurchasedItems()
            movedCount = purchased.size
        }
        return movedCount
    }
}
