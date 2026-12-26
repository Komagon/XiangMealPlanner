package com.xiangmeal.planner.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xiangmeal.planner.data.local.AppDatabase
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import com.xiangmeal.planner.data.local.entity.ShoppingItemEntity
import com.xiangmeal.planner.domain.NutritionFillInput
import com.xiangmeal.planner.domain.NutritionFillRules
import com.xiangmeal.planner.domain.NutritionSourceTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * L3：补全营养是原地更新食材行，不能删行。
 * 旧实现用 REPLACE 写入，SQLite 会先删后插，触发菜谱用量、库存批次、采购项的外键级联删除，
 * 导致补全后食材从菜谱里消失、当日合计不包含新营养。
 */
@RunWith(AndroidJUnit4::class)
class NutritionFillUpdateTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = androidx.room.Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db.ingredientDao().insert(
            IngredientEntity(31L, "上海青", "蔬菜", "克", shelfLifeDays = 3, storageType = "冷藏")
        )
        db.recipeDao().insertRecipe(RecipeEntity(201L, "清炒上海青", "LUNCH", 0, false, "家常", 10, "", dishRole = "VEG"))
        db.recipeDao().insertCrossRefs(listOf(RecipeIngredientCrossRef(201L, 31L, 250.0)))
        db.pantryDao().insert(
            PantryLotEntity(ingredientId = 31L, gramsAvailable = 100.0, updatedAtEpochDay = 20000L, expireAtEpochDay = 20003L)
        )
        db.shoppingDao().upsertAll(
            listOf(ShoppingItemEntity(31L, requiredGrams = 250.0, availableGrams = 100.0, toBuyGrams = 150.0, priorityNote = ""))
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun input(tag: String = "") = NutritionFillInput(
        calories = "100", protein = "10", carbs = "10", fat = "10",
        fiber = "", sodiumMg = "", source = "中国食物成分表", reference = "第6版 第88页", sourceTag = tag
    )

    private suspend fun fill(tag: String = "") {
        val dao = db.ingredientDao()
        val entity = dao.getById(31L)!!
        val values = NutritionFillRules.validate(input(tag)).getOrThrow()
        val updated = NutritionFillRules.apply(entity, values, input(tag).source, input(tag).reference, 1234L, tag)
        dao.update(updated)
    }

    @Test
    fun fillingNutritionKeepsRecipeLinksPantryLotsAndShoppingItems() = runBlocking {
        assertTrue(db.recipeDao().getAllRecipesWithIngredients().single().hasUnknownNutrition)

        fill()

        val dao = db.ingredientDao()
        val ingredient = dao.getById(31L)!!
        assertEquals(IngredientEntity.NUTRITION_STATUS_VERIFIED, ingredient.nutritionVerificationStatus)
        assertEquals(100.0, ingredient.caloriesPer100g!!, 0.0)
        assertEquals("中国食物成分表", ingredient.nutritionSource)
        assertEquals("第6版 第88页", ingredient.nutritionReference)
        assertEquals(1234L, ingredient.nutritionUpdatedAt)
        // 不选标记 → 默认记「已核实」
        assertEquals(IngredientEntity.NUTRITION_TAG_VERIFIED_DEFAULT, ingredient.nutritionSourceTag)

        // 菜谱用量、库存批次、采购项都还在
        val recipe = db.recipeDao().getAllRecipesWithIngredients().single()
        assertEquals(1, recipe.ingredients.size)
        assertEquals(250.0, recipe.ingredients.single().ref.grams, 0.0)
        assertEquals(1, db.pantryDao().getAll().size)
        assertEquals(31L, db.shoppingDao().observeAllWithIngredient().first().single().shoppingItem.ingredientId)

        // 补全后的营养立即进入菜谱合计，不再标「含未知数据」
        assertFalse(recipe.hasUnknownNutrition)
        assertEquals(250.0, recipe.verifiedTotalCalories, 0.001)
        assertEquals(25.0, recipe.verifiedTotalProtein, 0.001)
    }

    @Test
    fun chosenSourceTagIsStoredAndDisplayed() = runBlocking {
        val option = NutritionSourceTags.OPTIONS.first()
        fill(tag = option)
        val ingredient = db.ingredientDao().getById(31L)!!
        assertEquals(option, ingredient.nutritionSourceTag)
        assertEquals(option, NutritionFillRules.displayTag(ingredient))
        assertEquals(1, db.recipeDao().getAllRecipesWithIngredients().single().ingredients.size)
    }

    @Test
    fun freeFormSourceTagIsRejected() = runBlocking {
        val entity = db.ingredientDao().getById(31L)!!
        assertTrue(NutritionFillRules.validate(input("手动录入")).isFailure)
        assertTrue(NutritionFillRules.validate(input("未核实")).isFailure)
        // 校验失败不写库，食材仍为未核实
        assertEquals(IngredientEntity.NUTRITION_STATUS_UNVERIFIED, db.ingredientDao().getById(31L)!!.nutritionVerificationStatus)
        assertEquals(entity, db.ingredientDao().getById(31L))
    }

    @Test
    fun unverifiedNutritionRemainsAvailableAsReferenceButIsExcludedFromVerifiedRecipeTotals() = runBlocking {
        val dao = db.ingredientDao()
        val existing = dao.getById(31L)!!
        dao.update(
            existing.copy(
                caloriesPer100g = 100.0,
                proteinPer100g = 10.0,
                carbsPer100g = 15.0,
                fatPer100g = 2.0,
                nutritionSource = IngredientEntity.NUTRITION_SOURCE_UNVERIFIED,
                nutritionReference = null,
                nutritionVerificationStatus = IngredientEntity.NUTRITION_STATUS_UNVERIFIED
            )
        )

        val recipe = db.recipeDao().getAllRecipesWithIngredients().single()

        assertTrue(recipe.hasUnverifiedReferenceNutrition)
        assertTrue(recipe.hasIncompleteNutrition)
        assertEquals(0.0, recipe.verifiedTotalCalories, 0.0)
        assertEquals(250.0, recipe.unverifiedReferenceCalories, 0.001)
        assertEquals(1, recipe.ingredients.size)
    }
}
