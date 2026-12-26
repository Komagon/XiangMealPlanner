package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.PantryLotEntity

/**
 * 按食材汇总后的库存（采购抵扣、排菜临期加分读取的视图）。
 * [gramsAvailable] 只统计未过期批次；已过期批次单独记在 [expiredGrams]，不参与抵扣，只用于提示。
 */
data class PantryStock(
    val ingredientId: Long,
    val gramsAvailable: Double,
    val expiredGrams: Double,
    /** 未过期批次里最近的到期日；没有未过期批次时为 [Long.MAX_VALUE] */
    val expireAtEpochDay: Long,
    val updatedAtEpochDay: Long
)

/** 先到期先使用（FEFO）的扣减计划：改动的批次（到期日不变）与被扣空的批次 */
data class FefoPlan(
    val consumedGrams: Double,
    val updatedLots: List<PantryLotEntity>,
    val deletedLotIds: List<Long>
)

object PantryLotRules {
    private const val EPSILON = 1e-9

    /** 统一口径：食材到期当天算可用；只有到期日早于今天的批次才算过期 */
    fun isExpired(lot: PantryLotEntity, todayEpochDay: Long): Boolean = lot.expireAtEpochDay < todayEpochDay

    /** 批次可用 = 未过期且有数量 */
    fun isAvailable(lot: PantryLotEntity, todayEpochDay: Long): Boolean =
        lot.gramsAvailable > EPSILON && !isExpired(lot, todayEpochDay)

    /** 某种食材的可用批次，按到期日从近到远（同到期日按批次 id 稳定排序） */
    fun availableLots(lots: List<PantryLotEntity>, ingredientId: Long, todayEpochDay: Long): List<PantryLotEntity> =
        lots.filter { it.ingredientId == ingredientId && isAvailable(it, todayEpochDay) }
            .sortedWith(compareBy({ it.expireAtEpochDay }, { it.id }))

    /** 把批次按食材汇总成库存视图；只有过期批次的食材也会保留一行（gramsAvailable = 0） */
    fun aggregate(lots: List<PantryLotEntity>, todayEpochDay: Long): Map<Long, PantryStock> {
        return lots.filter { it.gramsAvailable > EPSILON }
            .groupBy { it.ingredientId }
            .mapValues { (_, sameIngredient) ->
                val fresh = sameIngredient.filter { !isExpired(it, todayEpochDay) }
                val expired = sameIngredient.filter { isExpired(it, todayEpochDay) }
                PantryStock(
                    ingredientId = sameIngredient.first().ingredientId,
                    gramsAvailable = fresh.sumOf { it.gramsAvailable },
                    expiredGrams = expired.sumOf { it.gramsAvailable },
                    expireAtEpochDay = fresh.minOfOrNull { it.expireAtEpochDay } ?: Long.MAX_VALUE,
                    updatedAtEpochDay = sameIngredient.maxOf { it.updatedAtEpochDay }
                )
            }
    }

    /**
     * 计算从 [ingredientId] 的未过期批次里按 FEFO 扣减 [grams] 的计划。
     * 不会产生负库存：库存不足时只扣到现有可用量，实际扣减量见 [FefoPlan.consumedGrams]。
     */
    fun planFefo(lots: List<PantryLotEntity>, ingredientId: Long, grams: Double, todayEpochDay: Long): FefoPlan {
        if (grams <= 0.0 || ingredientId <= 0L) return FefoPlan(0.0, emptyList(), emptyList())
        var remaining = grams
        val updated = mutableListOf<PantryLotEntity>()
        val deleted = mutableListOf<Long>()
        for (lot in availableLots(lots, ingredientId, todayEpochDay)) {
            if (remaining <= EPSILON) break
            val take = minOf(lot.gramsAvailable, remaining)
            val left = lot.gramsAvailable - take
            if (left > EPSILON) {
                updated += lot.copy(gramsAvailable = left, updatedAtEpochDay = todayEpochDay)
            } else {
                deleted += lot.id
            }
            remaining -= take
        }
        return FefoPlan(grams - remaining.coerceAtLeast(0.0), updated, deleted)
    }
}
