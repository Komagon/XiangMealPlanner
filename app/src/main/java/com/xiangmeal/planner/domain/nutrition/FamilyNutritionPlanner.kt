package com.xiangmeal.planner.domain.nutrition

import com.xiangmeal.planner.data.local.dao.RecipeWithIngredients
import com.xiangmeal.planner.data.local.entity.FamilyMemberEntity
import com.xiangmeal.planner.data.preferences.UserProfile
import com.xiangmeal.planner.domain.DailyNutritionTarget
import com.xiangmeal.planner.domain.IngredientAmount
import com.xiangmeal.planner.domain.NutritionCalculator
import com.xiangmeal.planner.domain.NutritionSummary
import com.xiangmeal.planner.domain.NutritionSummaryRules
import com.xiangmeal.planner.domain.NutritionTotals

/**
 * 家庭成员当日摄入状态分级（仅在数据完整时做确定性达标判断）。
 */
enum class NutritionAchievementStatus(val label: String) {
    INSUFFICIENT_DATA("数据不足，暂不评价"),
    UNDER("偏低"),
    ON_TRACK("基本适宜"),
    OVER("偏高")
}

/**
 * 单个家庭成员的独立营养报告（对应技术规范 §6.4 与 §13.5）。
 */
data class MemberDailyNutritionReport(
    val memberId: Long,
    val memberName: String,
    val portionFactor: Double,
    val target: DailyNutritionTarget,
    val summary: NutritionSummary,
    /** 参考估算总额（仅作排菜参考，不冒充正式已核实统计） */
    val estimatedTotal: NutritionTotals,
    /** 基于已核实热量数据的达成率；若热量数据不完整则为 null */
    val verifiedCaloriesRatio: Double?,
    val caloriesStatus: NutritionAchievementStatus,
    val avoidTokens: List<String>,
    val dishWeightsG: Map<Long, Double>
)

/**
 * 共用菜单下的一道菜及可选的成员级份量覆盖。
 */
data class SharedDishEntry(
    val recipe: RecipeWithIngredients,
    val standardServings: Double = 1.0,
    /** 可选：按 memberId 覆盖该道菜的个人份量系数（为空时使用成员默认份量系数） */
    val memberFactorOverrides: Map<Long, Double> = emptyMap()
)

/**
 * 家庭整体与成员独立营养报告聚合结果。
 * 明确区分：家庭整体是否达标（householdCaloriesOnTrack）与是否所有成员各自达标（allMembersOnTrack）。
 */
data class HouseholdDailyNutritionReport(
    val memberReports: List<MemberDailyNutritionReport>,
    val combinedAvoidTokens: List<String>,
    val householdProcurementGrams: Map<Long, Double>,
    val householdVerifiedTotal: NutritionTotals,
    val householdEstimatedTotal: NutritionTotals,
    val householdTargetCalories: Double,
    val householdCaloriesOnTrack: Boolean,
    val allMembersOnTrack: Boolean,
    val membersNotOnTrack: List<String>
)

/**
 * 家庭成员共用菜谱、独立份量与独立营养报告计算引擎（对应技术规范 §6.4 & §13.5）。
 */
object FamilyNutritionPlanner {

    private const val ON_TRACK_MIN_RATIO = 0.85
    private const val ON_TRACK_MAX_RATIO = 1.15

    fun buildHouseholdReport(
        members: List<FamilyMemberEntity>,
        dishes: List<SharedDishEntry>,
        fallbackProfile: UserProfile = UserProfile(),
        memberAvoidTokens: Map<Long, List<String>> = emptyMap(),
        globalAvoidTokens: List<String> = emptyList()
    ): HouseholdDailyNutritionReport {
        val activeMembers = members.filter { it.isActive }
        val combinedAvoid = linkedSetOf<String>()
        globalAvoidTokens.map { it.trim() }.filter { it.isNotEmpty() }.forEach { combinedAvoid.add(it) }
        activeMembers.forEach { member ->
            memberAvoidTokens[member.id]
                .orEmpty()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { combinedAvoid.add(it) }
        }

        val procurement = linkedMapOf<Long, Double>()
        var householdVerified = NutritionTotals()
        var householdEstimated = NutritionTotals()
        var householdTargetCalories = 0.0

        val memberReports = activeMembers.map { member ->
            val target = NutritionCalculator.calculateTargetForMember(member)
            val defaultFactor = NutritionCalculator.estimateMemberPortionFactor(member)
            val personalAvoid = memberAvoidTokens[member.id]
                .orEmpty()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()

            val amounts = mutableListOf<IngredientAmount>()
            val dishWeights = linkedMapOf<Long, Double>()

            dishes.forEach { dish ->
                val safeServings = if (dish.standardServings.isFinite() && dish.standardServings > 0.0) {
                    dish.standardServings
                } else {
                    1.0
                }
                val factor = dish.memberFactorOverrides[member.id]
                    ?.takeIf { it.isFinite() && it >= 0.0 }
                    ?: defaultFactor
                val scale = factor / safeServings
                var personalDishRawGrams = 0.0

                dish.recipe.ingredients.forEach { detail ->
                    val raw = detail.ref.grams * scale
                    if (raw.isFinite() && raw > 0.0) {
                        amounts.add(IngredientAmount(detail.ingredient, raw))
                        procurement[detail.ingredient.id] = (procurement[detail.ingredient.id] ?: 0.0) + raw
                        personalDishRawGrams += raw
                    }
                }
                dishWeights[dish.recipe.recipe.id] = personalDishRawGrams
            }

            val summary = NutritionSummaryRules.summarize(amounts)
            val estimated = RecipeNutritionCalculator.addTotals(
                RecipeNutritionCalculator.addTotals(summary.verified, summary.unverifiedReference),
                summary.estimated
            )
            val caloriesComplete = summary.isVerifiedComplete(NutritionSummaryRules.KEY_CALORIES) &&
                !summary.hasIncompleteNutrition
            val caloriesRatio = if (caloriesComplete && target.caloriesKcal > 0.0) {
                summary.verified.calories / target.caloriesKcal
            } else {
                null
            }
            val status = when {
                caloriesRatio == null -> NutritionAchievementStatus.INSUFFICIENT_DATA
                caloriesRatio < ON_TRACK_MIN_RATIO -> NutritionAchievementStatus.UNDER
                caloriesRatio > ON_TRACK_MAX_RATIO -> NutritionAchievementStatus.OVER
                else -> NutritionAchievementStatus.ON_TRACK
            }

            householdVerified = RecipeNutritionCalculator.addTotals(householdVerified, summary.verified)
            householdEstimated = RecipeNutritionCalculator.addTotals(householdEstimated, estimated)
            householdTargetCalories += target.caloriesKcal

            MemberDailyNutritionReport(
                memberId = member.id,
                memberName = member.name,
                portionFactor = defaultFactor,
                target = target,
                summary = summary,
                estimatedTotal = estimated,
                verifiedCaloriesRatio = caloriesRatio,
                caloriesStatus = status,
                avoidTokens = personalAvoid,
                dishWeightsG = dishWeights
            )
        }

        val householdOnTrack = if (householdTargetCalories > 0.0 && memberReports.all { it.verifiedCaloriesRatio != null }) {
            val ratio = householdVerified.calories / householdTargetCalories
            ratio in ON_TRACK_MIN_RATIO..ON_TRACK_MAX_RATIO
        } else {
            false
        }

        val notOnTrackNames = memberReports
            .filter { it.caloriesStatus != NutritionAchievementStatus.ON_TRACK }
            .map { it.memberName }

        return HouseholdDailyNutritionReport(
            memberReports = memberReports,
            combinedAvoidTokens = combinedAvoid.toList(),
            householdProcurementGrams = procurement,
            householdVerifiedTotal = householdVerified,
            householdEstimatedTotal = householdEstimated,
            householdTargetCalories = householdTargetCalories,
            householdCaloriesOnTrack = householdOnTrack,
            allMembersOnTrack = memberReports.isNotEmpty() && notOnTrackNames.isEmpty(),
            membersNotOnTrack = notOnTrackNames
        )
    }

    /**
     * 生成不含个人忌口冲突的合并忌口集合，确保不同成员的忌口不会互相覆盖。
     */
    fun mergeMemberAvoidTokens(memberAvoidTokens: Map<Long, List<String>>): List<String> =
        memberAvoidTokens.values
            .flatten()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
}
