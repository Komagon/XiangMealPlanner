package com.xiangmeal.planner.data

import com.xiangmeal.planner.data.backup.BackupFormat
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.MealPlanEntity
import com.xiangmeal.planner.data.local.entity.MealPlanItemEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity
import com.xiangmeal.planner.data.local.entity.RecipeEntity
import com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef
import com.xiangmeal.planner.data.local.entity.ShoppingItemEntity
import com.xiangmeal.planner.data.preferences.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** P0 备份格式：往返一致、版本拒绝、损坏文件拒绝、引用完整性、API Key 不进备份。 */
class BackupFormatTest {

    private fun sampleData() = BackupFormat.BackupData(
        exportedAtEpochMillis = 1_700_000_000_000L,
        appVersionName = "1.1.2-beta",
        appVersionCode = 4L,
        dbSchemaVersion = BackupFormat.DB_SCHEMA_VERSION,
        seedDataVersion = 2,
        familyMembers = listOf(
            FamilyMemberEntity(id = 1, name = "妈妈", pregnancyStage = "孕中期"),
            FamilyMemberEntity(id = 2, name = "宝宝", age = 5)
        ),
        customIngredients = listOf(
            IngredientEntity(
                id = 1001, name = "自制辣椒酱", category = "调味", unitLabel = "克",
                caloriesPer100g = null, shelfLifeDays = 90, storageType = "冷藏"
            ),
            // 被改过营养的种子食材
            IngredientEntity(
                id = 10, name = "鸡蛋", category = "蛋奶", unitLabel = "克",
                caloriesPer100g = 144.0, proteinPer100g = 13.3, carbsPer100g = 2.8, fatPer100g = 8.8,
                shelfLifeDays = 21, storageType = "冷藏",
                nutritionSource = "中国食物成分表", nutritionReference = "第6版",
                nutritionVerificationStatus = IngredientEntity.NUTRITION_STATUS_VERIFIED,
                nutritionUpdatedAt = 1_699_000_000_000L, nutritionSourceTag = "中国食物成分表"
            )
        ),
        customRecipes = listOf(
            RecipeEntity(
                id = 1001, name = "外婆的辣椒炒肉", mealType = "LUNCH", spiceLevel = 2,
                isCuredOrHighSodium = false, flavorTag = "家常下饭", cookMinutes = 20,
                tip = "", cuisine = "自创私房", steps = "热锅下油"
            )
        ),
        recipeIngredients = listOf(
            RecipeIngredientCrossRef(recipeId = 1001, ingredientId = 1001, grams = 30.0),
            RecipeIngredientCrossRef(recipeId = 1001, ingredientId = 10, grams = 100.0)
        ),
        pantryLots = listOf(
            PantryLotEntity(id = 7, ingredientId = 1001, gramsAvailable = 200.0, updatedAtEpochDay = 20000, expireAtEpochDay = 20090)
        ),
        mealPlans = listOf(MealPlanEntity(dateEpochDay = 20001, isLocked = true, confirmedAtMillis = 123L)),
        mealPlanItems = listOf(
            MealPlanItemEntity(dateEpochDay = 20001, mealType = "LUNCH_1", recipeId = 1001, servings = 2.0),
            // 引用种子菜谱（本机已知 id）
            MealPlanItemEntity(dateEpochDay = 20001, mealType = "DINNER_1", recipeId = 5, servings = 2.0)
        ),
        shoppingItems = listOf(
            ShoppingItemEntity(
                ingredientId = 10, requiredGrams = 300.0, availableGrams = 100.0,
                toBuyGrams = 200.0, priorityNote = "", isPurchased = false
            )
        ),
        preferences = UserProfile(avoidIngredients = "香菜", aiEnabled = true, aiApiKey = "secret-key-should-not-export")
    )

    @Test
    fun roundTripPreservesData() {
        val original = sampleData()
        val json = BackupFormat.encode(original)
        val decoded = BackupFormat.decode(json, knownIngredientIds = setOf(10L), knownRecipeIds = setOf(5L))

        assertEquals(original.familyMembers, decoded.familyMembers)
        assertEquals(original.customIngredients, decoded.customIngredients)
        assertEquals(original.customRecipes, decoded.customRecipes)
        assertEquals(original.recipeIngredients, decoded.recipeIngredients)
        assertEquals(original.pantryLots, decoded.pantryLots)
        assertEquals(original.mealPlans, decoded.mealPlans)
        assertEquals(original.mealPlanItems, decoded.mealPlanItems)
        assertEquals(original.shoppingItems, decoded.shoppingItems)
        assertEquals("香菜", decoded.preferences.avoidIngredients)
        assertTrue(decoded.preferences.aiEnabled)
        assertEquals(2, decoded.summary.familyMemberCount)
        assertEquals(1, decoded.summary.customRecipeCount)
    }

    @Test
    fun apiKeyNeverEntersBackupFile() {
        val json = BackupFormat.encode(sampleData())
        assertFalse(json.contains("secret-key-should-not-export"))
        assertFalse(json.contains("aiApiKey"))
        val decoded = BackupFormat.decode(json, setOf(10L), setOf(5L))
        assertEquals("", decoded.preferences.aiApiKey)
    }

    @Test
    fun newerFormatVersionRejected() {
        val json = BackupFormat.encode(sampleData())
            .replace(Regex("\"formatVersion\"\\s*:\\s*1\\b"), "\"formatVersion\": 99")
        val e = assertThrows(BackupFormat.BackupException::class.java) {
            BackupFormat.decode(json, setOf(10L), setOf(5L))
        }
        assertTrue(e.message!!.contains("升级"))
    }

    @Test
    fun newerDbSchemaRejected() {
        val json = BackupFormat.encode(sampleData())
            .replace(Regex("\"dbSchemaVersion\"\\s*:\\s*9\\b"), "\"dbSchemaVersion\": 10")
        assertThrows(BackupFormat.BackupException::class.java) {
            BackupFormat.decode(json, setOf(10L), setOf(5L))
        }
    }

    @Test
    fun corruptAndForeignFilesRejected() {
        assertThrows(BackupFormat.BackupException::class.java) {
            BackupFormat.decode("{not json", emptySet(), emptySet())
        }
        assertThrows(BackupFormat.BackupException::class.java) {
            BackupFormat.decode("{\"format\":\"other\"}", emptySet(), emptySet())
        }
        assertThrows(BackupFormat.BackupException::class.java) {
            BackupFormat.decode("{\"format\":\"xiangmeal-backup\",\"formatVersion\":1,\"dbSchemaVersion\":9}", emptySet(), emptySet())
        }
    }

    @Test
    fun danglingReferenceRejected() {
        val data = sampleData().copy(
            pantryLots = listOf(
                PantryLotEntity(id = 8, ingredientId = 424242, gramsAvailable = 1.0, updatedAtEpochDay = 1, expireAtEpochDay = 2)
            )
        )
        val json = BackupFormat.encode(data)
        assertThrows(BackupFormat.BackupException::class.java) {
            BackupFormat.decode(json, setOf(10L), setOf(5L))
        }
    }

    @Test
    fun invalidNumericValuesRejected() {
        val negativeGrams = sampleData().copy(
            recipeIngredients = listOf(RecipeIngredientCrossRef(1001, 1001, -5.0))
        )
        assertThrows(BackupFormat.BackupException::class.java) {
            BackupFormat.decode(BackupFormat.encode(negativeGrams), setOf(10L), setOf(5L))
        }

        val badSpice = sampleData().copy(
            customRecipes = listOf(sampleData().customRecipes[0].copy(spiceLevel = 9))
        )
        assertThrows(BackupFormat.BackupException::class.java) {
            BackupFormat.decode(BackupFormat.encode(badSpice), setOf(10L), setOf(5L))
        }

        val duplicateMembers = sampleData().copy(
            familyMembers = listOf(FamilyMemberEntity(id = 1, name = "甲"), FamilyMemberEntity(id = 1, name = "乙"))
        )
        assertThrows(BackupFormat.BackupException::class.java) {
            BackupFormat.decode(BackupFormat.encode(duplicateMembers), setOf(10L), setOf(5L))
        }
    }

    @Test
    fun olderBackupMissingNewFieldsUsesDefaults() {
        // 模拟旧版备份：去掉 pregnancyStage / nutritionSourceTag 字段
        val json = BackupFormat.encode(sampleData())
            .replace(Regex(",\\s*\"pregnancyStage\"\\s*:\\s*\"[^\"]*\""), "")
            .replace(Regex(",\\s*\"nutritionSourceTag\"\\s*:\\s*\"[^\"]*\""), "")
        val decoded = BackupFormat.decode(json, setOf(10L), setOf(5L))
        assertEquals("", decoded.familyMembers[0].pregnancyStage)
        assertEquals("", decoded.customIngredients[1].nutritionSourceTag)
    }
}
