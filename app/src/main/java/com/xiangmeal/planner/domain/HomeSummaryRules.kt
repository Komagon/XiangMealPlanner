package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.dao.PantryLotWithIngredient
import com.xiangmeal.planner.data.local.dao.ShoppingItemWithIngredient
import com.xiangmeal.planner.data.local.entity.PantryLotEntity

/**
 * 首页「今日任务」的汇总数据。
 * 统一口径（阶段 C 收尾：首页、库存页、采购页共用这里，不再各自判定）：
 * - 临期：未过期、仍有剩余，且到期日在今天起 2 天内（含今天到期），判定在 [PantryLotRules.expiryStatus]；
 * - 今天到期：到期日等于今天且仍有剩余（[PantryLotRules.expiryStatus] == EXPIRES_TODAY）；
 * - 已过期：到期日早于今天（[PantryLotRules.expiryStatus] == EXPIRED）；
 * - 待买项：采购清单里尚未勾选已购的条目数（首页、采购页指标、底部角标共用 [pendingShoppingCount]）；
 * - 明天需补买：采购页提示行的条数（同一份 [TomorrowRestockHint] 数据，首页与采购页一致）。
 */
data class HomeTaskSummary(
    val expiringSoonCount: Int,
    val expiresTodayCount: Int,
    val expiredCount: Int,
    val pendingShoppingCount: Int,
    val tomorrowRestockCount: Int = 0
) {
    val hasPantryAlert: Boolean
        get() = expiringSoonCount > 0 || expiredCount > 0

    val hasShoppingTask: Boolean
        get() = pendingShoppingCount > 0

    val hasTomorrowRestock: Boolean
        get() = tomorrowRestockCount > 0
}

object HomeSummaryRules {
    /** 与库存页一致：临期窗口 = 今天起 2 天内到期（含今天） */
    const val EXPIRING_SOON_WINDOW_DAYS = 2L

    /** 临期：未过期、仍有剩余，且 2 天内到期（含今天）。库存页行提醒与首页面板共用 */
    fun isExpiringSoon(lot: PantryLotEntity, todayEpochDay: Long): Boolean =
        PantryLotRules.isAvailable(lot, todayEpochDay) &&
            lot.expireAtEpochDay - todayEpochDay <= EXPIRING_SOON_WINDOW_DAYS

    /** 采购清单待买项数的唯一口径：首页面板、采购页指标、底部角标都调用这个函数 */
    fun pendingShoppingCount(shoppingItems: List<ShoppingItemWithIngredient>): Int =
        shoppingItems.count { item -> !item.shoppingItem.isPurchased }

    fun summarize(
        pantryItems: List<PantryLotWithIngredient>,
        shoppingItems: List<ShoppingItemWithIngredient>,
        todayEpochDay: Long,
        restockHints: List<TomorrowRestockHint> = emptyList()
    ): HomeTaskSummary = HomeTaskSummary(
        expiringSoonCount = pantryItems.count { item -> isExpiringSoon(item.lot, todayEpochDay) },
        expiresTodayCount = pantryItems.count { item ->
            PantryLotRules.expiryStatus(item.lot, todayEpochDay) == LotExpiryStatus.EXPIRES_TODAY
        },
        expiredCount = pantryItems.count { item ->
            PantryLotRules.expiryStatus(item.lot, todayEpochDay) == LotExpiryStatus.EXPIRED
        },
        pendingShoppingCount = pendingShoppingCount(shoppingItems),
        tomorrowRestockCount = restockHints.size
    )
}
