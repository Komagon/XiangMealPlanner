package com.xiangmeal.planner.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.MealPlanEntity
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.local.entity.PantryItemEntity
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import com.xiangmeal.planner.data.local.entity.ShoppingItemEntity
import kotlinx.coroutines.flow.Flow

data class RecipeIngredientDetail(
    @Embedded val ref: RecipeIngredientCrossRef,
    @Relation(
        parentColumn = "ingredientId",
        entityColumn = "id"
    )
    val ingredient: IngredientEntity
)

data class RecipeWithIngredients(
    @Embedded val recipe: RecipeEntity,
    @Relation(
        entity = RecipeIngredientCrossRef::class,
        parentColumn = "id",
        entityColumn = "recipeId"
    )
    val ingredients: List<RecipeIngredientDetail>
) {
    /**
     * 整道菜（配方克重合计）的已知营养合计。食材营养未知（null）的项不计入，
     * 因此只要 [hasUnknownNutrition] 为 true，这里的结果就是「已知部分的合计」，实际值只会更高，
     * 界面必须同时提示「含未知数据」，不得把它当成精确值。
     */
    val totalCalories: Double
        get() = sumKnown { it.caloriesPer100g }
    val totalProtein: Double
        get() = sumKnown { it.proteinPer100g }
    val totalCarbs: Double
        get() = sumKnown { it.carbsPer100g }
    val totalFat: Double
        get() = sumKnown { it.fatPer100g }
    val totalFiber: Double
        get() = sumKnown { it.fiberPer100g }
    val totalSodiumMg: Double
        get() = sumKnown { it.sodiumMgPer100g }

    /** 配方里是否有任一食材营养未知；有则所有营养合计都只是已知部分 */
    val hasUnknownNutrition: Boolean
        get() = ingredients.any { it.ingredient.caloriesPer100g == null }

    private fun sumKnown(per100g: (IngredientEntity) -> Double?): Double =
        ingredients.sumOf { detail -> (per100g(detail.ingredient) ?: 0.0) * detail.ref.grams / 100.0 }
}

data class PantryItemWithIngredient(
    @Embedded val pantryItem: PantryItemEntity,
    @Relation(
        parentColumn = "ingredientId",
        entityColumn = "id"
    )
    val ingredient: IngredientEntity
)

data class ShoppingItemWithIngredient(
    @Embedded val shoppingItem: ShoppingItemEntity,
    @Relation(
        parentColumn = "ingredientId",
        entityColumn = "id"
    )
    val ingredient: IngredientEntity
)

@Dao
interface IngredientDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<IngredientEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: IngredientEntity)

    @Query("SELECT MAX(id) FROM ingredients")
    suspend fun getMaxId(): Long?

    @Query("SELECT * FROM ingredients ORDER BY category, name")
    fun observeAll(): Flow<List<IngredientEntity>>

    @Query("SELECT * FROM ingredients ORDER BY category, name")
    suspend fun getAll(): List<IngredientEntity>

    @Query("SELECT * FROM ingredients WHERE id = :id")
    suspend fun getById(id: Long): IngredientEntity?

    @Query("SELECT COUNT(*) FROM ingredients")
    suspend fun count(): Int

    @Query("SELECT id FROM ingredients")
    suspend fun getAllIds(): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissing(items: List<IngredientEntity>)
}

@Dao
interface RecipeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecipes(recipes: List<RecipeEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecipe(recipe: RecipeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCrossRefs(refs: List<RecipeIngredientCrossRef>)

    @Query("SELECT id FROM recipes")
    suspend fun getAllIds(): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRecipesMissing(recipes: List<RecipeEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCrossRefsMissing(refs: List<RecipeIngredientCrossRef>)

    @Query("SELECT MAX(id) FROM recipes")
    suspend fun getMaxId(): Long?

    @Query("SELECT name FROM recipes WHERE id = :id")
    suspend fun getRecipeName(id: Long): String?

    @Query("DELETE FROM recipes WHERE id = :id")
    suspend fun deleteRecipe(id: Long)

    @Transaction
    @Query("SELECT * FROM recipes")
    suspend fun getAllRecipesWithIngredients(): List<RecipeWithIngredients>

    @Transaction
    @Query("SELECT * FROM recipes")
    fun observeAllRecipesWithIngredients(): Flow<List<RecipeWithIngredients>>
}

@Dao
interface MealPlanDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlanIgnore(plan: MealPlanEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<MealPlanItemEntity>)

    /**
     * 安全确保计划头存在，避免 INSERT OR REPLACE 触发外键 ON DELETE CASCADE 清空当日菜目并重置锁定状态。
     */
    @Transaction
    suspend fun ensurePlanExists(dateEpochDay: Long) {
        if (getPlan(dateEpochDay) == null) {
            insertPlanIgnore(MealPlanEntity(dateEpochDay = dateEpochDay, isLocked = false, confirmedAtMillis = null))
        }
    }

    @Query("SELECT * FROM meal_plans WHERE dateEpochDay = :dateEpochDay")
    fun observePlan(dateEpochDay: Long): Flow<MealPlanEntity?>

    @Query("SELECT * FROM meal_plans WHERE dateEpochDay = :dateEpochDay")
    suspend fun getPlan(dateEpochDay: Long): MealPlanEntity?

    @Query("SELECT * FROM meal_plan_items WHERE dateEpochDay = :dateEpochDay")
    fun observePlanItems(dateEpochDay: Long): Flow<List<MealPlanItemEntity>>

    @Query("SELECT * FROM meal_plan_items WHERE dateEpochDay = :dateEpochDay")
    suspend fun getPlanItems(dateEpochDay: Long): List<MealPlanItemEntity>

    @Query("SELECT * FROM meal_plan_items WHERE dateEpochDay BETWEEN :startDay AND :endDay")
    suspend fun getPlanItemsInRange(startDay: Long, endDay: Long): List<MealPlanItemEntity>

    @Query("UPDATE meal_plans SET isLocked = :locked, confirmedAtMillis = :confirmedAt WHERE dateEpochDay = :dateEpochDay")
    suspend fun updateLockState(dateEpochDay: Long, locked: Boolean, confirmedAt: Long?)

    @Query("UPDATE meal_plan_items SET servings = :servings WHERE dateEpochDay = :dateEpochDay")
    suspend fun updateServingsForDate(dateEpochDay: Long, servings: Double)

    @Query("DELETE FROM meal_plan_items WHERE dateEpochDay = :dateEpochDay")
    suspend fun deleteItemsByDate(dateEpochDay: Long)

    @Query("DELETE FROM meal_plan_items WHERE dateEpochDay = :dateEpochDay AND mealType LIKE :prefix")
    suspend fun deleteItemsByPrefix(dateEpochDay: Long, prefix: String)

    /** 删除某一餐段的一条菜目（用于找不到合规替代菜时把不合规的菜移出菜单） */
    @Query("DELETE FROM meal_plan_items WHERE dateEpochDay = :dateEpochDay AND mealType = :mealType")
    suspend fun deleteItem(dateEpochDay: Long, mealType: String)
}

@Dao
interface PantryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PantryItemEntity)

    @Query("DELETE FROM pantry_items WHERE ingredientId = :ingredientId")
    suspend fun delete(ingredientId: Long)

    @Query("DELETE FROM pantry_items WHERE ingredientId IN (:ingredientIds)")
    suspend fun deleteByIds(ingredientIds: List<Long>)

    @Query("DELETE FROM pantry_items WHERE expireAtEpochDay < :thresholdEpochDay")
    suspend fun deleteExpired(thresholdEpochDay: Long): Int

    @Query("DELETE FROM pantry_items")
    suspend fun clearAll()

    @Transaction
    @Query("SELECT * FROM pantry_items ORDER BY expireAtEpochDay ASC")
    fun observeAllWithIngredient(): Flow<List<PantryItemWithIngredient>>

    @Query("SELECT * FROM pantry_items")
    suspend fun getAll(): List<PantryItemEntity>
}

@Dao
interface ShoppingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ShoppingItemEntity>)

    @Query("DELETE FROM shopping_items")
    suspend fun clearAll()

    @Query("UPDATE shopping_items SET isPurchased = :purchased WHERE ingredientId = :ingredientId")
    suspend fun updatePurchased(ingredientId: Long, purchased: Boolean)

    @Transaction
    @Query("SELECT * FROM shopping_items ORDER BY isPurchased ASC, toBuyGrams DESC")
    fun observeAllWithIngredient(): Flow<List<ShoppingItemWithIngredient>>

    @Query("SELECT * FROM shopping_items WHERE isPurchased = 1")
    suspend fun getPurchasedItems(): List<ShoppingItemEntity>

    @Query("DELETE FROM shopping_items WHERE isPurchased = 1")
    suspend fun deletePurchasedItems()
}

@Dao
interface FamilyMemberDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(member: FamilyMemberEntity): Long

    @Query("DELETE FROM family_members WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE family_members SET isActive = :active WHERE id = :id")
    suspend fun setActive(id: Long, active: Boolean)

    @Query("SELECT * FROM family_members ORDER BY id ASC")
    fun observeAll(): Flow<List<FamilyMemberEntity>>

    @Query("SELECT * FROM family_members ORDER BY id ASC")
    suspend fun getAll(): List<FamilyMemberEntity>

    @Query("SELECT * FROM family_members WHERE isActive = 1 ORDER BY id ASC")
    suspend fun getActive(): List<FamilyMemberEntity>

    @Query("SELECT COUNT(*) FROM family_members")
    suspend fun count(): Int
}
