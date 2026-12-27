package com.xiangmeal.planner.testutil

import com.xiangmeal.planner.data.local.dao.FamilyMemberDao
import com.xiangmeal.planner.data.local.dao.IngredientDao
import com.xiangmeal.planner.data.local.dao.MealPlanDao
import com.xiangmeal.planner.data.local.dao.PantryLotDao
import com.xiangmeal.planner.data.local.dao.PantryLotWithIngredient
import com.xiangmeal.planner.data.local.dao.RecipeDao
import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import com.xiangmeal.planner.data.local.dao.RecipeIngredientDetail
import com.xiangmeal.planner.data.local.dao.RecipeWithIngredients
import com.xiangmeal.planner.data.local.dao.ShoppingDao
import com.xiangmeal.planner.data.local.dao.ShoppingItemWithIngredient
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.MealPlanEntity
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.domain.PantryLotRules
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.ShoppingItemEntity
import kotlinx.coroutines.flow.emptyFlow

/*
 * 内存版 DAO：只实现领域逻辑用到的查询语义，Flow 方法返回 emptyFlow()。
 * 每个Fake暴露可变列表与 writeCount，用来断言「锁定时 0 次写入」。
 * 真实 SQL 语义（外键、LIKE、事务回滚）由 androidTest 用真库验证。
 */

private fun <T> MutableList<T>.replaceWhere(predicate: (T) -> Boolean, item: T) {
    removeAll(filter(predicate).toSet())
    add(item)
}

class FakeMealPlanDao : MealPlanDao {
    val plans = mutableListOf<MealPlanEntity>()
    val items = mutableListOf<MealPlanItemEntity>()
    var writeCount = 0
        private set

    override suspend fun insertPlanIgnore(plan: MealPlanEntity): Long {
        if (plans.any { it.dateEpochDay == plan.dateEpochDay }) return -1L
        writeCount++
        plans.add(plan)
        return plan.dateEpochDay
    }

    override suspend fun upsertItems(items: List<MealPlanItemEntity>) {
        writeCount += items.size
        items.forEach { new ->
            this.items.replaceWhere({ it.dateEpochDay == new.dateEpochDay && it.mealType == new.mealType }, new)
        }
    }

    override suspend fun getPlan(dateEpochDay: Long): MealPlanEntity? = plans.firstOrNull { it.dateEpochDay == dateEpochDay }

    override suspend fun getPlanItems(dateEpochDay: Long): List<MealPlanItemEntity> =
        items.filter { it.dateEpochDay == dateEpochDay }

    override suspend fun getPlanItemsInRange(startDay: Long, endDay: Long): List<MealPlanItemEntity> =
        items.filter { it.dateEpochDay in startDay..endDay }

    override suspend fun updateLockState(dateEpochDay: Long, locked: Boolean, confirmedAt: Long?) {
        writeCount++
        plans.replaceAll { if (it.dateEpochDay == dateEpochDay) it.copy(isLocked = locked, confirmedAtMillis = confirmedAt) else it }
    }

    override suspend fun updateServingsForDate(dateEpochDay: Long, servings: Double) {
        writeCount++
        items.replaceAll { if (it.dateEpochDay == dateEpochDay) it.copy(servings = servings) else it }
    }

    override suspend fun deleteItemsByDate(dateEpochDay: Long) {
        writeCount++
        items.removeAll { it.dateEpochDay == dateEpochDay }
    }

    // 真库语义是 mealType LIKE :prefix；这里按前缀匹配模拟
    override suspend fun deleteItemsByPrefix(dateEpochDay: Long, prefix: String) {
        writeCount++
        val prefixText = prefix.removeSuffix("%")
        items.removeAll { it.dateEpochDay == dateEpochDay && it.mealType.startsWith(prefixText) }
    }

    override suspend fun deleteItem(dateEpochDay: Long, mealType: String) {
        writeCount++
        items.removeAll { it.dateEpochDay == dateEpochDay && it.mealType == mealType }
    }

    // P0 备份恢复新增
    override suspend fun getAllPlans(): List<MealPlanEntity> = plans.sortedBy { it.dateEpochDay }
    override suspend fun getAllItems(): List<MealPlanItemEntity> =
        items.sortedWith(compareBy({ it.dateEpochDay }, { it.mealType }))

    override suspend fun insertPlans(plans: List<MealPlanEntity>) {
        writeCount += plans.size
        this.plans.addAll(plans)
    }

    override suspend fun deleteAllItems() {
        writeCount++
        items.clear()
    }

    override suspend fun deleteAllPlans() {
        writeCount++
        plans.clear()
    }

    override fun observePlan(dateEpochDay: Long) = emptyFlow<MealPlanEntity?>()
    override fun observePlanItems(dateEpochDay: Long) = emptyFlow<List<MealPlanItemEntity>>()
}

class FakeRecipeDao(initial: List<RecipeWithIngredients> = emptyList()) : RecipeDao {
    val library = initial.toMutableList()

    override suspend fun getAllRecipesWithIngredients(): List<RecipeWithIngredients> = library.toList()

    override suspend fun getAllIds(): List<Long> = library.map { it.recipe.id }
    override suspend fun getMaxId(): Long? = library.maxOfOrNull { it.recipe.id }

    override suspend fun insertRecipe(recipe: RecipeEntity) {
        val existing = library.firstOrNull { it.recipe.id == recipe.id }
        library.replaceWhere({ it.recipe.id == recipe.id }, RecipeWithIngredients(recipe, existing?.ingredients ?: emptyList()))
    }

    override suspend fun insertRecipes(recipes: List<RecipeEntity>) = recipes.forEach { insertRecipe(it) }

    override suspend fun insertCrossRefs(refs: List<RecipeIngredientCrossRef>) {
        refs.forEach { ref ->
            val r = library.firstOrNull { it.recipe.id == ref.recipeId } ?: return@forEach
            val kept = r.ingredients.firstOrNull { it.ref.ingredientId == ref.ingredientId }?.ingredient
                ?: ingredient(ref.ingredientId, name = "食材${ref.ingredientId}")
            library.replaceWhere(
                { it.recipe.id == ref.recipeId },
                r.copy(ingredients = r.ingredients.filterNot { it.ref.ingredientId == ref.ingredientId } +
                    RecipeIngredientDetail(ref, kept))
            )
        }
    }

    override suspend fun insertRecipesMissing(recipes: List<RecipeEntity>) =
        recipes.filter { r -> library.none { it.recipe.id == r.id } }.forEach { insertRecipe(it) }

    override suspend fun insertCrossRefsMissing(refs: List<RecipeIngredientCrossRef>) {
        refs.forEach { ref ->
            val r = library.firstOrNull { it.recipe.id == ref.recipeId } ?: return@forEach
            if (r.ingredients.any { it.ref.ingredientId == ref.ingredientId }) return@forEach
            library.replaceWhere(
                { it.recipe.id == ref.recipeId },
                r.copy(ingredients = r.ingredients + RecipeIngredientDetail(ref, ingredient(ref.ingredientId, name = "食材${ref.ingredientId}")))
            )
        }
    }

    override suspend fun getRecipeName(id: Long): String? = library.firstOrNull { it.recipe.id == id }?.recipe?.name

    override suspend fun deleteRecipe(id: Long) {
        library.removeAll { it.recipe.id == id }
    }

    // P0 备份恢复新增
    override suspend fun getAllRecipes(): List<RecipeEntity> = library.map { it.recipe }.sortedBy { it.id }
    override suspend fun getAllCrossRefs(): List<RecipeIngredientCrossRef> =
        library.flatMap { r -> r.ingredients.map { it.ref } }
            .sortedWith(compareBy({ it.recipeId }, { it.ingredientId }))

    override suspend fun deleteCustomCrossRefs(threshold: Long) {
        library.replaceAll { r ->
            if (r.recipe.id >= threshold) r.copy(ingredients = emptyList()) else r
        }
    }

    override suspend fun deleteCustomRecipes(threshold: Long) {
        library.removeAll { it.recipe.id >= threshold }
    }

    override fun observeAllRecipesWithIngredients() = emptyFlow<List<RecipeWithIngredients>>()
}

/** 批次库存的假 DAO：[items] 直接可读写，id 由 insert 自动分配（手工 += 的批次 id 为 0） */
class FakePantryLotDao : PantryLotDao {
    val items = mutableListOf<PantryLotEntity>()
    var writeCount = 0
        private set
    private var nextId = 1L

    override suspend fun insert(lot: PantryLotEntity): Long {
        writeCount++
        val id = nextId++
        items += lot.copy(id = id)
        return id
    }

    // P0 备份恢复新增：保留原 id 批量写入
    override suspend fun insertAll(lots: List<PantryLotEntity>) {
        writeCount += lots.size
        items.addAll(lots)
        nextId = maxOf(nextId, (lots.maxOfOrNull { it.id } ?: 0L) + 1)
    }

    override suspend fun updateGrams(lotId: Long, grams: Double, updatedAtEpochDay: Long) {
        writeCount++
        items.replaceWhere({ it.id == lotId }, items.first { it.id == lotId }.copy(gramsAvailable = grams, updatedAtEpochDay = updatedAtEpochDay))
    }

    override suspend fun delete(lotId: Long) {
        writeCount++
        items.removeAll { it.id == lotId }
    }

    override suspend fun deleteByIds(lotIds: List<Long>) {
        writeCount++
        items.removeAll { it.id in lotIds }
    }

    override suspend fun deleteByIngredient(ingredientId: Long) {
        writeCount++
        items.removeAll { it.ingredientId == ingredientId }
    }

    // 与真库 SQL 一致：到期日早于 today 才删除，到期当天仍保留
    override suspend fun deleteExpired(todayEpochDay: Long): Int {
        val expired = items.filter { it.expireAtEpochDay < todayEpochDay }
        items.removeAll(expired)
        return expired.size
    }

    override suspend fun clearAll() {
        writeCount++
        items.clear()
    }

    override suspend fun consumeFefo(ingredientId: Long, grams: Double, todayEpochDay: Long): Double {
        val plan = PantryLotRules.planFefo(items, ingredientId, grams, todayEpochDay)
        plan.updatedLots.forEach { updated -> items.replaceWhere({ it.id == updated.id }, updated) }
        items.removeAll { it.id in plan.deletedLotIds }
        return plan.consumedGrams
    }

    override suspend fun getAll(): List<PantryLotEntity> = items.sortedWith(compareBy({ it.expireAtEpochDay }, { it.id }))
    override suspend fun getByIngredient(ingredientId: Long): List<PantryLotEntity> = getAll().filter { it.ingredientId == ingredientId }
    override fun observeAllWithIngredient() = emptyFlow<List<PantryLotWithIngredient>>()
}

class FakeShoppingDao : ShoppingDao {
    val items = mutableListOf<ShoppingItemEntity>()
    var writeCount = 0
        private set
    val calls = mutableListOf<String>()

    override suspend fun upsertAll(items: List<ShoppingItemEntity>) {
        writeCount++
        calls.add("upsertAll(${items.size})")
        items.forEach { new -> this.items.replaceWhere({ it.ingredientId == new.ingredientId }, new) }
    }

    override suspend fun clearAll() {
        writeCount++
        calls.add("clearAll")
        items.clear()
    }

    override suspend fun updatePurchased(ingredientId: Long, purchased: Boolean) {
        writeCount++
        items.replaceAll { if (it.ingredientId == ingredientId) it.copy(isPurchased = purchased) else it }
    }

    override suspend fun getPurchasedItems(): List<ShoppingItemEntity> = items.filter { it.isPurchased }

    override suspend fun deletePurchasedItems() {
        writeCount++
        items.removeAll { it.isPurchased }
    }

    // P0 备份恢复新增
    override suspend fun getAll(): List<ShoppingItemEntity> = items.sortedBy { it.ingredientId }

    override fun observeAllWithIngredient() = emptyFlow<List<ShoppingItemWithIngredient>>()
}

class FakeIngredientDao(initial: List<IngredientEntity> = emptyList()) : IngredientDao {
    val items = initial.toMutableList()

    override suspend fun insertAll(items: List<IngredientEntity>) = items.forEach { insert(it) }

    override suspend fun insert(item: IngredientEntity) {
        this.items.replaceWhere({ it.id == item.id }, item)
    }

    override suspend fun insertMissing(items: List<IngredientEntity>) {
        items.forEach { if (this.items.none { e -> e.id == it.id }) this.items.add(it) }
    }

    override suspend fun update(item: IngredientEntity) {
        this.items.replaceWhere({ it.id == item.id }, item)
    }

    override suspend fun getMaxId(): Long? = items.maxOfOrNull { it.id }
    override suspend fun getAll(): List<IngredientEntity> = items.sortedWith(compareBy({ it.category }, { it.name }))
    override suspend fun getById(id: Long): IngredientEntity? = items.firstOrNull { it.id == id }
    override suspend fun count(): Int = items.size
    override suspend fun getAllIds(): List<Long> = items.map { it.id }
    // P0 备份恢复新增
    override suspend fun deleteCustom(threshold: Long) {
        items.removeAll { it.id >= threshold }
    }

    override fun observeAll() = emptyFlow<List<IngredientEntity>>()
}

class FakeFamilyMemberDao(initial: List<FamilyMemberEntity> = emptyList()) : FamilyMemberDao {
    val members = initial.mapIndexed { i, m -> if (m.id == 0L) m.copy(id = i + 1L) else m }.toMutableList()

    // 与真库一致：id 为 0 时自增
    override suspend fun upsert(member: FamilyMemberEntity): Long {
        val id = if (member.id == 0L) (members.maxOfOrNull { it.id } ?: 0L) + 1 else member.id
        members.replaceWhere({ it.id == id }, member.copy(id = id))
        return id
    }

    override suspend fun delete(id: Long) {
        members.removeAll { it.id == id }
    }

    override suspend fun setActive(id: Long, active: Boolean) {
        members.replaceAll { if (it.id == id) it.copy(isActive = active) else it }
    }

    override suspend fun getAll(): List<FamilyMemberEntity> = members.sortedBy { it.id }
    override suspend fun getActive(): List<FamilyMemberEntity> = members.filter { it.isActive }.sortedBy { it.id }
    override suspend fun count(): Int = members.size
    // P0 备份恢复新增：保留原 id 批量写入 / 全量清空
    override suspend fun insertAll(members: List<FamilyMemberEntity>) {
        this.members.addAll(members)
    }

    override suspend fun deleteAll() {
        members.clear()
    }

    override fun observeAll() = emptyFlow<List<FamilyMemberEntity>>()
}
