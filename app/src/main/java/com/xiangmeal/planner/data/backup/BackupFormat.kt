package com.xiangmeal.planner.data.backup

import com.xiangmeal.planner.ai.AiProviderPreset
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.MealPlanEntity
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import com.xiangmeal.planner.data.local.entity.ShoppingItemEntity
import com.xiangmeal.planner.data.preferences.ActivityLevel
import com.xiangmeal.planner.data.preferences.FitnessGoal
import com.xiangmeal.planner.data.preferences.Gender
import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.data.preferences.UserProfile
import com.xiangmeal.planner.domain.ThemeMode
import org.json.JSONArray
import org.json.JSONObject

/**
 * P0 备份文件格式（设计见 docs/p0-backup-restore-design.md）。
 *
 * 纯函数层：编码 / 解码 / 校验都不碰数据库与 Android 框架，可 JVM 单测。
 * AI 不参与任何环节；aiApiKey 永不写入备份文件。
 */
object BackupFormat {
    const val FORMAT = "xiangmeal-backup"
    const val FORMAT_VERSION = 1
    const val DB_SCHEMA_VERSION = 9
    /** 自建食材/菜谱 id 起点，种子数据 id 在此之下（与 SeedDataLoader 约定一致） */
    const val CUSTOM_ID_THRESHOLD = 1000L

    class BackupException(message: String) : Exception(message)

    data class BackupData(
        val exportedAtEpochMillis: Long,
        val appVersionName: String,
        val appVersionCode: Long,
        val dbSchemaVersion: Int,
        val seedDataVersion: Int,
        val familyMembers: List<FamilyMemberEntity>,
        /** 自建食材（id >= 1000）+ 被用户改过营养的种子食材 */
        val customIngredients: List<IngredientEntity>,
        val customRecipes: List<RecipeEntity>,
        val recipeIngredients: List<RecipeIngredientCrossRef>,
        val pantryLots: List<PantryLotEntity>,
        val mealPlans: List<MealPlanEntity>,
        val mealPlanItems: List<MealPlanItemEntity>,
        val shoppingItems: List<ShoppingItemEntity>,
        /** 设置快照；aiApiKey 恒为空串，导入时保留本机现有 Key */
        val preferences: UserProfile
    ) {
        val summary: BackupSummary
            get() = BackupSummary(
                exportedAtEpochMillis = exportedAtEpochMillis,
                appVersionName = appVersionName,
                familyMemberCount = familyMembers.size,
                pantryLotCount = pantryLots.size,
                customRecipeCount = customRecipes.size,
                mealPlanCount = mealPlans.size
            )
    }

    data class BackupSummary(
        val exportedAtEpochMillis: Long,
        val appVersionName: String,
        val familyMemberCount: Int,
        val pantryLotCount: Int,
        val customRecipeCount: Int,
        val mealPlanCount: Int
    )

    fun encode(data: BackupData): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("formatVersion", FORMAT_VERSION)
        root.put("exportedAtEpochMillis", data.exportedAtEpochMillis)
        root.put("appVersionName", data.appVersionName)
        root.put("appVersionCode", data.appVersionCode)
        root.put("dbSchemaVersion", data.dbSchemaVersion)
        root.put("seedDataVersion", data.seedDataVersion)
        root.put("familyMembers", JSONArray().apply { data.familyMembers.forEach { put(encodeMember(it)) } })
        root.put("customIngredients", JSONArray().apply { data.customIngredients.forEach { put(encodeIngredient(it)) } })
        root.put("customRecipes", JSONArray().apply { data.customRecipes.forEach { put(encodeRecipe(it)) } })
        root.put("recipeIngredients", JSONArray().apply {
            data.recipeIngredients.forEach {
                put(JSONObject().put("recipeId", it.recipeId).put("ingredientId", it.ingredientId).put("grams", it.grams))
            }
        })
        root.put("pantryLots", JSONArray().apply {
            data.pantryLots.forEach {
                put(
                    JSONObject().put("id", it.id).put("ingredientId", it.ingredientId)
                        .put("gramsAvailable", it.gramsAvailable)
                        .put("updatedAtEpochDay", it.updatedAtEpochDay)
                        .put("expireAtEpochDay", it.expireAtEpochDay)
                )
            }
        })
        root.put("mealPlans", JSONArray().apply {
            data.mealPlans.forEach {
                put(
                    JSONObject().put("dateEpochDay", it.dateEpochDay).put("isLocked", it.isLocked)
                        .put("confirmedAtMillis", it.confirmedAtMillis ?: JSONObject.NULL)
                )
            }
        })
        root.put("mealPlanItems", JSONArray().apply {
            data.mealPlanItems.forEach {
                put(
                    JSONObject().put("dateEpochDay", it.dateEpochDay).put("mealType", it.mealType)
                        .put("recipeId", it.recipeId).put("servings", it.servings)
                )
            }
        })
        root.put("shoppingItems", JSONArray().apply {
            data.shoppingItems.forEach {
                put(
                    JSONObject().put("ingredientId", it.ingredientId)
                        .put("requiredGrams", it.requiredGrams)
                        .put("availableGrams", it.availableGrams)
                        .put("toBuyGrams", it.toBuyGrams)
                        .put("priorityNote", it.priorityNote)
                        .put("isPurchased", it.isPurchased)
                )
            }
        })
        root.put("preferences", encodePreferences(data.preferences))
        return root.toString(2)
    }

    /**
     * 解析 + 版本校验 + 数值域/主键重复校验。
     * [knownIngredientIds]/[knownRecipeIds] 为本机现有（种子）id 集合，
     * 引用完整性按「本机种子 ∪ 备份自建」校验；任一失败抛 [BackupException]，不产出半成品。
     */
    fun decode(
        jsonText: String,
        knownIngredientIds: Set<Long>,
        knownRecipeIds: Set<Long>
    ): BackupData {
        val root = try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            throw BackupException("备份文件不是有效的 JSON，已拒绝导入")
        }
        if (root.optString("format") != FORMAT) {
            throw BackupException("不是膳时记备份文件，已拒绝导入")
        }
        val formatVersion = root.optInt("formatVersion", -1)
        if (formatVersion < 1) throw BackupException("备份文件缺少 formatVersion，已拒绝导入")
        if (formatVersion > FORMAT_VERSION) {
            throw BackupException("备份格式版本 $formatVersion 高于本机支持的 $FORMAT_VERSION，请先升级 App")
        }
        val dbSchemaVersion = root.optInt("dbSchemaVersion", -1)
        if (dbSchemaVersion < 1) throw BackupException("备份文件缺少 dbSchemaVersion，已拒绝导入")
        if (dbSchemaVersion > DB_SCHEMA_VERSION) {
            throw BackupException("备份来自更新版本的 App（数据库 v$dbSchemaVersion），不能导入旧版，请先升级 App")
        }

        fun array(name: String): JSONArray =
            root.optJSONArray(name) ?: throw BackupException("备份文件缺少 $name，已拒绝导入")

        val members = array("familyMembers").mapObjects { decodeMember(it) }
        val ingredients = array("customIngredients").mapObjects { decodeIngredient(it) }
        val recipes = array("customRecipes").mapObjects { decodeRecipe(it) }
        val crossRefs = array("recipeIngredients").mapObjects {
            RecipeIngredientCrossRef(it.reqLong("recipeId"), it.reqLong("ingredientId"), it.reqDouble("grams"))
        }
        val pantryLots = array("pantryLots").mapObjects {
            PantryLotEntity(
                id = it.reqLong("id"),
                ingredientId = it.reqLong("ingredientId"),
                gramsAvailable = it.reqDouble("gramsAvailable"),
                updatedAtEpochDay = it.reqLong("updatedAtEpochDay"),
                expireAtEpochDay = it.reqLong("expireAtEpochDay")
            )
        }
        val mealPlans = array("mealPlans").mapObjects {
            MealPlanEntity(
                dateEpochDay = it.reqLong("dateEpochDay"),
                isLocked = it.optBoolean("isLocked", false),
                confirmedAtMillis = it.optLongOrNull("confirmedAtMillis")
            )
        }
        val mealPlanItems = array("mealPlanItems").mapObjects {
            MealPlanItemEntity(
                dateEpochDay = it.reqLong("dateEpochDay"),
                mealType = it.reqString("mealType"),
                recipeId = it.reqLong("recipeId"),
                servings = it.optDouble("servings", 1.0)
            )
        }
        val shoppingItems = array("shoppingItems").mapObjects {
            ShoppingItemEntity(
                ingredientId = it.reqLong("ingredientId"),
                requiredGrams = it.reqDouble("requiredGrams"),
                availableGrams = it.reqDouble("availableGrams"),
                toBuyGrams = it.reqDouble("toBuyGrams"),
                priorityNote = it.optString("priorityNote", ""),
                isPurchased = it.optBoolean("isPurchased", false)
            )
        }
        val preferences = decodePreferences(
            root.optJSONObject("preferences") ?: throw BackupException("备份文件缺少 preferences，已拒绝导入")
        )

        val data = BackupData(
            exportedAtEpochMillis = root.optLong("exportedAtEpochMillis", 0L),
            appVersionName = root.optString("appVersionName", ""),
            appVersionCode = root.optLong("appVersionCode", 0L),
            dbSchemaVersion = dbSchemaVersion,
            seedDataVersion = root.optInt("seedDataVersion", 0),
            familyMembers = members,
            customIngredients = ingredients,
            customRecipes = recipes,
            recipeIngredients = crossRefs,
            pantryLots = pantryLots,
            mealPlans = mealPlans,
            mealPlanItems = mealPlanItems,
            shoppingItems = shoppingItems,
            preferences = preferences
        )
        validate(data, knownIngredientIds, knownRecipeIds)
        return data
    }

    /** 引用完整性 + 数值域 + 主键重复校验。写库前全量执行，任一失败整体拒绝。 */
    fun validate(data: BackupData, knownIngredientIds: Set<Long>, knownRecipeIds: Set<Long>) {
        fun fail(msg: String): Nothing = throw BackupException("备份校验失败：$msg，已拒绝导入")

        fun checkUnique(name: String, ids: List<Any>) {
            if (ids.size != ids.toSet().size) fail("$name 存在重复主键")
        }
        checkUnique("familyMembers", data.familyMembers.map { it.id })
        checkUnique("customIngredients", data.customIngredients.map { it.id })
        checkUnique("customRecipes", data.customRecipes.map { it.id })
        checkUnique("recipeIngredients", data.recipeIngredients.map { it.recipeId to it.ingredientId })
        checkUnique("pantryLots", data.pantryLots.map { it.id })
        checkUnique("mealPlans", data.mealPlans.map { it.dateEpochDay })
        checkUnique("mealPlanItems", data.mealPlanItems.map { it.dateEpochDay to it.mealType })
        checkUnique("shoppingItems", data.shoppingItems.map { it.ingredientId })

        fun checkGrams(name: String, value: Double) {
            if (!value.isFinite() || value < 0.0) fail("$name 数值不合法（$value）")
        }
        fun checkNutrition(name: String, value: Double?) {
            if (value != null && (!value.isFinite() || value < 0.0)) fail("$name 营养值不合法（$value）")
        }

        data.customIngredients.forEach { ing ->
            if (ing.name.isBlank()) fail("食材 ${ing.id} 名称为空")
            checkNutrition(ing.name, ing.caloriesPer100g)
            checkNutrition(ing.name, ing.proteinPer100g)
            checkNutrition(ing.name, ing.carbsPer100g)
            checkNutrition(ing.name, ing.fatPer100g)
            checkNutrition(ing.name, ing.fiberPer100g)
            checkNutrition(ing.name, ing.sodiumMgPer100g)
            if (ing.shelfLifeDays < 0) fail("食材 ${ing.name} 保鲜天数不合法")
        }
        data.customRecipes.forEach { recipe ->
            if (recipe.name.isBlank()) fail("菜谱 ${recipe.id} 名称为空")
            if (recipe.spiceLevel !in 0..3) fail("菜谱 ${recipe.name} 辣度不合法（${recipe.spiceLevel}）")
            if (recipe.cookMinutes < 0) fail("菜谱 ${recipe.name} 烹饪时间不合法")
        }
        data.familyMembers.forEach { member ->
            if (member.name.isBlank()) fail("家庭成员名称为空")
            if (member.maxSpiceLevel !in 0..3) fail("成员 ${member.name} 辣度上限不合法")
        }

        val ingredientIds = knownIngredientIds + data.customIngredients.map { it.id }
        val recipeIds = knownRecipeIds + data.customRecipes.map { it.id }
        val planDays = data.mealPlans.map { it.dateEpochDay }.toSet()

        data.recipeIngredients.forEach { ref ->
            checkGrams("菜谱用量", ref.grams)
            if (ref.recipeId !in recipeIds) fail("菜谱用量引用了不存在的菜谱 ${ref.recipeId}")
            if (ref.ingredientId !in ingredientIds) fail("菜谱用量引用了不存在的食材 ${ref.ingredientId}")
        }
        data.pantryLots.forEach { lot ->
            checkGrams("库存数量", lot.gramsAvailable)
            if (lot.ingredientId !in ingredientIds) fail("库存引用了不存在的食材 ${lot.ingredientId}")
        }
        data.shoppingItems.forEach { item ->
            checkGrams("采购需求量", item.requiredGrams)
            checkGrams("采购可用量", item.availableGrams)
            checkGrams("采购待买量", item.toBuyGrams)
            if (item.ingredientId !in ingredientIds) fail("采购清单引用了不存在的食材 ${item.ingredientId}")
        }
        data.mealPlanItems.forEach { item ->
            if (!item.servings.isFinite() || item.servings <= 0.0) fail("菜单份量不合法（${item.servings}）")
            if (item.dateEpochDay !in planDays) fail("菜单条目引用了不存在的计划日 ${item.dateEpochDay}")
            if (item.recipeId !in recipeIds) fail("菜单引用了不存在的菜谱 ${item.recipeId}")
        }
    }

    // ---- 编码细节 ----

    private fun encodeMember(m: FamilyMemberEntity): JSONObject = JSONObject()
        .put("id", m.id).put("name", m.name).put("gender", m.gender).put("age", m.age)
        .put("heightCm", m.heightCm).put("weightKg", m.weightKg)
        .put("activityLevel", m.activityLevel).put("fitnessGoal", m.fitnessGoal)
        .put("maxSpiceLevel", m.maxSpiceLevel).put("limitCuredMeat", m.limitCuredMeat)
        .put("specialNeed", m.specialNeed).put("isActive", m.isActive)
        .put("pregnancyStage", m.pregnancyStage)

    private fun decodeMember(o: JSONObject): FamilyMemberEntity = FamilyMemberEntity(
        id = o.reqLong("id"),
        name = o.reqString("name"),
        gender = o.optString("gender", "MALE"),
        age = o.optInt("age", 28),
        heightCm = o.optDouble("heightCm", 171.0),
        weightKg = o.optDouble("weightKg", 67.0),
        activityLevel = o.optString("activityLevel", "LOW"),
        fitnessGoal = o.optString("fitnessGoal", "MAINTAIN"),
        maxSpiceLevel = o.optInt("maxSpiceLevel", 2),
        limitCuredMeat = o.optBoolean("limitCuredMeat", true),
        specialNeed = o.optString("specialNeed", "常规均衡"),
        isActive = o.optBoolean("isActive", true),
        // v7 新增字段，旧备份缺失时用迁移默认值
        pregnancyStage = o.optString("pregnancyStage", "")
    )

    private fun encodeIngredient(i: IngredientEntity): JSONObject = JSONObject()
        .put("id", i.id).put("name", i.name).put("category", i.category).put("unitLabel", i.unitLabel)
        .put("caloriesPer100g", i.caloriesPer100g ?: JSONObject.NULL)
        .put("proteinPer100g", i.proteinPer100g ?: JSONObject.NULL)
        .put("carbsPer100g", i.carbsPer100g ?: JSONObject.NULL)
        .put("fatPer100g", i.fatPer100g ?: JSONObject.NULL)
        .put("fiberPer100g", i.fiberPer100g ?: JSONObject.NULL)
        .put("sodiumMgPer100g", i.sodiumMgPer100g ?: JSONObject.NULL)
        .put("shelfLifeDays", i.shelfLifeDays).put("storageType", i.storageType)
        .put("nutritionSource", i.nutritionSource)
        .put("nutritionReference", i.nutritionReference ?: JSONObject.NULL)
        .put("nutritionVerificationStatus", i.nutritionVerificationStatus)
        .put("nutritionUpdatedAt", i.nutritionUpdatedAt ?: JSONObject.NULL)
        .put("nutritionSourceTag", i.nutritionSourceTag)

    private fun decodeIngredient(o: JSONObject): IngredientEntity = IngredientEntity(
        id = o.reqLong("id"),
        name = o.reqString("name"),
        category = o.optString("category", ""),
        unitLabel = o.optString("unitLabel", "克"),
        caloriesPer100g = o.optDoubleOrNull("caloriesPer100g"),
        proteinPer100g = o.optDoubleOrNull("proteinPer100g"),
        carbsPer100g = o.optDoubleOrNull("carbsPer100g"),
        fatPer100g = o.optDoubleOrNull("fatPer100g"),
        fiberPer100g = o.optDoubleOrNull("fiberPer100g"),
        sodiumMgPer100g = o.optDoubleOrNull("sodiumMgPer100g"),
        shelfLifeDays = o.optInt("shelfLifeDays", 0),
        storageType = o.optString("storageType", ""),
        nutritionSource = o.optString("nutritionSource", IngredientEntity.NUTRITION_SOURCE_UNVERIFIED),
        nutritionReference = o.optStringOrNull("nutritionReference"),
        nutritionVerificationStatus = o.optString(
            "nutritionVerificationStatus", IngredientEntity.NUTRITION_STATUS_UNVERIFIED
        ),
        nutritionUpdatedAt = o.optLongOrNull("nutritionUpdatedAt"),
        // v9 新增字段，旧备份缺失时用迁移默认值
        nutritionSourceTag = o.optString("nutritionSourceTag", "")
    )

    private fun encodeRecipe(r: RecipeEntity): JSONObject = JSONObject()
        .put("id", r.id).put("name", r.name).put("mealType", r.mealType)
        .put("spiceLevel", r.spiceLevel).put("isCuredOrHighSodium", r.isCuredOrHighSodium)
        .put("flavorTag", r.flavorTag).put("cookMinutes", r.cookMinutes).put("tip", r.tip)
        .put("cuisine", r.cuisine).put("solarTermTags", r.solarTermTags)
        .put("dishRole", r.dishRole).put("steps", r.steps)

    private fun decodeRecipe(o: JSONObject): RecipeEntity = RecipeEntity(
        id = o.reqLong("id"),
        name = o.reqString("name"),
        mealType = o.optString("mealType", "LUNCH"),
        spiceLevel = o.optInt("spiceLevel", 0),
        isCuredOrHighSodium = o.optBoolean("isCuredOrHighSodium", false),
        flavorTag = o.optString("flavorTag", ""),
        cookMinutes = o.optInt("cookMinutes", 0),
        tip = o.optString("tip", ""),
        cuisine = o.optString("cuisine", "湘菜"),
        solarTermTags = o.optString("solarTermTags", "四季"),
        dishRole = o.optString("dishRole", "MAIN"),
        steps = o.optString("steps", "")
    )

    private fun encodePreferences(p: UserProfile): JSONObject = JSONObject()
        .put("gender", p.gender.name).put("age", p.age)
        .put("heightCm", p.heightCm).put("weightKg", p.weightKg)
        .put("activityLevel", p.activityLevel.name).put("fitnessGoal", p.fitnessGoal.name)
        .put("maxSpiceLevel", p.maxSpiceLevel).put("limitCuredMeat", p.limitCuredMeat)
        .put("reminderEnabled", p.reminderEnabled).put("reminderHour", p.reminderHour)
        .put("reminderMinute", p.reminderMinute).put("shoppingDaysAhead", p.shoppingDaysAhead)
        .put("lunchCombo", p.lunchCombo.name).put("dinnerCombo", p.dinnerCombo.name)
        .put("avoidIngredients", p.avoidIngredients)
        .put("flavorPreferences", p.flavorPreferences)
        .put("preferredCuisines", p.preferredCuisines)
        .put("aiEnabled", p.aiEnabled).put("aiProvider", p.aiProvider.name)
        .put("aiBaseUrl", p.aiBaseUrl).put("aiModel", p.aiModel)
        // aiApiKey 永不写入备份文件
        .put("themeMode", p.themeMode.name)

    private fun decodePreferences(o: JSONObject): UserProfile {
        val defaults = UserProfile()
        fun <T : Enum<T>> enumOr(name: String, values: Array<T>, fallback: T): T =
            values.firstOrNull { it.name == o.optString(name, "") } ?: fallback
        return UserProfile(
            gender = enumOr("gender", Gender.entries.toTypedArray(), defaults.gender),
            age = o.optInt("age", defaults.age),
            heightCm = o.optDouble("heightCm", defaults.heightCm),
            weightKg = o.optDouble("weightKg", defaults.weightKg),
            activityLevel = enumOr("activityLevel", ActivityLevel.entries.toTypedArray(), defaults.activityLevel),
            fitnessGoal = enumOr("fitnessGoal", FitnessGoal.entries.toTypedArray(), defaults.fitnessGoal),
            maxSpiceLevel = o.optInt("maxSpiceLevel", defaults.maxSpiceLevel).coerceIn(0, 3),
            limitCuredMeat = o.optBoolean("limitCuredMeat", defaults.limitCuredMeat),
            reminderEnabled = o.optBoolean("reminderEnabled", defaults.reminderEnabled),
            reminderHour = o.optInt("reminderHour", defaults.reminderHour).coerceIn(0, 23),
            reminderMinute = o.optInt("reminderMinute", defaults.reminderMinute).coerceIn(0, 59),
            shoppingDaysAhead = o.optInt("shoppingDaysAhead", defaults.shoppingDaysAhead).coerceIn(1, 3),
            lunchCombo = enumOr("lunchCombo", MealComboPreset.entries.toTypedArray(), defaults.lunchCombo),
            dinnerCombo = enumOr("dinnerCombo", MealComboPreset.entries.toTypedArray(), defaults.dinnerCombo),
            avoidIngredients = o.optString("avoidIngredients", ""),
            flavorPreferences = o.optString("flavorPreferences", ""),
            preferredCuisines = o.optString("preferredCuisines", ""),
            aiEnabled = o.optBoolean("aiEnabled", false),
            aiProvider = enumOr("aiProvider", AiProviderPreset.entries.toTypedArray(), defaults.aiProvider),
            aiBaseUrl = o.optString("aiBaseUrl", defaults.aiBaseUrl),
            aiApiKey = "",
            aiModel = o.optString("aiModel", defaults.aiModel),
            themeMode = ThemeMode.fromStored(o.optString("themeMode", ""))
        )
    }

    // ---- JSONObject 小工具：必填字段缺失/类型错误统一抛 BackupException ----

    private fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> =
        (0 until length()).map { i ->
            val obj = optJSONObject(i) ?: throw BackupException("备份文件数组元素不是对象，已拒绝导入")
            transform(obj)
        }

    private fun JSONObject.reqLong(name: String): Long {
        if (!has(name) || isNull(name)) throw BackupException("备份文件缺少字段 $name，已拒绝导入")
        return try {
            getLong(name)
        } catch (e: Exception) {
            throw BackupException("备份字段 $name 类型不合法，已拒绝导入")
        }
    }

    private fun JSONObject.reqDouble(name: String): Double {
        if (!has(name) || isNull(name)) throw BackupException("备份文件缺少字段 $name，已拒绝导入")
        return try {
            getDouble(name)
        } catch (e: Exception) {
            throw BackupException("备份字段 $name 类型不合法，已拒绝导入")
        }
    }

    private fun JSONObject.reqString(name: String): String {
        if (!has(name) || isNull(name)) throw BackupException("备份文件缺少字段 $name，已拒绝导入")
        return getString(name)
    }

    private fun JSONObject.optLongOrNull(name: String): Long? =
        if (!has(name) || isNull(name)) null else optLong(name)

    private fun JSONObject.optDoubleOrNull(name: String): Double? =
        if (!has(name) || isNull(name)) null else optDouble(name, Double.NaN).takeIf { it.isFinite() }

    private fun JSONObject.optStringOrNull(name: String): String? =
        if (!has(name) || isNull(name)) null else optString(name).ifBlank { null }
}
