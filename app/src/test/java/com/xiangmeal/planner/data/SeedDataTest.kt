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
        // 注释：1 = 64 种食材 / 74 道菜谱；2 = 新增 80 道菜谱与 7 种食材；3 = 核实并回填种子食材营养参考值
        assertEquals(3, SeedDataLoader.SEED_DATA_VERSION)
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
        // 核心 4 项宏量（热量/蛋白/碳水/脂肪）必须齐全且非负；
        // 膳食纤维与钠在权威来源标注「—（未检测）」时允许为 null，不得用猜测值填充。
        // 标为 VERIFIED 的条目必须同时带有权威来源与可追溯出处，不得含 AI/猜/估。
        val unknown = IngredientEntity.NUTRITION_STATUS_UNVERIFIED
        val verified = IngredientEntity.NUTRITION_STATUS_VERIFIED
        val requiredKeys = listOf("caloriesPer100g", "proteinPer100g", "carbsPer100g", "fatPer100g")
        val optionalKeys = listOf("fiberPer100g", "sodiumMgPer100g")
        val forbiddenWords = listOf("AI", "猜", "估")

        var verifiedCount = 0
        var unverifiedCount = 0
        ingredients.forEach { ing ->
            val name = ing.getString("name")
            requiredKeys.forEach { k ->
                assertTrue("ingredient $name missing $k", ing.has(k) && !ing.isNull(k))
                assertTrue("ingredient $name negative $k", ing.getDouble(k) >= 0.0)
            }
            optionalKeys.forEach { k ->
                if (ing.has(k) && !ing.isNull(k)) {
                    assertTrue("ingredient $name negative $k", ing.getDouble(k) >= 0.0)
                }
            }
            val source = ing.optString("nutritionSource", "").trim()
            val reference = if (ing.isNull("nutritionReference")) "" else ing.optString("nutritionReference", "").trim()
            val status = ing.optString("nutritionVerificationStatus", unknown)
            when (status) {
                verified -> {
                    verifiedCount++
                    assertTrue("verified ingredient $name needs a source", source.isNotBlank() && source != IngredientEntity.NUTRITION_SOURCE_UNVERIFIED)
                    assertTrue("verified ingredient $name needs a reference", reference.isNotBlank())
                    forbiddenWords.forEach { w ->
                        assertTrue("verified ingredient $name source must not contain $w", !source.contains(w, ignoreCase = true))
                        assertTrue("verified ingredient $name reference must not contain $w", !reference.contains(w, ignoreCase = true))
                    }
                }
                unknown -> unverifiedCount++
                else -> error("unexpected nutritionVerificationStatus '$status' on ingredient $name")
            }
        }
        assertEquals(67, verifiedCount)
        assertEquals(4, unverifiedCount)
    }
}
