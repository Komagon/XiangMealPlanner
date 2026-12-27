package com.xiangmeal.planner.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.xiangmeal.planner.data.local.dao.FamilyMemberDao
import com.xiangmeal.planner.data.local.dao.IngredientDao
import com.xiangmeal.planner.data.local.dao.MealPlanDao
import com.xiangmeal.planner.data.local.dao.PantryLotDao
import com.xiangmeal.planner.data.local.dao.RecipeDao
import com.xiangmeal.planner.data.local.dao.ShoppingDao
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.MealPlanEntity
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import com.xiangmeal.planner.data.local.entity.ShoppingItemEntity

@Database(
    entities = [
        IngredientEntity::class,
        RecipeEntity::class,
        RecipeIngredientCrossRef::class,
        MealPlanEntity::class,
        MealPlanItemEntity::class,
        PantryLotEntity::class,
        ShoppingItemEntity::class,
        FamilyMemberEntity::class
    ],
    version = 10,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun ingredientDao(): IngredientDao
    abstract fun recipeDao(): RecipeDao
    abstract fun mealPlanDao(): MealPlanDao
    abstract fun pantryDao(): PantryLotDao
    abstract fun shoppingDao(): ShoppingDao
    abstract fun familyMemberDao(): FamilyMemberDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * v6 -> v7（阶段 B / P0-01、A-01、A-02）：
         * 1. ingredients 的六项营养列由 NOT NULL 改为可空（null = 营养未知，不再用 0 冒充）；
         * 2. 新增 nutritionSource / nutritionReference / nutritionVerificationStatus / nutritionUpdatedAt；
         * 3. family_members 新增 pregnancyStage（孕期阶段，旧数据默认空串）。
         * 做法：建新表 -> 整表复制旧行（已有数值原样保留）-> 删旧表 -> 改名。
         * 旧数据里的营养值查不到出处，统一写入「未核实」/ UNVERIFIED，不编造来源。
         * recipe_ingredients / pantry_items / shopping_items 三张引用表随后按原定义重建，使外键明确指向新表。
         * 迁移后 Room 会按 7.json 校验表结构；androidTest MigrationTest 负责实测数据完整。
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ingredients_new` (" +
                        "`id` INTEGER NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `unitLabel` TEXT NOT NULL, " +
                        "`caloriesPer100g` REAL, `proteinPer100g` REAL, `carbsPer100g` REAL, `fatPer100g` REAL, " +
                        "`fiberPer100g` REAL, `sodiumMgPer100g` REAL, " +
                        "`shelfLifeDays` INTEGER NOT NULL, `storageType` TEXT NOT NULL, " +
                        "`nutritionSource` TEXT NOT NULL, `nutritionReference` TEXT, " +
                        "`nutritionVerificationStatus` TEXT NOT NULL, `nutritionUpdatedAt` INTEGER, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "INSERT INTO `ingredients_new` (" +
                        "`id`, `name`, `category`, `unitLabel`, `caloriesPer100g`, `proteinPer100g`, `carbsPer100g`, " +
                        "`fatPer100g`, `fiberPer100g`, `sodiumMgPer100g`, `shelfLifeDays`, `storageType`, " +
                        "`nutritionSource`, `nutritionReference`, `nutritionVerificationStatus`, `nutritionUpdatedAt`) " +
                        "SELECT `id`, `name`, `category`, `unitLabel`, `caloriesPer100g`, `proteinPer100g`, `carbsPer100g`, " +
                        "`fatPer100g`, `fiberPer100g`, `sodiumMgPer100g`, `shelfLifeDays`, `storageType`, " +
                        "'未核实', NULL, 'UNVERIFIED', NULL FROM `ingredients`"
                )
                db.execSQL("DROP TABLE `ingredients`")
                db.execSQL("ALTER TABLE `ingredients_new` RENAME TO `ingredients`")

                // 引用 ingredients 的三张表按 6.json 的原始定义重建一遍，外键目标指向新 ingredients 表。
                // 不同 Android 版本对 RENAME 时是否同步改写其它表外键定义的行为不一致，显式重建可保证
                // Room 的 schema 校验在所有设备上都一致，且数据逐行原样复制。
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `_new_recipe_ingredients` (`recipeId` INTEGER NOT NULL, `ingredientId` INTEGER NOT NULL, " +
                        "`grams` REAL NOT NULL, PRIMARY KEY(`recipeId`, `ingredientId`), " +
                        // 外键书写顺序与实体注解相反：SQLite 的 PRAGMA foreign_key_list 逆序返回，这样 Room 校验时顺序才一致
                        "FOREIGN KEY(`ingredientId`) REFERENCES `ingredients`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                        "FOREIGN KEY(`recipeId`) REFERENCES `recipes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("INSERT INTO `_new_recipe_ingredients` SELECT `recipeId`, `ingredientId`, `grams` FROM `recipe_ingredients`")
                db.execSQL("DROP TABLE `recipe_ingredients`")
                db.execSQL("ALTER TABLE `_new_recipe_ingredients` RENAME TO `recipe_ingredients`")
                // 建表时 DROP 会连带删掉原索引，按 6.json 原样补回
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recipe_ingredients_ingredientId` ON `recipe_ingredients` (`ingredientId`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `_new_pantry_items` (`ingredientId` INTEGER NOT NULL, `gramsAvailable` REAL NOT NULL, " +
                        "`updatedAtEpochDay` INTEGER NOT NULL, `expireAtEpochDay` INTEGER NOT NULL, PRIMARY KEY(`ingredientId`), " +
                        "FOREIGN KEY(`ingredientId`) REFERENCES `ingredients`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("INSERT INTO `_new_pantry_items` SELECT `ingredientId`, `gramsAvailable`, `updatedAtEpochDay`, `expireAtEpochDay` FROM `pantry_items`")
                db.execSQL("DROP TABLE `pantry_items`")
                db.execSQL("ALTER TABLE `_new_pantry_items` RENAME TO `pantry_items`")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `_new_shopping_items` (`ingredientId` INTEGER NOT NULL, `requiredGrams` REAL NOT NULL, " +
                        "`availableGrams` REAL NOT NULL, `toBuyGrams` REAL NOT NULL, `priorityNote` TEXT NOT NULL, `isPurchased` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`ingredientId`), FOREIGN KEY(`ingredientId`) REFERENCES `ingredients`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("INSERT INTO `_new_shopping_items` SELECT `ingredientId`, `requiredGrams`, `availableGrams`, `toBuyGrams`, `priorityNote`, `isPurchased` FROM `shopping_items`")
                db.execSQL("DROP TABLE `shopping_items`")
                db.execSQL("ALTER TABLE `_new_shopping_items` RENAME TO `shopping_items`")

                // 家庭成员新增孕期阶段列；旧数据默认空串（不适用），不改动任何已有字段
                db.execSQL("ALTER TABLE `family_members` ADD COLUMN `pregnancyStage` TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * 数据库迁移注册表。每次升级只追加，不改写已发布版本的迁移；
         * 迁移必须在事务内完成且不得清空、重建用户数据（自建食材、菜谱、库存、采购记录）。
         */
        /**
         * v7 -> v8：库存从「一种食材一行」改为批次表 pantry_lots。
         * 旧行逐条迁为一条批次，数量、更新日、到期日原样保留（总量不变），然后删除旧表。
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pantry_lots` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`ingredientId` INTEGER NOT NULL, " +
                        "`gramsAvailable` REAL NOT NULL, " +
                        "`updatedAtEpochDay` INTEGER NOT NULL, " +
                        "`expireAtEpochDay` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`ingredientId`) REFERENCES `ingredients`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_pantry_lots_ingredientId` ON `pantry_lots` (`ingredientId`)")
                db.execSQL(
                    "INSERT INTO `pantry_lots` (`ingredientId`, `gramsAvailable`, `updatedAtEpochDay`, `expireAtEpochDay`) " +
                        "SELECT `ingredientId`, `gramsAvailable`, `updatedAtEpochDay`, `expireAtEpochDay` FROM `pantry_items`"
                )
                db.execSQL("DROP TABLE IF EXISTS `pantry_items`")
            }
        }

        /**
         * v8 -> v9（阶段 C）：ingredients 新增 nutritionSourceTag（补全营养时的来源标记）。
         * 只追加一列，旧数据一律空串（即默认的「已核实」），不改写、不重建任何已有数据。
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `ingredients` ADD COLUMN `nutritionSourceTag` TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * v9 -> v10（V1.2 第 1 阶段）：扩展 ingredients 营养数据模型至 26 项营养素与来源/基准字段。
         * - 全部新增营养素列均为可空 REAL，旧数据保持 NULL（严禁填 0 冒充未知）；
         * - sourceVersion / foodCode / verifiedBy 为可空 TEXT；
         * - ediblePortion 为可空 REAL；
         * - foodState 为 TEXT NOT NULL DEFAULT 'UNKNOWN'。
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val realNullableCols = listOf(
                    "saturatedFatPer100g",
                    "transFatPer100g",
                    "calciumMgPer100g",
                    "ironMgPer100g",
                    "potassiumMgPer100g",
                    "magnesiumMgPer100g",
                    "zincMgPer100g",
                    "phosphorusMgPer100g",
                    "iodineUgPer100g",
                    "seleniumUgPer100g",
                    "vitaminAUgRaePer100g",
                    "vitaminB1MgPer100g",
                    "vitaminB2MgPer100g",
                    "vitaminB6MgPer100g",
                    "vitaminB12UgPer100g",
                    "vitaminCMgPer100g",
                    "vitaminDUgPer100g",
                    "vitaminEMgPer100g",
                    "vitaminKUgPer100g",
                    "folateUgPer100g",
                    "ediblePortion"
                )
                realNullableCols.forEach { col ->
                    db.execSQL("ALTER TABLE `ingredients` ADD COLUMN `$col` REAL")
                }
                val textNullableCols = listOf(
                    "sourceVersion",
                    "foodCode",
                    "verifiedBy"
                )
                textNullableCols.forEach { col ->
                    db.execSQL("ALTER TABLE `ingredients` ADD COLUMN `$col` TEXT")
                }
                db.execSQL("ALTER TABLE `ingredients` ADD COLUMN `foodState` TEXT NOT NULL DEFAULT 'UNKNOWN'")
            }
        }

        // 注意：必须声明在所有 MIGRATION_* 之后，否则伴生对象初始化顺序会报「must be initialized」
        private val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10
        )

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "xiang_meal_planner.db"
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
