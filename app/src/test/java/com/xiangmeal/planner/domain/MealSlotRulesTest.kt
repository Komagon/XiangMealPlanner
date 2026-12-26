package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.testutil.profile
import org.junit.Assert.assertEquals
import org.junit.Test

/** 菜单槽位规则：期望槽位、追加落位、中文说明，期望值全部手工推导 */
class MealSlotRulesTest {

    @Test
    fun `expected slots per combo`() {
        assertEquals(listOf("LUNCH_1"), MealSlotRules.expectedSlots("LUNCH", MealComboPreset.SINGLE))
        assertEquals(listOf("LUNCH_1", "LUNCH_2"), MealSlotRules.expectedSlots("LUNCH", MealComboPreset.MEAT_VEG))
        assertEquals(listOf("DINNER_1", "DINNER_2", "DINNER_SOUP"), MealSlotRules.expectedSlots("DINNER", MealComboPreset.TWO_ONE_SOUP))
        assertEquals(listOf("DINNER_1", "DINNER_2", "DINNER_3", "DINNER_SOUP"), MealSlotRules.expectedSlots("DINNER", MealComboPreset.THREE_ONE_SOUP))
    }

    @Test
    fun `expected slots for the default profile`() {
        val expected = listOf("BREAKFAST", "LUNCH_1", "LUNCH_2", "DINNER_1", "DINNER_2", "DINNER_SOUP")
        assertEquals(expected, MealSlotRules.expectedSlotsForDay(profile()))
        assertEquals(
            listOf("BREAKFAST", "LUNCH_1", "DINNER_1", "DINNER_2", "DINNER_SOUP"),
            MealSlotRules.expectedSlotsForDay(profile(lunch = MealComboPreset.SINGLE))
        )
    }

    @Test
    fun `non-soup dish takes the first empty numbered slot without overwriting`() {
        val existing = setOf("LUNCH_1", "LUNCH_2", "DINNER_1", "DINNER_SOUP")
        assertEquals("LUNCH_3", MealSlotRules.resolveAppendSlot(existing, "LUNCH", "MEAT"))
        assertEquals("DINNER_2", MealSlotRules.resolveAppendSlot(existing, "DINNER", "VEG"))
        assertEquals("LUNCH_1", MealSlotRules.resolveAppendSlot(emptySet(), "LUNCH", "MEAT"))
    }

    @Test
    fun `soup always goes to the soup slot of its meal`() {
        assertEquals("DINNER_SOUP", MealSlotRules.resolveAppendSlot(setOf("DINNER_SOUP"), "DINNER", "SOUP"))
        assertEquals("LUNCH_SOUP", MealSlotRules.resolveAppendSlot(emptySet(), "LUNCH", "SOUP"))
    }

    @Test
    fun `breakfast dish maps to the single breakfast slot`() {
        assertEquals("BREAKFAST", MealSlotRules.resolveAppendSlot(setOf("BREAKFAST"), "BREAKFAST", "MAIN"))
    }

    @Test
    fun `slot labels`() {
        assertEquals("早餐", MealSlotRules.slotLabel("BREAKFAST"))
        assertEquals("午餐第2道", MealSlotRules.slotLabel("LUNCH_2"))
        assertEquals("晚餐汤", MealSlotRules.slotLabel("DINNER_SOUP"))
    }
}
