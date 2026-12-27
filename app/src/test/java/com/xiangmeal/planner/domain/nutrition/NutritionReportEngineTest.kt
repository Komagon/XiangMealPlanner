package com.xiangmeal.planner.domain.nutrition

import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.data.preferences.UserProfile
import com.xiangmeal.planner.domain.IngredientAmount
import com.xiangmeal.planner.domain.NutritionCalculator
import com.xiangmeal.planner.domain.NutritionSummaryRules
import com.xiangmeal.planner.testutil.ingredient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 每日与每周营养报告聚合引擎测试（对应技术规范 §8.1–§8.3）。
 */
class NutritionReportEngineTest {

    private val delta = 1e-4

    @Test
    fun `incomplete micronutrient data reports INCOMPLETE_DATA instead of BELOW_TARGET`() {
        val target = NutritionCalculator.calculateTarget(UserProfile())
        val rice = ingredient(id = 1, name = "大米", caloriesPer100g = 346.0, proteinPer100g = 7.4)
            .copy(carbsPer100g = 77.9, fatPer100g = 0.8, calciumMgPer100g = null)

        val report = NutritionReportEngine.buildDailyReport(
            items = listOf(IngredientAmount(rice, 200.0)),
            target = target
        )

        val calcium = report.micronutrientEvaluations.first { it.nutrientKey == NutritionSummaryRules.KEY_CALCIUM_MG }
        assertEquals(NutrientEvaluationStatus.INCOMPLETE_DATA, calcium.status)
        assertEquals(0.0, calcium.verifiedValue, delta)
    }

    @Test
    fun `complete verified nutrition evaluates MET_TARGET BELOW_TARGET and ABOVE_LIMIT correctly`() {
        val target = NutritionCalculator.calculateTarget(UserProfile())
        val food = ingredient(id = 2, name = "高钠食品", caloriesPer100g = 400.0, proteinPer100g = 20.0)
            .copy(carbsPer100g = 40.0, fatPer100g = 15.0, fiberPer100g = 5.0, sodiumMgPer100g = 600.0, calciumMgPer100g = 200.0)

        val report = NutritionReportEngine.buildDailyReport(
            items = listOf(IngredientAmount(food, 400.0)),
            target = target
        )

        val sodium = report.macroEvaluations.first { it.nutrientKey == NutritionSummaryRules.KEY_SODIUM_MG }
        assertEquals(NutrientEvaluationStatus.ABOVE_LIMIT, sodium.status)

        val calcium = report.micronutrientEvaluations.first { it.nutrientKey == NutritionSummaryRules.KEY_CALCIUM_MG }
        assertEquals(NutrientEvaluationStatus.MET_TARGET, calcium.status)
        assertEquals(800.0, calcium.verifiedValue, delta)
        assertNotNull(calcium.achievementRatio)
        assertEquals(1.0, calcium.achievementRatio!!, delta)
    }

    @Test
    fun `weekly report separates daily averages from weekly food group totals`() {
        val target = NutritionCalculator.calculateTarget(UserProfile())
        val salmon = ingredient(id = 55, name = "三文鱼", caloriesPer100g = 200.0, proteinPer100g = 20.0)
            .copy(sodiumMgPer100g = 50.0)
        val salty = ingredient(id = 8, name = "湘西腊肉", caloriesPer100g = 300.0, proteinPer100g = 15.0)
            .copy(sodiumMgPer100g = 1500.0)
        val unknown = ingredient(id = 999, name = "未知菜", unknownNutrition = true)

        val weekly = NutritionReportEngine.buildWeeklyReport(
            dailyItems = mapOf(
                1L to listOf(IngredientAmount(salmon, 150.0)),
                2L to listOf(IngredientAmount(salty, 200.0)),
                3L to listOf(IngredientAmount(salmon, 150.0), IngredientAmount(unknown, 100.0))
            ),
            dailyTarget = target
        )

        assertEquals(3, weekly.daysCount)
        assertEquals(2, weekly.foodStructure.fishDays)
        assertEquals(300.0, weekly.foodStructure.groupGrams[FoodGroup.FISH]!!, delta)
        // 日均热量 = (300 + 600 + 300) / 3 = 400
        assertEquals(400.0, weekly.avgVerifiedCalories, delta)
        assertEquals(1, weekly.highSodiumDays)
        assertEquals(1, weekly.incompleteDataDays)
        assertTrue(weekly.suggestions.any { it.contains("钠摄入超过参考上限") })
        assertTrue(weekly.suggestions.any { it.contains("未核实或缺失营养数据") })
    }
}
