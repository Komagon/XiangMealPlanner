package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.local.entity.IngredientNutritionState

data class IngredientAmount(
    val ingredient: IngredientEntity,
    val grams: Double
)

/**
 * 26 项营养素合计（每份/每日/菜谱总量）。
 * 仅作汇总载体；判断是否达标或缺乏时必须结合 [NutrientCoverage] 检查是否有缺失数据。
 */
data class NutritionTotals(
    val calories: Double = 0.0,
    val protein: Double = 0.0,
    val carbs: Double = 0.0,
    val fat: Double = 0.0,
    val saturatedFat: Double = 0.0,
    val transFat: Double = 0.0,
    val fiber: Double = 0.0,
    val sodiumMg: Double = 0.0,
    val calciumMg: Double = 0.0,
    val ironMg: Double = 0.0,
    val potassiumMg: Double = 0.0,
    val magnesiumMg: Double = 0.0,
    val zincMg: Double = 0.0,
    val phosphorusMg: Double = 0.0,
    val iodineUg: Double = 0.0,
    val seleniumUg: Double = 0.0,
    val vitaminAUgRae: Double = 0.0,
    val vitaminB1Mg: Double = 0.0,
    val vitaminB2Mg: Double = 0.0,
    val vitaminB6Mg: Double = 0.0,
    val vitaminB12Ug: Double = 0.0,
    val vitaminCMg: Double = 0.0,
    val vitaminDUg: Double = 0.0,
    val vitaminEMg: Double = 0.0,
    val vitaminKUg: Double = 0.0,
    val folateUg: Double = 0.0
)

/** 单个营养素在已核实数据下的覆盖度（按重量占比与食材项数） */
data class NutrientCoverage(
    val totalIngredientCount: Int,
    val coveredIngredientCount: Int,
    val totalGrams: Double,
    val coveredGrams: Double
) {
    val weightRatio: Double
        get() = if (totalGrams > 0.0) (coveredGrams / totalGrams).coerceIn(0.0, 1.0) else 0.0
    val isComplete: Boolean
        get() = totalIngredientCount > 0 && coveredIngredientCount == totalIngredientCount
}

data class NutritionSummary(
    val verified: NutritionTotals,
    val unverifiedReference: NutritionTotals,
    val estimated: NutritionTotals = NutritionTotals(),
    val unknownIngredients: List<IngredientEntity>,
    val unverifiedReferenceIngredients: List<IngredientEntity>,
    val estimatedIngredients: List<IngredientEntity> = emptyList(),
    val invalidIngredients: List<IngredientEntity> = emptyList(),
    /** 按营养素键名（如 "calciumMg"）记录已核实数据的覆盖度 */
    val verifiedCoverage: Map<String, NutrientCoverage> = emptyMap()
) {
    val hasUnknownNutrition: Boolean get() = unknownIngredients.isNotEmpty()
    val hasUnverifiedReferenceNutrition: Boolean get() = unverifiedReferenceIngredients.isNotEmpty()
    val hasEstimatedNutrition: Boolean get() = estimatedIngredients.isNotEmpty()
    val hasInvalidNutrition: Boolean get() = invalidIngredients.isNotEmpty()
    val hasIncompleteNutrition: Boolean
        get() = hasUnknownNutrition ||
            hasUnverifiedReferenceNutrition ||
            hasEstimatedNutrition ||
            hasInvalidNutrition

    /** 某项营养素是否具备完整已核实数据，可用于确定性达标/缺乏判断 */
    fun isVerifiedComplete(nutrientKey: String): Boolean =
        verifiedCoverage[nutrientKey]?.isComplete == true
}

object NutritionSummaryRules {
    const val KEY_CALORIES = "calories"
    const val KEY_PROTEIN = "protein"
    const val KEY_CARBS = "carbs"
    const val KEY_FAT = "fat"
    const val KEY_SATURATED_FAT = "saturatedFat"
    const val KEY_TRANS_FAT = "transFat"
    const val KEY_FIBER = "fiber"
    const val KEY_SODIUM_MG = "sodiumMg"
    const val KEY_CALCIUM_MG = "calciumMg"
    const val KEY_IRON_MG = "ironMg"
    const val KEY_POTASSIUM_MG = "potassiumMg"
    const val KEY_MAGNESIUM_MG = "magnesiumMg"
    const val KEY_ZINC_MG = "zincMg"
    const val KEY_PHOSPHORUS_MG = "phosphorusMg"
    const val KEY_IODINE_UG = "iodineUg"
    const val KEY_SELENIUM_UG = "seleniumUg"
    const val KEY_VITAMIN_A_UG_RAE = "vitaminAUgRae"
    const val KEY_VITAMIN_B1_MG = "vitaminB1Mg"
    const val KEY_VITAMIN_B2_MG = "vitaminB2Mg"
    const val KEY_VITAMIN_B6_MG = "vitaminB6Mg"
    const val KEY_VITAMIN_B12_UG = "vitaminB12Ug"
    const val KEY_VITAMIN_C_MG = "vitaminCMg"
    const val KEY_VITAMIN_D_UG = "vitaminDUg"
    const val KEY_VITAMIN_E_MG = "vitaminEMg"
    const val KEY_VITAMIN_K_UG = "vitaminKUg"
    const val KEY_FOLATE_UG = "folateUg"

    private data class FieldAccessor(
        val key: String,
        val read: (IngredientEntity) -> Double?
    )

    private val FIELD_ACCESSORS = listOf(
        FieldAccessor(KEY_CALORIES) { it.caloriesPer100g },
        FieldAccessor(KEY_PROTEIN) { it.proteinPer100g },
        FieldAccessor(KEY_CARBS) { it.carbsPer100g },
        FieldAccessor(KEY_FAT) { it.fatPer100g },
        FieldAccessor(KEY_SATURATED_FAT) { it.saturatedFatPer100g },
        FieldAccessor(KEY_TRANS_FAT) { it.transFatPer100g },
        FieldAccessor(KEY_FIBER) { it.fiberPer100g },
        FieldAccessor(KEY_SODIUM_MG) { it.sodiumMgPer100g },
        FieldAccessor(KEY_CALCIUM_MG) { it.calciumMgPer100g },
        FieldAccessor(KEY_IRON_MG) { it.ironMgPer100g },
        FieldAccessor(KEY_POTASSIUM_MG) { it.potassiumMgPer100g },
        FieldAccessor(KEY_MAGNESIUM_MG) { it.magnesiumMgPer100g },
        FieldAccessor(KEY_ZINC_MG) { it.zincMgPer100g },
        FieldAccessor(KEY_PHOSPHORUS_MG) { it.phosphorusMgPer100g },
        FieldAccessor(KEY_IODINE_UG) { it.iodineUgPer100g },
        FieldAccessor(KEY_SELENIUM_UG) { it.seleniumUgPer100g },
        FieldAccessor(KEY_VITAMIN_A_UG_RAE) { it.vitaminAUgRaePer100g },
        FieldAccessor(KEY_VITAMIN_B1_MG) { it.vitaminB1MgPer100g },
        FieldAccessor(KEY_VITAMIN_B2_MG) { it.vitaminB2MgPer100g },
        FieldAccessor(KEY_VITAMIN_B6_MG) { it.vitaminB6MgPer100g },
        FieldAccessor(KEY_VITAMIN_B12_UG) { it.vitaminB12UgPer100g },
        FieldAccessor(KEY_VITAMIN_C_MG) { it.vitaminCMgPer100g },
        FieldAccessor(KEY_VITAMIN_D_UG) { it.vitaminDUgPer100g },
        FieldAccessor(KEY_VITAMIN_E_MG) { it.vitaminEMgPer100g },
        FieldAccessor(KEY_VITAMIN_K_UG) { it.vitaminKUgPer100g },
        FieldAccessor(KEY_FOLATE_UG) { it.folateUgPer100g }
    )

    fun summarize(amounts: Iterable<IngredientAmount>): NutritionSummary {
        val verified = MutableTotals()
        val reference = MutableTotals()
        val estimated = MutableTotals()
        val unknownIngredients = linkedMapOf<Long, IngredientEntity>()
        val unverifiedIngredients = linkedMapOf<Long, IngredientEntity>()
        val estimatedIngredients = linkedMapOf<Long, IngredientEntity>()
        val invalidIngredients = linkedMapOf<Long, IngredientEntity>()

        var totalEntryCount = 0
        var totalGrams = 0.0
        val coveredEntryCount = HashMap<String, Int>(FIELD_ACCESSORS.size)
        val coveredGrams = HashMap<String, Double>(FIELD_ACCESSORS.size)

        amounts.forEach { amount ->
            val grams = amount.grams
            if (!grams.isFinite() || grams <= 0.0) return@forEach

            totalEntryCount++
            totalGrams += grams

            val ingredient = amount.ingredient
            val totals = when (ingredient.nutritionState) {
                IngredientNutritionState.VERIFIED -> {
                    FIELD_ACCESSORS.forEach { accessor ->
                        val v = accessor.read(ingredient)
                        if (v != null && v.isFinite() && v >= 0.0) {
                            coveredEntryCount[accessor.key] = (coveredEntryCount[accessor.key] ?: 0) + 1
                            coveredGrams[accessor.key] = (coveredGrams[accessor.key] ?: 0.0) + grams
                        }
                    }
                    verified
                }
                IngredientNutritionState.UNVERIFIED_REFERENCE -> {
                    unverifiedIngredients[ingredient.id] = ingredient
                    reference
                }
                IngredientNutritionState.ESTIMATED -> {
                    estimatedIngredients[ingredient.id] = ingredient
                    estimated
                }
                IngredientNutritionState.UNKNOWN -> {
                    unknownIngredients[ingredient.id] = ingredient
                    null
                }
                IngredientNutritionState.INVALID -> {
                    invalidIngredients[ingredient.id] = ingredient
                    null
                }
            } ?: return@forEach

            val factor = grams / 100.0
            totals.calories += contribution(ingredient.caloriesPer100g, factor)
            totals.protein += contribution(ingredient.proteinPer100g, factor)
            totals.carbs += contribution(ingredient.carbsPer100g, factor)
            totals.fat += contribution(ingredient.fatPer100g, factor)
            totals.saturatedFat += contribution(ingredient.saturatedFatPer100g, factor)
            totals.transFat += contribution(ingredient.transFatPer100g, factor)
            totals.fiber += contribution(ingredient.fiberPer100g, factor)
            totals.sodiumMg += contribution(ingredient.sodiumMgPer100g, factor)
            totals.calciumMg += contribution(ingredient.calciumMgPer100g, factor)
            totals.ironMg += contribution(ingredient.ironMgPer100g, factor)
            totals.potassiumMg += contribution(ingredient.potassiumMgPer100g, factor)
            totals.magnesiumMg += contribution(ingredient.magnesiumMgPer100g, factor)
            totals.zincMg += contribution(ingredient.zincMgPer100g, factor)
            totals.phosphorusMg += contribution(ingredient.phosphorusMgPer100g, factor)
            totals.iodineUg += contribution(ingredient.iodineUgPer100g, factor)
            totals.seleniumUg += contribution(ingredient.seleniumUgPer100g, factor)
            totals.vitaminAUgRae += contribution(ingredient.vitaminAUgRaePer100g, factor)
            totals.vitaminB1Mg += contribution(ingredient.vitaminB1MgPer100g, factor)
            totals.vitaminB2Mg += contribution(ingredient.vitaminB2MgPer100g, factor)
            totals.vitaminB6Mg += contribution(ingredient.vitaminB6MgPer100g, factor)
            totals.vitaminB12Ug += contribution(ingredient.vitaminB12UgPer100g, factor)
            totals.vitaminCMg += contribution(ingredient.vitaminCMgPer100g, factor)
            totals.vitaminDUg += contribution(ingredient.vitaminDUgPer100g, factor)
            totals.vitaminEMg += contribution(ingredient.vitaminEMgPer100g, factor)
            totals.vitaminKUg += contribution(ingredient.vitaminKUgPer100g, factor)
            totals.folateUg += contribution(ingredient.folateUgPer100g, factor)
        }

        val coverage = FIELD_ACCESSORS.associate { accessor ->
            accessor.key to NutrientCoverage(
                totalIngredientCount = totalEntryCount,
                coveredIngredientCount = coveredEntryCount[accessor.key] ?: 0,
                totalGrams = totalGrams,
                coveredGrams = coveredGrams[accessor.key] ?: 0.0
            )
        }

        return NutritionSummary(
            verified = verified.toTotals(),
            unverifiedReference = reference.toTotals(),
            estimated = estimated.toTotals(),
            unknownIngredients = unknownIngredients.values.toList(),
            unverifiedReferenceIngredients = unverifiedIngredients.values.toList(),
            estimatedIngredients = estimatedIngredients.values.toList(),
            invalidIngredients = invalidIngredients.values.toList(),
            verifiedCoverage = coverage
        )
    }

    private fun contribution(per100g: Double?, factor: Double): Double =
        per100g?.takeIf { it.isFinite() && it >= 0.0 }?.times(factor) ?: 0.0

    private class MutableTotals {
        var calories = 0.0
        var protein = 0.0
        var carbs = 0.0
        var fat = 0.0
        var saturatedFat = 0.0
        var transFat = 0.0
        var fiber = 0.0
        var sodiumMg = 0.0
        var calciumMg = 0.0
        var ironMg = 0.0
        var potassiumMg = 0.0
        var magnesiumMg = 0.0
        var zincMg = 0.0
        var phosphorusMg = 0.0
        var iodineUg = 0.0
        var seleniumUg = 0.0
        var vitaminAUgRae = 0.0
        var vitaminB1Mg = 0.0
        var vitaminB2Mg = 0.0
        var vitaminB6Mg = 0.0
        var vitaminB12Ug = 0.0
        var vitaminCMg = 0.0
        var vitaminDUg = 0.0
        var vitaminEMg = 0.0
        var vitaminKUg = 0.0
        var folateUg = 0.0

        fun toTotals() = NutritionTotals(
            calories = calories,
            protein = protein,
            carbs = carbs,
            fat = fat,
            saturatedFat = saturatedFat,
            transFat = transFat,
            fiber = fiber,
            sodiumMg = sodiumMg,
            calciumMg = calciumMg,
            ironMg = ironMg,
            potassiumMg = potassiumMg,
            magnesiumMg = magnesiumMg,
            zincMg = zincMg,
            phosphorusMg = phosphorusMg,
            iodineUg = iodineUg,
            seleniumUg = seleniumUg,
            vitaminAUgRae = vitaminAUgRae,
            vitaminB1Mg = vitaminB1Mg,
            vitaminB2Mg = vitaminB2Mg,
            vitaminB6Mg = vitaminB6Mg,
            vitaminB12Ug = vitaminB12Ug,
            vitaminCMg = vitaminCMg,
            vitaminDUg = vitaminDUg,
            vitaminEMg = vitaminEMg,
            vitaminKUg = vitaminKUg,
            folateUg = folateUg
        )
    }
}
