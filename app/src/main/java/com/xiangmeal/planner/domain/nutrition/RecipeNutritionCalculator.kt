package com.xiangmeal.planner.domain.nutrition

import com.xiangmeal.planner.data.local.entity.FoodState
import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.domain.IngredientAmount
import com.xiangmeal.planner.domain.NutritionSummary
import com.xiangmeal.planner.domain.NutritionSummaryRules
import com.xiangmeal.planner.domain.NutritionTotals

/**
 * 菜谱出品与重量信息（对应技术规范 §6.1）。
 * 所有可选重量字段允许为 null，避免用 0 或猜测值表示未知。
 */
data class RecipeYield(
    val standardServings: Double = 1.0,
    val rawTotalWeightG: Double? = null,
    val cookedTotalWeightG: Double? = null,
    val edibleYieldFactor: Double? = null,
    val notes: String? = null
) {
    val safeStandardServings: Double
        get() = if (standardServings.isFinite() && standardServings > 0.0) standardServings else 1.0

    val perServingRawWeightG: Double?
        get() = rawTotalWeightG?.takeIf { it.isFinite() && it > 0.0 }?.div(safeStandardServings)

    val perServingCookedWeightG: Double?
        get() = cookedTotalWeightG?.takeIf { it.isFinite() && it > 0.0 }?.div(safeStandardServings)

    val effectiveWeightYieldRatio: Double?
        get() {
            val raw = rawTotalWeightG?.takeIf { it.isFinite() && it > 0.0 } ?: return null
            val cooked = cookedTotalWeightG?.takeIf { it.isFinite() && it > 0.0 } ?: return null
            return cooked / raw
        }
}

/**
 * 菜谱营养计算结果质量分级（对应技术规范 §6.3）
 */
enum class RecipeNutritionQuality(val label: String) {
    COMPLETE("完整"),
    PARTIAL("部分完整"),
    REFERENCE_ESTIMATE("参考估算"),
    NOT_EVALUABLE("不可评估")
}

/**
 * 显式传入的烹饪营养素保留率参数（仅在有可靠来源时应用，禁止无依据编造固定损耗比例）。
 */
data class CookingRetentionFactor(
    val nutrientKey: String,
    val factor: Double,
    val source: String
) {
    val isValid: Boolean
        get() = factor.isFinite() && factor > 0.0 && factor <= 1.0 && source.isNotBlank()
}

/**
 * 单个食材在菜谱中的输入（含原始重量、期望食物状态与可选可食部覆盖）。
 */
data class RecipeIngredientInput(
    val ingredient: IngredientEntity,
    val rawGrams: Double,
    val expectedFoodState: FoodState? = null,
    val ediblePortionOverride: Double? = null,
    val isExtraSeasoning: Boolean = false
)

/**
 * 菜谱中单条食材的重量换算明细
 */
data class RecipeIngredientBreakdown(
    val ingredientId: Long,
    val ingredientName: String,
    val rawGrams: Double,
    val ediblePortion: Double,
    val ediblePortionKnown: Boolean,
    val edibleGrams: Double,
    val ingredientFoodState: FoodState,
    val expectedFoodState: FoodState?,
    val stateMismatch: Boolean,
    val isExtraSeasoning: Boolean
)

/**
 * 菜谱完整营养计算结果
 */
data class RecipeNutritionResult(
    val yield: RecipeYield,
    val quality: RecipeNutritionQuality,
    val summary: NutritionSummary,
    val totalRawWeightG: Double,
    val totalEdibleWeightG: Double,
    /** 仅作排菜参考估算（已核实 + 未核实参考 + 算法估算），不得冒充正式已核实统计 */
    val estimatedTotal: NutritionTotals,
    /** 单份正式已核实营养（仅包含 VERIFIED 数据） */
    val perServingVerified: NutritionTotals,
    /** 单份参考估算营养（用于排菜参考展示） */
    val perServingEstimated: NutritionTotals,
    val ingredientBreakdowns: List<RecipeIngredientBreakdown>,
    val warnings: List<String>
) {
    fun memberVerifiedTotals(memberPortionFactor: Double): NutritionTotals =
        RecipeNutritionCalculator.scaleTotals(perServingVerified, memberPortionFactor)

    fun memberEstimatedTotals(memberPortionFactor: Double): NutritionTotals =
        RecipeNutritionCalculator.scaleTotals(perServingEstimated, memberPortionFactor)
}

/**
 * 菜谱营养计算器（对应技术规范 §6.1–§6.4）。
 *
 * 核心原则：
 * 1. 先按可食部比例换算可食部重量，再计算每 100g 营养素贡献；
 * 2. 缺失可食部比例时不编造经验值，按 1.0 计算并在 warnings 中提示；
 * 3. 食材实际生熟状态与期望状态不一致时显式告警，不自行编造生熟转换系数；
 * 4. 烹饪保留率仅在显式提供且有明确来源时应用；
 * 5. 正式已核实统计（verified）与参考估算（unverifiedReference / estimated）严格分离。
 */
object RecipeNutritionCalculator {

    private val CORE_MACRO_KEYS = listOf(
        NutritionSummaryRules.KEY_CALORIES,
        NutritionSummaryRules.KEY_PROTEIN,
        NutritionSummaryRules.KEY_CARBS,
        NutritionSummaryRules.KEY_FAT
    )

    fun calculate(
        items: List<IngredientAmount>,
        yield: RecipeYield = RecipeYield(),
        extraSeasonings: List<IngredientAmount> = emptyList(),
        retentionFactors: List<CookingRetentionFactor> = emptyList()
    ): RecipeNutritionResult {
        val inputs = buildList {
            items.forEach { add(RecipeIngredientInput(it.ingredient, it.grams, isExtraSeasoning = false)) }
            extraSeasonings.forEach { add(RecipeIngredientInput(it.ingredient, it.grams, isExtraSeasoning = true)) }
        }
        return calculateInputs(inputs, yield, retentionFactors)
    }

    fun calculateInputs(
        inputs: List<RecipeIngredientInput>,
        yield: RecipeYield = RecipeYield(),
        retentionFactors: List<CookingRetentionFactor> = emptyList()
    ): RecipeNutritionResult {
        val warnings = mutableListOf<String>()
        val breakdowns = mutableListOf<RecipeIngredientBreakdown>()
        val edibleAmounts = mutableListOf<IngredientAmount>()
        var totalRawWeight = 0.0
        var totalEdibleWeight = 0.0

        inputs.forEach { input ->
            val raw = input.rawGrams
            if (!raw.isFinite() || raw <= 0.0) return@forEach

            val ingredient = input.ingredient
            val candidateEdible = input.ediblePortionOverride ?: ingredient.ediblePortion
            val hasValidEdible = candidateEdible != null &&
                candidateEdible.isFinite() &&
                candidateEdible > 0.0 &&
                candidateEdible <= 1.0
            val ediblePortion = if (hasValidEdible) candidateEdible!! else 1.0

            if (candidateEdible != null && !hasValidEdible) {
                warnings.add("${ingredient.name}的可食部比例异常（$candidateEdible），已暂按 100% 计算，请核对")
            }

            val edibleGrams = raw * ediblePortion
            val ingredientState = ingredient.foodStateEnum
            val mismatch = input.expectedFoodState != null &&
                ingredientState != FoodState.UNKNOWN &&
                ingredientState != input.expectedFoodState

            if (mismatch) {
                warnings.add(
                    "${ingredient.name}的营养基准状态为「${ingredientState.label}」，" +
                        "与菜谱录入状态「${input.expectedFoodState!!.label}」不一致，未自动换算生熟重量"
                )
            }

            totalRawWeight += raw
            totalEdibleWeight += edibleGrams
            edibleAmounts.add(IngredientAmount(ingredient, edibleGrams))
            breakdowns.add(
                RecipeIngredientBreakdown(
                    ingredientId = ingredient.id,
                    ingredientName = ingredient.name,
                    rawGrams = raw,
                    ediblePortion = ediblePortion,
                    ediblePortionKnown = hasValidEdible,
                    edibleGrams = edibleGrams,
                    ingredientFoodState = ingredientState,
                    expectedFoodState = input.expectedFoodState,
                    stateMismatch = mismatch,
                    isExtraSeasoning = input.isExtraSeasoning
                )
            )
        }

        val rawSummary = NutritionSummaryRules.summarize(edibleAmounts)
        val validRetentions = retentionFactors.filter { it.isValid }
        val ignoredRetentions = retentionFactors.filter { !it.isValid }
        if (ignoredRetentions.isNotEmpty()) {
            warnings.add("已忽略 ${ignoredRetentions.size} 条无效或缺少来源的烹饪保留率参数")
        }

        val finalSummary = if (validRetentions.isEmpty()) {
            rawSummary
        } else {
            val map = validRetentions.associate { it.nutrientKey to it.factor }
            rawSummary.copy(
                verified = applyRetention(rawSummary.verified, map),
                unverifiedReference = applyRetention(rawSummary.unverifiedReference, map),
                estimated = applyRetention(rawSummary.estimated, map)
            )
        }

        if (finalSummary.hasUnknownNutrition) {
            warnings.add("含营养未知食材：${finalSummary.unknownIngredients.joinToString("、") { it.name }}")
        }
        if (finalSummary.hasUnverifiedReferenceNutrition) {
            warnings.add("含未核实参考值食材：${finalSummary.unverifiedReferenceIngredients.joinToString("、") { it.name }}")
        }
        if (finalSummary.hasEstimatedNutrition) {
            warnings.add("含算法估算食材：${finalSummary.estimatedIngredients.joinToString("、") { it.name }}")
        }
        if (finalSummary.hasInvalidNutrition) {
            warnings.add("含数据异常食材：${finalSummary.invalidIngredients.joinToString("、") { it.name }}")
        }

        val quality = classifyQuality(finalSummary, breakdowns.isNotEmpty())
        val estimatedTotal = addTotals(
            addTotals(finalSummary.verified, finalSummary.unverifiedReference),
            finalSummary.estimated
        )
        val invServings = 1.0 / yield.safeStandardServings

        return RecipeNutritionResult(
            yield = yield,
            quality = quality,
            summary = finalSummary,
            totalRawWeightG = totalRawWeight,
            totalEdibleWeightG = totalEdibleWeight,
            estimatedTotal = estimatedTotal,
            perServingVerified = scaleTotals(finalSummary.verified, invServings),
            perServingEstimated = scaleTotals(estimatedTotal, invServings),
            ingredientBreakdowns = breakdowns,
            warnings = warnings
        )
    }

    /**
     * 依据技术规范 §6.3 判断菜谱营养计算结果质量。
     */
    fun classifyQuality(summary: NutritionSummary, hasPositiveIngredients: Boolean): RecipeNutritionQuality {
        if (!hasPositiveIngredients) return RecipeNutritionQuality.NOT_EVALUABLE
        val coreComplete = CORE_MACRO_KEYS.all { summary.isVerifiedComplete(it) }
        if (coreComplete && !summary.hasIncompleteNutrition) {
            return RecipeNutritionQuality.COMPLETE
        }
        val hasAnyVerified = (summary.verifiedCoverage[NutritionSummaryRules.KEY_CALORIES]?.coveredIngredientCount ?: 0) > 0
        if (hasAnyVerified) {
            return RecipeNutritionQuality.PARTIAL
        }
        if (summary.hasUnverifiedReferenceNutrition || summary.hasEstimatedNutrition) {
            return RecipeNutritionQuality.REFERENCE_ESTIMATE
        }
        return RecipeNutritionQuality.NOT_EVALUABLE
    }

    /**
     * 计算多人共吃同一道菜时的家庭总原料采购量（g）。
     * 每个成员的原料消耗 = 单份原料克重 × 该成员份量系数。
     */
    fun calculateHouseholdProcurement(
        amounts: List<IngredientAmount>,
        standardServings: Double,
        memberPortionFactors: List<Double>
    ): Map<Long, Double> {
        val safeServings = if (standardServings.isFinite() && standardServings > 0.0) standardServings else 1.0
        val totalFactor = memberPortionFactors.filter { it.isFinite() && it > 0.0 }.sum()
        if (totalFactor <= 0.0) return emptyMap()
        val multiplier = totalFactor / safeServings
        val result = linkedMapOf<Long, Double>()
        amounts.forEach { amount ->
            if (amount.grams.isFinite() && amount.grams > 0.0) {
                result[amount.ingredient.id] = (result[amount.ingredient.id] ?: 0.0) + amount.grams * multiplier
            }
        }
        return result
    }

    fun scaleTotals(t: NutritionTotals, factor: Double): NutritionTotals {
        val f = if (factor.isFinite() && factor >= 0.0) factor else 0.0
        return NutritionTotals(
            calories = t.calories * f,
            protein = t.protein * f,
            carbs = t.carbs * f,
            fat = t.fat * f,
            saturatedFat = t.saturatedFat * f,
            transFat = t.transFat * f,
            fiber = t.fiber * f,
            sodiumMg = t.sodiumMg * f,
            calciumMg = t.calciumMg * f,
            ironMg = t.ironMg * f,
            potassiumMg = t.potassiumMg * f,
            magnesiumMg = t.magnesiumMg * f,
            zincMg = t.zincMg * f,
            phosphorusMg = t.phosphorusMg * f,
            iodineUg = t.iodineUg * f,
            seleniumUg = t.seleniumUg * f,
            vitaminAUgRae = t.vitaminAUgRae * f,
            vitaminB1Mg = t.vitaminB1Mg * f,
            vitaminB2Mg = t.vitaminB2Mg * f,
            vitaminB6Mg = t.vitaminB6Mg * f,
            vitaminB12Ug = t.vitaminB12Ug * f,
            vitaminCMg = t.vitaminCMg * f,
            vitaminDUg = t.vitaminDUg * f,
            vitaminEMg = t.vitaminEMg * f,
            vitaminKUg = t.vitaminKUg * f,
            folateUg = t.folateUg * f
        )
    }

    fun addTotals(a: NutritionTotals, b: NutritionTotals): NutritionTotals = NutritionTotals(
        calories = a.calories + b.calories,
        protein = a.protein + b.protein,
        carbs = a.carbs + b.carbs,
        fat = a.fat + b.fat,
        saturatedFat = a.saturatedFat + b.saturatedFat,
        transFat = a.transFat + b.transFat,
        fiber = a.fiber + b.fiber,
        sodiumMg = a.sodiumMg + b.sodiumMg,
        calciumMg = a.calciumMg + b.calciumMg,
        ironMg = a.ironMg + b.ironMg,
        potassiumMg = a.potassiumMg + b.potassiumMg,
        magnesiumMg = a.magnesiumMg + b.magnesiumMg,
        zincMg = a.zincMg + b.zincMg,
        phosphorusMg = a.phosphorusMg + b.phosphorusMg,
        iodineUg = a.iodineUg + b.iodineUg,
        seleniumUg = a.seleniumUg + b.seleniumUg,
        vitaminAUgRae = a.vitaminAUgRae + b.vitaminAUgRae,
        vitaminB1Mg = a.vitaminB1Mg + b.vitaminB1Mg,
        vitaminB2Mg = a.vitaminB2Mg + b.vitaminB2Mg,
        vitaminB6Mg = a.vitaminB6Mg + b.vitaminB6Mg,
        vitaminB12Ug = a.vitaminB12Ug + b.vitaminB12Ug,
        vitaminCMg = a.vitaminCMg + b.vitaminCMg,
        vitaminDUg = a.vitaminDUg + b.vitaminDUg,
        vitaminEMg = a.vitaminEMg + b.vitaminEMg,
        vitaminKUg = a.vitaminKUg + b.vitaminKUg,
        folateUg = a.folateUg + b.folateUg
    )

    private fun applyRetention(t: NutritionTotals, factors: Map<String, Double>): NutritionTotals {
        fun r(key: String, value: Double): Double = value * (factors[key] ?: 1.0)
        return NutritionTotals(
            calories = r(NutritionSummaryRules.KEY_CALORIES, t.calories),
            protein = r(NutritionSummaryRules.KEY_PROTEIN, t.protein),
            carbs = r(NutritionSummaryRules.KEY_CARBS, t.carbs),
            fat = r(NutritionSummaryRules.KEY_FAT, t.fat),
            saturatedFat = r(NutritionSummaryRules.KEY_SATURATED_FAT, t.saturatedFat),
            transFat = r(NutritionSummaryRules.KEY_TRANS_FAT, t.transFat),
            fiber = r(NutritionSummaryRules.KEY_FIBER, t.fiber),
            sodiumMg = r(NutritionSummaryRules.KEY_SODIUM_MG, t.sodiumMg),
            calciumMg = r(NutritionSummaryRules.KEY_CALCIUM_MG, t.calciumMg),
            ironMg = r(NutritionSummaryRules.KEY_IRON_MG, t.ironMg),
            potassiumMg = r(NutritionSummaryRules.KEY_POTASSIUM_MG, t.potassiumMg),
            magnesiumMg = r(NutritionSummaryRules.KEY_MAGNESIUM_MG, t.magnesiumMg),
            zincMg = r(NutritionSummaryRules.KEY_ZINC_MG, t.zincMg),
            phosphorusMg = r(NutritionSummaryRules.KEY_PHOSPHORUS_MG, t.phosphorusMg),
            iodineUg = r(NutritionSummaryRules.KEY_IODINE_UG, t.iodineUg),
            seleniumUg = r(NutritionSummaryRules.KEY_SELENIUM_UG, t.seleniumUg),
            vitaminAUgRae = r(NutritionSummaryRules.KEY_VITAMIN_A_UG_RAE, t.vitaminAUgRae),
            vitaminB1Mg = r(NutritionSummaryRules.KEY_VITAMIN_B1_MG, t.vitaminB1Mg),
            vitaminB2Mg = r(NutritionSummaryRules.KEY_VITAMIN_B2_MG, t.vitaminB2Mg),
            vitaminB6Mg = r(NutritionSummaryRules.KEY_VITAMIN_B6_MG, t.vitaminB6Mg),
            vitaminB12Ug = r(NutritionSummaryRules.KEY_VITAMIN_B12_UG, t.vitaminB12Ug),
            vitaminCMg = r(NutritionSummaryRules.KEY_VITAMIN_C_MG, t.vitaminCMg),
            vitaminDUg = r(NutritionSummaryRules.KEY_VITAMIN_D_UG, t.vitaminDUg),
            vitaminEMg = r(NutritionSummaryRules.KEY_VITAMIN_E_MG, t.vitaminEMg),
            vitaminKUg = r(NutritionSummaryRules.KEY_VITAMIN_K_UG, t.vitaminKUg),
            folateUg = r(NutritionSummaryRules.KEY_FOLATE_UG, t.folateUg)
        )
    }
}
