package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.dao.IngredientDao
import com.xiangmeal.planner.data.local.dao.MealPlanDao
import com.xiangmeal.planner.data.local.dao.PantryLotDao
import com.xiangmeal.planner.data.local.dao.RecipeDao
import com.xiangmeal.planner.data.local.dao.ShoppingDao
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.data.local.entity.ShoppingItemEntity
import java.time.LocalDate
import kotlin.math.ceil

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
     * 汇总 [startDay, startDay + daysAhead - 1] 的食谱需求 + 按人数与控糖主食系数统一计算的主食（大米/糙米），
     * 跳过已过期库存，在事务内原子更新采购决策清单。
     */
    suspend fun rebuildShoppingList(
        startDay: Long,
        daysAhead: Int,
        stapleRiceRatio: Double = 1.0,
        todayEpochDay: Long = todayProvider()
    ): Int {
        val endDay = startDay + (daysAhead - 1).coerceAtLeast(0)
        val planItems = mealPlanDao.getPlanItemsInRange(startDay, endDay)
        val recipeMap = recipeDao.getAllRecipesWithIngredients().associateBy { it.recipe.id }
        val ingredientMap = ingredientDao.getAll().associateBy { it.id }
        // 批次按食材汇总：未过期批次才计入可用量，过期批次单独记数用于提示
        val pantryMap = PantryLotRules.aggregate(pantryDao.getAll(), todayEpochDay)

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

        val shoppingItems = mutableListOf<ShoppingItemEntity>()
        val previousPurchased = shoppingDao.getPurchasedItems().map { it.ingredientId }.toSet()

        for ((ingredientId, requiredGrams) in requiredByIngredient) {
            val ingredient = ingredientMap[ingredientId] ?: continue
            val pantryStock = pantryMap[ingredientId]
            // 只有已过期批次时视为「有过期库存」；过期批次不参与抵扣，避免采购清单漏提醒
            val isExpired = pantryStock != null && pantryStock.gramsAvailable <= 0.0 && pantryStock.expiredGrams > 0.0
            val available = pantryStock?.gramsAvailable ?: 0.0
            val diff = requiredGrams - available
            if (diff <= 0.5) continue

            val suggestedBuy = if (ingredient.shelfLifeDays <= 7) {
                ceil(diff / 50.0) * 50.0
            } else {
                ceil(diff / 100.0) * 100.0
            }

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

            shoppingItems.add(
                ShoppingItemEntity(
                    ingredientId = ingredientId,
                    requiredGrams = requiredGrams,
                    availableGrams = available,
                    toBuyGrams = suggestedBuy,
                    priorityNote = baseNote + expiredNote,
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
     * 将已勾选“已购买”的清单项在事务内原子入库到冰箱/库存表，并更新保质期。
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
