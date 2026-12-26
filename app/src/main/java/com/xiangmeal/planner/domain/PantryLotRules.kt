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
    val updatedAtEpochDay: Long,
    /** 今天到期且仍有剩余的批次克数：今天仍算可用，明天起不能再抵扣 */
    val expiresTodayGrams: Double = 0.0
)

/** 批次的到期状态。今天到期且还有剩余的批次单独标出，提醒今天用掉或补买；已过期的不标成今天到期 */
enum class LotExpiryStatus { EXPIRED, EXPIRES_TODAY, FRESH }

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

    /**
     * 到期标注口径：到期日早于今天 = 已过期（原有展示不变）；
     * 到期日等于今天且仍有剩余 = 今天到期；到期日等于今天但已用完、或今天之后到期 = 不标注。
     */
    fun expiryStatus(lot: PantryLotEntity, todayEpochDay: Long): LotExpiryStatus = when {
        isExpired(lot, todayEpochDay) -> LotExpiryStatus.EXPIRED
        lot.expireAtEpochDay == todayEpochDay && lot.gramsAvailable > EPSILON -> LotExpiryStatus.EXPIRES_TODAY
        else -> LotExpiryStatus.FRESH
    }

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
                    updatedAtEpochDay = sameIngredient.maxOf { it.updatedAtEpochDay },
                    expiresTodayGrams = fresh.filter { expiryStatus(it, todayEpochDay) == LotExpiryStatus.EXPIRES_TODAY }
                        .sumOf { it.gramsAvailable }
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
