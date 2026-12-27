package com.xiangmeal.planner.data.local.dao

import com.xiangmeal.planner.domain.PantryLotRules

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.MealPlanEntity
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import com.xiangmeal.planner.data.local.entity.ShoppingItemEntity
import com.xiangmeal.planner.domain.IngredientAmount
import com.xiangmeal.planner.domain.NutritionSummaryRules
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
    private val nutritionSummary by lazy {
        NutritionSummaryRules.summarize(
            ingredients.map { IngredientAmount(it.ingredient, it.ref.grams) }
        )
    }

    val estimatedTotalCalories: Double
        get() = nutritionSummary.verified.calories + nutritionSummary.unverifiedReference.calories
    val estimatedTotalProtein: Double
        get() = nutritionSummary.verified.protein + nutritionSummary.unverifiedReference.protein

    val verifiedTotalCalories: Double get() = nutritionSummary.verified.calories
    val verifiedTotalProtein: Double get() = nutritionSummary.verified.protein
    val verifiedTotalCarbs: Double get() = nutritionSummary.verified.carbs
    val verifiedTotalFat: Double get() = nutritionSummary.verified.fat
    val verifiedTotalFiber: Double get() = nutritionSummary.verified.fiber
    val verifiedTotalSodiumMg: Double get() = nutritionSummary.verified.sodiumMg

    val unverifiedReferenceCalories: Double get() = nutritionSummary.unverifiedReference.calories
    val unverifiedReferenceProtein: Double get() = nutritionSummary.unverifiedReference.protein
    val unverifiedReferenceCarbs: Double get() = nutritionSummary.unverifiedReference.carbs
    val unverifiedReferenceFat: Double get() = nutritionSummary.unverifiedReference.fat
    val unverifiedReferenceFiber: Double get() = nutritionSummary.unverifiedReference.fiber
    val unverifiedReferenceSodiumMg: Double get() = nutritionSummary.unverifiedReference.sodiumMg

    val hasUnknownNutrition: Boolean get() = nutritionSummary.hasUnknownNutrition
    val hasUnverifiedReferenceNutrition: Boolean get() = nutritionSummary.hasUnverifiedReferenceNutrition
    val hasIncompleteNutrition: Boolean get() = nutritionSummary.hasIncompleteNutrition
    val unknownNutritionIngredients: List<IngredientEntity> get() = nutritionSummary.unknownIngredients
    val unverifiedReferenceIngredients: List<IngredientEntity>
        get() = nutritionSummary.unverifiedReferenceIngredients

    val nutritionQuality: com.xiangmeal.planner.domain.nutrition.RecipeNutritionQuality
        get() = com.xiangmeal.planner.domain.nutrition.RecipeNutritionCalculator.classifyQuality(
            summary = nutritionSummary,
            hasPositiveIngredients = ingredients.any { it.ref.grams.isFinite() && it.ref.grams > 0.0 }
        )

    fun calculateNutrition(
        yield: com.xiangmeal.planner.domain.nutrition.RecipeYield =
            com.xiangmeal.planner.domain.nutrition.RecipeYield(),
        extraSeasonings: List<IngredientAmount> = emptyList(),
        retentionFactors: List<com.xiangmeal.planner.domain.nutrition.CookingRetentionFactor> = emptyList()
    ): com.xiangmeal.planner.domain.nutrition.RecipeNutritionResult =
        com.xiangmeal.planner.domain.nutrition.RecipeNutritionCalculator.calculate(
            items = ingredients.map { IngredientAmount(it.ingredient, it.ref.grams) },
            yield = yield,
            extraSeasonings = extraSeasonings,
            retentionFactors = retentionFactors
        )
}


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

    /** 原位更新已有食材（不删行）：避免 REPLACE 的删除+插入触发菜谱用量/库存/采购项的外键级联删除 */
    @Update
    suspend fun update(item: IngredientEntity)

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

    /** 备份恢复：删除自建食材（id >= threshold），种子食材不动 */
    @Query("DELETE FROM ingredients WHERE id >= :threshold")
    suspend fun deleteCustom(threshold: Long)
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

    /** 备份导出：全部菜谱实体（调用方按 id 段筛自建） */
    @Query("SELECT * FROM recipes ORDER BY id ASC")
    suspend fun getAllRecipes(): List<RecipeEntity>

    /** 备份导出：全部菜谱-食材交叉引用（调用方按自建菜谱筛） */
    @Query("SELECT * FROM recipe_ingredients ORDER BY recipeId ASC, ingredientId ASC")
    suspend fun getAllCrossRefs(): List<RecipeIngredientCrossRef>

    /** 备份恢复：删除自建菜谱的交叉引用（种子菜谱引用不动） */
    @Query("DELETE FROM recipe_ingredients WHERE recipeId >= :threshold")
    suspend fun deleteCustomCrossRefs(threshold: Long)

    /** 备份恢复：删除自建菜谱（种子菜谱不动） */
    @Query("DELETE FROM recipes WHERE id >= :threshold")
    suspend fun deleteCustomRecipes(threshold: Long)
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

    /** 备份导出：全部菜单计划（含历史，全量） */
    @Query("SELECT * FROM meal_plans ORDER BY dateEpochDay ASC")
    suspend fun getAllPlans(): List<MealPlanEntity>

    /** 备份导出：全部菜单条目（含历史，全量） */
    @Query("SELECT * FROM meal_plan_items ORDER BY dateEpochDay ASC, mealType ASC")
    suspend fun getAllItems(): List<MealPlanItemEntity>

    /** 备份恢复：批量写入计划头（整包覆盖前已清空，冲突即报错回滚） */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPlans(plans: List<MealPlanEntity>)

    @Query("DELETE FROM meal_plan_items")
    suspend fun deleteAllItems()

    @Query("DELETE FROM meal_plans")
    suspend fun deleteAllPlans()
}

/** 一个库存批次及其食材信息（库存页按批次逐行展示） */
data class PantryLotWithIngredient(
    @Embedded val lot: PantryLotEntity,
    @Relation(parentColumn = "ingredientId", entityColumn = "id") val ingredient: IngredientEntity
)

@Dao
interface PantryLotDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(lot: PantryLotEntity): Long

    /** 备份恢复：批量写入库存批次（保留原 id，冲突即报错回滚） */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(lots: List<PantryLotEntity>)

    /** 修改某一批次的数量，到期日保持不变 */
    @Query("UPDATE pantry_lots SET gramsAvailable = :grams, updatedAtEpochDay = :updatedAtEpochDay WHERE id = :lotId")
    suspend fun updateGrams(lotId: Long, grams: Double, updatedAtEpochDay: Long)

    @Query("DELETE FROM pantry_lots WHERE id = :lotId")
    suspend fun delete(lotId: Long)

    @Query("DELETE FROM pantry_lots WHERE id IN (:lotIds)")
    suspend fun deleteByIds(lotIds: List<Long>)

    /** 删除某种食材的全部批次（AI 指令的删除/覆盖类操作使用） */
    @Query("DELETE FROM pantry_lots WHERE ingredientId = :ingredientId")
    suspend fun deleteByIngredient(ingredientId: Long)

    /** 统一口径：到期当天算可用，只删到期日早于 today 的批次 */
    @Query("DELETE FROM pantry_lots WHERE expireAtEpochDay < :todayEpochDay")
    suspend fun deleteExpired(todayEpochDay: Long): Int

    @Query("DELETE FROM pantry_lots")
    suspend fun clearAll()

    /** 临期排序：先到期的批次排在最前 */
    @Transaction
    @Query("SELECT * FROM pantry_lots ORDER BY expireAtEpochDay ASC, id ASC")
    fun observeAllWithIngredient(): Flow<List<PantryLotWithIngredient>>

    @Query("SELECT * FROM pantry_lots ORDER BY expireAtEpochDay ASC, id ASC")
    suspend fun getAll(): List<PantryLotEntity>

    @Query("SELECT * FROM pantry_lots WHERE ingredientId = :ingredientId ORDER BY expireAtEpochDay ASC, id ASC")
    suspend fun getByIngredient(ingredientId: Long): List<PantryLotEntity>

    /**
     * 按先到期先使用（FEFO）从某种食材的未过期批次里扣减数量，事务内完成。
     * 返回实际扣减量（库存不足时只扣到 0，不会出现负库存）。
     */
    @Transaction
    suspend fun consumeFefo(ingredientId: Long, grams: Double, todayEpochDay: Long): Double {
        val plan = PantryLotRules.planFefo(getByIngredient(ingredientId), ingredientId, grams, todayEpochDay)
        plan.updatedLots.forEach { updateGrams(it.id, it.gramsAvailable, todayEpochDay) }
        plan.deletedLotIds.forEach { delete(it) }
        return plan.consumedGrams
    }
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

    /** 备份导出：全部采购项 */
    @Query("SELECT * FROM shopping_items ORDER BY ingredientId ASC")
    suspend fun getAll(): List<ShoppingItemEntity>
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

    /** 备份恢复：批量写入成员（保留原 id，冲突即报错回滚） */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(members: List<FamilyMemberEntity>)

    @Query("DELETE FROM family_members")
    suspend fun deleteAll()
}
