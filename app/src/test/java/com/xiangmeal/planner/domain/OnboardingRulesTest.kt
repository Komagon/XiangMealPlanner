package com.xiangmeal.planner.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首启引导状态机与标记位判定：首启出现、跳过/完成后不再出现、老用户升级不出现 */
class OnboardingRulesTest {

    @Test
    fun `fresh install without members shows onboarding`() {
        assertTrue(OnboardingRules.shouldShow(completed = null, memberCount = 0))
        assertEquals(
            OnboardingVisibility.SHOW,
            OnboardingRules.visibility(completed = null, memberCount = 0)
        )
    }

    @Test
    fun `existing user upgrading with members never sees onboarding`() {
        assertFalse(OnboardingRules.shouldShow(completed = null, memberCount = 1))
        assertFalse(OnboardingRules.shouldShow(completed = null, memberCount = 4))
        assertEquals(
            OnboardingVisibility.HIDDEN,
            OnboardingRules.visibility(completed = null, memberCount = 2)
        )
    }

    @Test
    fun `skipped or completed onboarding never shows again`() {
        // 跳过与完成都写 true；即使之后成员被删空也不再打扰
        assertFalse(OnboardingRules.shouldShow(completed = true, memberCount = 0))
        assertFalse(OnboardingRules.shouldShow(completed = true, memberCount = 3))
    }

    @Test
    fun `started but unfinished onboarding resumes even after member created`() {
        assertTrue(OnboardingRules.shouldShow(completed = false, memberCount = 0))
        assertTrue(OnboardingRules.shouldShow(completed = false, memberCount = 1))
    }

    @Test
    fun `only upgrading existing users get sealed as completed`() {
        assertTrue(OnboardingRules.shouldSealAsCompleted(completed = null, memberCount = 1))
        assertFalse(OnboardingRules.shouldSealAsCompleted(completed = null, memberCount = 0))
        assertFalse(OnboardingRules.shouldSealAsCompleted(completed = false, memberCount = 1))
        assertFalse(OnboardingRules.shouldSealAsCompleted(completed = true, memberCount = 1))
    }

    @Test
    fun `member step requires at least one member to advance`() {
        assertFalse(OnboardingRules.canAdvance(OnboardingStep.MEMBER, memberCount = 0))
        assertTrue(OnboardingRules.canAdvance(OnboardingStep.MEMBER, memberCount = 1))
        assertEquals(
            OnboardingStep.MEMBER,
            OnboardingRules.nextStep(OnboardingStep.MEMBER, memberCount = 0)
        )
        assertEquals(
            OnboardingStep.PANTRY,
            OnboardingRules.nextStep(OnboardingStep.MEMBER, memberCount = 1)
        )
    }

    @Test
    fun `pantry step is skippable and first meal is terminal`() {
        assertTrue(OnboardingRules.canAdvance(OnboardingStep.PANTRY, memberCount = 0))
        assertEquals(
            OnboardingStep.FIRST_MEAL,
            OnboardingRules.nextStep(OnboardingStep.PANTRY, memberCount = 0)
        )
        assertEquals(
            OnboardingStep.FIRST_MEAL,
            OnboardingRules.nextStep(OnboardingStep.FIRST_MEAL, memberCount = 1)
        )
    }

    @Test
    fun `previous step walks back and stops at member step`() {
        assertEquals(
            OnboardingStep.PANTRY,
            OnboardingRules.previousStep(OnboardingStep.FIRST_MEAL)
        )
        assertEquals(
            OnboardingStep.MEMBER,
            OnboardingRules.previousStep(OnboardingStep.PANTRY)
        )
        assertEquals(
            OnboardingStep.MEMBER,
            OnboardingRules.previousStep(OnboardingStep.MEMBER)
        )
    }

    @Test
    fun `three steps in order with distinct titles`() {
        assertEquals(
            listOf("建家庭成员", "录入库存", "生成第一餐"),
            OnboardingStep.entries.map { it.title }
        )
    }
}
