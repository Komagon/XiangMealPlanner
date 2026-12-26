package com.xiangmeal.planner.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xiangmeal.planner.ai.AiPantryCommand
import com.xiangmeal.planner.ai.AiProviderPreset
import com.xiangmeal.planner.ai.AiRecipeSuggestion
import com.xiangmeal.planner.domain.AiRecipeDraft
import com.xiangmeal.planner.domain.AiRecipeValidator
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.material.icons.filled.Close
import com.xiangmeal.planner.data.preferences.UserProfile
import com.xiangmeal.planner.ui.theme.SwissPanel
import com.xiangmeal.planner.ui.theme.SwissSectionHeader
import java.net.URI
import kotlin.math.roundToInt

private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2", "10.0.3.2")

private fun validateBaseUrl(url: String): String? {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return "请填写接口 Base URL"
    val parsed = runCatching { URI(trimmed) }.getOrNull()
        ?: return "URL 格式不正确，请检查是否包含非法字符"
    val scheme = parsed.scheme?.lowercase().orEmpty()
    val host = parsed.host?.lowercase().orEmpty()
    return when {
        scheme != "https" && scheme != "http" -> "地址需以 https 或 http 协议开头"
        host.isEmpty() -> "URL 缺少有效域名或主机地址"
        scheme == "http" && host !in LOOPBACK_HOSTS ->
            "非本机回环地址需使用 HTTPS（Android 默认拦截明文 HTTP）"
        else -> null
    }
}

/**
 * 「我的」设置页：AI 大模型接口配置面板（支持 OpenAI 兼容接口与本地 Ollama，参数仅保存在本地 DataStore）。
 */
@Composable
fun AiSettingsCard(
    savedProfile: UserProfile,
    aiLoading: Boolean,
    onSave: (enabled: Boolean, provider: AiProviderPreset, baseUrl: String, apiKey: String, model: String) -> Unit,
    onSaveAndTest: (enabled: Boolean, provider: AiProviderPreset, baseUrl: String, apiKey: String, model: String) -> Unit
) {
    var aiEnabled by remember { mutableStateOf(savedProfile.aiEnabled) }
    var aiProvider by remember { mutableStateOf(savedProfile.aiProvider) }
    var aiBaseUrl by remember { mutableStateOf(savedProfile.aiBaseUrl) }
    var aiApiKey by remember { mutableStateOf(savedProfile.aiApiKey) }
    var aiModel by remember { mutableStateOf(savedProfile.aiModel) }
    var showKey by remember { mutableStateOf(false) }
    var showErrors by remember { mutableStateOf(false) }

    LaunchedEffect(savedProfile) {
        aiEnabled = savedProfile.aiEnabled
        aiProvider = savedProfile.aiProvider
        aiBaseUrl = savedProfile.aiBaseUrl
        aiApiKey = savedProfile.aiApiKey
        aiModel = savedProfile.aiModel
    }

    val urlError = remember(aiBaseUrl, showErrors) {
        if (showErrors || aiBaseUrl.isNotBlank()) validateBaseUrl(aiBaseUrl) else null
    }
    val modelError = remember(aiModel, showErrors) {
        if (showErrors && aiModel.isBlank()) "请填写模型名称（如 deepseek-chat）" else null
    }
    val keyError = remember(aiApiKey, aiProvider, showErrors) {
        if (showErrors && aiProvider.requiresKey && aiApiKey.isBlank()) {
            "当前接口类型需要填写 API Key"
        } else {
            null
        }
    }
    val formValid = validateBaseUrl(aiBaseUrl) == null &&
        aiModel.isNotBlank() &&
        (!aiProvider.requiresKey || aiApiKey.isNotBlank())

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SwissSectionHeader(
            title = "AI 大模型设置",
            trailing = if (savedProfile.isAiConfigured) "已配置" else "未启用"
        )
        SwissPanel(modifier = Modifier.animateContentSize()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "启用 AI 增强功能",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "关闭或断网时自动使用本地离线排菜算法",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = aiEnabled, onCheckedChange = { aiEnabled = it })
                }

                if (savedProfile.apiKeyEncryptFailed) {
                    SwissPanel(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        borderColor = MaterialTheme.colorScheme.error
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = "密钥加密失败",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "本地密钥加密失败，为保护隐私未落盘保存 API Key。请检查设备锁屏或密钥库状态后重新输入。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = aiEnabled,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("接口类型", style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AiProviderPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = aiProvider == preset,
                                    onClick = {
                                        aiProvider = preset
                                        if (preset.defaultModel.isNotBlank()) {
                                            aiModel = preset.defaultModel
                                        }
                                    },
                                    shape = RoundedCornerShape(4.dp),
                                    label = { Text(preset.label, maxLines = 1) }
                                )
                            }
                        }

                        Text(
                            text = aiProvider.hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = aiBaseUrl,
                            onValueChange = { aiBaseUrl = it },
                            label = { Text("Base URL（通常以 /v1 结尾）") },
                            singleLine = true,
                            isError = urlError != null,
                            supportingText = urlError?.let { msg ->
                                { Text(msg, color = MaterialTheme.colorScheme.error) }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = aiModel,
                            onValueChange = { aiModel = it },
                            label = { Text("模型名称（如 deepseek-chat / qwen2.5:7b）") },
                            singleLine = true,
                            isError = modelError != null,
                            supportingText = modelError?.let { msg ->
                                { Text(msg, color = MaterialTheme.colorScheme.error) }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = aiApiKey,
                            onValueChange = { aiApiKey = it },
                            label = { Text(if (aiProvider.requiresKey) "API Key *" else "API Key（本地 Ollama 可留空）") },
                            singleLine = true,
                            isError = keyError != null,
                            supportingText = keyError?.let { msg ->
                                { Text(msg, color = MaterialTheme.colorScheme.error) }
                            },
                            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                IconButton(onClick = { showKey = !showKey }) {
                                    Icon(
                                        imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showKey) "隐藏密钥" else "显示密钥"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    showErrors = true
                                    if (formValid) {
                                        onSaveAndTest(aiEnabled, aiProvider, aiBaseUrl.trim(), aiApiKey.trim(), aiModel.trim())
                                    }
                                },
                                enabled = !aiLoading,
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                if (aiLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("测试中…", maxLines = 1)
                                } else {
                                    Text("测试连接", maxLines = 1)
                                }
                            }
                            Button(
                                onClick = {
                                    showErrors = true
                                    if (formValid) {
                                        onSave(aiEnabled, aiProvider, aiBaseUrl.trim(), aiApiKey.trim(), aiModel.trim())
                                    }
                                },
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("保存配置", maxLines = 1)
                            }
                        }

                        Text(
                            text = "隐私说明：API Key 经 Android Keystore 加密保存在设备本地 DataStore。AI 为可选功能；主动调用时，相关家庭概况、忌口/口味偏好、库存与本次输入会按功能发送到你填写的接口地址，第三方服务按其隐私政策处理。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (!aiEnabled && savedProfile.aiEnabled) {
                    Button(
                        onClick = { onSave(false, aiProvider, aiBaseUrl, aiApiKey, aiModel) },
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("确认关闭 AI 功能")
                    }
                }
            }
        }
    }
}

/**
 * 「食谱」页：AI 自然语言菜谱推荐面板。
 */
@Composable
fun AiRecipeAssistantCard(
    aiLoading: Boolean,
    suggestions: List<AiRecipeSuggestion>,
    planTabLabel: String,
    onRequest: (String) -> Unit,
    onAdopt: (AiRecipeSuggestion, Boolean, Boolean) -> Unit,
    onClear: () -> Unit,
    // 采纳前编辑草稿后重新校验所需的约束：忌口、家庭辣度上限、食材库里已有的食材名
    avoidTokens: List<String> = emptyList(),
    householdMaxSpice: Int = 3,
    existingIngredientNames: List<String> = emptyList()
) {
    var expanded by remember { mutableStateOf(false) }
    // 用户确认过「新建未匹配食材」的菜谱；确认前采纳按钮不可点
    var confirmedNew by remember { mutableStateOf(setOf<AiRecipeSuggestion>()) }
    var prompt by remember { mutableStateOf("") }
    // 正在编辑的草稿：未编辑的菜谱直接用原始推荐
    val drafts = remember { mutableStateMapOf<AiRecipeSuggestion, AiRecipeDraft>() }
    // 已完成编辑的内容：退出编辑后仍按改过的内容展示和采纳
    val edited = remember { mutableStateMapOf<AiRecipeSuggestion, AiRecipeSuggestion>() }

    SwissPanel(
        modifier = Modifier.animateContentSize(),
        borderColor = if (suggestions.isNotEmpty()) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "AI 智能推荐菜谱",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "收起" else "展开")
                }
            }

            AnimatedVisibility(
                visible = expanded || suggestions.isNotEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text("告诉 AI 你的想法（如：清淡点、消耗豆腐、15分钟快手菜）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onRequest(prompt) },
                            enabled = !aiLoading && prompt.isNotBlank(),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (aiLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("生成中…", maxLines = 1)
                            } else {
                                Text("生成推荐", maxLines = 1)
                            }
                        }
                        if (suggestions.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onClear,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text("清空", maxLines = 1)
                            }
                        }
                    }
                    if (prompt.isBlank()) {
                        Text(
                            text = "可以写：口味或忌口、想用掉的食材、能接受的烹饪时间、几个人吃。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (suggestions.isNotEmpty()) {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                        suggestions.forEach { original ->
                            val draft = drafts[original]
                            val base = edited[original] ?: original
                            // 编辑后用草稿重新校验；未编辑时沿用上一次的校验结果
                            val item = if (draft == null) base else {
                                val edited = draft.toSuggestion(base)
                                val check = AiRecipeValidator.check(
                                    edited, avoidTokens, householdMaxSpice, existingIngredientNames, exactFirst = true
                                )
                                edited.copy(validationIssues = check.issues, unmatchedIngredients = check.unmatchedIngredients)
                            }
                            val confirmed = original in confirmedNew
                            SwissPanel(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (draft == null) {
                                        Text(
                                            text = "${item.name} · ${item.cuisine} · ${item.cookMinutes}分钟",
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Text(
                                            text = item.reason,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                        if (item.ingredients.isNotEmpty()) {
                                            Text(
                                                text = "食材：" + item.ingredients.joinToString("、") {
                                                    "${it.name}${it.grams.roundToInt()}${it.unitLabel}"
                                                },
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFeatureSettings = "tnum"
                                                ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        // 采纳前把做法和辣度展示出来，用户可以先检查再决定
                                        Text(
                                            text = "辣度：${AiRecipeValidator.spiceLabel(item.spiceLevel)} · " +
                                                "${AiRecipeDraft.MEAL_TYPES.firstOrNull { it.first == item.mealType }?.second ?: "午餐"}" +
                                                when (item.dishRole) { "SOUP" -> " · 汤"; "MAIN" -> " · 主食"; "MEAT" -> " · 荤菜"; "VEG" -> " · 素菜"; else -> "" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "做法：${item.steps}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        Text(
                                            text = "正在编辑：改完点「完成编辑」，再采纳",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                        OutlinedTextField(
                                            value = draft.name,
                                            onValueChange = { drafts[original] = draft.copy(name = it) },
                                            label = { Text("菜名") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Text("辣度（家庭上限：${AiRecipeValidator.spiceLabel(householdMaxSpice)}）", style = MaterialTheme.typography.labelSmall)
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            listOf("清淡", "微辣", "中辣", "重辣").forEachIndexed { level, label ->
                                                FilterChip(
                                                    selected = draft.spiceLevel == level,
                                                    onClick = { drafts[original] = draft.copy(spiceLevel = level) },
                                                    label = { Text(label) }
                                                )
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            AiRecipeDraft.MEAL_TYPES.forEach { (value, label) ->
                                                FilterChip(
                                                    selected = draft.mealType == value,
                                                    onClick = { drafts[original] = draft.copy(mealType = value) },
                                                    label = { Text(label) }
                                                )
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                            AiRecipeDraft.DISH_ROLES.forEach { (value, label) ->
                                                FilterChip(
                                                    selected = draft.dishRole == value,
                                                    onClick = { drafts[original] = draft.copy(dishRole = value) },
                                                    label = { Text(label) }
                                                )
                                            }
                                        }
                                        Text("食材与克数（单位：克）", style = MaterialTheme.typography.labelSmall)
                                        draft.ingredientNames.forEachIndexed { index, ingName ->
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                OutlinedTextField(
                                                    value = ingName,
                                                    onValueChange = { drafts[original] = draft.updateIngredient(index, name = it) },
                                                    label = { Text("食材") },
                                                    singleLine = true,
                                                    modifier = Modifier.weight(2f)
                                                )
                                                OutlinedTextField(
                                                    value = draft.ingredientGramsText[index],
                                                    onValueChange = { drafts[original] = draft.updateIngredient(index, gramsText = it) },
                                                    label = { Text("克数") },
                                                    singleLine = true,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                IconButton(onClick = { drafts[original] = draft.withIngredientCount(draft.ingredientNames.size - 1) }) {
                                                    Icon(Icons.Default.Close, contentDescription = "删除这一行食材")
                                                }
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(onClick = { drafts[original] = draft.withIngredientCount(draft.ingredientNames.size + 1) }) {
                                                Text("加一行食材")
                                            }
                                        }
                                        OutlinedTextField(
                                            value = draft.steps,
                                            onValueChange = { drafts[original] = draft.copy(steps = it) },
                                            label = { Text("做法步骤") },
                                            minLines = 3,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = { drafts.remove(original) },
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text("放弃修改", maxLines = 1)
                                            }
                                            Button(
                                                onClick = { edited[original] = item; drafts.remove(original) },
                                                enabled = draft != null && item.validationIssues.isEmpty(),
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text("完成编辑", maxLines = 1)
                                            }
                                        }
                                    }
                                    if (item.validationIssues.isNotEmpty()) {
                                        Text(
                                            text = "不能采纳：" + item.validationIssues.joinToString("；"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    if (item.unmatchedIngredients.isNotEmpty()) {
                                        Text(
                                            text = "食材库里没有：${item.unmatchedIngredients.joinToString("、")}" +
                                                if (confirmed) "（已确认新建，营养按未知处理）" else "（采纳会新建这些食材，营养未知，请确认）",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (confirmed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.secondary
                                        )
                                        if (!confirmed) {
                                            TextButton(
                                                onClick = { confirmedNew = confirmedNew + original },
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text("确认新建这些食材", maxLines = 1)
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val canAdopt = item.validationIssues.isEmpty() &&
                                        (item.unmatchedIngredients.isEmpty() || confirmed)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { drafts[original] = AiRecipeDraft.from(base) },
                                            enabled = draft == null,
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text("编辑", maxLines = 1)
                                        }
                                        Button(
                                            onClick = { onAdopt(item, true, confirmed) },
                                            enabled = canAdopt && draft == null,
                                            shape = RoundedCornerShape(4.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("加入$planTabLabel", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        OutlinedButton(
                                            onClick = { onAdopt(item, false, confirmed) },
                                            enabled = canAdopt && draft == null,
                                            shape = RoundedCornerShape(4.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("仅存名单", maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 「库存」页：AI 自然语言库存管理面板。
 */
@Composable
fun AiPantryAssistantCard(
    aiLoading: Boolean,
    draftCommands: List<AiPantryCommand>,
    onParse: (String) -> Unit,
    onApply: () -> Unit,
    onClearDrafts: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var showEmptyError by remember { mutableStateOf(false) }

    SwissPanel(
        modifier = Modifier.animateContentSize(),
        borderColor = if (draftCommands.isNotEmpty()) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "AI 一句话管库存",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            OutlinedTextField(
                value = input,
                onValueChange = {
                    input = it
                    if (it.isNotBlank()) showEmptyError = false
                },
                label = { Text("例：买了半斤牛肉和两个番茄，青椒放坏了") },
                singleLine = true,
                isError = showEmptyError && input.isBlank(),
                supportingText = if (showEmptyError && input.isBlank()) {
                    { Text("请先描述库存变动再点击解析", color = MaterialTheme.colorScheme.error) }
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    if (input.isBlank()) {
                        showEmptyError = true
                    } else {
                        onParse(input.trim())
                    }
                },
                enabled = !aiLoading,
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (aiLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("解析中…", maxLines = 1)
                } else {
                    Text("AI 解析库存变动", maxLines = 1)
                }
            }

            AnimatedVisibility(
                visible = draftCommands.isNotEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                    Text(
                        text = "待确认变更（${draftCommands.size} 项）",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    draftCommands.forEach { cmd ->
                        val isDelete = cmd.action.equals("DELETE", ignoreCase = true)
                        val isUpdate = cmd.action.equals("UPDATE", ignoreCase = true)
                        val actionLabel = when {
                            isDelete -> "删除"
                            isUpdate -> "改为"
                            else -> "增加"
                        }
                        val icon = when {
                            isDelete -> Icons.Default.DeleteOutline
                            isUpdate -> Icons.Default.Edit
                            else -> Icons.Default.AddCircleOutline
                        }
                        val detail = if (isDelete) {
                            "$actionLabel ${cmd.name}"
                        } else {
                            val base = "$actionLabel ${cmd.name} ${cmd.grams.roundToInt()}${cmd.unitLabel}（${cmd.category}/${cmd.storageType}）"
                            if (cmd.matchedName != null && !cmd.matchedName.equals(cmd.name, ignoreCase = true)) {
                                "$base，关联食材库「${cmd.matchedName}」"
                            } else if (cmd.matchedName == null && !isDelete) {
                                "$base，新食材"
                            } else base
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = actionLabel,
                                tint = if (isDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (isDelete) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                onApply()
                                input = ""
                            },
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("确认执行", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onClearDrafts,
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("取消", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
