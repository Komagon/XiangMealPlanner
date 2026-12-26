package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.dao.PantryLotWithIngredient
import com.xiangmeal.planner.data.local.dao.ShoppingItemWithIngredient

/**
 * 首页「今日任务」的汇总数据。
 * 只把库存页和采购页已有的口径搬到首页展示，不新增业务规则：
 * - 临期：未过期且到期日在今天起 2 天内（含今天到期），与库存页一致；
 * - 今天到期：到期日等于今天且仍有剩余（[PantryLotRules.expiryStatus]）；
 * - 已过期：到期日早于今天；
 * - 采购任务：采购清单里尚未勾选已购的条目数（与底部采购角标一致）。
 */
data class HomeTaskSummary(
    val expiringSoonCount: Int,
    val expiresTodayCount: Int,
    val expiredCount: Int,
    val pendingShoppingCount: Int
) {
    val hasPantryAlert: Boolean
        get() = expiringSoonCount > 0 || expiredCount > 0

    val hasShoppingTask: Boolean
        get() = pendingShoppingCount > 0
}

object HomeSummaryRules {
    /** 与库存页一致：临期窗口 = 今天起 2 天内到期（含今天） */
    const val EXPIRING_SOON_WINDOW_DAYS = 2L

    fun summarize(
        pantryItems: List<PantryLotWithIngredient>,
        shoppingItems: List<ShoppingItemWithIngredient>,
        todayEpochDay: Long
    ): HomeTaskSummary = HomeTaskSummary(
        expiringSoonCount = pantryItems.count { item ->
            val expire = item.lot.expireAtEpochDay
            expire >= todayEpochDay && expire - todayEpochDay <= EXPIRING_SOON_WINDOW_DAYS
        },
        expiresTodayCount = pantryItems.count { item ->
            PantryLotRules.expiryStatus(item.lot, todayEpochDay) == LotExpiryStatus.EXPIRES_TODAY
        },
        expiredCount = pantryItems.count { item -> item.lot.expireAtEpochDay < todayEpochDay },
        pendingShoppingCount = shoppingItems.count { item -> !item.shoppingItem.isPurchased }
    )
}
