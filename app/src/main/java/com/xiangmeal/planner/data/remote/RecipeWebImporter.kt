package com.xiangmeal.planner.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.Locale

data class ImportedRecipeDraft(
    val sourceUrl: String,
    val siteName: String,
    val name: String,
    val cuisine: String = "网页导入",
    val mealType: String = "LUNCH",
    val dishRole: String = "MEAT",
    val cookMinutes: Int = 25,
    val steps: String = "",
    val tip: String = "",
    val ingredients: List<Pair<String, Double>> = emptyList()
)

object RecipeWebImporter {

    private const val MAX_HTML_CHARS = 1_200_000
    private val JSON_LD_REGEX = Regex(
        """<script[^>]*type=["']application/ld\+json["'][^>]*>(.*?)</script>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val TITLE_TAG_REGEX = Regex(
        """<title[^>]*>(.*?)</title>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val META_CONTENT_REGEX = Regex(
        """<meta\s+([^>]+)>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val ATTR_REGEX = Regex(
        """(\w[\w:-]*)\s*=\s*["']([^"']*)["']""",
        RegexOption.IGNORE_CASE
    )
    private val SCRIPT_STYLE_REGEX = Regex(
        """<(script|style|noscript)[^>]*>.*?</\1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val TAG_REGEX = Regex("""<[^>]+>""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val ISO_DURATION_REGEX = Regex("""PT(?:(\d+)H)?(?:(\d+)M)?""", RegexOption.IGNORE_CASE)

    fun normalizeUrl(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun extractHost(rawUrl: String): String? {
        val normalized = normalizeUrl(rawUrl)
        if (normalized.isEmpty()) return null
        return runCatching {
            URL(normalized).host?.lowercase(Locale.ROOT)?.removePrefix("www.")
        }.getOrNull()?.takeIf { it.isNotBlank() && it.contains(".") }
    }

    /**
     * 构造供系统原生搜索（Intent.ACTION_WEB_SEARCH）使用的站内搜索词。
     * 当关键词为空时返回 null，由 UI 直接打开该菜谱网站首页。
     */
    fun buildSiteSearchQuery(rawSiteUrl: String, keyword: String): String? {
        val host = extractHost(rawSiteUrl) ?: return null
        val q = keyword.trim()
        if (q.isEmpty()) return null
        return "site:$host $q 菜谱"
    }

    private const val MAX_REDIRECTS = 5

    private fun validatePublicHttpUrl(urlString: String): Result<URL> {
        val url = runCatching { URL(urlString) }.getOrElse {
            return Result.failure(IllegalArgumentException("链接格式不正确"))
        }
        val protocol = url.protocol.lowercase(Locale.ROOT)
        if (protocol != "http" && protocol != "https") {
            return Result.failure(IllegalArgumentException("仅支持 http 或 https 链接"))
        }
        val host = url.host?.lowercase(Locale.ROOT)?.trim().orEmpty()
        if (host.isEmpty() || !host.contains(".")) {
            return Result.failure(IllegalArgumentException("链接缺少有效公网域名"))
        }
        val blocked = runCatching {
            val addresses = InetAddress.getAllByName(host)
            addresses.any { addr ->
                addr.isLoopbackAddress ||
                    addr.isLinkLocalAddress ||
                    addr.isSiteLocalAddress ||
                    addr.isAnyLocalAddress ||
                    addr.isMulticastAddress
            }
        }.getOrDefault(false)
        if (blocked) {
            return Result.failure(IllegalArgumentException("安全保护：不支持访问本机或内网地址"))
        }
        return Result.success(url)
    }

    suspend fun importFromUrl(rawUrl: String): Result<ImportedRecipeDraft> = withContext(Dispatchers.IO) {
        val normalized = normalizeUrl(rawUrl)
        if (normalized.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("请先粘贴菜谱网页链接"))
        }
        val host = extractHost(normalized)
            ?: return@withContext Result.failure(IllegalArgumentException("链接格式不正确，请包含有效域名"))

        var currentUrl = normalized
        var currentHost = host
        var conn: HttpURLConnection? = null
        try {
            var code = 0
            for (hop in 0..MAX_REDIRECTS) {
                val validatedUrl = validatePublicHttpUrl(currentUrl).getOrElse { err ->
                    return@withContext Result.failure(err)
                }
                currentHost = validatedUrl.host.lowercase(Locale.ROOT).removePrefix("www.")
                conn?.disconnect()
                conn = (validatedUrl.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12_000
                    readTimeout = 20_000
                    instanceFollowRedirects = false
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
                    )
                    setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.7")
                }
                code = conn.responseCode
                if (code in setOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")?.trim().orEmpty()
                    if (location.isEmpty() || hop == MAX_REDIRECTS) {
                        return@withContext Result.failure(IllegalStateException("网页重定向次数过多或地址无效"))
                    }
                    currentUrl = URL(validatedUrl, location).toString()
                    continue
                }
                break
            }

            val activeConn = conn ?: return@withContext Result.failure(IllegalStateException("无法建立网页连接"))
            if (code !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException("网页访问失败（HTTP $code），该站点可能限制直接抓取，可改用「站内搜索」")
                )
            }

            val contentType = activeConn.contentType?.lowercase(Locale.ROOT).orEmpty()
            if (contentType.isNotBlank() &&
                !contentType.contains("text/html") &&
                !contentType.contains("application/xhtml") &&
                !contentType.contains("text/plain")
            ) {
                return@withContext Result.failure(IllegalStateException("该链接不是网页内容（$contentType），无法导入菜谱"))
            }

            val charset = parseCharset(activeConn.contentType)
            val html = BufferedReader(InputStreamReader(activeConn.inputStream, charset)).use { reader ->
                val sb = StringBuilder()
                val buf = CharArray(4096)
                while (sb.length < MAX_HTML_CHARS) {
                    val read = reader.read(buf)
                    if (read <= 0) break
                    sb.append(buf, 0, read)
                }
                sb.toString()
            }

            if (html.isBlank()) {
                return@withContext Result.failure(IllegalStateException("网页内容为空，请确认链接可直接访问"))
            }

            val fromJsonLd = parseJsonLdRecipe(html, currentUrl, currentHost)
            if (fromJsonLd != null) {
                return@withContext Result.success(fromJsonLd)
            }

            val fromMeta = parseMetaFallback(html, currentUrl, currentHost)
            if (fromMeta != null) {
                return@withContext Result.success(fromMeta)
            }

            Result.failure(IllegalStateException("未能从该网页识别出菜谱信息，请粘贴具体菜谱详情页链接"))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("导入失败：${e.message ?: "请检查网络或链接"}"))
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseJsonLdRecipe(html: String, sourceUrl: String, host: String): ImportedRecipeDraft? {
        for (match in JSON_LD_REGEX.findAll(html)) {
            val rawJson = match.groupValues[1].trim()
            if (rawJson.isEmpty()) continue
            val recipeObj = runCatching { findRecipeObject(rawJson) }.getOrNull() ?: continue

            val rawName = recipeObj.optString("name").trim()
            if (rawName.isEmpty()) continue
            val name = decodeHtmlEntities(rawName).take(40)

            val ingredients = buildList {
                val arr = recipeObj.optJSONArray("recipeIngredient")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val line = decodeHtmlEntities(arr.optString(i)).trim()
                        if (line.isNotEmpty()) {
                            add(parseIngredientLine(line))
                        }
                    }
                }
            }.distinctBy { it.first }.take(16)

            val steps = extractInstructions(recipeObj.opt("recipeInstructions"))
            val cookMinutes = parseIsoDurationMinutes(recipeObj.optString("totalTime"))
                ?: parseIsoDurationMinutes(recipeObj.optString("cookTime"))
                ?: parseIsoDurationMinutes(recipeObj.optString("prepTime"))
                ?: 25

            val rawCuisine = when (val c = recipeObj.opt("recipeCuisine")) {
                is JSONArray -> c.optString(0)
                is String -> c
                else -> ""
            }.trim()

            return ImportedRecipeDraft(
                sourceUrl = sourceUrl,
                siteName = host,
                name = name,
                cuisine = rawCuisine.ifBlank { "网页导入" },
                mealType = inferMealType(name),
                dishRole = inferDishRole(name),
                cookMinutes = cookMinutes.coerceIn(5, 240),
                steps = steps.take(800),
                tip = "导入自 $host",
                ingredients = ingredients
            )
        }
        return null
    }

    private fun findRecipeObject(rawJson: String): JSONObject? {
        val trimmed = rawJson.trim()
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            for (i in 0 until arr.length()) {
                val found = arr.optJSONObject(i)?.let { searchNodeForRecipe(it) }
                if (found != null) return found
            }
            return null
        }
        return searchNodeForRecipe(JSONObject(trimmed))
    }

    private fun searchNodeForRecipe(obj: JSONObject): JSONObject? {
        val typeVal = obj.opt("@type")
        val isRecipe = when (typeVal) {
            is String -> typeVal.equals("Recipe", ignoreCase = true)
            is JSONArray -> (0 until typeVal.length()).any {
                typeVal.optString(it).equals("Recipe", ignoreCase = true)
            }
            else -> false
        }
        if (isRecipe) return obj

        val graph = obj.optJSONArray("@graph")
        if (graph != null) {
            for (i in 0 until graph.length()) {
                val found = graph.optJSONObject(i)?.let { searchNodeForRecipe(it) }
                if (found != null) return found
            }
        }
        return null
    }

    private fun extractInstructions(node: Any?): String = when (node) {
        is String -> cleanPlainText(node)
        is JSONArray -> buildList {
            for (i in 0 until node.length()) {
                val item = node.opt(i)
                val text = when (item) {
                    is String -> cleanPlainText(item)
                    is JSONObject -> {
                        val direct = item.optString("text").ifBlank { item.optString("name") }
                        if (direct.isNotBlank()) cleanPlainText(direct)
                        else extractInstructions(item.opt("itemListElement"))
                    }
                    else -> ""
                }
                if (text.isNotBlank()) add("${size + 1}. $text")
            }
        }.joinToString("\n")
        else -> ""
    }

    private fun parseMetaFallback(html: String, sourceUrl: String, host: String): ImportedRecipeDraft? {
        val metas = mutableMapOf<String, String>()
        for (match in META_CONTENT_REGEX.findAll(html)) {
            val attrs = ATTR_REGEX.findAll(match.groupValues[1])
                .associate { it.groupValues[1].lowercase(Locale.ROOT) to decodeHtmlEntities(it.groupValues[2]) }
            val key = (attrs["property"] ?: attrs["name"])?.lowercase(Locale.ROOT) ?: continue
            val value = attrs["content"]?.trim().orEmpty()
            if (value.isNotEmpty() && !metas.containsKey(key)) {
                metas[key] = value
            }
        }

        val rawTitle = metas["og:title"]
            ?: TITLE_TAG_REGEX.find(html)?.groupValues?.getOrNull(1)?.let { cleanPlainText(it) }
            ?: return null

        val cleanedTitle = cleanRecipeTitle(rawTitle)
        if (cleanedTitle.length < 2) return null

        val desc = metas["og:description"] ?: metas["description"].orEmpty()
        val steps = cleanPlainText(desc).take(600)

        return ImportedRecipeDraft(
            sourceUrl = sourceUrl,
            siteName = host,
            name = cleanedTitle.take(40),
            cuisine = "网页导入",
            mealType = inferMealType(cleanedTitle),
            dishRole = inferDishRole(cleanedTitle),
            cookMinutes = 25,
            steps = steps.ifBlank { "做法已从 $host 导入，可在食谱详情中补充食材与步骤。" },
            tip = "导入自 $host（基础信息抓取，可按需补充食材克数）",
            ingredients = emptyList()
        )
    }

    private fun cleanRecipeTitle(raw: String): String {
        val cleaned = cleanPlainText(raw)
        val splitParts = cleaned.split("_", " - ", " | ", "｜", "—")
        val first = splitParts.firstOrNull()?.trim().orEmpty()
        return first
            .replace("的做法", "")
            .replace("怎么做好吃", "")
            .replace("家常做法", "")
            .trim()
            .ifBlank { cleaned }
    }

    private fun parseIngredientLine(line: String): Pair<String, Double> {
        val cleaned = line.replace("：", " ").replace(":", " ").trim()
        val numRegex = Regex("""(\d+(?:\.\d+)?)\s*(克|g|kg|千克|斤|两|毫升|ml|个|只|根|片|块|勺|汤匙|茶匙)?""", RegexOption.IGNORE_CASE)
        val numMatch = numRegex.find(cleaned)
        val rawName = (if (numMatch != null) cleaned.removeRange(numMatch.range) else cleaned)
            .replace(Regex("""(适量|少许|若干)"""), "")
            .trim()
            .take(18)
            .ifBlank { cleaned.take(18) }

        val grams = if (numMatch != null) {
            val v = numMatch.groupValues[1].toDoubleOrNull() ?: 10.0
            val unit = numMatch.groupValues[2].lowercase(Locale.ROOT)
            when (unit) {
                "kg", "千克" -> v * 1000.0
                "斤" -> v * 500.0
                "两" -> v * 50.0
                "克", "g", "毫升", "ml" -> v
                "勺", "汤匙" -> v * 15.0
                "茶匙" -> v * 5.0
                "个", "只", "根", "片", "块" -> (v * 60.0).coerceIn(10.0, 1000.0)
                else -> v.coerceIn(10.0, 2000.0)
            }
        } else if (cleaned.contains("半斤")) {
            250.0
        } else if (cleaned.contains("适量") || cleaned.contains("少许") || cleaned.contains("若干")) {
            5.0
        } else {
            50.0
        }
        return rawName to grams.coerceAtLeast(5.0)
    }

    private fun parseIsoDurationMinutes(iso: String): Int? {
        if (iso.isBlank()) return null
        val match = ISO_DURATION_REGEX.find(iso.trim()) ?: return null
        val hours = match.groupValues[1].toIntOrNull() ?: 0
        val mins = match.groupValues[2].toIntOrNull() ?: 0
        val total = hours * 60 + mins
        return total.takeIf { it > 0 }
    }

    private fun inferMealType(name: String): String = when {
        listOf("粥", "豆浆", "蛋饼", "三明治", "燕麦", "包子", "油条", "面包", "吐司").any { it in name } -> "BREAKFAST"
        else -> "LUNCH"
    }

    private fun inferDishRole(name: String): String = when {
        listOf("汤", "羹", "煲").any { it in name } -> "SOUP"
        listOf("粥", "面", "粉", "饭", "饼", "馒头", "饺").any { it in name } -> "MAIN"
        listOf("青菜", "白菜", "菠菜", "西兰花", "黄瓜", "茄子", "土豆", "豆腐", "木耳", "菌", "菇").any { it in name } -> "VEG"
        else -> "MEAT"
    }

    private fun parseCharset(contentType: String?): String {
        if (contentType == null) return "UTF-8"
        val match = Regex("""charset=([A-Za-z0-9_\-]+)""", RegexOption.IGNORE_CASE).find(contentType)
        return match?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT) ?: "UTF-8"
    }

    private fun cleanPlainText(input: String): String = decodeHtmlEntities(
        input
            .replace(SCRIPT_STYLE_REGEX, " ")
            .replace(TAG_REGEX, " ")
    ).replace(WHITESPACE_REGEX, " ").trim()

    private fun decodeHtmlEntities(input: String): String = input
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
}
