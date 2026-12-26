package com.xiangmeal.planner.data

import com.xiangmeal.planner.data.local.SeedDataLoader
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * L1：种子数据文件自身的完整性。SeedDataLoader.populateIfNeeded 依赖 Context 与 Room 数据库，
 * 这里直接校验它读取的 JSON，保证「首启播种 / 按 id 增量补种」的前提成立。
 */
class SeedDataTest {

    private val root: JSONObject by lazy {
        val candidates = listOf(File("src/main/assets/seed_data.json"), File("app/src/main/assets/seed_data.json"))
 val file = candidates.firstOrNull { it.exists() }
            ?: error("seed_data.json not found from ${File(".").absolutePath}")
        JSONObject(file.readText())
    }

    private val ingredients by lazy {
        val arr = root.getJSONArray("ingredients")
        (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    private val recipes by lazy {
        val arr = root.getJSONArray("recipes")
        (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    @Test
    fun `seed version comment matches the file size`() {
        // 注释：1 = 64 种食材 / 74 道菜谱；2 = 新增 80 道菜谱与 7 种食材
        assertEquals(SeedDataLoader.SEED_DATA_VERSION, 2)
        assertEquals(71, ingredients.size)
        assertEquals(154, recipes.size)
    }

    @Test
    fun `ingredient and recipe ids are unique and below the user-defined range`() {
        val ingredientIds = ingredients.map { it.getLong("id") }
        val recipeIds = recipes.map { it.getLong("id") }
        assertEquals(ingredientIds.size, ingredientIds.toSet().size)
        assertEquals(recipeIds.size, recipeIds.toSet().size)
        // 自建数据 id 从 1000 起，种子数据不得占用
        assertTrue(ingredientIds.all { it in 1 until 1000 })
        assertTrue(recipeIds.all { it in 1 until 1000 })
    }

    @Test
    fun `every recipe ingredient reference points to a seeded ingredient with positive grams`() {
        val known = ingredients.map { it.getLong("id") }.toSet()
        for (recipe in recipes) {
            val refs = recipe.getJSONArray("ingredients")
            assertTrue("recipe ${recipe.getLong("id")} has no ingredients", refs.length() > 0)
            for (j in 0 until refs.length()) {
                val ref = refs.getJSONObject(j)
                val ingredientId = ref.getLong("ingredientId")
                assertTrue("recipe ${recipe.getLong("id")} -> unknown ingredient $ingredientId", ingredientId in known)
                assertTrue("recipe ${recipe.getLong("id")} ingredient $ingredientId grams<=0", ref.getDouble("grams") > 0.0)
            }
        }
    }

    @Test
    fun `enums and ranges stay inside what the app expects`() {
        val mealTypes = setOf("BREAKFAST", "LUNCH", "DINNER")
        val roles = setOf("MAIN", "MEAT", "VEG", "SOUP")
        for (recipe in recipes) {
            val id = recipe.getLong("id")
            assertTrue("recipe $id mealType", recipe.getString("mealType") in mealTypes)
            assertTrue("recipe $id dishRole", recipe.optString("dishRole", "MAIN") in roles)
            assertTrue("recipe $id spiceLevel", recipe.getInt("spiceLevel") in 0..3)
            assertTrue("recipe $id cookMinutes", recipe.getInt("cookMinutes") > 0)
            assertTrue("recipe $id name", recipe.getString("name").isNotBlank())
        }
        for (ingredient in ingredients) {
            val id = ingredient.getLong("id")
            assertTrue("ingredient $id shelfLifeDays", ingredient.getInt("shelfLifeDays") > 0)
            assertTrue("ingredient $id storageType", ingredient.getString("storageType") in setOf("冷藏", "冷冻", "常温"))
            assertTrue("ingredient $id calories", ingredient.getDouble("caloriesPer100g") >= 0.0)
            assertTrue("ingredient $id unitLabel", ingredient.getString("unitLabel").isNotBlank())
        }
    }

    @Test
    fun `every meal type has enough dishes for the default combos`() {
        // 默认搭配：午餐一荤一素、晚餐一荤一素一汤，加上早餐
        val byType = recipes.groupBy { it.getString("mealType") }
        assertTrue(byType.getValue("BREAKFAST").size >= 3)
        assertTrue(byType.getValue("LUNCH").size >= 2)
        assertTrue(byType.getValue("DINNER").size >= 3)
        assertTrue(recipes.count { it.optString("dishRole") == "SOUP" } >= 1)
        assertTrue(recipes.count { it.optString("dishRole") == "MEAT" } >= 2)
        assertTrue(recipes.count { it.optString("dishRole") == "VEG" } >= 2)
    }

    @Test
    fun `staple rice ingredients used by ProcurementEngine are present`() {
        val names = ingredients.associate { it.getLong("id") to it.getString("name") }
        assertEquals("大米", names[1L])
        assertEquals("糙米", names[2L])
    }

    @Test
    fun `seed nutrition values are present and never carry a fabricated source`() {
        // 种子食材的六项营养值必须齐全（播种时按非空数值写入）；
        // 来源字段只有在同时给出可追溯引用时才允许标 VERIFIED，否则一律按「未核实」处理，不得编造出处。
        val unknown = IngredientEntity.NUTRITION_STATUS_UNVERIFIED
        ingredients.forEach { ing ->
            val keys = listOf("caloriesPer100g", "proteinPer100g", "carbsPer100g", "fatPer100g", "fiberPer100g", "sodiumMgPer100g")
            keys.forEach { k -> assertTrue("ingredient ${ing.getString("name")} missing $k", ing.has(k) && !ing.isNull(k)) }
            val source = ing.optString("nutritionSource", "")
            val reference = ing.optString("nutritionReference", "")
            val status = ing.optString("nutritionVerificationStatus", unknown)
            if (status != unknown) {
                assertTrue("verified ingredient ${ing.getString("name")} needs a reference", reference.isNotBlank() && source.isNotBlank())
            }
        }
        val loaderStatuses = ingredients.map {
            if (it.optString("nutritionVerificationStatus", "") == IngredientEntity.NUTRITION_STATUS_VERIFIED) "VERIFIED" else "UNVERIFIED"
        }
        assertTrue("default must be UNVERIFIED when the seed carries no source", loaderStatuses.all { it == unknown })
    }
}
