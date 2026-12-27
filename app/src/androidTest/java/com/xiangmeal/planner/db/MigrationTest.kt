package com.xiangmeal.planner.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xiangmeal.planner.data.local.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        helper.runMigrationsAndValidate("migration-empty.db", 8, true, AppDatabase.MIGRATION_7_8).close()
        helper.runMigrationsAndValidate("migration-empty.db", 9, true, AppDatabase.MIGRATION_8_9).close()
        helper.runMigrationsAndValidate("migration-empty.db", 10, true, AppDatabase.MIGRATION_9_10).close()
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

    /** v6 建库写入旧数据，逐级迁移 v6 → v7 → v8：每一级都校验结构，库存每一行都变成一条批次且数值不变 */
    @Test
    fun migrate6To7To8StepByStepKeepsEveryPantryRowAsALot() {
        helper.createDatabase("migration-6-7-8.db", 6).apply {
            seedV6UserDatabase(this)
            close()
        }
        helper.runMigrationsAndValidate("migration-6-7-8.db", 7, true, AppDatabase.MIGRATION_6_7).close()
        val db = helper.runMigrationsAndValidate("migration-6-7-8.db", 8, true, AppDatabase.MIGRATION_7_8)

        // 旧表每一行对应一条批次：食材、数量、更新日、到期日原样保留，自增 id 从 1 开始
        assertEquals(
            listOf("1|1|500|19990|20100", "2|1000|80|19990|20010"),
            rows(db, "SELECT id, ingredientId, gramsAvailable, updatedAtEpochDay, expireAtEpochDay FROM pantry_lots ORDER BY id")
        )
        assertEquals("500", rows(db, "SELECT SUM(gramsAvailable) FROM pantry_lots WHERE ingredientId = 1").single())
        // 旧表已删除，其它表的数据不受影响
        assertEquals(listOf<String>(), rows(db, "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'pantry_items'"))
        assertEquals(listOf("20000|DINNER|1000|2"), rows(db, "SELECT * FROM meal_plan_items"))
        assertEquals(listOf("1|300|500|0||0", "1000|40|0|40|优先|1"), rows(db, "SELECT * FROM shopping_items ORDER BY ingredientId"))
        assertEquals(listOf("1|我|常规均衡|1|"), rows(db, "SELECT id, name, specialNeed, isActive, pregnancyStage FROM family_members"))
        // 结构：列名/类型/非空（runMigrationsAndValidate 已对照导出的 8.json 校验过整表结构），索引存在
        assertEquals(
            listOf("id|INTEGER|1", "ingredientId|INTEGER|0", "gramsAvailable|REAL|0", "updatedAtEpochDay|INTEGER|0", "expireAtEpochDay|INTEGER|0"),
            rows(db, "PRAGMA table_info(pantry_lots)").map { c -> c.split("|").let { "${it[1]}|${it[2]}|${it[5]}" } }
        )
        assertTrue(db.query("SELECT 1 FROM sqlite_master WHERE type = 'index' AND name = 'index_pantry_lots_ingredientId'").use { it.moveToFirst() })
        // 外键级联：删除食材时连同它的批次一起删除
        db.execSQL("PRAGMA foreign_keys = ON")
        db.execSQL("DELETE FROM ingredients WHERE id = 1000")
        assertEquals(listOf("1|1|500|19990|20100"), rows(db, "SELECT id, ingredientId, gramsAvailable, updatedAtEpochDay, expireAtEpochDay FROM pantry_lots"))
        // v8 允许同一食材多条批次，互不覆盖，总量相加
        db.execSQL("INSERT INTO pantry_lots (ingredientId, gramsAvailable, updatedAtEpochDay, expireAtEpochDay) VALUES (1, 200.0, 20000, 20005)")
        assertEquals(listOf("500|20100", "200|20005"), rows(db, "SELECT gramsAvailable, expireAtEpochDay FROM pantry_lots WHERE ingredientId = 1 ORDER BY id"))
        assertEquals("700", rows(db, "SELECT SUM(gramsAvailable) FROM pantry_lots WHERE ingredientId = 1").single())
        db.close()
    }

    /** v8 -> v9：只追加来源标记列，旧行一律空串（默认的「已核实」），已有数据原样保留 */
    @Test
    fun migrate8To9AddsTheSourceTagColumnAndKeepsRows() {
        helper.createDatabase("migration-8-9.db", 8).apply {
            execSQL("INSERT INTO ingredients VALUES (1, '大米', '粮油干货', '克', 346.0, 7.4, 77.9, 0.8, 0.7, 4.0, 180, '常温', '中国食物成分表（第6版）', '第6版 第一册 表1-1', 'VERIFIED', 123)")
            execSQL("INSERT INTO ingredients VALUES (2, '芹菜', '蔬菜', '克', 20.0, 1.2, 3.0, 0.2, 1.0, 80.0, 5, '冷藏', '未核实', NULL, 'UNVERIFIED', NULL)")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-8-9.db", 9, true, AppDatabase.MIGRATION_8_9)
        assertEquals(
            listOf(
                "1|中国食物成分表（第6版）|第6版 第一册 表1-1|VERIFIED|123|",
                "2|未核实|null|UNVERIFIED|null|"
            ),
            rows(db, "SELECT id, nutritionSource, nutritionReference, nutritionVerificationStatus, nutritionUpdatedAt, nutritionSourceTag FROM ingredients ORDER BY id")
        )
        db.close()
    }

    /** 直接从 7.json 建库（v7 老用户）迁到 v8 */
    @Test
    fun migrate7To8KeepsEachRowAndTotals() {
        helper.createDatabase("migration-7-8.db", 7).apply {
            execSQL("INSERT INTO ingredients VALUES (1, '大米', '粮油干货', '克', 346.0, 7.4, 77.9, 0.8, 0.7, 4.0, 180, '常温', '未核实', NULL, 'UNVERIFIED', NULL)")
            execSQL("INSERT INTO ingredients VALUES (2, '芹菜', '蔬菜', '克', 20.0, 1.2, 3.0, 0.2, 1.0, 80.0, 5, '冷藏', '未核实', NULL, 'UNVERIFIED', NULL)")
            execSQL("INSERT INTO pantry_items VALUES (1, 500.0, 19990, 20100)")
            execSQL("INSERT INTO pantry_items VALUES (2, 150.0, 20000, 20005)")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-7-8.db", 8, true, AppDatabase.MIGRATION_7_8)
        assertEquals(listOf("1|500|19990|20100", "2|150|20000|20005"), rows(db, "SELECT ingredientId, gramsAvailable, updatedAtEpochDay, expireAtEpochDay FROM pantry_lots ORDER BY id"))
        db.close()
    }

    /** v9 -> v10：新增 20 项营养素列、可食部与溯源字段一律为 NULL，foodState 默认 UNKNOWN，原有行数据原样保留 */
    @Test
    fun migrate9To10AddsExtendedNutrientsAsNullAndKeepsExistingRows() {
        helper.createDatabase("migration-9-10.db", 9).apply {
            execSQL("INSERT INTO ingredients VALUES (1, '大米', '粮油干货', '克', 346.0, 7.4, 77.9, 0.8, 0.7, 4.0, 180, '常温', '中国食物成分表（第6版）', '第6版 第一册 表1-1', 'VERIFIED', 123, '中国食物成分表')")
            execSQL("INSERT INTO ingredients VALUES (2, '芹菜', '蔬菜', '克', 20.0, 1.2, 3.0, 0.2, 1.0, 80.0, 5, '冷藏', '未核实', NULL, 'UNVERIFIED', NULL, '')")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-9-10.db", 10, true, AppDatabase.MIGRATION_9_10)
        assertEquals(
            listOf(
                "1|大米|346|null|null|null|null|null|null|UNKNOWN|中国食物成分表",
                "2|芹菜|20|null|null|null|null|null|null|UNKNOWN|"
            ),
            rows(
                db,
                "SELECT id, name, caloriesPer100g, saturatedFatPer100g, calciumMgPer100g, vitaminCMgPer100g, " +
                    "ediblePortion, sourceVersion, verifiedBy, foodState, nutritionSourceTag FROM ingredients ORDER BY id"
            )
        )
        db.close()
    }
}
