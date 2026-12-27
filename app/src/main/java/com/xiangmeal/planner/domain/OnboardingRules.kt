package com.xiangmeal.planner.domain

/** 首启引导的三个步骤：建家庭成员 → 录入库存（可跳过）→ 生成第一餐 */
enum class OnboardingStep(val title: String) {
    MEMBER("建家庭成员"),
    PANTRY("录入库存"),
    FIRST_MEAL("生成第一餐")
}

/** 引导是否展示；LOADING 表示标记位与成员数据尚未读出，此时不闪现引导也不进主页 */
enum class OnboardingVisibility { LOADING, SHOW, HIDDEN }

/**
 * 首启引导的纯判定逻辑（无 Android 依赖，可单元测试）。
 *
 * DataStore 标记位为三态：
 * - null：从未见过引导。此时再看成员数据——已有成员说明是老用户升级，不打扰；
 *   没有成员说明是全新安装，展示引导。
 * - false：引导已开始但未完成（中途杀进程后下次启动继续展示，即使已建了成员）。
 * - true：已完成或已跳过，永不再展示。
 */
object OnboardingRules {

    fun shouldShow(completed: Boolean?, memberCount: Int): Boolean = when (completed) {
        true -> false
        false -> true
        null -> memberCount <= 0
    }

    fun visibility(completed: Boolean?, memberCount: Int): OnboardingVisibility =
        if (shouldShow(completed, memberCount)) OnboardingVisibility.SHOW else OnboardingVisibility.HIDDEN

    /**
     * 老用户升级时把标记位一次性封存为已完成，避免之后成员被删空时引导突然冒出来。
     * 全新安装（无成员）不封存；已开始/已完成的也不重复写。
     */
    fun shouldSealAsCompleted(completed: Boolean?, memberCount: Int): Boolean =
        completed == null && memberCount > 0

    /** 第一步至少有 1 位成员才能进入下一步；库存与生成第一餐均可跳过，不设门槛 */
    fun canAdvance(step: OnboardingStep, memberCount: Int): Boolean = when (step) {
        OnboardingStep.MEMBER -> memberCount >= 1
        OnboardingStep.PANTRY -> true
        OnboardingStep.FIRST_MEAL -> true
    }

    /** 下一步；成员未建时停留在第一步，最后一步停留在原地（完成走标记位，不靠步进） */
    fun nextStep(step: OnboardingStep, memberCount: Int): OnboardingStep = when (step) {
        OnboardingStep.MEMBER ->
            if (canAdvance(step, memberCount)) OnboardingStep.PANTRY else OnboardingStep.MEMBER
        OnboardingStep.PANTRY -> OnboardingStep.FIRST_MEAL
        OnboardingStep.FIRST_MEAL -> OnboardingStep.FIRST_MEAL
    }

    fun previousStep(step: OnboardingStep): OnboardingStep = when (step) {
        OnboardingStep.MEMBER -> OnboardingStep.MEMBER
        OnboardingStep.PANTRY -> OnboardingStep.MEMBER
        OnboardingStep.FIRST_MEAL -> OnboardingStep.PANTRY
    }
}
