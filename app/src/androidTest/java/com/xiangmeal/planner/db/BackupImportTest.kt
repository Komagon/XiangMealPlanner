package com.xiangmeal.planner.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xiangmeal.planner.data.backup.BackupFormat
import com.xiangmeal.planner.data.backup.BackupRepository
import com.xiangmeal.planner.data.local.AppDatabase
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.preferences.UserProfile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * P0 备份恢复（真实 SQLite）：导出→导入往返、整包覆盖、事务回滚、API Key 不进备份。
 */
@RunWith(AndroidJUnit4::class)
class BackupImportTest {

    private lateinit var db: AppDatabase
    private var storedProfile = UserProfile(aiApiKey = "local-key")

    private fun repository() = BackupRepository(
        db = db,
        loadProfile = { storedProfile },
        saveProfile = { storedProfile = it }
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        storedProfile = UserProfile(aiApiKey = "local-key")
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedBasics() {
        db.ingredientDao().insertAll(
            listOf(
                IngredientEntity(id = 10, name = "鸡蛋", category = "蛋奶", unitLabel = "克", shelfLifeDays = 21, storageType = "冷藏"),
                IngredientEntity(id = 1001, name = "自制辣椒酱", category = "调味", unitLabel = "克", shelfLifeDays = 90, storageType = "冷藏")
            )
        )
        db.recipeDao().insertRecipes(
            listOf(
                RecipeEntity(id = 5, name = "种子菜", mealType = "LUNCH", spiceLevel = 1, isCuredOrHighSodium = false, flavorTag = "", cookMinutes = 10, tip = ""),
                RecipeEntity(id = 1001, name = "私房菜", mealType = "LUNCH", spiceLevel = 2, isCuredOrHighSodium = false, flavorTag = "", cookMinutes = 20, tip = "")
            )
        )
        db.familyMemberDao().insertAll(listOf(FamilyMemberEntity(id = 1, name = "妈妈")))
        db.pantryDao().insertAll(
            listOf(PantryLotEntity(id = 7, ingredientId = 1001, gramsAvailable = 200.0, updatedAtEpochDay = 20000, expireAtEpochDay = 20090))
        )
    }

    @Test
    fun exportImportRoundTripAndOverwrite() = runBlocking {
        seedBasics()
        val repo = repository()
        val json = repo.exportJson(appVersionName = "1.1.2-beta", appVersionCode = 4)
        assertFalse("备份文件不得包含 API Key", json.contains("local-key"))

        // 模拟换机/数据被改：删成员、加一条不该保留的库存
        db.familyMemberDao().deleteAll()
        db.pantryDao().insertAll(
            listOf(PantryLotEntity(id = 99, ingredientId = 10, gramsAvailable = 50.0, updatedAtEpochDay = 20000, expireAtEpochDay = 20010))
        )

        val parsed = repo.parseAndValidate(json)
        assertEquals(1, parsed.summary.familyMemberCount)
        repo.importData(parsed)

        assertEquals(listOf("妈妈"), db.familyMemberDao().getAll().map { it.name })
        // 整包覆盖：备份外的库存批次被清掉，备份内的保留
        assertEquals(listOf(7L), db.pantryDao().getAll().map { it.id })
        // 种子菜谱不动，私房菜恢复
        assertEquals(setOf(5L, 1001L), db.recipeDao().getAllIds().toSet())
        // 本机 API Key 保留
        assertEquals("local-key", storedProfile.aiApiKey)
    }

    @Test
    fun failedImportRollsBackOriginalData() = runBlocking {
        seedBasics()
        val repo = repository()
        val json = repo.exportJson(appVersionName = "1.1.2-beta", appVersionCode = 4)
        val parsed = repo.parseAndValidate(json)

        // 绕过校验直接喂坏数据（库存引用不存在的食材），事务应在中途失败并整体回滚
        val corrupted = parsed.copy(
            familyMembers = listOf(FamilyMemberEntity(id = 2, name = "不该写入")),
            pantryLots = listOf(
                PantryLotEntity(id = 8, ingredientId = 424242, gramsAvailable = 1.0, updatedAtEpochDay = 1, expireAtEpochDay = 2)
            )
        )
        val result = runCatching { repo.importData(corrupted) }
        assertTrue(result.isFailure)
        // 原数据完整保留：成员还是妈妈，库存还是原批次
        assertEquals(listOf("妈妈"), db.familyMemberDao().getAll().map { it.name })
        assertEquals(listOf(7L), db.pantryDao().getAll().map { it.id })
    }

    @Test
    fun parseRejectsNewerBackup() = runBlocking {
        seedBasics()
        val repo = repository()
        val json = repo.exportJson(appVersionName = "9.9.9", appVersionCode = 99)
            .replace(Regex("\"dbSchemaVersion\"\\s*:\\s*9\\b"), "\"dbSchemaVersion\": 10")
        val result = runCatching { repo.parseAndValidate(json) }
        assertTrue(result.exceptionOrNull() is BackupFormat.BackupException)
    }
}
