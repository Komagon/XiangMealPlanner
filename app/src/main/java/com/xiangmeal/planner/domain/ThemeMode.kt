package com.xiangmeal.planner.domain

/**
 * 外观模式（阶段 C 收尾）：默认跟随系统，也可在「我的 → 外观」手动指定浅色/深色。
 */
enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色");

    /** 根据系统当前是否深色，算出应用实际应使用的深色开关 */
    fun resolveDark(systemInDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemInDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        /** 存储值解析：空值、未知值一律回落到跟随系统，不崩溃也不锁死外观 */
        fun fromStored(value: String?): ThemeMode =
            entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}
