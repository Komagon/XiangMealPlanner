package com.xiangmeal.planner.domain.nutrition

import com.xiangmeal.planner.data.local.entity.PregnancyStage
import com.xiangmeal.planner.data.preferences.ActivityLevel
import com.xiangmeal.planner.data.preferences.Gender

/**
 * 生理阶段分类（对应技术规范 §4.1）
 */
enum class PhysiologicalStage(val label: String) {
    GENERAL_ADULT("普通成年人"),
    CHILD_ADOLESCENT("儿童及青少年"),
    OLDER_ADULT("老年人"),
    PREGNANT_T1("孕早期"),
    PREGNANT_T2("孕中期"),
    PREGNANT_T3("孕晚期"),
    LACTATING("哺乳期")
}

/**
 * 膳食营养素参考摄入量类型（对应技术规范 §4.2）
 * - EAR: 平均需要量
 * - RNI: 推荐摄入量
 * - AI: 适宜摄入量
 * - UL: 可耐受最高摄入量
 * - AMDR: 可接受宏量营养素供能范围
 * - PI_NCD: 预防非传染性慢性病建议摄入量
 */
enum class ReferenceIntakeType(val label: String) {
    EAR("平均需要量"),
    RNI("推荐摄入量"),
    AI("适宜摄入量"),
    UL("可耐受最高摄入量"),
    AMDR("可接受宏量营养素供能范围"),
    PI_NCD("慢性病预防建议摄入量")
}

/**
 * 宏量营养素供能比范围（AMDR）
 */
data class MacroRange(
    val nutrientKey: String,
    val label: String,
    val minRatio: Double,
    val maxRatio: Double,
    val type: ReferenceIntakeType = ReferenceIntakeType.AMDR,
    val source: String,
    val version: String,
    val verified: Boolean = true,
    val notes: String = ""
)

/**
 * 单项营养素参考摄入量标准条目
 */
data class NutrientReferenceTarget(
    val nutrientKey: String,
    val label: String,
    val unit: String,
    val type: ReferenceIntakeType,
    val value: Double,
    val minAge: Int,
    val maxAge: Int,
    val sex: Gender?, // null 表示男女通用
    val stage: PhysiologicalStage,
    val source: String,
    val version: String,
    val effectiveVersion: String = version,
    val verified: Boolean,
    val notes: String = ""
)

/**
 * 饮水参考标准（明确区分饮用水与食物中水分）
 */
data class WaterReferenceTarget(
    val drinkingWaterMl: Int,
    val baseDrinkingWaterMl: Int,
    val activityAdjustmentMl: Int,
    val activityAdjustmentNote: String,
    val foodWaterNote: String = "此处为每日饮用水参考目标，不含食物中水分",
    val source: String,
    val version: String,
    val verified: Boolean
)

/**
 * 中国居民权威营养标准库（依据 WS/T 578 / DRIs 2023 / DG 2022）。
 *
 * 诚实性原则：
 * - verified = true 表示数值已在本次整改中对照公开官方标准原文/摘要核实；
 * - verified = false 表示该年龄段/生理阶段的具体细分数值暂按行业常用参考值占位，
 *   待对照《中国居民膳食营养素参考摄入量（2023版）》完整表格逐项复核，界面与报告需保留提示。
 */
object NutritionStandards {
    const val SOURCE_DRIS_2023 = "中国居民膳食营养素参考摄入量（2023版）"
    const val VERSION_DRIS_2023 = "2023"
    const val SOURCE_WS_T_578 = "WS/T 578 中国居民膳食营养素参考摄入量"
    const val VERSION_WS_T_578 = "2017-2018"
    const val SOURCE_DG_2022 = "中国居民膳食指南（2022）"
    const val VERSION_DG_2022 = "2022"
    const val SOURCE_PREGNANCY_2022 = "中国孕期妇女膳食指南（2022）"
    const val VERSION_PREGNANCY_2022 = "2022"

    const val CHILD_AGE_LIMIT = 18
    const val OLDER_ADULT_AGE_LIMIT = 65

    private const val PENDING_REVIEW_NOTE = "待对照《中国居民膳食营养素参考摄入量（2023版）》原文表逐项复核"

    /**
     * 根据年龄与特殊需求解析生理阶段
     */
    fun resolveStage(
        age: Int,
        specialNeed: String,
        pregnancyStage: String = ""
    ): PhysiologicalStage {
        return when {
            specialNeed.contains("哺乳") -> PhysiologicalStage.LACTATING
            specialNeed.contains("孕妇") -> when (pregnancyStage) {
                PregnancyStage.FIRST -> PhysiologicalStage.PREGNANT_T1
                PregnancyStage.THIRD -> PhysiologicalStage.PREGNANT_T3
                else -> PhysiologicalStage.PREGNANT_T2
            }
            age < CHILD_AGE_LIMIT -> PhysiologicalStage.CHILD_ADOLESCENT
            age >= OLDER_ADULT_AGE_LIMIT || specialNeed.contains("老人") -> PhysiologicalStage.OLDER_ADULT
            else -> PhysiologicalStage.GENERAL_ADULT
        }
    }

    /**
     * 宏量营养素 AMDR 供能比例范围
     */
    fun macroRanges(stage: PhysiologicalStage): Map<String, MacroRange> {
        val proteinRange = if (stage == PhysiologicalStage.OLDER_ADULT) {
            MacroRange(
                nutrientKey = "protein",
                label = "蛋白质",
                minRatio = 0.15,
                maxRatio = 0.20,
                source = SOURCE_WS_T_578,
                version = VERSION_WS_T_578,
                verified = true,
                notes = "65岁及以上老年人蛋白质供能比为 15%～20%"
            )
        } else {
            MacroRange(
                nutrientKey = "protein",
                label = "蛋白质",
                minRatio = 0.10,
                maxRatio = 0.15,
                source = SOURCE_WS_T_578,
                version = VERSION_WS_T_578,
                verified = true,
                notes = "成人宏量供能比范围 10%～15%"
            )
        }

        val fatRange = MacroRange(
            nutrientKey = "fat",
            label = "总脂肪",
            minRatio = 0.20,
            maxRatio = 0.30,
            source = SOURCE_WS_T_578,
            version = VERSION_WS_T_578,
            verified = true,
            notes = if (stage == PhysiologicalStage.CHILD_ADOLESCENT) {
                "低龄儿童脂肪供能比应高于成人，具体分段待对照 2023 版复核"
            } else {
                "成人脂肪供能比范围 20%～30%"
            }
        )

        val carbsRange = MacroRange(
            nutrientKey = "carbs",
            label = "碳水化合物",
            minRatio = 0.50,
            maxRatio = 0.65,
            source = SOURCE_WS_T_578,
            version = VERSION_WS_T_578,
            verified = true,
            notes = "成人碳水化合物供能比范围 50%～65%"
        )

        return mapOf(
            "protein" to proteinRange,
            "fat" to fatRange,
            "carbs" to carbsRange
        )
    }

    /**
     * 膳食纤维参考目标（WS/T 578.1：成人 AI 25～30 g/d）
     */
    fun fiberTarget(stage: PhysiologicalStage, specialNeed: String = ""): NutrientReferenceTarget {
        val value = when {
            specialNeed.contains("控糖") -> 30.0
            stage in setOf(
                PhysiologicalStage.PREGNANT_T1,
                PhysiologicalStage.PREGNANT_T2,
                PhysiologicalStage.PREGNANT_T3
            ) -> 28.0
            stage == PhysiologicalStage.CHILD_ADOLESCENT -> 20.0
            else -> 25.0
        }
        val verified = stage == PhysiologicalStage.GENERAL_ADULT || stage == PhysiologicalStage.OLDER_ADULT
        return NutrientReferenceTarget(
            nutrientKey = "fiberG",
            label = "膳食纤维",
            unit = "g",
            type = ReferenceIntakeType.AI,
            value = value,
            minAge = if (stage == PhysiologicalStage.CHILD_ADOLESCENT) 1 else 18,
            maxAge = if (stage == PhysiologicalStage.CHILD_ADOLESCENT) 17 else 105,
            sex = null,
            stage = stage,
            source = SOURCE_WS_T_578,
            version = VERSION_WS_T_578,
            verified = verified,
            notes = if (verified) "成人膳食纤维适宜摄入量 25～30 g/d" else PENDING_REVIEW_NOTE
        )
    }

    /**
     * 每日饮用水参考目标（依据《中国居民膳食指南（2022）》准则六）
     * 温和气候条件下低身体活动水平：成年男性 1700 ml/d，成年女性 1500 ml/d。
     */
    fun waterTarget(
        gender: Gender,
        age: Int,
        activityLevel: ActivityLevel,
        stage: PhysiologicalStage
    ): WaterReferenceTarget {
        val baseMl = when {
            age < 4 -> 700
            age < 7 -> 800
            age < 11 -> 1000
            age < 14 -> if (gender == Gender.MALE) 1300 else 1100
            age < 18 -> if (gender == Gender.MALE) 1400 else 1200
            stage == PhysiologicalStage.LACTATING -> 2100
            stage in setOf(
                PhysiologicalStage.PREGNANT_T1,
                PhysiologicalStage.PREGNANT_T2,
                PhysiologicalStage.PREGNANT_T3
            ) -> 1700
            gender == Gender.MALE -> 1700
            else -> 1500
        }

        val activityExtra = when (activityLevel) {
            ActivityLevel.LOW -> 0
            ActivityLevel.MODERATE -> 300
            ActivityLevel.HIGH -> 600
        }

        val isVerifiedAdult = age >= 18 && stage in setOf(
            PhysiologicalStage.GENERAL_ADULT,
            PhysiologicalStage.OLDER_ADULT
        )
        val note = buildString {
            append(
                when (activityLevel) {
                    ActivityLevel.LOW -> "按温和气候低身体活动水平基准"
                    ActivityLevel.MODERATE -> "在低活动基准上增加 300 ml 活动补水参考"
                    ActivityLevel.HIGH -> "在低活动基准上增加 600 ml 活动补水参考"
                }
            )
            append("；高温环境、大量出汗或发热时需额外适量补水")
            if (!isVerifiedAdult) append("（细分人群基准$PENDING_REVIEW_NOTE）")
        }

        return WaterReferenceTarget(
            drinkingWaterMl = baseMl + activityExtra,
            baseDrinkingWaterMl = baseMl,
            activityAdjustmentMl = activityExtra,
            activityAdjustmentNote = note,
            source = SOURCE_DG_2022,
            version = VERSION_DG_2022,
            verified = isVerifiedAdult
        )
    }

    /**
     * 16 项微量营养素参考目标（覆盖技术规范 §4.5 全部清单）
     * 不将成年男性数值简单复制给女性、儿童、老人和孕妇。
     */
    fun micronutrientTargets(
        age: Int,
        gender: Gender,
        stage: PhysiologicalStage
    ): Map<String, NutrientReferenceTarget> {
        val isMale = gender == Gender.MALE
        val isOlder = stage == PhysiologicalStage.OLDER_ADULT || age >= OLDER_ADULT_AGE_LIMIT
        val isChild = stage == PhysiologicalStage.CHILD_ADOLESCENT || age < CHILD_AGE_LIMIT
        val isPregnant = stage in setOf(
            PhysiologicalStage.PREGNANT_T1,
            PhysiologicalStage.PREGNANT_T2,
            PhysiologicalStage.PREGNANT_T3
        )
        val isLactating = stage == PhysiologicalStage.LACTATING

        val ageMin = if (isChild) 1 else if (isOlder) 65 else 18
        val ageMax = if (isChild) 17 else if (isOlder) 105 else 64

        fun entry(
            key: String,
            label: String,
            unit: String,
            type: ReferenceIntakeType,
            value: Double,
            sexSpecific: Boolean = false,
            verified: Boolean = false,
            extraNote: String = ""
        ): NutrientReferenceTarget = NutrientReferenceTarget(
            nutrientKey = key,
            label = label,
            unit = unit,
            type = type,
            value = value,
            minAge = ageMin,
            maxAge = ageMax,
            sex = if (sexSpecific) gender else null,
            stage = stage,
            source = SOURCE_DRIS_2023,
            version = VERSION_DRIS_2023,
            verified = verified,
            notes = if (verified) extraNote else listOf(extraNote, PENDING_REVIEW_NOTE).filter { it.isNotBlank() }.joinToString("；")
        )

        val calcium = when {
            isChild && age < 4 -> 600.0
            isChild && age < 7 -> 800.0
            isChild && age < 11 -> 1000.0
            isChild -> 1200.0
            stage == PhysiologicalStage.PREGNANT_T1 -> 800.0
            isPregnant || isLactating -> 1000.0
            isOlder -> 1000.0
            else -> 800.0
        }

        val iron = when {
            isChild && age < 4 -> 9.0
            isChild && age < 11 -> 10.0
            isChild -> if (isMale) 15.0 else 18.0
            stage == PhysiologicalStage.PREGNANT_T1 -> 20.0
            stage == PhysiologicalStage.PREGNANT_T2 -> 24.0
            stage == PhysiologicalStage.PREGNANT_T3 -> 29.0
            isLactating -> 24.0
            isOlder -> 12.0
            isMale -> 12.0
            else -> 20.0
        }

        val zinc = when {
            isChild && age < 7 -> 5.0
            isChild && age < 11 -> 7.0
            isChild -> if (isMale) 11.5 else 9.0
            isPregnant -> 9.5
            isLactating -> 12.0
            isMale -> 12.5
            else -> 7.5
        }

        val potassium = when {
            isChild && age < 4 -> 900.0
            isChild && age < 7 -> 1200.0
            isChild && age < 11 -> 1500.0
            isChild -> 1900.0
            else -> 2000.0
        }

        val magnesium = when {
            isChild && age < 4 -> 140.0
            isChild && age < 7 -> 170.0
            isChild && age < 11 -> 250.0
            isChild -> 320.0
            isPregnant -> 370.0
            isOlder -> 320.0
            else -> 330.0
        }

        val iodine = when {
            isChild && age < 11 -> 90.0
            isChild -> 120.0
            isPregnant -> 230.0
            isLactating -> 240.0
            else -> 120.0
        }

        val selenium = when {
            isChild && age < 4 -> 25.0
            isChild && age < 7 -> 30.0
            isChild && age < 11 -> 40.0
            isChild -> 55.0
            isPregnant -> 65.0
            isLactating -> 78.0
            else -> 60.0
        }

        val vitaminA = when {
            isChild && age < 4 -> 310.0
            isChild && age < 7 -> 360.0
            isChild && age < 11 -> 500.0
            isChild -> if (isMale) 750.0 else 650.0
            isPregnant -> 770.0
            isLactating -> 1300.0
            isMale -> 800.0
            else -> 700.0
        }

        val vitaminB1 = when {
            isChild && age < 7 -> 0.8
            isChild && age < 11 -> 1.0
            isChild -> if (isMale) 1.4 else 1.2
            isPregnant -> 1.5
            isLactating -> 1.5
            isMale -> 1.4
            else -> 1.2
        }

        val vitaminB2 = when {
            isChild && age < 7 -> 0.7
            isChild && age < 11 -> 1.0
            isChild -> if (isMale) 1.4 else 1.2
            isPregnant -> 1.5
            isLactating -> 1.7
            isMale -> 1.4
            else -> 1.2
        }

        val vitaminB6 = when {
            isChild && age < 7 -> 0.6
            isChild && age < 11 -> 0.9
            isChild -> 1.2
            isPregnant -> 2.2
            isLactating -> 1.7
            isOlder -> 1.6
            else -> 1.4
        }

        val vitaminB12 = when {
            isChild && age < 4 -> 1.0
            isChild && age < 7 -> 1.2
            isChild && age < 11 -> 1.4
            isPregnant -> 2.9
            isLactating -> 3.2
            else -> 2.4
        }

        val folate = when {
            isChild && age < 4 -> 160.0
            isChild && age < 7 -> 190.0
            isChild && age < 11 -> 250.0
            isPregnant -> 600.0
            isLactating -> 550.0
            else -> 400.0
        }

        val vitaminC = when {
            isChild && age < 4 -> 40.0
            isChild && age < 7 -> 50.0
            isChild && age < 11 -> 65.0
            isChild -> 90.0
            stage == PhysiologicalStage.PREGNANT_T1 -> 100.0
            isPregnant -> 115.0
            isLactating -> 150.0
            else -> 100.0
        }

        val vitaminD = when {
            isOlder -> 15.0
            else -> 10.0
        }

        val vitaminE = when {
            isChild && age < 4 -> 6.0
            isChild && age < 7 -> 7.0
            isChild && age < 11 -> 9.0
            isLactating -> 17.0
            else -> 14.0
        }

        val isGeneralAdult = stage == PhysiologicalStage.GENERAL_ADULT

        return linkedMapOf(
            "calciumMg" to entry("calciumMg", "钙", "mg", ReferenceIntakeType.RNI, calcium, verified = isGeneralAdult),
            "ironMg" to entry("ironMg", "铁", "mg", ReferenceIntakeType.RNI, iron, sexSpecific = !isPregnant && !isLactating, verified = isGeneralAdult),
            "zincMg" to entry("zincMg", "锌", "mg", ReferenceIntakeType.RNI, zinc, sexSpecific = !isPregnant && !isLactating, verified = isGeneralAdult),
            "potassiumMg" to entry("potassiumMg", "钾", "mg", ReferenceIntakeType.AI, potassium, verified = false),
            "magnesiumMg" to entry("magnesiumMg", "镁", "mg", ReferenceIntakeType.RNI, magnesium, verified = false),
            "iodineUg" to entry("iodineUg", "碘", "μg", ReferenceIntakeType.RNI, iodine, verified = isGeneralAdult),
            "seleniumUg" to entry("seleniumUg", "硒", "μg", ReferenceIntakeType.RNI, selenium, verified = isGeneralAdult),
            "vitaminAUgRae" to entry("vitaminAUgRae", "维生素A", "μg RAE", ReferenceIntakeType.RNI, vitaminA, sexSpecific = !isPregnant && !isLactating, verified = false),
            "vitaminB1Mg" to entry("vitaminB1Mg", "维生素B1", "mg", ReferenceIntakeType.RNI, vitaminB1, sexSpecific = !isPregnant && !isLactating, verified = false),
            "vitaminB2Mg" to entry("vitaminB2Mg", "维生素B2", "mg", ReferenceIntakeType.RNI, vitaminB2, sexSpecific = !isPregnant && !isLactating, verified = false),
            "vitaminB6Mg" to entry("vitaminB6Mg", "维生素B6", "mg", ReferenceIntakeType.RNI, vitaminB6, verified = false),
            "vitaminB12Ug" to entry("vitaminB12Ug", "维生素B12", "μg", ReferenceIntakeType.RNI, vitaminB12, verified = false),
            "folateUg" to entry("folateUg", "叶酸", "μg DFE", ReferenceIntakeType.RNI, folate, verified = isGeneralAdult),
            "vitaminCMg" to entry("vitaminCMg", "维生素C", "mg", ReferenceIntakeType.RNI, vitaminC, verified = false),
            "vitaminDUg" to entry("vitaminDUg", "维生素D", "μg", ReferenceIntakeType.RNI, vitaminD, verified = false),
            "vitaminEMg" to entry("vitaminEMg", "维生素E", "mg", ReferenceIntakeType.AI, vitaminE, verified = false)
        )
    }
}
