package com.xiangmeal.planner.data.local

import com.xiangmeal.planner.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import android.content.Context
import androidx.room.withTransaction
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import org.json.JSONObject

object SeedDataLoader {
    /**
     * 种子数据版本号：每次扩充 seed_data.json 后递增。
     * 1 = 初始 64 种食材 / 74 道菜谱；2 = 新增八大菜系 80 道菜谱与 7 种食材。
     * 已安装用户升级后按「缺失 id」增量补种一次（INSERT OR IGNORE），
     * 不覆盖已有食材、菜谱，也不触碰用户自建数据（自建 id 从 1000 起）。
     */
    const val SEED_DATA_VERSION = 2

    private fun hasVerifiableNutritionSource(obj: JSONObject): Boolean {
        if (obj.optString("nutritionVerificationStatus") != IngredientEntity.NUTRITION_STATUS_VERIFIED) return false
        if (obj.isNull("nutritionSource") || obj.isNull("nutritionReference")) return false
        val source = obj.optString("nutritionSource").trim()
        val reference = obj.optString("nutritionReference").trim()
        if (
            source.isEmpty() || source.equals("null", ignoreCase = true) ||
            source == IngredientEntity.NUTRITION_SOURCE_UNVERIFIED ||
            reference.isEmpty() || reference.equals("null", ignoreCase = true)
        ) return false
        if (listOf("AI", "猜", "估").any { source.contains(it, ignoreCase = true) || reference.contains(it, ignoreCase = true) }) return false
        return listOf("caloriesPer100g", "proteinPer100g", "carbsPer100g", "fatPer100g").all { key ->
            val value = obj.optDouble(key, Double.NaN)
            obj.has(key) && !obj.isNull(key) && value.isFinite() && value >= 0.0
        }
    }

    suspend fun populateIfNeeded(
        context: Context,
        db: AppDatabase,
        preferences: UserPreferencesRepository
    ) {
        if (preferences.seedVersionFlow.first() < SEED_DATA_VERSION) {
            val jsonText = context.assets.open("seed_data.json").bufferedReader().use { it.readText() }
            val root = JSONObject(jsonText)

            val ingredientsArray = root.getJSONArray("ingredients")
            val ingredients = buildList {
                for (i in 0 until ingredientsArray.length()) {
                    val obj = ingredientsArray.getJSONObject(i)
                    add(
                        IngredientEntity(
                            id = obj.getLong("id"),
                            name = obj.getString("name"),
                            category = obj.getString("category"),
                            unitLabel = obj.getString("unitLabel"),
                            caloriesPer100g = obj.getDouble("caloriesPer100g"),
                            proteinPer100g = obj.getDouble("proteinPer100g"),
                            carbsPer100g = obj.getDouble("carbsPer100g"),
                            fatPer100g = obj.getDouble("fatPer100g"),
                            fiberPer100g = obj.getDouble("fiberPer100g"),
                            sodiumMgPer100g = obj.getDouble("sodiumMgPer100g"),
                            shelfLifeDays = obj.getInt("shelfLifeDays"),
                            storageType = obj.getString("storageType"),
                            // 种子食材的数值随项目内置，当前没有可追溯出处：如实标注「未核实」，
                            // 不编造来源。seed_data.json 可选提供 nutritionSource / nutritionReference，
                            // 只有确实能给出处时才写入并标记 VERIFIED。
                            nutritionSource = obj.optString("nutritionSource", IngredientEntity.NUTRITION_SOURCE_UNVERIFIED),
                            nutritionReference = obj.optString("nutritionReference", "").ifBlank { null },
                            nutritionVerificationStatus = if (hasVerifiableNutritionSource(obj)) {
                                IngredientEntity.NUTRITION_STATUS_VERIFIED
                            } else {
                                IngredientEntity.NUTRITION_STATUS_UNVERIFIED
                            },
                            nutritionUpdatedAt = null
                        )
                    )
                }
            }

            val recipesArray = root.getJSONArray("recipes")
            val recipes = mutableListOf<RecipeEntity>()
            val crossRefs = mutableListOf<RecipeIngredientCrossRef>()

            for (i in 0 until recipesArray.length()) {
                val obj = recipesArray.getJSONObject(i)
                val recipeId = obj.getLong("id")
                recipes.add(
                    RecipeEntity(
                        id = recipeId,
                        name = obj.getString("name"),
                        mealType = obj.getString("mealType"),
                        spiceLevel = obj.getInt("spiceLevel"),
                        isCuredOrHighSodium = obj.getBoolean("isCuredOrHighSodium"),
                        flavorTag = obj.getString("flavorTag"),
                        cookMinutes = obj.getInt("cookMinutes"),
                        tip = obj.getString("tip"),
                        cuisine = obj.optString("cuisine", "湘菜"),
                        solarTermTags = obj.optString("solarTermTags", "四季"),
                        dishRole = obj.optString("dishRole", "MAIN"),
                        steps = obj.optString("steps", "")
                    )
                )
                val ingArr = obj.getJSONArray("ingredients")
                for (j in 0 until ingArr.length()) {
                    val ref = ingArr.getJSONObject(j)
                    crossRefs.add(
                        RecipeIngredientCrossRef(
                            recipeId = recipeId,
                            ingredientId = ref.getLong("ingredientId"),
                            grams = ref.getDouble("grams")
                        )
                    )
                }
            }

            // 只补种数据库里尚不存在的 id：首启时全部缺失即完整播种，老用户升级只补新增项
            val existingIngredientIds = db.ingredientDao().getAllIds().toSet()
            val existingRecipeIds = db.recipeDao().getAllIds().toSet()
            val newIngredients = ingredients.filter { it.id !in existingIngredientIds }
            val newRecipes = recipes.filter { it.id !in existingRecipeIds }
            val newRecipeIds = newRecipes.map { it.id }.toSet()
            val knownIngredientIds = existingIngredientIds + newIngredients.map { it.id }
            val newCrossRefs = crossRefs.filter {
                it.recipeId in newRecipeIds && it.ingredientId in knownIngredientIds
            }

            // 事务保护播种过程，避免中途异常留下半套数据；不再预置假库存以免误导首次采购清单
            db.withTransaction {
                db.ingredientDao().insertMissing(newIngredients)
                db.recipeDao().insertRecipesMissing(newRecipes)
                db.recipeDao().insertCrossRefsMissing(newCrossRefs)
            }
            // 全部成功后再记录版本，中途失败会在下次启动时重试
            preferences.setSeedVersion(SEED_DATA_VERSION)
        }

        // 确保至少有一位默认就餐成员
        db.withTransaction {
            if (db.familyMemberDao().count() == 0) {
                db.familyMemberDao().upsert(
                    FamilyMemberEntity(
                        name = "我",
                        gender = "MALE",
                        age = 28,
                        heightCm = 171.0,
                        weightKg = 67.0,
                        activityLevel = "LOW",
                        fitnessGoal = "MAINTAIN",
                        maxSpiceLevel = 2,
                        limitCuredMeat = true,
                        specialNeed = "常规均衡",
                        isActive = true
                    )
                )
            }
        }
    }
}
