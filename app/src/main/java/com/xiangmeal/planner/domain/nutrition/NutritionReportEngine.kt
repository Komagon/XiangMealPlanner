package com.xiangmeal.planner.domain.nutrition

import com.xiangmeal.planner.domain.DailyNutritionTarget
import com.xiangmeal.planner.domain.IngredientAmount
import com.xiangmeal.planner.domain.NutritionSummary
import com.xiangmeal.planner.domain.NutritionSummaryRules
import com.xiangmeal.planner.domain.NutritionTotals

/**
 * 单项营养素评价状态（对应技术规范 §8.2）。
 * 不简单使用红黄绿替代营养科学判断；数据不完整时不得断言“低于参考目标”。
 */
enum class NutrientEvaluationStatus(val label: String) {
    MET_TARGET("达到参考目标"),
    BELOW_TARGET("低于参考目标"),
    ABOVE_LIMIT("高于参考上限"),
    INCOMPLETE_DATA("数据不完整"),
    NOT_EVALUABLE("无法评价")
}

/**
 * 单项营养素达成度与数据完整度条目
 */
data class NutrientEvaluationItem(
    val nutrientKey: String,
    val label: String,
    val unit: String,
    val verifiedValue: Double,
    val targetValue: Double?,
    /** 仅当有可靠目标值且有已核实数据时计算达成率（0..∞） */
    val achievementRatio: Double?,
    val isUpperLimit: Boolean,
    val coverageWeightRatio: Double,
    val isCoverageComplete: Boolean,
    val status: NutrientEvaluationStatus,
    val note: String = ""
)

/**
 * 每日营养报告（对应技术规范 §8.1–§8.2）
 */
data class DailyNutritionReport(
    val target: DailyNutritionTarget,
    val summary: NutritionSummary,
    val estimatedTotal: NutritionTotals,
    val macroEvaluations: List<NutrientEvaluationItem>,
    val micronutrientEvaluations: List<NutrientEvaluationItem>,
    val foodStructure: DailyFoodStructureReport,
    val quality: RecipeNutritionQuality,
    val warnings: List<String>
)

/**
 * 每周营养报告（对应技术规范 §8.3）。
 * 区分每日平均值指标与每周累计结构指标，不简单将七天数值粗暴相加。
 */
data class WeeklyNutritionReport(
    val daysCount: Int,
    val avgVerifiedCalories: Double,
    val avgVerifiedProtein: Double,
    val avgVerifiedCarbs: Double,
    val avgVerifiedFat: Double,
    val avgVerifiedFiber: Double,
    val avgVerifiedSodiumMg: Double,
    val foodStructure: WeeklyFoodStructureReport,
    val highSodiumDays: Int,
    val incompleteDataDays: Int,
    val suggestions: List<String>
)

/**
 * 每日与每周营养报告聚合引擎（对应技术规范 §8.1–§8.3）。
 */
object NutritionReportEngine {

    private const val TARGET_MET_MIN_RATIO = 0.85

    fun buildDailyReport(
        items: List<IngredientAmount>,
        target: DailyNutritionTarget,
        foodGroupScale: Double = 1.0,
        foodGroupOverrides: Map<Long, Set<FoodGroup>> = emptyMap()
    ): DailyNutritionReport {
        val summary = NutritionSummaryRules.summarize(items)
        val estimatedTotal = RecipeNutritionCalculator.addTotals(
            RecipeNutritionCalculator.addTotals(summary.verified, summary.unverifiedReference),
            summary.estimated
        )
        val quality = RecipeNutritionCalculator.classifyQuality(
            summary = summary,
            hasPositiveIngredients = items.any { it.grams.isFinite() && it.grams > 0.0 }
        )
        val foodStructure = FoodGroupEvaluator.evaluateDaily(items, foodGroupScale, foodGroupOverrides)

        val macroEvaluations = listOf(
            evaluateItem(NutritionSummaryRules.KEY_CALORIES, "能量", "kcal", summary.verified.calories, target.caloriesKcal, false, summary),
            evaluateItem(NutritionSummaryRules.KEY_PROTEIN, "蛋白质", "g", summary.verified.protein, target.proteinGrams, false, summary),
            evaluateItem(NutritionSummaryRules.KEY_CARBS, "碳水化合物", "g", summary.verified.carbs, target.carbsGrams, false, summary),
            evaluateItem(NutritionSummaryRules.KEY_FAT, "总脂肪", "g", summary.verified.fat, target.fatGrams, false, summary),
            evaluateItem(NutritionSummaryRules.KEY_FIBER, "膳食纤维", "g", summary.verified.fiber, target.fiberGrams, false, summary),
            evaluateItem(NutritionSummaryRules.KEY_SODIUM_MG, "钠", "mg", summary.verified.sodiumMg, target.maxSodiumMg, true, summary)
        )

        val micronutrientEvaluations = target.micronutrientTargets.map { (key, ref) ->
            val summaryKey = mapStandardKeyToSummaryKey(key)
            val verifiedValue = readVerifiedValue(summary.verified, summaryKey)
            evaluateItem(
                nutrientKey = summaryKey,
                label = ref.label,
                unit = ref.unit,
                verifiedValue = verifiedValue,
                targetValue = ref.value,
                isUpperLimit = ref.type == ReferenceIntakeType.UL,
                summary = summary,
                extraNote = if (!ref.verified) "参考标准待复核" else ""
            )
        }

        val warnings = buildList {
            if (summary.hasUnknownNutrition) {
                add("当日含营养未知食材：${summary.unknownIngredients.joinToString("、") { it.name }}")
            }
            if (summary.hasUnverifiedReferenceNutrition) {
                add("当日含未核实参考值食材（不计入正式统计）")
            }
            if (summary.hasEstimatedNutrition) {
                add("当日含算法估算食材（不计入正式统计）")
            }
            if (summary.hasInvalidNutrition) {
                add("当日含数据异常食材，请先核查")
            }
            macroEvaluations
                .filter { it.status == NutrientEvaluationStatus.ABOVE_LIMIT }
                .forEach { add("${it.label}已超过当日参考上限") }
        }

        return DailyNutritionReport(
            target = target,
            summary = summary,
            estimatedTotal = estimatedTotal,
            macroEvaluations = macroEvaluations,
            micronutrientEvaluations = micronutrientEvaluations,
            foodStructure = foodStructure,
            quality = quality,
            warnings = warnings
        )
    }

    fun buildWeeklyReport(
        dailyItems: Map<Long, List<IngredientAmount>>,
        dailyTarget: DailyNutritionTarget,
        foodGroupScale: Double = 1.0,
        foodGroupOverrides: Map<Long, Set<FoodGroup>> = emptyMap()
    ): WeeklyNutritionReport {
        val foodStructure = FoodGroupEvaluator.evaluateWeekly(dailyItems, foodGroupScale, foodGroupOverrides)
        val dayReports = dailyItems.values.map { items ->
            buildDailyReport(items, dailyTarget, foodGroupScale, foodGroupOverrides)
        }
        val n = dayReports.size.coerceAtLeast(1)

        val avgCalories = dayReports.sumOf { it.summary.verified.calories } / n
        val avgProtein = dayReports.sumOf { it.summary.verified.protein } / n
        val avgCarbs = dayReports.sumOf { it.summary.verified.carbs } / n
        val avgFat = dayReports.sumOf { it.summary.verified.fat } / n
        val avgFiber = dayReports.sumOf { it.summary.verified.fiber } / n
        val avgSodium = dayReports.sumOf { it.summary.verified.sodiumMg } / n
        val highSodiumDays = dayReports.count {
            it.macroEvaluations.firstOrNull { e -> e.nutrientKey == NutritionSummaryRules.KEY_SODIUM_MG }?.status ==
                NutrientEvaluationStatus.ABOVE_LIMIT
        }
        val incompleteDays = dayReports.count { it.summary.hasIncompleteNutrition }

        val suggestions = buildList {
            addAll(foodStructure.suggestions)
            if (highSodiumDays > 0) {
                add("本周有 $highSodiumDays 天钠摄入超过参考上限，建议适当减少重口调味与腌腊菜品")
            }
            if (incompleteDays > 0) {
                add("本周有 $incompleteDays 天存在未核实或缺失营养数据，对应达标结论仅供参考")
            }
        }

        return WeeklyNutritionReport(
            daysCount = dayReports.size,
            avgVerifiedCalories = avgCalories,
            avgVerifiedProtein = avgProtein,
            avgVerifiedCarbs = avgCarbs,
            avgVerifiedFat = avgFat,
            avgVerifiedFiber = avgFiber,
            avgVerifiedSodiumMg = avgSodium,
            foodStructure = foodStructure,
            highSodiumDays = highSodiumDays,
            incompleteDataDays = incompleteDays,
            suggestions = suggestions
        )
    }

    private fun evaluateItem(
        nutrientKey: String,
        label: String,
        unit: String,
        verifiedValue: Double,
        targetValue: Double?,
        isUpperLimit: Boolean,
        summary: NutritionSummary,
        extraNote: String = ""
    ): NutrientEvaluationItem {
        val coverage = summary.verifiedCoverage[nutrientKey]
        val isComplete = coverage?.isComplete == true && !summary.hasInvalidNutrition
        val weightRatio = coverage?.weightRatio ?: 0.0
        val ratio = if (targetValue != null && targetValue > 0.0) verifiedValue / targetValue else null

        val status = when {
            targetValue == null || targetValue <= 0.0 -> NutrientEvaluationStatus.NOT_EVALUABLE
            coverage == null || coverage.totalIngredientCount == 0 -> NutrientEvaluationStatus.NOT_EVALUABLE
            !isComplete -> NutrientEvaluationStatus.INCOMPLETE_DATA
            isUpperLimit && verifiedValue > targetValue -> NutrientEvaluationStatus.ABOVE_LIMIT
            isUpperLimit -> NutrientEvaluationStatus.MET_TARGET
            ratio != null && ratio >= TARGET_MET_MIN_RATIO -> NutrientEvaluationStatus.MET_TARGET
            else -> NutrientEvaluationStatus.BELOW_TARGET
        }

        return NutrientEvaluationItem(
            nutrientKey = nutrientKey,
            label = label,
            unit = unit,
            verifiedValue = verifiedValue,
            targetValue = targetValue,
            achievementRatio = ratio,
            isUpperLimit = isUpperLimit,
            coverageWeightRatio = weightRatio,
            isCoverageComplete = isComplete,
            status = status,
            note = extraNote
        )
    }

    private fun mapStandardKeyToSummaryKey(standardKey: String): String = when (standardKey) {
        "fiberG" -> NutritionSummaryRules.KEY_FIBER
        else -> standardKey
    }

    private fun readVerifiedValue(t: NutritionTotals, key: String): Double = when (key) {
        NutritionSummaryRules.KEY_CALORIES -> t.calories
        NutritionSummaryRules.KEY_PROTEIN -> t.protein
        NutritionSummaryRules.KEY_CARBS -> t.carbs
        NutritionSummaryRules.KEY_FAT -> t.fat
        NutritionSummaryRules.KEY_FIBER -> t.fiber
        NutritionSummaryRules.KEY_SODIUM_MG -> t.sodiumMg
        NutritionSummaryRules.KEY_CALCIUM_MG -> t.calciumMg
        NutritionSummaryRules.KEY_IRON_MG -> t.ironMg
        NutritionSummaryRules.KEY_ZINC_MG -> t.zincMg
        NutritionSummaryRules.KEY_POTASSIUM_MG -> t.potassiumMg
        NutritionSummaryRules.KEY_MAGNESIUM_MG -> t.magnesiumMg
        NutritionSummaryRules.KEY_IODINE_UG -> t.iodineUg
        NutritionSummaryRules.KEY_SELENIUM_UG -> t.seleniumUg
        NutritionSummaryRules.KEY_VITAMIN_A_UG_RAE -> t.vitaminAUgRae
        NutritionSummaryRules.KEY_VITAMIN_B1_MG -> t.vitaminB1Mg
        NutritionSummaryRules.KEY_VITAMIN_B2_MG -> t.vitaminB2Mg
        NutritionSummaryRules.KEY_VITAMIN_B6_MG -> t.vitaminB6Mg
        NutritionSummaryRules.KEY_VITAMIN_B12_UG -> t.vitaminB12Ug
        NutritionSummaryRules.KEY_FOLATE_UG -> t.folateUg
        NutritionSummaryRules.KEY_VITAMIN_C_MG -> t.vitaminCMg
        NutritionSummaryRules.KEY_VITAMIN_D_UG -> t.vitaminDUg
        NutritionSummaryRules.KEY_VITAMIN_E_MG -> t.vitaminEMg
        else -> 0.0
    }
}
