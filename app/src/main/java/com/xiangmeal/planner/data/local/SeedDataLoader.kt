package com.xiangmeal.planner.data.local

import android.content.Context
import androidx.room.withTransaction
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.FoodState
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import com.xiangmeal.planner.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject

object SeedDataLoader {
    /**
     * 种子数据版本号：每次扩充 seed_data.json 后递增。
     * 1 = 初始 64 种食材 / 74 道菜谱；2 = 新增八大菜系 80 道菜谱与 7 种食材；
     * 3 = 对照《中国食物成分表 标准版（第6版）》与国家营养查询平台核实并回填 71 种种子食材营养参考值与溯源字段（67 VERIFIED / 4 UNVERIFIED）。
     * 已安装用户升级后按「缺失 id」增量补种（INSERT OR IGNORE），并仅原位回填未核实且未被用户手动修改过的内置种子食材（id < 1000、nutritionUpdatedAt == null）。
     */
    const val SEED_DATA_VERSION = 3

    private fun optNullableDouble(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val v = obj.optDouble(key, Double.NaN)
        return if (v.isFinite()) v else null
    }

    private fun optNullableString(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.optString(key, "").trim().ifEmpty { null }
    }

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
            val value = optNullableDouble(obj, key)
            value != null && value >= 0.0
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
                    val verified = hasVerifiableNutritionSource(obj)
                    add(
                        IngredientEntity(
                            id = obj.getLong("id"),
                            name = obj.getString("name"),
                            category = obj.getString("category"),
                            unitLabel = obj.getString("unitLabel"),
                            caloriesPer100g = optNullableDouble(obj, "caloriesPer100g"),
                            proteinPer100g = optNullableDouble(obj, "proteinPer100g"),
                            carbsPer100g = optNullableDouble(obj, "carbsPer100g"),
                            fatPer100g = optNullableDouble(obj, "fatPer100g"),
                            fiberPer100g = optNullableDouble(obj, "fiberPer100g"),
                            sodiumMgPer100g = optNullableDouble(obj, "sodiumMgPer100g"),
                            saturatedFatPer100g = optNullableDouble(obj, "saturatedFatPer100g"),
                            transFatPer100g = optNullableDouble(obj, "transFatPer100g"),
                            calciumMgPer100g = optNullableDouble(obj, "calciumMgPer100g"),
                            ironMgPer100g = optNullableDouble(obj, "ironMgPer100g"),
                            potassiumMgPer100g = optNullableDouble(obj, "potassiumMgPer100g"),
                            magnesiumMgPer100g = optNullableDouble(obj, "magnesiumMgPer100g"),
                            zincMgPer100g = optNullableDouble(obj, "zincMgPer100g"),
                            phosphorusMgPer100g = optNullableDouble(obj, "phosphorusMgPer100g"),
                            iodineUgPer100g = optNullableDouble(obj, "iodineUgPer100g"),
                            seleniumUgPer100g = optNullableDouble(obj, "seleniumUgPer100g"),
                            vitaminAUgRaePer100g = optNullableDouble(obj, "vitaminAUgRaePer100g"),
                            vitaminB1MgPer100g = optNullableDouble(obj, "vitaminB1MgPer100g"),
                            vitaminB2MgPer100g = optNullableDouble(obj, "vitaminB2MgPer100g"),
                            vitaminB6MgPer100g = optNullableDouble(obj, "vitaminB6MgPer100g"),
                            vitaminB12UgPer100g = optNullableDouble(obj, "vitaminB12UgPer100g"),
                            vitaminCMgPer100g = optNullableDouble(obj, "vitaminCMgPer100g"),
                            vitaminDUgPer100g = optNullableDouble(obj, "vitaminDUgPer100g"),
                            vitaminEMgPer100g = optNullableDouble(obj, "vitaminEMgPer100g"),
                            vitaminKUgPer100g = optNullableDouble(obj, "vitaminKUgPer100g"),
                            folateUgPer100g = optNullableDouble(obj, "folateUgPer100g"),
                            shelfLifeDays = obj.getInt("shelfLifeDays"),
                            storageType = obj.getString("storageType"),
                            nutritionSource = obj.optString("nutritionSource", IngredientEntity.NUTRITION_SOURCE_UNVERIFIED),
                            nutritionReference = optNullableString(obj, "nutritionReference"),
                            nutritionVerificationStatus = if (verified) {
                                IngredientEntity.NUTRITION_STATUS_VERIFIED
                            } else {
                                IngredientEntity.NUTRITION_STATUS_UNVERIFIED
                            },
                            nutritionUpdatedAt = null,
                            sourceVersion = optNullableString(obj, "sourceVersion"),
                            foodCode = optNullableString(obj, "foodCode"),
                            foodState = FoodState.fromStored(optNullableString(obj, "foodState")).name,
                            ediblePortion = optNullableDouble(obj, "ediblePortion"),
                            verifiedBy = optNullableString(obj, "verifiedBy")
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

            val existingIngredientsById = db.ingredientDao().getAll().associateBy { it.id }
            val existingIngredientIds = existingIngredientsById.keys
            val existingRecipeIds = db.recipeDao().getAllIds().toSet()
            val newIngredients = ingredients.filter { it.id !in existingIngredientIds }
            val backfillIngredients = ingredients.filter { candidate ->
                val existing = existingIngredientsById[candidate.id] ?: return@filter false
                existing.id < 1000L &&
                    existing.nutritionUpdatedAt == null &&
                    existing.nutritionVerificationStatus != IngredientEntity.NUTRITION_STATUS_VERIFIED &&
                    (candidate.nutritionVerificationStatus == IngredientEntity.NUTRITION_STATUS_VERIFIED ||
                        existing.foodState != candidate.foodState ||
                        existing.ediblePortion != candidate.ediblePortion)
            }
            val newRecipes = recipes.filter { it.id !in existingRecipeIds }
            val newRecipeIds = newRecipes.map { it.id }.toSet()
            val knownIngredientIds = existingIngredientIds + newIngredients.map { it.id }
            val newCrossRefs = crossRefs.filter {
                it.recipeId in newRecipeIds && it.ingredientId in knownIngredientIds
            }

            db.withTransaction {
                db.ingredientDao().insertMissing(newIngredients)
                backfillIngredients.forEach { db.ingredientDao().update(it) }
                db.recipeDao().insertRecipesMissing(newRecipes)
                db.recipeDao().insertCrossRefsMissing(newCrossRefs)
            }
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
