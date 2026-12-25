package com.xiangmeal.planner.testutil

import com.xiangmeal.planner.data.local.dao.RecipeWithIngredients
import com.xiangmeal.planner.data.local.entity.IngredientEntity

/** 固定种子的小型食材库：大米/糙米沿用 seed_data 的 id=1/2 */
val FIXTURE_TODAY: Long = 20000L // 2024-10-04，与系统时钟无关

const val RICE_WHITE = 1L
const val RICE_BROWN = 2L
const val EGG = 13L
const val MILK = 17L
const val PORK = 20L
const val CELERY = 21L
const val PICKLED_BEAN = 30L
const val TOFU = 31L
const val TOMATO = 32L
const val WINTER_MELON = 33L
const val OAT = 34L
const val AVOCADO = 58L

val FIXTURE_INGREDIENT_NAMES: Map<Long, String> = mapOf(
    RICE_WHITE to "大米", RICE_BROWN to "糙米", EGG to "鸡蛋", MILK to "纯牛奶",
    PORK to "猪里脊", CELERY to "芹菜", PICKLED_BEAN to "酸豆角", TOFU to "嫩豆腐",
    TOMATO to "番茄", WINTER_MELON to "冬瓜", OAT to "燕麦片", AVOCADO to "牛油果"
)

val FIXTURE_INGREDIENTS: List<IngredientEntity> = listOf(
    ingredient(RICE_WHITE, "大米", shelfLifeDays = 180, caloriesPer100g = 346.0, proteinPer100g = 7.4, storageType = "常温"),
    ingredient(RICE_BROWN, "糙米", shelfLifeDays = 150, caloriesPer100g = 348.0, proteinPer100g = 7.7, storageType = "常温"),
    ingredient(EGG, "鸡蛋", shelfLifeDays = 20, caloriesPer100g = 144.0, proteinPer100g = 13.3),
    ingredient(MILK, "纯牛奶", shelfLifeDays = 7, caloriesPer100g = 65.0, proteinPer100g = 3.3),
    ingredient(PORK, "猪里脊", shelfLifeDays = 3, caloriesPer100g = 155.0, proteinPer100g = 20.2),
    ingredient(CELERY, "芹菜", shelfLifeDays = 5, caloriesPer100g = 20.0, proteinPer100g = 1.2),
    ingredient(PICKLED_BEAN, "酸豆角", shelfLifeDays = 180, caloriesPer100g = 30.0, proteinPer100g = 2.0, storageType = "常温"),
    ingredient(TOFU, "嫩豆腐", shelfLifeDays = 5, caloriesPer100g = 87.0, proteinPer100g = 6.2),
    ingredient(TOMATO, "番茄", shelfLifeDays = 7, caloriesPer100g = 20.0, proteinPer100g = 0.9),
    ingredient(WINTER_MELON, "冬瓜", shelfLifeDays = 7, caloriesPer100g = 12.0, proteinPer100g = 0.4),
    ingredient(OAT, "燕麦片", shelfLifeDays = 180, caloriesPer100g = 377.0, proteinPer100g = 15.0, storageType = "常温"),
    ingredient(AVOCADO, "牛油果", shelfLifeDays = 5, caloriesPer100g = 171.0, proteinPer100g = 2.0)
)

private fun fix(
    id: Long, name: String, mealType: String, role: String, spice: Int,
    ings: List<Long>, cured: Boolean = false, tip: String = "", tags: String = "四季"
) = recipe(
    id = id, name = name, mealType = mealType, role = role, spice = spice, cured = cured,
    ingredientIds = ings, ingredientNames = FIXTURE_INGREDIENT_NAMES, tip = tip, solarTermTags = tags,
    calories = when (mealType) { "BREAKFAST" -> 400.0; "LUNCH" -> 450.0; else -> 380.0 },
    protein = if (role == "MEAT") 30.0 else 12.0
)

val FIXTURE_RECIPES: List<RecipeWithIngredients> = listOf(
    fix(101, "清炒芹菜", "LUNCH", "VEG", 0, listOf(CELERY)),
    fix(102, "芹菜炒猪肉", "LUNCH", "MEAT", 1, listOf(PORK, CELERY)),
    fix(103, "酸豆角炒肉末", "LUNCH", "MEAT", 2, cured = true, ings = listOf(PICKLED_BEAN, PORK)),
    fix(104, "麻婆豆腐", "LUNCH", "VEG", 3, listOf(TOFU)),
    fix(105, "番茄炒蛋", "LUNCH", "MAIN", 0, listOf(TOMATO, EGG)),
    fix(106, "蛋炒饭", "LUNCH", "MAIN", 1, listOf(RICE_WHITE, EGG)),
    fix(107, "冬瓜排骨汤", "DINNER", "SOUP", 0, listOf(WINTER_MELON, PORK), tip = "清淡炖汤"),
    fix(108, "紫菜蛋花汤", "DINNER", "SOUP", 0, listOf(EGG, TOMATO)),
    fix(109, "燕麦牛奶碗", "BREAKFAST", "MAIN", 0, listOf(OAT, MILK)),
    fix(110, "水煮蛋拌燕麦", "BREAKFAST", "MAIN", 0, listOf(EGG, OAT)),
    fix(111, "牛油果煎蛋燕麦碗", "BREAKFAST", "MAIN", 0, listOf(AVOCADO, EGG, MILK)),
    fix(112, "白灼菜心", "DINNER", "VEG", 0, listOf(CELERY)),
    fix(113, "清蒸鲈鱼", "DINNER", "MEAT", 0, listOf(PORK), tip = "清蒸"),
    fix(114, "红烧肉", "DINNER", "MEAT", 2, listOf(PORK))
)
