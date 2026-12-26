package com.xiangmeal.planner.ui

import com.xiangmeal.planner.domain.LotExpiryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 界面层文案：库存页与采购清单上的「今天到期」标注 */
class ExpiryLabelsTest {

    @Test
    fun `expiring today shows the badge instead of the generic days-left text`() {
        assertEquals(ExpiryLabels.EXPIRES_TODAY_BADGE, ExpiryLabels.lotLabel(LotExpiryStatus.EXPIRES_TODAY, 0))
        assertTrue(ExpiryLabels.isUrgent(LotExpiryStatus.EXPIRES_TODAY))
    }

    @Test
    fun `used-up or later lots keep the days-left text and are not urgent`() {
        assertEquals("约剩 1 天", ExpiryLabels.lotLabel(LotExpiryStatus.FRESH, 1))
        assertFalse(ExpiryLabels.isUrgent(LotExpiryStatus.FRESH))
    }

    @Test
    fun `expired lots keep the original expired text and are not marked as expiring today`() {
        assertEquals("已过期 2 天", ExpiryLabels.lotLabel(LotExpiryStatus.EXPIRED, -2))
        assertFalse(ExpiryLabels.isUrgent(LotExpiryStatus.EXPIRED))
    }

    @Test
    fun `the hint explains the offset rule so the user knows to use or buy`() {
        val hint = ExpiryLabels.EXPIRES_TODAY_HINT
        assertTrue(hint.contains("今天仍算可用"))
        assertTrue(hint.contains("明天起不能再抵扣"))
    }
}
