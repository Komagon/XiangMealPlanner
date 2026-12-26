package com.xiangmeal.planner.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xiangmeal.planner.data.local.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * L3：Room schema 校验与迁移实测（需在模拟器上运行）。
 * 6.json 是导出 schema 的起点：先用它建 v6 库并写入旧形态数据，再执行迁移到当前版本，
 * 校验表结构（runMigrationsAndValidate 会比对 AppDatabase 的 schema）与用户数据完整性。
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
        // @Database 注解是 BINARY 保留策略，运行期反射拿不到；改用 helper 从 v6 空库迁移到当前版本并校验，
        // 版本号、identity hash 或表结构与 AppDatabase 不一致时这里会直接抛异常
        helper.createDatabase("migration-empty.db", 6).close()
        helper.runMigrationsAndValidate("migration-empty.db", 7, true, AppDatabase.MIGRATION_6_7).close()
    }

    /** 在 v6 库里写入「老用户数据」：种子食材 + 自建食材、菜谱与配方、库存、采购记录、家庭成员 */
    private fun seedV6UserDatabase(db: SupportSQLiteDatabase) {
        db.execSQL("INSERT INTO ingredients VALUES (1, '大米', '粮油干货', '克', 346.0, 7.4, 77.9, 0.8, 0.7, 4.0, 180, '常温')")
        db.execSQL("INSERT INTO ingredients VALUES (1000, '我家自制辣椒酱', '调味', '克', 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 30, '冷藏')")
        db.execSQL("INSERT INTO recipes VALUES (1, '青菜瘦肉米粉（少油）', 'BREAKFAST', 0, 0, '清鲜家常', 10, 'test', '湘菜', '四季', 'MAIN', 'steps')")
        db.execSQL("INSERT INTO recipes VALUES (1000, '我的私房菜', 'DINNER', 1, 0, '家常', 25, 'tip', '湘菜', '四季', 'MEAT', '1. do')")
        db.execSQL("INSERT INTO recipe_ingredients VALUES (1, 1, 50.0)")
        db.execSQL("INSERT INTO recipe_ingredients VALUES (1000, 1000, 20.0)")
        db.execSQL("INSERT INTO meal_plans VALUES (20000, 1, 123)")
        db.execSQL("INSERT INTO meal_plan_items VALUES (20000, 'DINNER', 1000, 2.0)")
        db.execSQL("INSERT INTO pantry_items VALUES (1, 500.0, 19990, 20100)")
        db.execSQL("INSERT INTO pantry_items VALUES (1000, 80.0, 19990, 20010)")
        db.execSQL("INSERT INTO shopping_items VALUES (1, 300.0, 500.0, 0.0, '', 0)")
        db.execSQL("INSERT INTO shopping_items VALUES (1000, 40.0, 0.0, 40.0, '优先', 1)")
        db.execSQL("INSERT INTO family_members (name, gender, age, heightCm, weightKg, activityLevel, fitnessGoal, maxSpiceLevel, limitCuredMeat, specialNeed, isActive) VALUES ('我', 'MALE', 28, 171.0, 67.0, 'LOW', 'MAINTAIN', 2, 1, '常规均衡', 1)")
    }

    private fun rows(db: SupportSQLiteDatabase, sql: String): List<String> {
        db.query(sql).use { cursor ->
            val out = mutableListOf<String>()
            while (cursor.moveToNext()) {
                out += (0 until cursor.columnCount).map { i -> if (cursor.isNull(i)) "null" else cursor.getString(i) }.joinToString("|")
            }
            return out
        }
    }

    @Test
    fun migrate6To7KeepsEveryUserRowAndMarksExistingNutritionUnverified() {
        helper.createDatabase("migration-6-7.db", 6).apply {
            seedV6UserDatabase(this)
            close()
        }

        val db = helper.runMigrationsAndValidate("migration-6-7.db", 7, true, AppDatabase.MIGRATION_6_7)

        // 食材：营养数值原样保留，来源如实标注「未核实」，引用与更新时间为空
        assertEquals(
            listOf(
                "1|大米|粮油干货|克|346|7.4|77.9|0.8|0.7|4|180|常温|未核实|null|UNVERIFIED|null",
                "1000|我家自制辣椒酱|调味|克|0|0|0|0|0|0|30|冷藏|未核实|null|UNVERIFIED|null"
            ),
            rows(db, "SELECT * FROM ingredients ORDER BY id")
        )
        // 迁移后新列允许写 null（营养未知）
        db.execSQL("INSERT INTO ingredients VALUES (1001, '网页导入的新食材', '蔬菜', '克', NULL, NULL, NULL, NULL, NULL, NULL, 5, '冷藏', '未核实', NULL, 'UNVERIFIED', NULL)")
        assertEquals("null", rows(db, "SELECT caloriesPer100g FROM ingredients WHERE id = 1001").single())

        // 菜谱、配方、计划、库存、采购、成员全部保留（外键引用随改名指向新表）
        assertEquals(listOf("1|青菜瘦肉米粉（少油）|BREAKFAST", "1000|我的私房菜|DINNER"), rows(db, "SELECT id, name, mealType FROM recipes ORDER BY id"))
        assertEquals(listOf("1|1|50", "1000|1000|20"), rows(db, "SELECT recipeId, ingredientId, grams FROM recipe_ingredients ORDER BY recipeId"))
        assertEquals(listOf("20000|1|123"), rows(db, "SELECT dateEpochDay, isLocked, confirmedAtMillis FROM meal_plans"))
        assertEquals(listOf("20000|DINNER|1000|2"), rows(db, "SELECT * FROM meal_plan_items"))
        assertEquals(listOf("1|500|19990|20100", "1000|80|19990|20010"), rows(db, "SELECT * FROM pantry_items ORDER BY ingredientId"))
        assertEquals(listOf("1|300|500|0||0", "1000|40|0|40|优先|1"), rows(db, "SELECT * FROM shopping_items ORDER BY ingredientId"))
        assertEquals(listOf("1|我|常规均衡|1|"), rows(db, "SELECT id, name, specialNeed, isActive, pregnancyStage FROM family_members"))

        // 删除食材仍级联清理其配方/库存/采购行（外键在新表上继续生效）。
        // MigrationTestHelper 返回的连接不经过 RoomDatabase.onOpen，外键开关默认关闭，这里显式打开后再验证级联
        db.execSQL("PRAGMA foreign_keys = ON")
        db.execSQL("DELETE FROM ingredients WHERE id = 1000")
        assertEquals(listOf("1|1|50"), rows(db, "SELECT recipeId, ingredientId, grams FROM recipe_ingredients"))
        assertEquals(listOf("1|500|19990|20100"), rows(db, "SELECT * FROM pantry_items"))
        db.close()
    }
}
