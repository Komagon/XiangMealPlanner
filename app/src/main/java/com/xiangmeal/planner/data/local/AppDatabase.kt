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
import com.xiangmeal.planner.data.local.dao.PantryDao
import com.xiangmeal.planner.data.local.dao.RecipeDao
import com.xiangmeal.planner.data.local.dao.ShoppingDao
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.MealPlanEntity
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.local.entity.PantryItemEntity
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
        PantryItemEntity::class,
        ShoppingItemEntity::class,
        FamilyMemberEntity::class
    ],
    version = 6,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun ingredientDao(): IngredientDao
    abstract fun recipeDao(): RecipeDao
    abstract fun mealPlanDao(): MealPlanDao
    abstract fun pantryDao(): PantryDao
    abstract fun shoppingDao(): ShoppingDao
    abstract fun familyMemberDao(): FamilyMemberDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * 数据库迁移注册表：后续版本升级（如 6 -> 7）请在此追加 Migration 对象，
         * 避免升级时触发 IllegalStateException 导致启动崩溃。
         */
        private val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            // 示例模板：
            // object : Migration(6, 7) {
            //     override fun migrate(db: SupportSQLiteDatabase) { }
            // }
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
