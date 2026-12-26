package com.xiangmeal.planner.ai

import com.xiangmeal.planner.data.preferences.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

class AiApiClient {

    suspend fun testConnection(profile: UserProfile): Result<String> = withContext(Dispatchers.IO) {
        callChatCompletion(
            profile = profile,
            systemPrompt = "你是连通性测试助手。",
            userPrompt = "请只回复：OK",
            temperature = 0.0,
            maxTokens = 2560,
            allowReasoningFallback = true,
            excludeReasoning = false
        ).map { reply ->
            reply.trim().ifBlank { "连接成功" }
        }
    }

    suspend fun recommendRecipes(
        profile: UserProfile,
        userRequest: String,
        householdSummary: String,
        pantrySummary: String,
        solarTermName: String
    ): Result<List<AiRecipeSuggestion>> = withContext(Dispatchers.IO) {
        val systemPrompt = """
            你是「膳时记」家庭营养膳食助手。请严格只输出一个 JSON 对象，不要包含任何多余解释或 Markdown 代码块。
            JSON 结构必须为：
            {
              "recipes": [
                {
                  "name": "菜名",
                  "mealType": "BREAKFAST|LUNCH|DINNER",
                  "dishRole": "MEAT|VEG|SOUP|MAIN",
                  "cuisine": "湘菜|川菜|粤菜|鲁菜|苏菜|浙菜|家常|轻食健康|素食家常",
                  "spiceLevel": 0,
                  "cookMinutes": 20,
                  "reason": "推荐理由（20字以内，说明契合哪项需求或消耗哪些库存）",
                  "steps": "1. ... 2. ... 3. ...",
                  "ingredients": [{"name": "食材名", "grams": 150, "unitLabel": "克"}]
                }
              ]
            }
            spiceLevel 取值：0 清淡, 1 微辣, 2 中辣, 3 重辣。每次返回 2 到 3 道搭配合理的菜谱，reason 不超过15字，steps 不超过60字（3步以内）。
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("当前节气：$solarTermName")
            appendLine("家庭与饮食特征：$householdSummary")
            if (profile.avoidIngredients.isNotBlank()) appendLine("忌口食材：${profile.avoidIngredients}")
            if (profile.flavorPreferences.isNotBlank()) appendLine("口味偏好：${profile.flavorPreferences}")
            if (profile.preferredCuisines.isNotBlank()) appendLine("偏好菜系：${profile.preferredCuisines}")
            appendLine("冰箱现有库存：${pantrySummary.ifBlank { "暂无记录" }}")
            appendLine("用户本次要求：${userRequest.ifBlank { "请结合库存和节气推荐一顿均衡家常餐" }}")
        }

        callChatCompletion(profile, systemPrompt, userPrompt, temperature = 0.6, maxTokens = 24000).mapCatching { raw ->
            val obj = extractJsonObject(raw)
            val arr = obj.optJSONArray("recipes") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val name = item.optString("name").trim()
                    if (name.isEmpty()) continue
                    val ingArr = item.optJSONArray("ingredients") ?: JSONArray()
                    val ingredients = buildList {
                        for (j in 0 until ingArr.length()) {
                            val ing = ingArr.optJSONObject(j) ?: continue
                            val ingName = ing.optString("name").trim()
                            if (ingName.isEmpty()) continue
                            add(
                                AiRecipeIngredient(
                                    name = ingName,
                                    grams = ing.optDouble("grams", Double.NaN), // 缺失时保持 NaN，由采纳前的校验拦下，不替 AI 编一个克数
                                    unitLabel = ing.optString("unitLabel", "克").ifBlank { "克" }
                                )
                            )
                        }
                    }
                    val mealType = item.optString("mealType", "LUNCH").uppercase().let {
                        if (it in setOf("BREAKFAST", "LUNCH", "DINNER")) it else "LUNCH"
                    }
                    val dishRole = item.optString("dishRole", "MEAT").uppercase().let {
                        if (it in setOf("MEAT", "VEG", "SOUP", "MAIN")) it else "MEAT"
                    }
                    add(
                        AiRecipeSuggestion(
                            name = name,
                            mealType = mealType,
                            dishRole = dishRole,
                            cuisine = item.optString("cuisine", "家常").ifBlank { "家常" },
                            spiceLevel = item.optInt("spiceLevel", 1).coerceIn(0, 3),
                            cookMinutes = item.optInt("cookMinutes", 20).coerceIn(5, 180),
                            reason = item.optString("reason", "均衡搭配"),
                            steps = item.optString("steps", "按家常做法烹制即可。"),
                            ingredients = ingredients
                        )
                    )
                }
            }
        }.withReadableParseError()
    }

    suspend fun parsePantryCommands(
        profile: UserProfile,
        naturalInput: String,
        currentPantrySummary: String
    ): Result<List<AiPantryCommand>> = withContext(Dispatchers.IO) {
        val systemPrompt = """
            你是「膳时记」冰箱库存解析助手。把用户的自然语言库存变动解析为操作指令。
            严格只输出一个 JSON 对象，不要包含任何多余解释或 Markdown 代码块。
            JSON 结构：
            {
              "actions": [
                {
                  "action": "ADD|UPDATE|DELETE",
                  "name": "标准食材名",
                  "grams": 250,
                  "category": "蔬菜|肉禽|水产|蛋豆|菌菇|干货|调味|水果",
                  "unitLabel": "克|个|根|盒|袋|毫升",
                  "shelfLifeDays": 5,
                  "storageType": "冷藏|冷冻|常温"
                }
              ]
            }
            单位换算规则：1斤=500克，半斤=250克，1两=50克，1公斤/千克=1000克。
            如果是“放坏了/吃完了/扔掉了”，action 设为 DELETE，grams 设为 0。
            如果是“买了/新增了/又拿了”，action 设为 ADD。
            如果是“还剩/改成/只剩”，action 设为 UPDATE。
            只有用户明确表达删除/用完/丢弃意图时才返回 DELETE；不得把缺失 action、缺失数量或 UPDATE 0 推断成删除。
            ADD 和 UPDATE 必须提供正数 grams 与明确 unitLabel；信息不足或歧义时不要猜测补值。
        """.trimIndent()

        val userPrompt = """
            当前冰箱已有库存：${currentPantrySummary.ifBlank { "空" }}
            用户输入：$naturalInput
        """.trimIndent()

        callChatCompletion(profile, systemPrompt, userPrompt, temperature = 0.1, maxTokens = 12000)
            .mapCatching(::parsePantryCommandsResponse)
            .withReadableParseError()
    }

    internal fun parsePantryCommandsResponse(raw: String): List<AiPantryCommand> {
        val obj = try {
            extractJsonObject(raw)
        } catch (error: Exception) {
            throw IllegalArgumentException("AI 返回的库存指令不是有效 JSON", error)
        }
        val actions = obj.optJSONArray("actions")
            ?: throw IllegalArgumentException("AI 返回的库存指令缺少 actions 数组")

        return buildList {
            for (index in 0 until actions.length()) {
                val item = actions.optJSONObject(index)
                    ?: throw IllegalArgumentException("第 ${index + 1} 条库存指令不是 JSON 对象")
                fun requiredText(key: String): String {
                    if (!item.has(key) || item.isNull(key)) {
                        throw IllegalArgumentException("第 ${index + 1} 条库存指令缺少 $key")
                    }
                    return item.optString(key).trim().takeIf { it.isNotEmpty() }
                        ?: throw IllegalArgumentException("第 ${index + 1} 条库存指令的 $key 不能为空")
                }

                val action = requiredText("action").uppercase()
                if (action !in setOf("ADD", "UPDATE", "DELETE")) {
                    throw IllegalArgumentException("第 ${index + 1} 条库存指令的 action「$action」不支持")
                }
                val name = requiredText("name")
                if (action == "DELETE") {
                    add(
                        AiPantryCommand(
                            action = action,
                            name = name,
                            grams = 0.0,
                            category = item.optString("category", "蔬菜").ifBlank { "蔬菜" },
                            unitLabel = item.optString("unitLabel", ""),
                            shelfLifeDays = item.optInt("shelfLifeDays", 5).coerceIn(1, 365),
                            storageType = item.optString("storageType", "冷藏").ifBlank { "冷藏" }
                        )
                    )
                } else {
                    if (!item.has("grams") || item.isNull("grams")) {
                        throw IllegalArgumentException("第 ${index + 1} 条 $action 指令缺少 grams")
                    }
                    val grams = (item.opt("grams") as? Number)?.toDouble()
                        ?: throw IllegalArgumentException("第 ${index + 1} 条 $action 指令的 grams 必须是数字")
                    if (!grams.isFinite() || grams <= 0.0) {
                        throw IllegalArgumentException("第 ${index + 1} 条 $action 指令的 grams 必须是有限正数")
                    }
                    val unitLabel = requiredText("unitLabel")
                    add(
                        AiPantryCommand(
                            action = action,
                            name = name,
                            grams = grams,
                            category = item.optString("category", "蔬菜").ifBlank { "蔬菜" },
                            unitLabel = unitLabel,
                            shelfLifeDays = item.optInt("shelfLifeDays", 5).coerceIn(1, 365),
                            storageType = item.optString("storageType", "冷藏").ifBlank { "冷藏" }
                        )
                    )
                }
            }
        }
    }

    suspend fun optimizeShoppingList(
        profile: UserProfile,
        daysAhead: Int,
        shoppingSummary: String,
        pantrySummary: String
    ): Result<AiShoppingInsight> = withContext(Dispatchers.IO) {
        val systemPrompt = """
            你是「膳时记」采购优化助手。根据待购清单和现有库存，给出精炼实用的采购建议、保鲜提醒和常见替代方案。
            严格只输出一个 JSON 对象，不要包含任何多余解释或 Markdown 代码块。
            JSON 结构：
            {
              "summary": "一句总评（不超过40字）",
              "storageTips": ["保鲜建议1（不超过25字）", "建议2"],
              "substitutions": ["缺货替代1（不超过20字）"]
            }
        """.trimIndent()

        val userPrompt = """
            备货周期：未来 $daysAhead 天
            待购清单：${shoppingSummary.ifBlank { "暂无待购项" }}
            现有库存：${pantrySummary.ifBlank { "暂无记录" }}
        """.trimIndent()

        callChatCompletion(profile, systemPrompt, userPrompt, temperature = 0.3, maxTokens = 12000).mapCatching { raw ->
            val obj = extractJsonObject(raw)
            val tips = obj.optJSONArray("storageTips").toStringList()
            val subs = obj.optJSONArray("substitutions").toStringList()
            AiShoppingInsight(
                summary = obj.optString("summary", "已按清单整理采购与保鲜建议。"),
                storageTips = tips,
                substitutions = subs
            )
        }
    }

    /** AI 返回内容不是合法 JSON 时，给用户一句能看懂的话，而不是 JSON 解析器的原始报错 */
    private fun <T> Result<T>.withReadableParseError(): Result<T> =
        recoverCatching { err ->
            if (err is JSONException) throw IllegalStateException("AI 返回的内容不是有效的数据格式，请重试或换个说法", err)
            throw err
        }

    private fun resolveEndpoint(rawBaseUrl: String): String {
        val trimmed = rawBaseUrl.trim().trimEnd('/')
        if (trimmed.endsWith("/chat/completions")) return trimmed
        val parsedPath = runCatching { URL(trimmed).path.trimEnd('/') }.getOrDefault("")
        return if (parsedPath.isEmpty()) {
            "$trimmed/v1/chat/completions"
        } else {
            "$trimmed/chat/completions"
        }
    }

    private fun isLocalOrPrivateHost(urlString: String): Boolean {
        val host = runCatching { URL(urlString).host?.lowercase()?.trim() }.getOrNull().orEmpty()
        if (host.isEmpty()) return false
        if (host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" || host == "10.0.3.2") return true
        return runCatching {
            val addresses = InetAddress.getAllByName(host)
            addresses.isNotEmpty() && addresses.all { addr ->
                addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress
            }
        }.getOrDefault(false)
    }

    private fun callChatCompletion(
        profile: UserProfile,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double,
        maxTokens: Int,
        allowReasoningFallback: Boolean = false,
        excludeReasoning: Boolean = true
    ): Result<String> {
        val baseUrl = profile.aiBaseUrl.trim().trimEnd('/')
        if (baseUrl.isEmpty()) {
            return Result.failure(IllegalStateException("请先在「我的 → AI 大模型设置」中填写接口地址"))
        }
        if (!baseUrl.startsWith("http://", ignoreCase = true) && !baseUrl.startsWith("https://", ignoreCase = true)) {
            return Result.failure(IllegalStateException("Base URL 必须以 http:// 或 https:// 开头"))
        }
        if (profile.aiProvider.requiresKey && profile.aiApiKey.isBlank()) {
            return Result.failure(IllegalStateException("请先在「我的 → AI 大模型设置」中填写 API Key"))
        }
        val model = profile.aiModel.trim()
        if (model.isEmpty()) {
            return Result.failure(IllegalStateException("请先在「我的 → AI 大模型设置」中填写模型名称"))
        }
        val endpoint = resolveEndpoint(baseUrl)
        if (profile.aiApiKey.isNotBlank() && endpoint.startsWith("http://", ignoreCase = true) && !isLocalOrPrivateHost(endpoint)) {
            return Result.failure(IllegalStateException("安全保护：拒绝通过明文 HTTP 向公网发送 API Key，请改用 https://"))
        }

        val payload = JSONObject().apply {
            put("model", model)
            put("temperature", temperature)
            put("max_tokens", maxTokens)
            if (endpoint.contains("openrouter.ai", ignoreCase = true)) {
                val reasoningObj = JSONObject().apply {
                    put("effort", "low")
                    if (excludeReasoning) {
                        put("exclude", true)
                    }
                }
                put("reasoning", reasoningObj)
            }
            put(
                "messages",
                JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", systemPrompt))
                    put(JSONObject().put("role", "user").put("content", userPrompt))
                }
            )
        }

        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
                if (profile.aiApiKey.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer ${profile.aiApiKey.trim()}")
                }
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader -> reader.readText() }
            }.orEmpty()

            if (code !in 200..299) {
                val errDetail = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
                }.getOrDefault("")
                val msg = errDetail.ifBlank { body.take(160) }.ifBlank { "HTTP $code" }
                return Result.failure(IllegalStateException("接口返回错误（$code，$endpoint）：$msg"))
            }

            val root = JSONObject(body)
            // 部分网关（如 OpenRouter）在上游异常时也可能返回 HTTP 200 + error 对象
            root.optJSONObject("error")?.let { errObj ->
                val errMsg = errObj.optString("message").ifBlank { errObj.toString().take(160) }
                return Result.failure(IllegalStateException("上游接口报错（$endpoint）：$errMsg"))
            }

            val choice0 = root.optJSONArray("choices")?.optJSONObject(0)
            val finishReason = if (choice0 == null || choice0.isNull("finish_reason")) {
                ""
            } else {
                choice0.optString("finish_reason").trim()
            }
            val messageObj = choice0?.optJSONObject("message")

            val content = extractMessageText(messageObj)
            if (content.isNotBlank()) {
                return Result.success(content)
            }

            val reasoning = extractReasoningText(messageObj)
            if (allowReasoningFallback && reasoning.isNotBlank()) {
                return Result.success("OK（思考模型已连通）")
            }

            val reasonHint = when {
                finishReason.equals("length", ignoreCase = true) && reasoning.isNotBlank() ->
                    "思考过程耗尽 max_tokens($maxTokens) 被截断，未输出正文；请重试或改用非思考模型"
                finishReason.equals("length", ignoreCase = true) ->
                    "输出达到 max_tokens($maxTokens) 被截断且无正文"
                reasoning.isNotBlank() ->
                    "模型仅返回了思考过程（reasoning），未输出最终 JSON 正文；请改用非思考模型或重试"
                else ->
                    "请检查模型名称与接口格式，finish_reason=${finishReason.ifBlank { "unknown" }}"
            }
            Result.failure(IllegalStateException("模型返回内容为空（$reasonHint，请求：$endpoint）"))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("${e.message ?: "网络请求失败"}（请求：$endpoint）"))
        } finally {
            conn?.disconnect()
        }
    }

    private fun extractMessageText(messageObj: JSONObject?): String {
        if (messageObj == null || messageObj.isNull("content")) return ""
        val rawContent = messageObj.opt("content")
        return when (rawContent) {
            is String -> rawContent.trim()
            is JSONArray -> buildString {
                for (i in 0 until rawContent.length()) {
                    val part = rawContent.opt(i)
                    when (part) {
                        is String -> append(part)
                        is JSONObject -> {
                            if (!part.isNull("text")) append(part.optString("text"))
                        }
                    }
                }
            }.trim()
            else -> rawContent?.toString()?.trim().orEmpty()
        }
    }

    private fun extractReasoningText(messageObj: JSONObject?): String {
        if (messageObj == null) return ""
        val r1 = if (messageObj.isNull("reasoning_content")) "" else messageObj.optString("reasoning_content").trim()
        if (r1.isNotBlank()) return r1
        return if (messageObj.isNull("reasoning")) "" else messageObj.optString("reasoning").trim()
    }

    private fun extractJsonObject(raw: String): JSONObject {
        val cleaned = raw
            .replace("```json", "")
            .replace("```JSON", "")
            .replace("```", "")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        require(start >= 0 && end > start) { "模型未返回有效 JSON 格式，请重试或更换更稳定的模型" }
        return JSONObject(cleaned.substring(start, end + 1))
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (i in 0 until length()) {
                val s = optString(i).trim()
                if (s.isNotEmpty()) add(s)
            }
        }
    }
}
