package com.xiangmeal.planner.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 外观模式：默认跟随系统，可手动指定浅色/深色 */
class ThemeModeTest {

    @Test
    fun `default mode follows the system in both directions`() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored(null))
        assertTrue(ThemeMode.SYSTEM.resolveDark(systemInDark = true))
        assertFalse(ThemeMode.SYSTEM.resolveDark(systemInDark = false))
    }

    @Test
    fun `manual light mode stays light even when the system is dark`() {
        assertFalse(ThemeMode.LIGHT.resolveDark(systemInDark = true))
        assertFalse(ThemeMode.LIGHT.resolveDark(systemInDark = false))
    }

    @Test
    fun `manual dark mode stays dark even when the system is light`() {
        assertTrue(ThemeMode.DARK.resolveDark(systemInDark = true))
        assertTrue(ThemeMode.DARK.resolveDark(systemInDark = false))
    }

    @Test
    fun `stored value round-trips and unknown values fall back to system`() {
        ThemeMode.entries.forEach { mode ->
            assertEquals(mode, ThemeMode.fromStored(mode.name))
        }
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored(""))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStored("UNKNOWN"))
    }

    @Test
    fun `three modes have distinct Chinese labels`() {
        assertEquals(listOf("跟随系统", "浅色", "深色"), ThemeMode.entries.map { it.label })
        assertEquals(3, ThemeMode.entries.size)
    }
}
