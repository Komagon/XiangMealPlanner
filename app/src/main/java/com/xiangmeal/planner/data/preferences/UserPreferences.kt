package com.xiangmeal.planner.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.xiangmeal.planner.ai.AiProviderPreset
import com.xiangmeal.planner.domain.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "user_profile_prefs")

enum class Gender(val label: String) { MALE("男"), FEMALE("女") }
enum class ActivityLevel(val label: String, val multiplier: Double) {
    LOW("久坐办公", 1.25),
    MODERATE("轻中度运动", 1.45),
    HIGH("高频运动/体力", 1.65)
}
enum class FitnessGoal(val label: String, val calorieDelta: Double) {
    LOSE("温和减脂", -300.0),
    MAINTAIN("均衡维持", 0.0),
    GAIN("增肌增重", 250.0)
}

enum class MealComboPreset(val label: String, val dishCount: Int, val includeSoup: Boolean) {
    SINGLE("1菜简餐", 1, false),
    MEAT_VEG("荤素搭配", 2, false),
    TWO_ONE_SOUP("2菜1汤", 2, true),
    THREE_ONE_SOUP("3菜1汤", 3, true)
}

data class UserProfile(
    val gender: Gender = Gender.MALE,
    val age: Int = 28,
    val heightCm: Double = 171.0,
    val weightKg: Double = 67.0,
    val activityLevel: ActivityLevel = ActivityLevel.LOW,
    val fitnessGoal: FitnessGoal = FitnessGoal.MAINTAIN,
    val maxSpiceLevel: Int = 2, // 0 清淡, 1 微辣, 2 中辣, 3 重辣
    val limitCuredMeat: Boolean = true,
    val reminderEnabled: Boolean = true,
    val reminderHour: Int = 19,
    val reminderMinute: Int = 0,
    val shoppingDaysAhead: Int = 1,
    val lunchCombo: MealComboPreset = MealComboPreset.MEAT_VEG,
    val dinnerCombo: MealComboPreset = MealComboPreset.TWO_ONE_SOUP,
    val avoidIngredients: String = "",
    val flavorPreferences: String = "",
    val preferredCuisines: String = "",
    // AI 大模型配置（仅保存在设备本地 DataStore，兼容 OpenAI 格式及本地 Ollama）
    val aiEnabled: Boolean = false,
    val aiProvider: AiProviderPreset = AiProviderPreset.OPENAI_COMPATIBLE,
    val aiBaseUrl: String = AiProviderPreset.OPENAI_COMPATIBLE.defaultBaseUrl,
    val aiApiKey: String = "",
    val aiModel: String = AiProviderPreset.OPENAI_COMPATIBLE.defaultModel,
    val apiKeyEncryptFailed: Boolean = false,
    /** 外观模式：默认跟随系统，可手动指定浅色/深色 */
    val themeMode: ThemeMode = ThemeMode.SYSTEM
) {
    val isAiConfigured: Boolean
        get() = aiEnabled &&
            aiBaseUrl.isNotBlank() &&
            aiModel.isNotBlank() &&
            (!aiProvider.requiresKey || aiApiKey.isNotBlank())
}

/**
 * @param dataStore 可注入的 DataStore，默认走应用级 user_profile_prefs；
 * 注入点供仪器测试用临时文件验证标记位读写，不污染真机数据。
 */
class UserPreferencesRepository(
    context: Context,
    private val dataStore: DataStore<Preferences> = context.dataStore
) {

    private object Keys {
        val GENDER = stringPreferencesKey("gender")
        val AGE = intPreferencesKey("age")
        val HEIGHT_CM = doublePreferencesKey("height_cm")
        val WEIGHT_KG = doublePreferencesKey("weight_kg")
        val ACTIVITY = stringPreferencesKey("activity")
        val GOAL = stringPreferencesKey("goal")
        val MAX_SPICE = intPreferencesKey("max_spice")
        val LIMIT_CURED = booleanPreferencesKey("limit_cured")
        val REMINDER_ENABLED = booleanPreferencesKey("reminder_enabled")
        val REMINDER_HOUR = intPreferencesKey("reminder_hour")
        val REMINDER_MINUTE = intPreferencesKey("reminder_minute")
        val SHOPPING_DAYS_AHEAD = intPreferencesKey("shopping_days_ahead")
        val LUNCH_COMBO = stringPreferencesKey("lunch_combo")
        val DINNER_COMBO = stringPreferencesKey("dinner_combo")
        val AVOID_INGREDIENTS = stringPreferencesKey("avoid_ingredients")
        val FLAVOR_PREFERENCES = stringPreferencesKey("flavor_preferences")
        val PREFERRED_CUISINES = stringPreferencesKey("preferred_cuisines")
        val AI_ENABLED = booleanPreferencesKey("ai_enabled")
        val AI_PROVIDER = stringPreferencesKey("ai_provider")
        val AI_BASE_URL = stringPreferencesKey("ai_base_url")
        val AI_API_KEY = stringPreferencesKey("ai_api_key")
        val AI_MODEL = stringPreferencesKey("ai_model")
        val API_KEY_ENCRYPT_FAILED = booleanPreferencesKey("api_key_encrypt_failed")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val SEED_VERSION = intPreferencesKey("seed_version")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    }

    val userProfileFlow: Flow<UserProfile> = dataStore.data.map { prefs ->
        val provider = prefs[Keys.AI_PROVIDER]?.let {
            runCatching { AiProviderPreset.valueOf(it) }.getOrNull()
        } ?: AiProviderPreset.OPENAI_COMPATIBLE
        UserProfile(
            gender = prefs[Keys.GENDER]?.let { runCatching { Gender.valueOf(it) }.getOrNull() } ?: Gender.MALE,
            age = prefs[Keys.AGE] ?: 28,
            heightCm = prefs[Keys.HEIGHT_CM] ?: 171.0,
            weightKg = prefs[Keys.WEIGHT_KG] ?: 67.0,
            activityLevel = prefs[Keys.ACTIVITY]?.let { runCatching { ActivityLevel.valueOf(it) }.getOrNull() } ?: ActivityLevel.LOW,
            fitnessGoal = prefs[Keys.GOAL]?.let { runCatching { FitnessGoal.valueOf(it) }.getOrNull() } ?: FitnessGoal.MAINTAIN,
            maxSpiceLevel = prefs[Keys.MAX_SPICE] ?: 2,
            limitCuredMeat = prefs[Keys.LIMIT_CURED] ?: true,
            reminderEnabled = prefs[Keys.REMINDER_ENABLED] ?: true,
            reminderHour = prefs[Keys.REMINDER_HOUR] ?: 19,
            reminderMinute = prefs[Keys.REMINDER_MINUTE] ?: 0,
            shoppingDaysAhead = (prefs[Keys.SHOPPING_DAYS_AHEAD] ?: 1).coerceIn(1, 3),
            lunchCombo = prefs[Keys.LUNCH_COMBO]?.let { runCatching { MealComboPreset.valueOf(it) }.getOrNull() } ?: MealComboPreset.MEAT_VEG,
            dinnerCombo = prefs[Keys.DINNER_COMBO]?.let { runCatching { MealComboPreset.valueOf(it) }.getOrNull() } ?: MealComboPreset.TWO_ONE_SOUP,
            avoidIngredients = prefs[Keys.AVOID_INGREDIENTS] ?: "",
            flavorPreferences = prefs[Keys.FLAVOR_PREFERENCES] ?: "",
            preferredCuisines = prefs[Keys.PREFERRED_CUISINES] ?: "",
            aiEnabled = prefs[Keys.AI_ENABLED] ?: false,
            aiProvider = provider,
            aiBaseUrl = prefs[Keys.AI_BASE_URL] ?: provider.defaultBaseUrl,
            aiApiKey = ApiKeyCrypto.decrypt(prefs[Keys.AI_API_KEY] ?: ""),
            aiModel = prefs[Keys.AI_MODEL] ?: provider.defaultModel,
            apiKeyEncryptFailed = prefs[Keys.API_KEY_ENCRYPT_FAILED] ?: false,
            themeMode = ThemeMode.fromStored(prefs[Keys.THEME_MODE])
        )
    }

    suspend fun saveProfile(profile: UserProfile) {
        val encryptOutcome = ApiKeyCrypto.encryptResult(profile.aiApiKey)
        dataStore.edit { prefs ->
            prefs[Keys.GENDER] = profile.gender.name
            prefs[Keys.AGE] = profile.age
            prefs[Keys.HEIGHT_CM] = profile.heightCm
            prefs[Keys.WEIGHT_KG] = profile.weightKg
            prefs[Keys.ACTIVITY] = profile.activityLevel.name
            prefs[Keys.GOAL] = profile.fitnessGoal.name
            prefs[Keys.MAX_SPICE] = profile.maxSpiceLevel
            prefs[Keys.LIMIT_CURED] = profile.limitCuredMeat
            prefs[Keys.REMINDER_ENABLED] = profile.reminderEnabled
            prefs[Keys.REMINDER_HOUR] = profile.reminderHour
            prefs[Keys.REMINDER_MINUTE] = profile.reminderMinute
            prefs[Keys.SHOPPING_DAYS_AHEAD] = profile.shoppingDaysAhead.coerceIn(1, 3)
            prefs[Keys.LUNCH_COMBO] = profile.lunchCombo.name
            prefs[Keys.DINNER_COMBO] = profile.dinnerCombo.name
            prefs[Keys.AVOID_INGREDIENTS] = profile.avoidIngredients
            prefs[Keys.FLAVOR_PREFERENCES] = profile.flavorPreferences
            prefs[Keys.PREFERRED_CUISINES] = profile.preferredCuisines
            prefs[Keys.AI_ENABLED] = profile.aiEnabled
            prefs[Keys.AI_PROVIDER] = profile.aiProvider.name
            prefs[Keys.AI_BASE_URL] = profile.aiBaseUrl
            if (encryptOutcome.isSuccess) {
                prefs[Keys.AI_API_KEY] = encryptOutcome.getOrDefault("")
                prefs[Keys.API_KEY_ENCRYPT_FAILED] = false
            } else {
                // 加密失败时拒绝明文落盘，并标记失败状态供界面提示
                prefs[Keys.AI_API_KEY] = ""
                prefs[Keys.API_KEY_ENCRYPT_FAILED] = true
            }
            prefs[Keys.AI_MODEL] = profile.aiModel
            prefs[Keys.THEME_MODE] = profile.themeMode.name
        }
    }

    suspend fun saveShoppingDaysAhead(days: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.SHOPPING_DAYS_AHEAD] = days.coerceIn(1, 3)
        }
    }

    /** 已应用到本机的种子数据版本（0 表示尚未播种），供 SeedDataLoader 判断是否需要增量补种 */
    val seedVersionFlow: Flow<Int> = dataStore.data.map { prefs ->
        prefs[Keys.SEED_VERSION] ?: 0
    }

    suspend fun setSeedVersion(version: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.SEED_VERSION] = version
        }
    }

    /**
     * 首启引导标记位（三态，判定见 domain.OnboardingRules）：
     * null = 从未见过引导（全新安装或老版本升级），false = 已开始未完成，true = 已完成/已跳过。
     * saveProfile / resetToDefaults 都不触碰此键，重置设置不会让引导重现。
     */
    val onboardingCompletedFlow: Flow<Boolean?> = dataStore.data.map { prefs ->
        prefs[Keys.ONBOARDING_COMPLETED]
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETED] = completed
        }
    }

    suspend fun resetToDefaults() {
        val current = userProfileFlow.first()
        saveProfile(
            UserProfile(
                aiEnabled = current.aiEnabled,
                aiProvider = current.aiProvider,
                aiBaseUrl = current.aiBaseUrl,
                aiApiKey = current.aiApiKey,
                aiModel = current.aiModel
            )
        )
    }
}
