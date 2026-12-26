package com.xiangmeal.planner.domain

import com.xiangmeal.planner.ai.AiPantryCommand
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * AI 返回数据进入本地库之前的通用规则：名称标准化、单位换算、指令去重。
 * 全部是纯函数，便于单独测试；不在这里做任何写库操作。
 */
object AiDataRules {

    /** 单条库存指令允许的最大克数（5 公斤），超过视为 AI 数值异常，不执行 */
    const val MAX_COMMAND_GRAMS = 5000.0

    private val WEIGHT_UNITS: Map<String, Double> = mapOf(
        "克" to 1.0, "g" to 1.0, "公克" to 1.0,
        "斤" to 500.0, "两" to 50.0,
        "公斤" to 1000.0, "千克" to 1000.0, "kg" to 1000.0, "kG" to 1000.0, "KG" to 1000.0
    )

    /** 去掉首尾空白、全部空白字符，统一小写与全角字符后用于比较；展示时仍用原名 */
    fun normalizeName(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw.trim()) {
            if (ch.isWhitespace()) continue
            var c = ch
            if (c in '０'..'９') c = '0' + (c - '０')
            if (c in 'Ａ'..'Ｚ') c = 'a' + (c - 'Ａ')
            if (c in 'ａ'..'ｚ') c = 'a' + (c - 'ａ')
            sb.append(c.lowercaseChar())
        }
        return sb.toString()
    }

    /** 先按原名忽略大小写匹配，再按标准化名称匹配；都没有返回 null */
    fun <T> findByName(items: List<T>, rawName: String, nameOf: (T) -> String): T? {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) return null
        items.firstOrNull { nameOf(it).equals(trimmed, ignoreCase = true) }?.let { return it }
        val key = normalizeName(trimmed)
        return items.firstOrNull { normalizeName(nameOf(it)) == key }
    }

    /**
     * 把 AI 给的「数量 + 单位」换算成克。只有重量单位能换算；「个 / 根 / 盒 / 袋 / 毫升」等无法可靠换算的单位
     * 返回 null，调用方必须提示用户而不是照数字入库。数量不在 (0, MAX_COMMAND_GRAMS] 内也返回 null。
     */
    fun toGrams(quantity: Double, unitLabel: String): Double? {
        val factor = WEIGHT_UNITS[unitLabel.trim()] ?: return null
        val grams = quantity * factor
        if (grams.isNaN() || grams.isInfinite() || grams <= 0.0 || grams > MAX_COMMAND_GRAMS) return null
        return grams
    }

    fun isKnownWeightUnit(unitLabel: String): Boolean = WEIGHT_UNITS.containsKey(unitLabel.trim())

    data class PantryNormalization(
        /** 可执行的指令：已换算成克、同一食材已合并，unitLabel 统一为「克」 */
        val accepted: List<AiPantryCommand>,
        /** 无法执行的指令及原因，逐条展示给用户 */
        val rejected: List<String>
    )

    /**
     * 库存指令落地前的整理：
     * 1. 名称优先关联食材库（原名 → 标准化名），关联结果写进 [AiPantryCommand.matchedName]，新食材为 null；
     * 2. action 必须明确为 ADD / UPDATE / DELETE；ADD / UPDATE 必须提供合法数量和重量单位；
     * 3. DELETE 必须是明确 action，不从缺失数量或 UPDATE 0 推断；
     * 4. 同一批里同一食材的多条指令合并：ADD + ADD 数量相加，其它情况后一条覆盖前一条。
     */
    fun normalizePantryCommands(raw: List<AiPantryCommand>, existingIngredients: List<IngredientEntity>): PantryNormalization {
        val accepted = LinkedHashMap<String, AiPantryCommand>()
        val rejected = mutableListOf<String>()
        val blockedKeys = mutableSetOf<String>()
        raw.forEach { cmd ->
            val name = cmd.name.trim()
            val action = cmd.action.trim().uppercase()
            if (action !in setOf("ADD", "UPDATE", "DELETE")) {
                rejected += "${name.ifEmpty { "未知食材" }}：无法识别的操作「${cmd.action}」"
                return@forEach
            }
            if (name.isEmpty()) {
                rejected += "食材名为空，已跳过"
                return@forEach
            }
            val matched = findByName(existingIngredients, name) { it.name }
            val key = matched?.let { "id:${it.id}" } ?: "name:${normalizeName(name)}"
            if (key in blockedKeys) return@forEach
            val grams = if (action == "DELETE") {
                0.0
            } else {
                val g = toGrams(cmd.grams, cmd.unitLabel)
                if (g == null) {
                    val reason = if (isKnownWeightUnit(cmd.unitLabel)) {
                        "数量 ${cmd.grams}${cmd.unitLabel} 必须大于 0 且不超过 ${MAX_COMMAND_GRAMS.toInt()} 克"
                    } else {
                        "单位「${cmd.unitLabel}」无法换算成克"
                    }
                    rejected += "$name：$reason，请在库存页手动录入"
                    return@forEach
                }
                g
            }
            val normalized = cmd.copy(
                name = matched?.name ?: name,
                matchedName = matched?.name,
                action = action,
                grams = grams,
                unitLabel = "克"
            )
            val previous = accepted[key]
            accepted[key] = if (previous?.action == "ADD" && normalized.action == "ADD") {
                val combinedGrams = previous.grams + normalized.grams
                if (!combinedGrams.isFinite() || combinedGrams > MAX_COMMAND_GRAMS) {
                    accepted.remove(key)
                    blockedKeys += key
                    rejected += "$name：同批增加后的总量超过 ${MAX_COMMAND_GRAMS.toInt()} 克，请拆分后手动录入"
                    return@forEach
                }
                previous.copy(grams = combinedGrams, shelfLifeDays = normalized.shelfLifeDays)
            } else {
                normalized
            }
        }
        return PantryNormalization(accepted.values.toList(), rejected)
    }
}

/**
 * 库存指令草稿的「取用闸门」：AI 解析结果先放进这里，执行时必须通过 [tryTake] 取走。
 * 草稿被取走后立即清空，同一条指令不可能被取两次；上一批还在执行时 [tryTake] 返回 null。
 * 这是修复 A-05（指令重复执行导致重复累加）的核心，ViewModel 只负责调用。
 */
class AiPantryDraftGate {
    private val mutex = Mutex()
    private var draft: List<AiPantryCommand> = emptyList()

    fun setDraft(commands: List<AiPantryCommand>) {
        draft = commands
    }

    fun clearDraft() {
        draft = emptyList()
    }

    /** 取走当前草稿并加锁；没有草稿或正在执行时返回 null。调用方必须在 [release] 中解锁 */
    suspend fun tryTake(): List<AiPantryCommand>? = mutex.tryLock().let { locked ->
        if (!locked) return null
        if (draft.isEmpty()) {
            mutex.unlock()
            return null
        }
        val taken = draft
        draft = emptyList()
        taken
    }

    fun release() {
        if (mutex.isLocked) mutex.unlock()
    }

    suspend fun awaitIdle() {
        mutex.withLock { }
    }
}
