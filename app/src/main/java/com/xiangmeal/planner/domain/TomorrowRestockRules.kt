package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.IngredientEntity
import kotlin.math.ceil

/**
 * 「明天需补买」提示行：今天到期、当天仍算可用，但不足以覆盖明天及以后菜单需求的食材。
 *
 * 缺口 = 明天起的需求 - 明天起仍可用的库存（= 未过期库存 - 今天到期的部分）。
 * 提示行只是提示：不写入 shopping_items，不改变已购标记与入库逻辑。
 */
data class TomorrowRestockHint(
    val ingredientId: Long,
    /** 明天及以后的菜单需求（克） */
    val requiredFromTomorrowGrams: Double,
    /** 明天起仍可用的库存（克）：未过期批次之和减去今天到期的部分 */
    val availableFromTomorrowGrams: Double,
    /** 缺口（克） */
    val shortfallGrams: Double,
    /** 建议补买量（克），与采购清单同一套取整规则 */
    val suggestedBuyGrams: Double
)

object TomorrowRestockRules {
    /** 缺口不超过这个克数就不提示（与采购清单的口径一致） */
    const val MIN_SHORTFALL_GRAMS = 0.5

    /** 建议购买量：保质期 7 天以内取整到 50 克，否则取整到 100 克 */
    fun suggestedBuy(shortfallGrams: Double, shelfLifeDays: Int): Double =
        if (shelfLifeDays <= 7) {
            ceil(shortfallGrams / 50.0) * 50.0
        } else {
            ceil(shortfallGrams / 100.0) * 100.0
        }

    /**
     * @param requiredFromTomorrow 明天及以后的需求（按食材汇总）
     * @param pantry 按食材汇总的库存（今天到期当天算可用）
     * @param ingredients 食材字典，用来取保质期；查不到的不提示
     *
     * 只有「有今天到期的批次」的食材才可能出提示行：
     * 今天到期但明天没有需求 → 需求为 0，不会出提示；已过期的批次 → 不算今天到期，也不会出提示。
     */
    fun compute(
        requiredFromTomorrow: Map<Long, Double>,
        pantry: Map<Long, PantryStock>,
        ingredients: Map<Long, IngredientEntity>
    ): List<TomorrowRestockHint> {
        val hints = mutableListOf<TomorrowRestockHint>()
        for ((ingredientId, required) in requiredFromTomorrow) {
            val stock = pantry[ingredientId] ?: continue
            if (stock.expiresTodayGrams <= 0.0) continue
            val ingredient = ingredients[ingredientId] ?: continue
            val availableFromTomorrow = (stock.gramsAvailable - stock.expiresTodayGrams).coerceAtLeast(0.0)
            val shortfall = required - availableFromTomorrow
            if (shortfall <= MIN_SHORTFALL_GRAMS) continue
            hints += TomorrowRestockHint(
                ingredientId = ingredientId,
                requiredFromTomorrowGrams = required,
                availableFromTomorrowGrams = availableFromTomorrow,
                shortfallGrams = shortfall,
                suggestedBuyGrams = suggestedBuy(shortfall, ingredient.shelfLifeDays)
            )
        }
        return hints.sortedBy { it.ingredientId }
    }
}
