package com.xiangmeal.planner.domain.nutrition

import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.domain.IngredientAmount

/**
 * 食物类别体系（对应技术规范 §5.1 与《中国居民膳食指南（2022）》）。
 * 允许单个食材同时拥有多个标签（例如：燕麦同时属于 GRAINS 与 WHOLE_GRAINS；菠菜同时属于 VEGETABLES 与 DARK_VEGETABLES）。
 */
enum class FoodGroup(val label: String) {
    GRAINS("谷物"),
    WHOLE_GRAINS("全谷物和杂豆"),
    TUBERS("薯类"),
    VEGETABLES("蔬菜"),
    DARK_VEGETABLES("深色蔬菜"),
    FRUITS("水果"),
    DAIRY("奶类"),
    SOY("大豆"),
    NUTS("坚果"),
    FISH("鱼虾水产"),
    POULTRY("禽肉"),
    EGGS("蛋类"),
    RED_MEAT("畜肉"),
    OIL("烹调油"),
    SALT("食盐"),
    OTHER("其他")
}

enum class StructureStatus(val label: String) {
    LOW("偏低"),
    IN_RANGE("适宜"),
    HIGH("偏高"),
    NOT_EVALUATED("未安排")
}

/**
 * 单类食物的参考摄入范围（每日或每周）
 */
data class FoodGroupReferenceRange(
    val key: String,
    val label: String,
    val minGrams: Double? = null,
    val maxGrams: Double? = null,
    val minFrequencyPerWeek: Int? = null,
    val unit: String = "g",
    val note: String = "",
    val source: String = NutritionStandards.SOURCE_DG_2022
)

/**
 * 评价结果条目
 */
data class FoodGroupEvaluation(
    val key: String,
    val label: String,
    val actualGrams: Double,
    val minTargetGrams: Double?,
    val maxTargetGrams: Double?,
    val status: StructureStatus,
    val actualFrequency: Int? = null,
    val minFrequencyTarget: Int? = null,
    val note: String = ""
)

/**
 * 每日食物结构报告（对应技术规范 §5.3）
 */
data class DailyFoodStructureReport(
    val groupGrams: Map<FoodGroup, Double>,
    /** 鱼、禽、蛋、瘦肉去重合计（避免同时拥有多个子标签时重复计算） */
    val animalFoodTotalGrams: Double,
    /** 大豆和坚果合计 */
    val soyAndNutsTotalGrams: Double,
    /** 深色蔬菜占总蔬菜比例（0..1） */
    val darkVegetableRatio: Double,
    /** 当日食材种类数（按 ingredient.id 去重，排除调味油盐及 OTHER） */
    val distinctFoodCount: Int,
    val dailyDiversityTarget: Int,
    val isDiversityMet: Boolean,
    val evaluations: List<FoodGroupEvaluation>,
    val suggestions: List<String>
)

/**
 * 每周食物结构报告（对应技术规范 §5.4）
 */
data class WeeklyFoodStructureReport(
    val groupGrams: Map<FoodGroup, Double>,
    val fishDays: Int,
    val eggsTotalGrams: Double,
    val livestockPoultryTotalGrams: Double,
    val distinctFoodCount: Int,
    val distinctVegetableCount: Int,
    val wholeGrainDays: Int,
    val weeklyDiversityTarget: Int,
    val isDiversityMet: Boolean,
    val evaluations: List<FoodGroupEvaluation>,
    val suggestions: List<String>
)

/**
 * 《中国居民膳食指南（2022）》一般健康成年人食物类别参考标准（技术规范 §5.2）
 */
object FoodGroupStandards {
    const val DARK_VEGETABLE_MIN_RATIO = 0.50
    const val DAILY_MIN_FOOD_TYPES = 12
    const val WEEKLY_MIN_FOOD_TYPES = 25

    val DAILY_GRAINS = FoodGroupReferenceRange("grains", "谷物", 200.0, 300.0)
    val DAILY_WHOLE_GRAINS = FoodGroupReferenceRange("wholeGrains", "全谷物和杂豆", 50.0, 150.0)
    val DAILY_TUBERS = FoodGroupReferenceRange("tubers", "薯类", 50.0, 100.0)
    val DAILY_VEGETABLES = FoodGroupReferenceRange("vegetables", "蔬菜", 300.0, null, note = "深色蔬菜应占约一半")
    val DAILY_FRUITS = FoodGroupReferenceRange("fruits", "水果", 200.0, 350.0)
    val DAILY_DAIRY = FoodGroupReferenceRange("dairy", "奶类", 300.0, null, note = "相当于液态奶 300g/ml 以上")
    val DAILY_ANIMAL_TOTAL = FoodGroupReferenceRange("animalTotal", "鱼、禽、蛋、瘦肉合计", 120.0, 200.0)
    val DAILY_SOY_AND_NUTS = FoodGroupReferenceRange("soyAndNuts", "大豆和坚果合计", 25.0, 35.0)
    val DAILY_OIL = FoodGroupReferenceRange("oil", "烹调油", 25.0, 30.0)
    val DAILY_SALT = FoodGroupReferenceRange("salt", "食盐", null, 5.0)

    val WEEKLY_FISH = FoodGroupReferenceRange("fish", "鱼虾水产", 300.0, 500.0, minFrequencyPerWeek = 2, note = "每周至少 2 次")
    val WEEKLY_EGGS = FoodGroupReferenceRange("eggs", "蛋类", 300.0, 350.0)
    val WEEKLY_LIVESTOCK_POULTRY = FoodGroupReferenceRange("livestockPoultry", "畜禽肉", 300.0, 500.0)
}

/**
 * 食材 -> 多标签食物类别映射器。
 * 优先级：显式覆盖 overrides[id] -> 内置种子食材精确名称映射 -> 保守返回 OTHER。
 */
object FoodGroupClassifier {
    private val SEED_NAME_TO_GROUPS: Map<String, Set<FoodGroup>> = mapOf(
        // 谷物与全谷物
        "大米" to setOf(FoodGroup.GRAINS),
        "糙米" to setOf(FoodGroup.GRAINS, FoodGroup.WHOLE_GRAINS),
        "干米粉" to setOf(FoodGroup.GRAINS),
        "燕麦片" to setOf(FoodGroup.GRAINS, FoodGroup.WHOLE_GRAINS),
        "小米" to setOf(FoodGroup.GRAINS, FoodGroup.WHOLE_GRAINS),
        "荞麦面" to setOf(FoodGroup.GRAINS, FoodGroup.WHOLE_GRAINS),
        "甜玉米粒" to setOf(FoodGroup.GRAINS, FoodGroup.WHOLE_GRAINS),
        // 薯类
        "红薯" to setOf(FoodGroup.TUBERS),
        "土豆" to setOf(FoodGroup.TUBERS),
        "铁棍山药" to setOf(FoodGroup.TUBERS),
        // 蔬菜（深色与浅色）
        "螺丝椒" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "红菜薹" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "空心菜" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "白萝卜" to setOf(FoodGroup.VEGETABLES),
        "冬瓜" to setOf(FoodGroup.VEGETABLES),
        "芹菜" to setOf(FoodGroup.VEGETABLES),
        "番茄" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "西兰花" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "紫茄子" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "蒜苗" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "上海青" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "香菇" to setOf(FoodGroup.VEGETABLES),
        "莲藕" to setOf(FoodGroup.VEGETABLES),
        "胡萝卜" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "菠菜" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "泡发木耳" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "娃娃菜" to setOf(FoodGroup.VEGETABLES),
        "冬笋/春笋" to setOf(FoodGroup.VEGETABLES),
        "彩椒" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "黄瓜" to setOf(FoodGroup.VEGETABLES),
        "贝贝南瓜" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "口蘑" to setOf(FoodGroup.VEGETABLES),
        "芦笋" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "紫菜" to setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES),
        "杏鲍菇" to setOf(FoodGroup.VEGETABLES),
        "大葱" to setOf(FoodGroup.VEGETABLES),
        // 水果
        "苹果" to setOf(FoodGroup.FRUITS),
        "牛油果" to setOf(FoodGroup.FRUITS),
        "香蕉" to setOf(FoodGroup.FRUITS),
        // 奶类
        "纯牛奶" to setOf(FoodGroup.DAIRY),
        "无糖酸奶" to setOf(FoodGroup.DAIRY),
        // 大豆与坚果
        "攸县香干" to setOf(FoodGroup.SOY),
        "嫩豆腐" to setOf(FoodGroup.SOY),
        "老豆腐" to setOf(FoodGroup.SOY),
        "腐竹" to setOf(FoodGroup.SOY),
        "黄豆" to setOf(FoodGroup.SOY),
        "花生米" to setOf(FoodGroup.NUTS),
        // 畜肉
        "猪瘦肉" to setOf(FoodGroup.RED_MEAT),
        "猪五花肉" to setOf(FoodGroup.RED_MEAT),
        "湘西腊肉" to setOf(FoodGroup.RED_MEAT),
        "牛里脊" to setOf(FoodGroup.RED_MEAT),
        "猪排骨" to setOf(FoodGroup.RED_MEAT),
        "羊瘦肉" to setOf(FoodGroup.RED_MEAT),
        "金华火腿" to setOf(FoodGroup.RED_MEAT),
        // 禽肉
        "鸡胸肉" to setOf(FoodGroup.POULTRY),
        "去骨鸡腿肉" to setOf(FoodGroup.POULTRY),
        "鸭腿肉" to setOf(FoodGroup.POULTRY),
        // 蛋类
        "鸡蛋" to setOf(FoodGroup.EGGS),
        // 鱼虾水产
        "鲫鱼" to setOf(FoodGroup.FISH),
        "胖头鱼头" to setOf(FoodGroup.FISH),
        "鲜虾仁" to setOf(FoodGroup.FISH),
        "海鲈鱼" to setOf(FoodGroup.FISH),
        "三文鱼" to setOf(FoodGroup.FISH),
        // 油盐
        "菜籽油" to setOf(FoodGroup.OIL),
        "食用油" to setOf(FoodGroup.OIL),
        "食盐" to setOf(FoodGroup.SALT),
        // 调味配料
        "剁辣椒" to setOf(FoodGroup.OTHER),
        "生姜大蒜" to setOf(FoodGroup.OTHER),
        "酸豆角" to setOf(FoodGroup.OTHER),
        "东北酸菜" to setOf(FoodGroup.OTHER),
        "郫县豆瓣酱" to setOf(FoodGroup.OTHER),
        "浏阳豆豉" to setOf(FoodGroup.OTHER),
        "红腐乳" to setOf(FoodGroup.OTHER),
        "干辣椒" to setOf(FoodGroup.OTHER)
    )

    fun classify(
        ingredient: IngredientEntity,
        overrides: Map<Long, Set<FoodGroup>> = emptyMap()
    ): Set<FoodGroup> {
        overrides[ingredient.id]?.takeIf { it.isNotEmpty() }?.let { return it }
        SEED_NAME_TO_GROUPS[ingredient.name.trim()]?.let { return it }
        return setOf(FoodGroup.OTHER)
    }
}

/**
 * 每日与每周食物结构评价引擎（对应技术规范 §5.2–§5.4）。
 */
object FoodGroupEvaluator {
    private val ANIMAL_GROUPS = setOf(FoodGroup.FISH, FoodGroup.POULTRY, FoodGroup.EGGS, FoodGroup.RED_MEAT)
    private val LIVESTOCK_POULTRY_GROUPS = setOf(FoodGroup.RED_MEAT, FoodGroup.POULTRY)
    private val SOY_NUTS_GROUPS = setOf(FoodGroup.SOY, FoodGroup.NUTS)
    private val NON_DIVERSITY_GROUPS = setOf(FoodGroup.OIL, FoodGroup.SALT, FoodGroup.OTHER)

    fun evaluateDaily(
        items: List<IngredientAmount>,
        targetScale: Double = 1.0,
        overrides: Map<Long, Set<FoodGroup>> = emptyMap()
    ): DailyFoodStructureReport {
        val safeScale = if (targetScale.isFinite() && targetScale > 0.0) targetScale else 1.0
        val groupGrams = mutableMapOf<FoodGroup, Double>()
        var animalTotal = 0.0
        var soyNutsTotal = 0.0
        val distinctIds = linkedSetOf<Long>()

        items.forEach { amount ->
            val g = amount.grams
            if (!g.isFinite() || g <= 0.0) return@forEach
            val groups = FoodGroupClassifier.classify(amount.ingredient, overrides)
            groups.forEach { group ->
                groupGrams[group] = (groupGrams[group] ?: 0.0) + g
            }
            if (groups.any { it in ANIMAL_GROUPS }) {
                animalTotal += g
            }
            if (groups.any { it in SOY_NUTS_GROUPS }) {
                soyNutsTotal += g
            }
            if (groups.any { it !in NON_DIVERSITY_GROUPS }) {
                distinctIds.add(amount.ingredient.id)
            }
        }

        val vegGrams = groupGrams[FoodGroup.VEGETABLES] ?: 0.0
        val darkVegGrams = groupGrams[FoodGroup.DARK_VEGETABLES] ?: 0.0
        val darkRatio = if (vegGrams > 0.0) (darkVegGrams / vegGrams).coerceIn(0.0, 1.0) else 0.0

        val evaluations = listOf(
            evaluateRange(FoodGroupStandards.DAILY_GRAINS, groupGrams[FoodGroup.GRAINS] ?: 0.0, safeScale),
            evaluateRange(FoodGroupStandards.DAILY_WHOLE_GRAINS, groupGrams[FoodGroup.WHOLE_GRAINS] ?: 0.0, safeScale),
            evaluateRange(FoodGroupStandards.DAILY_TUBERS, groupGrams[FoodGroup.TUBERS] ?: 0.0, safeScale),
            evaluateRange(FoodGroupStandards.DAILY_VEGETABLES, vegGrams, safeScale),
            evaluateRange(FoodGroupStandards.DAILY_FRUITS, groupGrams[FoodGroup.FRUITS] ?: 0.0, safeScale),
            evaluateRange(FoodGroupStandards.DAILY_DAIRY, groupGrams[FoodGroup.DAIRY] ?: 0.0, safeScale),
            evaluateRange(FoodGroupStandards.DAILY_ANIMAL_TOTAL, animalTotal, safeScale),
            evaluateRange(FoodGroupStandards.DAILY_SOY_AND_NUTS, soyNutsTotal, safeScale),
            evaluateRange(FoodGroupStandards.DAILY_OIL, groupGrams[FoodGroup.OIL] ?: 0.0, safeScale),
            evaluateRange(FoodGroupStandards.DAILY_SALT, groupGrams[FoodGroup.SALT] ?: 0.0, safeScale)
        )

        val suggestions = buildList {
            evaluations.forEach { eval ->
                when (eval.status) {
                    StructureStatus.LOW -> add("${eval.label}摄入偏低，建议适当增加")
                    StructureStatus.HIGH -> add("${eval.label}摄入偏高，建议适度控制")
                    else -> Unit
                }
            }
            if (vegGrams > 0.0 && darkRatio < FoodGroupStandards.DARK_VEGETABLE_MIN_RATIO) {
                add("深色蔬菜占比偏低（当前约 ${(darkRatio * 100).toInt()}%，建议接近一半）")
            }
            if (distinctIds.size < FoodGroupStandards.DAILY_MIN_FOOD_TYPES) {
                add("当日食物种类为 ${distinctIds.size} 种，低于每日 12 种以上的参考目标")
            }
        }

        return DailyFoodStructureReport(
            groupGrams = groupGrams,
            animalFoodTotalGrams = animalTotal,
            soyAndNutsTotalGrams = soyNutsTotal,
            darkVegetableRatio = darkRatio,
            distinctFoodCount = distinctIds.size,
            dailyDiversityTarget = FoodGroupStandards.DAILY_MIN_FOOD_TYPES,
            isDiversityMet = distinctIds.size >= FoodGroupStandards.DAILY_MIN_FOOD_TYPES,
            evaluations = evaluations,
            suggestions = suggestions
        )
    }

    fun evaluateWeekly(
        dailyItems: Map<Long, List<IngredientAmount>>,
        targetScale: Double = 1.0,
        overrides: Map<Long, Set<FoodGroup>> = emptyMap()
    ): WeeklyFoodStructureReport {
        val safeScale = if (targetScale.isFinite() && targetScale > 0.0) targetScale else 1.0
        val groupGrams = mutableMapOf<FoodGroup, Double>()
        val fishDays = linkedSetOf<Long>()
        val wholeGrainDays = linkedSetOf<Long>()
        val distinctIds = linkedSetOf<Long>()
        val distinctVegIds = linkedSetOf<Long>()
        var livestockPoultryTotal = 0.0

        dailyItems.forEach { (epochDay, amounts) ->
            amounts.forEach { amount ->
                val g = amount.grams
                if (!g.isFinite() || g <= 0.0) return@forEach
                val groups = FoodGroupClassifier.classify(amount.ingredient, overrides)
                groups.forEach { group ->
                    groupGrams[group] = (groupGrams[group] ?: 0.0) + g
                }
                if (FoodGroup.FISH in groups) fishDays.add(epochDay)
                if (FoodGroup.WHOLE_GRAINS in groups) wholeGrainDays.add(epochDay)
                if (groups.any { it in LIVESTOCK_POULTRY_GROUPS }) livestockPoultryTotal += g
                if (FoodGroup.VEGETABLES in groups) distinctVegIds.add(amount.ingredient.id)
                if (groups.any { it !in NON_DIVERSITY_GROUPS }) distinctIds.add(amount.ingredient.id)
            }
        }

        val fishGrams = groupGrams[FoodGroup.FISH] ?: 0.0
        val eggsGrams = groupGrams[FoodGroup.EGGS] ?: 0.0

        val fishEval = evaluateRange(
            FoodGroupStandards.WEEKLY_FISH,
            fishGrams,
            safeScale,
            actualFrequency = fishDays.size
        )
        val eggsEval = evaluateRange(FoodGroupStandards.WEEKLY_EGGS, eggsGrams, safeScale)
        val meatEval = evaluateRange(
            FoodGroupStandards.WEEKLY_LIVESTOCK_POULTRY,
            livestockPoultryTotal,
            safeScale
        )

        val evaluations = listOf(fishEval, eggsEval, meatEval)
        val suggestions = buildList {
            if (fishDays.size < (FoodGroupStandards.WEEKLY_FISH.minFrequencyPerWeek ?: 0)) {
                add("本周鱼虾水产安排 ${fishDays.size} 天，建议每周至少 2 次")
            }
            if (fishEval.status == StructureStatus.LOW) {
                add("本周鱼虾水产总量偏低")
            }
            if (eggsEval.status == StructureStatus.LOW) {
                add("本周蛋类总量偏低")
            } else if (eggsEval.status == StructureStatus.HIGH) {
                add("本周蛋类总量偏高")
            }
            if (meatEval.status == StructureStatus.HIGH) {
                add("本周畜禽肉总量偏高，建议适量用鱼虾或豆制品替换")
            }
            if (distinctIds.size < FoodGroupStandards.WEEKLY_MIN_FOOD_TYPES) {
                add("本周食材种类为 ${distinctIds.size} 种，低于每周 25 种以上的参考目标")
            }
        }

        return WeeklyFoodStructureReport(
            groupGrams = groupGrams,
            fishDays = fishDays.size,
            eggsTotalGrams = eggsGrams,
            livestockPoultryTotalGrams = livestockPoultryTotal,
            distinctFoodCount = distinctIds.size,
            distinctVegetableCount = distinctVegIds.size,
            wholeGrainDays = wholeGrainDays.size,
            weeklyDiversityTarget = FoodGroupStandards.WEEKLY_MIN_FOOD_TYPES,
            isDiversityMet = distinctIds.size >= FoodGroupStandards.WEEKLY_MIN_FOOD_TYPES,
            evaluations = evaluations,
            suggestions = suggestions
        )
    }

    private fun evaluateRange(
        range: FoodGroupReferenceRange,
        actualGrams: Double,
        scale: Double,
        actualFrequency: Int? = null
    ): FoodGroupEvaluation {
        val scaledMin = range.minGrams?.times(scale)
        val scaledMax = range.maxGrams?.times(scale)
        val status = when {
            actualGrams <= 0.0 && scaledMin != null && scaledMin > 0.0 -> StructureStatus.LOW
            scaledMin != null && actualGrams < scaledMin -> StructureStatus.LOW
            scaledMax != null && actualGrams > scaledMax -> StructureStatus.HIGH
            else -> StructureStatus.IN_RANGE
        }
        return FoodGroupEvaluation(
            key = range.key,
            label = range.label,
            actualGrams = actualGrams,
            minTargetGrams = scaledMin,
            maxTargetGrams = scaledMax,
            status = status,
            actualFrequency = actualFrequency,
            minFrequencyTarget = range.minFrequencyPerWeek,
            note = range.note
        )
    }
}
