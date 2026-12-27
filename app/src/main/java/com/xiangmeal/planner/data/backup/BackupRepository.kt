package com.xiangmeal.planner.data.backup

import androidx.room.withTransaction
import com.xiangmeal.planner.data.local.AppDatabase
import com.xiangmeal.planner.data.local.SeedDataLoader
import com.xiangmeal.planner.data.preferences.UserProfile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * P0 备份恢复执行层：导出收集、导入事务整包覆盖。
 *
 * 冲突策略：整包覆盖，不做逐条合并（家庭单设备场景，合并语义无法确定性裁决）。
 * 导入写入在 Room 事务内完成，任一步异常自动回滚，原数据完整保留。
 * 设置写入保留本机现有 aiApiKey（备份文件里没有 Key）。
 */
class BackupRepository(
    private val db: AppDatabase,
    private val loadProfile: suspend () -> UserProfile,
    private val saveProfile: suspend (UserProfile) -> Unit
) {

    /** 收集当前全部用户数据并编码为备份 JSON。种子原样数据不导出，靠 seed_data.json 重建。 */
    suspend fun exportJson(
        appVersionName: String,
        appVersionCode: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val allIngredients = db.ingredientDao().getAll()
        val exportIngredients = allIngredients.filter { ingredient ->
            ingredient.id >= BackupFormat.CUSTOM_ID_THRESHOLD ||
                ingredient.nutritionUpdatedAt != null ||
                ingredient.nutritionSourceTag.isNotBlank()
        }
        val allRecipes = db.recipeDao().getAllRecipes()
        val customRecipes = allRecipes.filter { it.id >= BackupFormat.CUSTOM_ID_THRESHOLD }
        val customRecipeIds = customRecipes.map { it.id }.toSet()
        val crossRefs = db.recipeDao().getAllCrossRefs().filter { it.recipeId in customRecipeIds }

        val data = BackupFormat.BackupData(
            exportedAtEpochMillis = nowMillis,
            appVersionName = appVersionName,
            appVersionCode = appVersionCode,
            dbSchemaVersion = BackupFormat.DB_SCHEMA_VERSION,
            seedDataVersion = SeedDataLoader.SEED_DATA_VERSION,
            familyMembers = db.familyMemberDao().getAll(),
            customIngredients = exportIngredients,
            customRecipes = customRecipes,
            recipeIngredients = crossRefs,
            pantryLots = db.pantryDao().getAll(),
            mealPlans = db.mealPlanDao().getAllPlans(),
            mealPlanItems = db.mealPlanDao().getAllItems(),
            shoppingItems = db.shoppingDao().getAll(),
            // aiApiKey 不进备份文件
            preferences = loadProfile().copy(aiApiKey = "", apiKeyEncryptFailed = false)
        )
        return BackupFormat.encode(data)
    }

    /**
     * 解析并全量校验备份文本（版本、引用完整性、数值域）。
     * 只读不写；校验失败抛 [BackupFormat.BackupException]。
     */
    suspend fun parseAndValidate(jsonText: String): BackupFormat.BackupData {
        val knownIngredientIds = db.ingredientDao().getAllIds().toSet()
        val knownRecipeIds = db.recipeDao().getAllIds().toSet()
        return BackupFormat.decode(jsonText, knownIngredientIds, knownRecipeIds)
    }

    /**
     * 整包覆盖导入。调用方必须先经 [parseAndValidate] 并让用户确认摘要。
     * 数据库写入是单事务；设置在事务成功后写入，保留本机 aiApiKey。
     */
    suspend fun importData(data: BackupFormat.BackupData) {
        db.withTransaction {
            // 先清用户表（按外键依赖逆序），种子食材/菜谱不动
            db.mealPlanDao().deleteAllItems()
            db.shoppingDao().clearAll()
            db.pantryDao().clearAll()
            db.recipeDao().deleteCustomCrossRefs(BackupFormat.CUSTOM_ID_THRESHOLD)
            db.recipeDao().deleteCustomRecipes(BackupFormat.CUSTOM_ID_THRESHOLD)
            db.ingredientDao().deleteCustom(BackupFormat.CUSTOM_ID_THRESHOLD)
            db.mealPlanDao().deleteAllPlans()
            db.familyMemberDao().deleteAll()

            // 再按外键顺序写入。被改过营养的种子食材用 update 原位覆盖，避免 REPLACE 级联删除引用行；
            // 本机不存在的（换机后种子 id 集合一致，正常不会缺）走 insertMissing 补齐。
            val existingIngredientIds = db.ingredientDao().getAllIds().toSet()
            data.customIngredients.forEach { ingredient ->
                if (ingredient.id in existingIngredientIds) {
                    db.ingredientDao().update(ingredient)
                } else {
                    db.ingredientDao().insertMissing(listOf(ingredient))
                }
            }
            if (data.customRecipes.isNotEmpty()) db.recipeDao().insertRecipes(data.customRecipes)
            if (data.recipeIngredients.isNotEmpty()) db.recipeDao().insertCrossRefs(data.recipeIngredients)
            if (data.familyMembers.isNotEmpty()) db.familyMemberDao().insertAll(data.familyMembers)
            if (data.mealPlans.isNotEmpty()) db.mealPlanDao().insertPlans(data.mealPlans)
            if (data.mealPlanItems.isNotEmpty()) db.mealPlanDao().upsertItems(data.mealPlanItems)
            if (data.pantryLots.isNotEmpty()) db.pantryDao().insertAll(data.pantryLots)
            if (data.shoppingItems.isNotEmpty()) db.shoppingDao().upsertAll(data.shoppingItems)
        }

        val current = loadProfile()
        saveProfile(
            data.preferences.copy(
                aiApiKey = current.aiApiKey,
                apiKeyEncryptFailed = current.apiKeyEncryptFailed
            )
        )
    }

    companion object {
        fun suggestedFileName(nowMillis: Long = System.currentTimeMillis()): String {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(nowMillis))
            return "xiangmeal-backup-$stamp.json"
        }
    }
}
