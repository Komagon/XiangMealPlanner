package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.preferences.ActivityLevel
import com.xiangmeal.planner.data.preferences.FitnessGoal
import com.xiangmeal.planner.data.preferences.Gender
import com.xiangmeal.planner.data.preferences.MealComboPreset
import com.xiangmeal.planner.data.preferences.UserProfile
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
    val waterMl: Int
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
            specialNeed = member.specialNeed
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
                waterMl = totalWater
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
        specialNeed: String
    ): DailyNutritionTarget {
        val genderOffset = if (gender == Gender.MALE) 5.0 else -161.0
        val bmr = 10.0 * weightKg + 6.25 * heightCm - 5.0 * age + genderOffset
        var calories = bmr * activityLevel.multiplier + fitnessGoal.calorieDelta
        var proteinRatio = 0.20
        var fatRatio = 0.25
        var maxSodium = if (limitCuredMeat) 2000.0 else 2300.0
        var fiber = 25.0

        when {
            specialNeed.contains("控糖") -> {
                calories -= 100.0
                proteinRatio = 0.24
                fatRatio = 0.28
                fiber = 30.0
            }
            specialNeed.contains("增肌") -> {
                calories += 150.0
                proteinRatio = 0.26
                fatRatio = 0.22
            }
            specialNeed.contains("老人") -> {
                maxSodium = 1600.0
                proteinRatio = 0.21
                fatRatio = 0.24
            }
            specialNeed.contains("儿童") -> {
                calories = max(calories, 1400.0)
                proteinRatio = 0.22
                maxSodium = 1500.0
            }
            specialNeed.contains("孕妇") -> {
                calories += 250.0
                proteinRatio = 0.23
                maxSodium = 1800.0
                fiber = 28.0
            }
            specialNeed.contains("胃肠") -> {
                maxSodium = 1800.0
                fatRatio = 0.22
            }
        }

        val finalCalories = max(1100.0, calories.roundToInt().toDouble())
        val proteinGrams = max(weightKg * 1.1, finalCalories * proteinRatio / 4.0)
        val fatGrams = finalCalories * fatRatio / 9.0
        val carbsGrams = max(110.0, (finalCalories - proteinGrams * 4.0 - fatGrams * 9.0) / 4.0)
        val waterMl = (weightKg * 30.0).roundToInt().coerceIn(1200, 3200)

        return DailyNutritionTarget(
            caloriesKcal = finalCalories,
            proteinGrams = proteinGrams,
            carbsGrams = carbsGrams,
            fatGrams = fatGrams,
            fiberGrams = fiber,
            maxSodiumMg = maxSodium,
            waterMl = waterMl
        )
    }
}
