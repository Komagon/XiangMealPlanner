package com.xiangmeal.planner.domain

import com.xiangmeal.planner.ai.AiPantryCommand
import com.xiangmeal.planner.data.local.dao.IngredientDao
import com.xiangmeal.planner.data.local.dao.PantryLotDao
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.PantryLotEntity

/**
 * 把整理过的 AI 库存指令（[AiDataRules.normalizePantryCommands] 的结果）写到批次库存。
 * 调用方负责放进数据库事务，并保证同一批指令只执行一次（[AiPantryDraftGate]）。
 *
 * - ADD：追加一条新批次，原有批次的数量和到期日都不动；
 * - UPDATE：把未过期总量调成指令量，优先保留到期日早的批次；需要增加时只追加一条新批次，
 *   已有批次的到期日一律不刷新；
 * - DELETE：删除该食材的全部批次。
 */
private const val GRAMS_EPSILON = 1e-9

class AiPantryApplier(
    private val ingredientDao: IngredientDao,
    private val pantryDao: PantryLotDao,
    private val todayEpochDay: Long
) {
    data class Outcome(val appliedCount: Int, val skipped: List<String>)

    suspend fun apply(commands: List<AiPantryCommand>): Outcome {
        val allIngredients = ingredientDao.getAll().toMutableList()
        val normalization = AiDataRules.normalizePantryCommands(commands, allIngredients)
        if (normalization.rejected.isNotEmpty()) {
            return Outcome(0, normalization.rejected)
        }
        val safeCommands = normalization.accepted
        if (safeCommands.isEmpty()) return Outcome(0, emptyList())

        var applied = 0
        val skipped = mutableListOf<String>()
        var nextIngredientId = maxOf((ingredientDao.getMaxId() ?: 0L) + 1L, 1000L)

        for (cmd in safeCommands) {
            val shelfLife = cmd.shelfLifeDays.coerceIn(1, 365)
            val targetId = when (cmd.action.uppercase()) {
                "DELETE" -> {
                    val existing = AiDataRules.findByName(allIngredients, cmd.name) { it.name }
                    if (existing == null) {
                        skipped += "${cmd.name}：食材库里没有，未删除"
                    } else {
                        pantryDao.deleteByIngredient(existing.id)
                        applied++
                    }
                    continue
                }
                "ADD", "UPDATE" -> {
                    val existing = AiDataRules.findByName(allIngredients, cmd.name) { it.name }
                    if (existing != null) {
                        existing.id
                    } else {
                        // AI 指令新建的食材营养未知：全部写 null，不把 AI 内容当营养数据
                        val created = IngredientEntity(
                            id = nextIngredientId++,
                            name = cmd.name.trim(),
                            category = cmd.category.ifBlank { "蔬菜" },
                            unitLabel = "克",
                            caloriesPer100g = null,
                            proteinPer100g = null,
                            carbsPer100g = null,
                            fatPer100g = null,
                            fiberPer100g = null,
                            sodiumMgPer100g = null,
                            shelfLifeDays = shelfLife,
                            storageType = cmd.storageType.ifBlank { "冷藏" }
                        )
                        ingredientDao.insert(created)
                        allIngredients.add(created)
                        created.id
                    }
                }
                else -> {
                    skipped += "${cmd.name}：无法识别的操作「${cmd.action}」"
                    continue
                }
            }

            if (cmd.action.equals("ADD", ignoreCase = true)) {
                if (cmd.grams > 0.0) {
                    pantryDao.insert(
                        PantryLotEntity(
                            ingredientId = targetId,
                            gramsAvailable = cmd.grams,
                            updatedAtEpochDay = todayEpochDay,
                            expireAtEpochDay = todayEpochDay + shelfLife
                        )
                    )
                }
                applied++
            } else {
                setTotalGrams(targetId, cmd.grams, shelfLife)
                applied++
            }
        }
        return Outcome(applied, skipped)
    }

    /** 把未过期总量设为 [targetGrams]，不改动已有批次的到期日 */
    private suspend fun setTotalGrams(ingredientId: Long, targetGrams: Double, shelfLifeDays: Int) {
        val lots = pantryDao.getByIngredient(ingredientId)
        val usable = PantryLotRules.availableLots(lots, ingredientId, todayEpochDay) // 未过期，按到期日升序
        val current = usable.sumOf { it.gramsAvailable }
        val diff = targetGrams - current
        when {
            targetGrams <= 0.0 -> pantryDao.deleteByIngredient(ingredientId)
            diff > GRAMS_EPSILON -> pantryDao.insert(
                PantryLotEntity(
                    ingredientId = ingredientId,
                    gramsAvailable = diff,
                    updatedAtEpochDay = todayEpochDay,
                    expireAtEpochDay = todayEpochDay + shelfLifeDays
                )
            )
            diff < -GRAMS_EPSILON -> {
                // 多出的部分从到期日最早的批次里减，减完即删；不会出现负数
                val plan = PantryLotRules.planFefo(lots, ingredientId, -diff, todayEpochDay)
                plan.updatedLots.forEach { pantryDao.updateGrams(it.id, it.gramsAvailable, todayEpochDay) }
                plan.deletedLotIds.forEach { pantryDao.delete(it) }
            }
        }
    }
}
