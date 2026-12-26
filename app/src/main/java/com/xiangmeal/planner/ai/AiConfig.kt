package com.xiangmeal.planner.ai

enum class AiProviderPreset(
    val label: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val requiresKey: Boolean,
    val hint: String
) {
    OPENAI_COMPATIBLE(
        label = "OpenAI 兼容接口",
        defaultBaseUrl = "",
        defaultModel = "deepseek-chat",
        requiresKey = true,
        hint = "填入你的服务商 Base URL（通常以 /v1 结尾），兼容 DeepSeek、通义千问、硅基流动等"
    ),
    OLLAMA(
        label = "本地 Ollama",
        defaultBaseUrl = "",
        defaultModel = "qwen2.5:7b",
        requiresKey = false,
        hint = "受 Android 安全策略限制，HTTP 明文仅支持本机回环/模拟器（127.0.0.1 / 10.0.2.2），局域网服务请配置 HTTPS 反向代理后填入 https:// 地址；API Key 可留空"
    ),
    CUSTOM(
        label = "自定义兼容",
        defaultBaseUrl = "",
        defaultModel = "",
        requiresKey = false,
        hint = "任意支持 /chat/completions 的大模型网关地址"
    )
}

data class AiRecipeIngredient(
    val name: String,
    val grams: Double,
    val unitLabel: String = "克"
)

data class AiRecipeSuggestion(
    val name: String,
    val mealType: String, // BREAKFAST, LUNCH, DINNER
    val dishRole: String, // MEAT, VEG, SOUP, MAIN
    val cuisine: String,
    val spiceLevel: Int,
    val cookMinutes: Int,
    val reason: String,
    val steps: String,
    val ingredients: List<AiRecipeIngredient>,
    /** 采纳前的本地校验结果：非空表示不能采纳，界面逐条展示 */
    val validationIssues: List<String> = emptyList(),
    /** 食材库里没有的食材名：采纳前需要用户确认是否新建 */
    val unmatchedIngredients: List<String> = emptyList()
)

data class AiPantryCommand(
    val action: String, // ADD, UPDATE, DELETE
    val name: String,
    val grams: Double,
    val category: String = "蔬菜",
    val unitLabel: String = "克",
    val shelfLifeDays: Int = 5,
    val storageType: String = "冷藏",
    /** 关联到的食材库名称；null 表示这是一条新食材，执行时会新建（营养未知） */
    val matchedName: String? = null
)

data class AiShoppingInsight(
    val summary: String,
    val storageTips: List<String>,
    val substitutions: List<String>
)
