package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.local.entity.PregnancyStage
import com.xiangmeal.planner.data.preferences.ActivityLevel
import com.xiangmeal.planner.data.preferences.FitnessGoal
import com.xiangmeal.planner.data.preferences.Gender
import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.data.preferences.UserProfile
import com.xiangmeal.planner.domain.nutrition.MacroRange
import com.xiangmeal.planner.domain.nutrition.NutrientReferenceTarget
import com.xiangmeal.planner.domain.nutrition.NutritionStandards
import com.xiangmeal.planner.domain.nutrition.PhysiologicalStage
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

val SPECIAL_NEED_OPTIONS = listOf(
    "常规均衡",
    "控糖减脂",
    "老人少盐软烂",
    "儿童补钙",
    "孕妇高蛋白叶酸",
    "增肌高蛋白",
    "胃肠偏弱少辣"
)

data class DailyNutritionTarget(
    val caloriesKcal: Double,
    val proteinGrams: Double,
    val carbsGrams: Double,
    val fatGrams: Double,
    val fiberGrams: Double = 25.0,
    val maxSodiumMg: Double = 2000.0,
    val waterMl: Int,
    /** 这组目标值的计算依据与未核实之处，界面与分享文案需要原样展示 */
    val basisNote: String = "",
    /** V1.2 新增：匹配的生理阶段 */
    val physiologicalStage: PhysiologicalStage = PhysiologicalStage.GENERAL_ADULT,
    /** V1.2 新增：宏量营养素 AMDR 供能比例范围 */
    val macroRanges: Map<String, MacroRange> = emptyMap(),
    /** V1.2 新增：16 项微量营养素参考目标（来源于 NutritionStandards） */
    val micronutrientTargets: Map<String, NutrientReferenceTarget> = emptyMap(),
    /** V1.2 新增：三大营养素换算总能量（protein*4 + fat*9 + carbs*4） */
    val macroEnergyKcal: Double = caloriesKcal,
    /** V1.2 新增：宏量总能量与目标总能量差值（kcal） */
    val energyBalanceDiffKcal: Double = 0.0,
    /** V1.2 新增：能量平衡校验是否通过 */
    val isEnergyBalanced: Boolean = true,
    /** V1.2 新增：每日饮用水参考目标（不含食物中水分） */
    val waterReferenceMl: Int = waterMl,
    /** V1.2 新增：饮水目标依据与活动/高温提示 */
    val waterNote: String = "",
    /** V1.2 新增：所有公式计算结果均为估算值，而非精确测量值 */
    val isEstimate: Boolean = true,
    /** V1.2 新增：缺失或超出范围需要补全的档案提示 */
    val missingProfileHints: List<String> = emptyList()
)

data class HouseholdNutritionTarget(
    val activeMemberCount: Int,
    val totalTarget: DailyNutritionTarget,
    val effectiveSpiceLevel: Int,
    val anyLimitCuredMeat: Boolean,
    val specialNeedSummary: List<String>,
    val servingMultiplier: Double,
    val stapleRiceFactor: Double = servingMultiplier,
    val recommendedLunchCombo: MealComboPreset = MealComboPreset.MEAT_VEG,
    val recommendedDinnerCombo: MealComboPreset = MealComboPreset.TWO_ONE_SOUP,
    val comboRecommendationReason: String = ""
)

object NutritionCalculator {
    private const val REFERENCE_ADULT_KCAL = 1900.0
    private const val PORTION_FACTOR_MIN = 0.55
    private const val PORTION_FACTOR_MAX = 1.45
    /** 18 岁以下按儿童公式计算（《中国居民膳食营养素参考摄入量 2013》Schofield 年龄段的分界） */
    const val CHILD_AGE_LIMIT = NutritionStandards.CHILD_AGE_LIMIT

    // ---- 儿童基础代谢：Schofield 公式（kJ/d 换算为 kcal/d，1 kcal = 4.184 kJ）----
    // 出处：《中国居民膳食营养素参考摄入量（2013 版）》表 1-2-4「按体重计算基础代谢的公式」（Schofield，
    // WHO Technical Report Series 724, 1985, Annex 1）；仅用体重项：
    //   0~    男 BMR = 60.9W - 54     女 BMR = 61.0W - 51     (kcal/d)
    //   3~    男 BMR = 22.7W + 495    女 BMR = 22.5W + 499
    //   10~   男 BMR = 17.5W + 651    女 BMR = 12.2W + 746   （18~ 起成人公式，见 Mifflin-St Jeor）
    // 18~ 以上各年龄段的 Schofield 行与 60~ 行未能核对到原文，成人继续沿用 Mifflin-St Jeor，不自行补表。
    private fun schofieldChildBmrKcal(age: Int, gender: Gender, weightKg: Double): Double {
        val male = gender == Gender.MALE
        return when {
            age < 3 -> if (male) 60.9 * weightKg - 54 else 61.0 * weightKg - 51
            age < 10 -> if (male) 22.7 * weightKg + 495 else 22.5 * weightKg + 499
            else -> if (male) 17.5 * weightKg + 651 else 12.2 * weightKg + 746
        }
    }

    fun calculateTarget(profile: UserProfile): DailyNutritionTarget {
        return calculateCore(
            gender = profile.gender,
            age = profile.age,
            heightCm = profile.heightCm,
            weightKg = profile.weightKg,
            activityLevel = profile.activityLevel,
            fitnessGoal = profile.fitnessGoal,
            limitCuredMeat = profile.limitCuredMeat,
            specialNeed = "常规均衡"
        )
    }

    fun calculateTargetForMember(member: FamilyMemberEntity): DailyNutritionTarget {
        val gender = runCatching { Gender.valueOf(member.gender) }.getOrDefault(Gender.MALE)
        val activity = runCatching { ActivityLevel.valueOf(member.activityLevel) }.getOrDefault(ActivityLevel.LOW)
        val goal = runCatching { FitnessGoal.valueOf(member.fitnessGoal) }.getOrDefault(FitnessGoal.MAINTAIN)
        return calculateCore(
            gender = gender,
            age = member.age,
            heightCm = member.heightCm,
            weightKg = member.weightKg,
            activityLevel = activity,
            fitnessGoal = goal,
            limitCuredMeat = member.limitCuredMeat,
            specialNeed = member.specialNeed,
            pregnancyStage = member.pregnancyStage
        )
    }

    /**
     * 按每人热量需求相对于标准成人参考值（1900 kcal）计算个体份量系数。
     * 例如：儿童/老人/减脂通常在 0.65~0.85，增肌/孕妇/重体力通常在 1.10~1.40。
     */
    fun estimateMemberPortionFactor(member: FamilyMemberEntity): Double {
        val target = calculateTargetForMember(member)
        val raw = target.caloriesKcal / REFERENCE_ADULT_KCAL
        return roundToStep(raw.coerceIn(PORTION_FACTOR_MIN, PORTION_FACTOR_MAX), 0.05)
    }

    fun calculateHouseholdTarget(
        members: List<FamilyMemberEntity>,
        fallbackProfile: UserProfile
    ): HouseholdNutritionTarget {
        val active = members.filter { it.isActive }
        if (active.isEmpty()) {
            val single = calculateTarget(fallbackProfile)
            val singleFactor = roundToStep((single.caloriesKcal / REFERENCE_ADULT_KCAL).coerceIn(PORTION_FACTOR_MIN, PORTION_FACTOR_MAX), 0.05)
            return HouseholdNutritionTarget(
                activeMemberCount = 1,
                totalTarget = single,
                effectiveSpiceLevel = fallbackProfile.maxSpiceLevel,
                anyLimitCuredMeat = fallbackProfile.limitCuredMeat,
                specialNeedSummary = emptyList(),
                servingMultiplier = singleFactor,
                stapleRiceFactor = singleFactor,
                recommendedLunchCombo = MealComboPreset.SINGLE,
                recommendedDinnerCombo = MealComboPreset.SINGLE,
                comboRecommendationReason = "单人就餐，推荐 1 菜简餐，份量已按你的目标热量系数（${formatFactor(singleFactor)}份）调整"
            )
        }

        val perMemberTargets = active.map { calculateTargetForMember(it) }
        val perMemberFactors = active.map { estimateMemberPortionFactor(it) }

        val totalCalories = perMemberTargets.sumOf { it.caloriesKcal }
        val totalProtein = perMemberTargets.sumOf { it.proteinGrams }
        val totalCarbs = perMemberTargets.sumOf { it.carbsGrams }
        val totalFat = perMemberTargets.sumOf { it.fatGrams }
        val totalFiber = perMemberTargets.sumOf { it.fiberGrams }
        val totalSodium = perMemberTargets.sumOf { it.maxSodiumMg }
        val totalWater = perMemberTargets.sumOf { it.waterMl }
        val totalMacroEnergy = totalProtein * 4.0 + totalFat * 9.0 + totalCarbs * 4.0
        val energyDiff = totalMacroEnergy - totalCalories
        val balanced = abs(energyDiff) <= max(20.0, totalCalories * 0.02)

        // 综合辣度上限取全员最低可接受值，若含胃弱/老人/儿童需求进一步保护
        val minDeclaredSpice = active.minOf { it.maxSpiceLevel }
        val mildForced = active.any {
            it.specialNeed.contains("胃肠") || it.specialNeed.contains("老人") || it.specialNeed.contains("儿童")
        }
        val effectiveSpice = if (mildForced) minOf(minDeclaredSpice, 1) else minDeclaredSpice

        val needs = active.map { it.specialNeed }.filter { it.isNotBlank() && it != "常规均衡" }.distinct()

        // 食材总份量系数 = 全员个体份量系数之和（不再是简单的“人数×1”）
        val weightedServings = roundToStep(perMemberFactors.sum(), 0.05)

        // 主食系数：控糖减脂成员适当调减生米克重（×0.80），避免碳水超标
        val stapleFactorRaw = active.zip(perMemberFactors).sumOf { (member, factor) ->
            if (member.specialNeed.contains("控糖")) factor * 0.80 else factor
        }
        val stapleRiceFactor = roundToStep(stapleFactorRaw, 0.05)

        // 根据就餐人数 + 特殊饮食需求多样性，推荐合理的午/晚餐菜量组合
        val hasGentleNeed = active.any {
            it.specialNeed.contains("老人") || it.specialNeed.contains("儿童") || it.specialNeed.contains("胃肠")
        }
        val hasHighNeed = active.any {
            it.specialNeed.contains("增肌") || it.specialNeed.contains("孕妇")
        }
        val hasSugarControl = active.any { it.specialNeed.contains("控糖") }

        val (recLunch, recDinner, reason) = when (active.size) {
            1 -> {
                if (hasHighNeed) {
                    Triple(
                        MealComboPreset.MEAT_VEG,
                        MealComboPreset.MEAT_VEG,
                        "1 人含高蛋白/孕期需求，推荐荤素搭配，兼顾营养与份量"
                    )
                } else if (hasGentleNeed || hasSugarControl) {
                    Triple(
                        MealComboPreset.MEAT_VEG,
                        MealComboPreset.SINGLE,
                        "1 人有清淡/控糖需求，午餐荤素搭配、晚餐 1 菜简餐更轻负担"
                    )
                } else {
                    Triple(
                        MealComboPreset.SINGLE,
                        MealComboPreset.SINGLE,
                        "1 人日常就餐，推荐 1 菜简餐减少备菜与剩菜"
                    )
                }
            }
            2 -> {
                if (hasGentleNeed || needs.size >= 2) {
                    Triple(
                        MealComboPreset.MEAT_VEG,
                        MealComboPreset.TWO_ONE_SOUP,
                        "2 人就餐且需求有差异，晚餐推荐 2 菜 1 汤方便各自照顾口味"
                    )
                } else {
                    Triple(
                        MealComboPreset.MEAT_VEG,
                        MealComboPreset.MEAT_VEG,
                        "2 人均衡就餐，推荐午晚餐荤素搭配"
                    )
                }
            }
            3 -> {
                if (hasGentleNeed || hasSugarControl || needs.size >= 2) {
                    Triple(
                        MealComboPreset.TWO_ONE_SOUP,
                        MealComboPreset.THREE_ONE_SOUP,
                        "3 人就餐且含特殊饮食需求，推荐晚餐升级为 3 菜 1 汤兼顾全家"
                    )
                } else {
                    Triple(
                        MealComboPreset.TWO_ONE_SOUP,
                        MealComboPreset.TWO_ONE_SOUP,
                        "3 人就餐，推荐午晚餐 2 菜 1 汤，营养均衡不浪费"
                    )
                }
            }
            else -> {
                Triple(
                    MealComboPreset.THREE_ONE_SOUP,
                    MealComboPreset.THREE_ONE_SOUP,
                    "${active.size} 人家庭就餐，推荐午晚餐 3 菜 1 汤，满足多人分食与口味均衡"
                )
            }
        }

        val finalReason = buildString {
            append(reason)
            if (hasSugarControl) append("（已为控糖成员适度下调主食克重）")
        }

        return HouseholdNutritionTarget(
            activeMemberCount = active.size,
            totalTarget = DailyNutritionTarget(
                caloriesKcal = totalCalories,
                proteinGrams = totalProtein,
                carbsGrams = totalCarbs,
                fatGrams = totalFat,
                fiberGrams = totalFiber,
                maxSodiumMg = totalSodium,
                waterMl = totalWater,
                basisNote = perMemberTargets.map { it.basisNote }.filter { it.isNotBlank() }.distinct().joinToString("；"),
                macroEnergyKcal = totalMacroEnergy,
                energyBalanceDiffKcal = energyDiff,
                isEnergyBalanced = balanced,
                waterReferenceMl = totalWater,
                waterNote = "家庭总饮水参考为各就餐成员饮用水目标之和（不含食物中水分）",
                isEstimate = true,
                missingProfileHints = perMemberTargets.flatMap { it.missingProfileHints }.distinct()
            ),
            effectiveSpiceLevel = effectiveSpice,
            anyLimitCuredMeat = active.any { it.limitCuredMeat || it.specialNeed.contains("老人") || it.specialNeed.contains("孕妇") },
            specialNeedSummary = needs,
            servingMultiplier = weightedServings,
            stapleRiceFactor = stapleRiceFactor,
            recommendedLunchCombo = recLunch,
            recommendedDinnerCombo = recDinner,
            comboRecommendationReason = finalReason
        )
    }

    private fun roundToStep(value: Double, step: Double): Double {
        return (value / step).roundToInt() * step
    }

    fun formatFactor(value: Double): String {
        val rounded = roundToStep(value, 0.05)
        return if (rounded % 1.0 == 0.0) {
            rounded.roundToInt().toString()
        } else {
            String.format("%.2f", rounded).trimEnd('0').trimEnd('.')
        }
    }

    private fun calculateCore(
        gender: Gender,
        age: Int,
        heightCm: Double,
        weightKg: Double,
        activityLevel: ActivityLevel,
        fitnessGoal: FitnessGoal,
        limitCuredMeat: Boolean,
        specialNeed: String,
        pregnancyStage: String = ""
    ): DailyNutritionTarget {
        val missingHints = mutableListOf<String>()
        if (age < 1 || age > 105) {
            missingHints.add("年龄超出有效范围（1～105），已按边界处理")
        }
        if (!heightCm.isFinite() || heightCm < 40.0 || heightCm > 250.0) {
            missingHints.add("身高缺失或超出有效范围，已按边界或默认值估算")
        }
        if (!weightKg.isFinite() || weightKg < 2.0 || weightKg > 300.0) {
            missingHints.add("体重缺失或超出有效范围，已按边界或默认值估算")
        }
        if (specialNeed.contains("孕妇") && pregnancyStage.isBlank()) {
            missingHints.add("孕期成员未填具体阶段，已暂按孕中期估算，请补全")
        }

        // 极端输入保护：非有限数或明显离谱的年龄/身高/体重按边界处理，避免出现 NaN / 负数 / 天文数字
        val safeAge = age.coerceIn(1, 105)
        val safeHeight = if (heightCm.isFinite()) heightCm.coerceIn(40.0, 250.0) else 170.0
        val safeWeight = if (weightKg.isFinite()) weightKg.coerceIn(2.0, 300.0) else 65.0
        val stage = NutritionStandards.resolveStage(safeAge, specialNeed, pregnancyStage)
        val isChild = stage == PhysiologicalStage.CHILD_ADOLESCENT
        val isOlder = stage == PhysiologicalStage.OLDER_ADULT
        val isPregnant = stage in setOf(
            PhysiologicalStage.PREGNANT_T1,
            PhysiologicalStage.PREGNANT_T2,
            PhysiologicalStage.PREGNANT_T3
        )

        // 成人（含老人）：Mifflin-St Jeor；儿童（<18 岁）：Schofield 年龄段公式
        val bmr = if (isChild) {
            schofieldChildBmrKcal(safeAge, gender, safeWeight)
        } else {
            val genderOffset = if (gender == Gender.MALE) 5.0 else -161.0
            10.0 * safeWeight + 6.25 * safeHeight - 5.0 * safeAge + genderOffset
        }
        var calories = bmr * activityLevel.multiplier + fitnessGoal.calorieDelta

        // 依据 WS/T 578.1 AMDR 重新设置宏量营养素默认比例：
        // - 普通成人：蛋白 15%（AMDR 10%～15%），脂肪 25%（AMDR 20%～30%），余量碳水（AMDR 50%～65%）
        // - 老年人（>=65 岁或标「老人」）：蛋白 18%（WS/T 578.1：65岁及以上为 15%～20%）
        // - 不再对普通成人套用固定的 体重 × 1.1g 兜底
        var proteinRatio = if (isOlder) 0.18 else 0.15
        var fatRatio = 0.25
        var maxSodium = if (limitCuredMeat) 2000.0 else 2300.0
        val fiberTarget = NutritionStandards.fiberTarget(stage, specialNeed)
        var fiber = fiberTarget.value
        var pregnancyExtraProtein = 0.0

        when {
            specialNeed.contains("控糖") -> {
                calories -= 100.0
                proteinRatio = 0.20
                fatRatio = 0.28
                fiber = 30.0
            }
            specialNeed.contains("增肌") -> {
                calories += 150.0
                proteinRatio = 0.22
                fatRatio = 0.22
            }
            specialNeed.contains("老人") -> {
                maxSodium = 1600.0
                proteinRatio = 0.18
                fatRatio = 0.24
            }
            specialNeed.contains("儿童") -> {
                if (!isChild) calories = max(calories, 1400.0)
                proteinRatio = 0.15
                maxSodium = 1500.0
            }
            specialNeed.contains("孕妇") -> {
                // 孕期增量按阶段：孕早期 +0/+0，孕中期 +300 kcal/+15 g，孕晚期 +450 kcal/+30 g
                calories += PregnancyStage.extraKcal(pregnancyStage)
                pregnancyExtraProtein = PregnancyStage.extraProteinG(pregnancyStage)
                proteinRatio = 0.15
                maxSodium = 1800.0
                fiber = 28.0
            }
            specialNeed.contains("胃肠") -> {
                maxSodium = 1800.0
                fatRatio = 0.22
            }
        }

        // 下限：成人 1100 kcal（产品规则）；儿童不低于基础代谢
        val finalCalories = if (isChild) {
            max(bmr, calories.roundToInt().toDouble())
        } else {
            max(1100.0, calories.roundToInt().toDouble())
        }

        val proteinGrams = (finalCalories * proteinRatio / 4.0) + pregnancyExtraProtein
        val fatGrams = finalCalories * fatRatio / 9.0
        // 碳水化合物与总能量严格联动，确保蛋白*4 + 脂肪*9 + 碳水*4 ≈ 目标总能量
        val carbsGrams = max(0.0, (finalCalories - proteinGrams * 4.0 - fatGrams * 9.0) / 4.0)
        val macroEnergyKcal = proteinGrams * 4.0 + fatGrams * 9.0 + carbsGrams * 4.0
        val energyDiff = macroEnergyKcal - finalCalories
        val isBalanced = abs(energyDiff) <= max(20.0, finalCalories * 0.02)

        val macroRanges = NutritionStandards.macroRanges(stage)
        val micronutrientTargets = NutritionStandards.micronutrientTargets(safeAge, gender, stage)
        val waterTarget = NutritionStandards.waterTarget(gender, safeAge, activityLevel, stage)

        val basisNote = buildString {
            if (isChild) {
                append("儿童：按 Schofield 公式（中国居民膳食营养素参考摄入量 2013 版 表1-2-4，按年龄段与体重）估算基础代谢 × 活动系数")
                if (missingHints.isNotEmpty()) append("（存在超出范围输入，已按边界处理）")
                append("；宏量营养素比例采用 AMDR 基准，细分微量营养素待对照 2023 版原文表复核")
            } else {
                append("${stage.label}：Mifflin-St Jeor 公式 × 活动系数（估算值）")
                if (fitnessGoal != FitnessGoal.MAINTAIN) append(" ± 健身目标调整")
                if (isOlder) append("；蛋白质供能比按 65 岁及以上标准（15%～20%）取 18%")
                else if (specialNeed.contains("常规") || specialNeed.isBlank()) append("；宏量供能比遵循 WS/T 578.1（蛋白 10%～15%、脂肪 20%～30%、碳水 50%～65%）")
                if (isPregnant) {
                    append(
                        "；孕期 ${PregnancyStage.label(pregnancyStage)}：+${PregnancyStage.extraKcal(pregnancyStage).roundToInt()} kcal、" +
                            "蛋白 +${PregnancyStage.extraProteinG(pregnancyStage).roundToInt()} g（《中国孕期妇女膳食指南 2022》）"
                    )
                }
                if (specialNeed.contains("控糖") || specialNeed.contains("增肌") || specialNeed.contains("胃肠") || specialNeed.contains("儿童")) {
                    append("；特殊需求的蛋白/脂肪/钠调整为产品经验规则，可按需人工调整")
                }
            }
        }

        return DailyNutritionTarget(
            caloriesKcal = finalCalories,
            proteinGrams = proteinGrams,
            carbsGrams = carbsGrams,
            fatGrams = fatGrams,
            fiberGrams = fiber,
            maxSodiumMg = maxSodium,
            waterMl = waterTarget.drinkingWaterMl,
            basisNote = basisNote,
            physiologicalStage = stage,
            macroRanges = macroRanges,
            micronutrientTargets = micronutrientTargets,
            macroEnergyKcal = macroEnergyKcal,
            energyBalanceDiffKcal = energyDiff,
            isEnergyBalanced = isBalanced,
            waterReferenceMl = waterTarget.drinkingWaterMl,
            waterNote = "${waterTarget.activityAdjustmentNote}；${waterTarget.foodWaterNote}（${waterTarget.source}）",
            isEstimate = true,
            missingProfileHints = missingHints
        )
    }
}
