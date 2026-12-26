package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.data.preferences.UserProfile

/**
 * 菜单槽位（mealType 列）的纯规则：期望槽位、追加菜品的落位、界面文案。
 * 只做字符串推导，不访问数据库，便于独立单测。
 */
object MealSlotRules {
    const val BREAKFAST = "BREAKFAST"

    /** 某一餐搭配应有的全部槽位键，顺序即界面顺序 */
    fun expectedSlots(baseMeal: String, combo: MealComboPreset): List<String> {
        val dishes = when (combo) {
            MealComboPreset.SINGLE -> listOf("${baseMeal}_1")
            MealComboPreset.MEAT_VEG -> listOf("${baseMeal}_1", "${baseMeal}_2")
            MealComboPreset.TWO_ONE_SOUP -> listOf("${baseMeal}_1", "${baseMeal}_2")
            MealComboPreset.THREE_ONE_SOUP -> listOf("${baseMeal}_1", "${baseMeal}_2", "${baseMeal}_3")
        }
        return if (combo.includeSoup) dishes + "${baseMeal}_SOUP" else dishes
    }

    /** 一整天应有的槽位：早餐 1 个 + 午餐搭配 + 晚餐搭配 */
    fun expectedSlotsForDay(profile: UserProfile): List<String> =
        listOf(BREAKFAST) + expectedSlots("LUNCH", profile.lunchCombo) + expectedSlots("DINNER", profile.dinnerCombo)

    /**
     * 把一道新菜加入现有菜单时应该落到哪个槽位，不覆盖任何已有菜品：
     * - 汤类：若有汤位则占用汤位（同一天只保留一道汤，调用方须提示被替换的汤）
     * - 其他：从 第1道 起找第一个空位；都满了就顺延追加一道（第4道、第5道……）
     * 早餐只有 1 个槽位，已有时由调用方决定是否替换。
     */
    fun resolveAppendSlot(existingSlotKeys: Collection<String>, mealType: String, dishRole: String): String {
        if (dishRole == "SOUP") {
            val meal = if (mealType == "DINNER") "DINNER" else "LUNCH"
            return "${meal}_SOUP"
        }
        if (mealType != "LUNCH" && mealType != "DINNER") return BREAKFAST
        var index = 1
        while ("${mealType}_$index" in existingSlotKeys) index++
        return "${mealType}_$index"
    }

    /** 槽位键的中文说明，用于状态提示 */
    fun slotLabel(slotKey: String): String {
        val (meal, suffix) = if (slotKey.contains("_")) {
            slotKey.substringBefore("_") to slotKey.substringAfter("_")
        } else {
            slotKey to ""
        }
        val mealLabel = when (meal) {
            BREAKFAST -> "早餐"
            "LUNCH" -> "午餐"
            "DINNER" -> "晚餐"
            else -> meal
        }
        return when {
            suffix.isEmpty() -> mealLabel
            suffix == "SOUP" -> "${mealLabel}汤"
            suffix.toIntOrNull() != null -> "${mealLabel}第${suffix}道"
            else -> mealLabel
        }
    }
}
