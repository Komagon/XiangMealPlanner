package com.xiangmeal.planner.ui

import com.xiangmeal.planner.domain.LotExpiryStatus
import com.xiangmeal.planner.domain.PantryLotRules

/**
 * 到期标注的界面文案。判定口径在 [PantryLotRules.expiryStatus]，这里只负责把状态变成用户看得懂的话。
 * 今天到期且还有剩余的食材今天仍算可用，明天起不能再抵扣，所以文案同时提醒「用掉或补买」。
 */
object ExpiryLabels {
    const val EXPIRES_TODAY_BADGE = "今天到期"
    const val EXPIRES_TODAY_HINT = "今天仍算可用，明天起不能再抵扣，请尽快用掉或补买"
    const val EXPIRES_TODAY_METRIC = "今天到期"

    fun lotLabel(status: LotExpiryStatus, daysLeft: Long): String = when (status) {
        LotExpiryStatus.EXPIRED -> "已过期 ${-daysLeft} 天"
        LotExpiryStatus.EXPIRES_TODAY -> EXPIRES_TODAY_BADGE
        LotExpiryStatus.FRESH -> "约剩 $daysLeft 天"
    }

    /** 只有今天到期才用最醒目的强调色；临期（3 天内）和已过期沿用原来的提醒色 */
    fun isUrgent(status: LotExpiryStatus): Boolean = status == LotExpiryStatus.EXPIRES_TODAY
}
