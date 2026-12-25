package com.xiangmeal.planner.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xiangmeal.planner.data.local.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * L3：Room schema 校验。仓库里只有 6.json（当前 schema 的起点，之前版本未导出），
 * 这里验证 6.json 能建库、与当前 AppDatabase 的结构一致，且打开时已有数据不丢。
 * 从 v7 起应把 Migration 对象加入测试并补真正的升级用例。
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    private companion object {
        const val TEST_DB = "migration-test.db"
    }

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun schemaV6CreatesDatabaseAndKeepsExistingRows() {
        helper.createDatabase(TEST_DB, 6).apply {
            execSQL("INSERT INTO meal_plans (dateEpochDay, isLocked, confirmedAtMillis) VALUES (20000, 1, NULL)")
            execSQL("INSERT INTO meal_plans (dateEpochDay, isLocked, confirmedAtMillis) VALUES (20001, 0, 1234567890)")
            close()
        }

        // 同版本重新打开：校验 identity hash 与表结构，并确认旧数据原样保留
        val db = helper.runMigrationsAndValidate(TEST_DB, 6, true)
        db.query("SELECT dateEpochDay, isLocked, confirmedAtMillis FROM meal_plans ORDER BY dateEpochDay").use { cursor ->
            val rows = mutableListOf<String>()
            while (cursor.moveToNext()) {
                rows += "${cursor.getLong(0)}:${cursor.getInt(1)}:${if (cursor.isNull(2)) "null" else cursor.getLong(2)}"
            }
            assertEquals(listOf("20000:1:null", "20001:0:1234567890"), rows)
        }
        db.close()
    }

    @Test
    fun currentVersionMatchesTheExportedSchema() {
        val annotation = AppDatabase::class.java.getAnnotation(androidx.room.Database::class.java)
        assertEquals(6, annotation?.version)
    }
}
