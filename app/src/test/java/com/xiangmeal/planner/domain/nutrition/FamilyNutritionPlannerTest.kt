package com.xiangmeal.planner.domain.nutrition

import com.xiangmeal.planner.data.preferences.Gender
import com.xiangmeal.planner.testutil.ingredient
import com.xiangmeal.planner.testutil.member
import com.xiangmeal.planner.testutil.recipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 家庭成员独立营养规划测试（对应技术规范 §6.4 与 §13.5）。
 */
class FamilyNutritionPlannerTest {

    private val delta = 1e-6

    private val dad = member(name = "爸爸", gender = Gender.MALE, age = 35, heightCm = 178.0, weightKg = 75.0).copy(id = 1L)
    private val mom = member(name = "妈妈", gender = Gender.FEMALE, age = 33, heightCm = 162.0, weightKg = 55.0).copy(id = 2L)
    private val kid = member(name = "孩子", gender = Gender.MALE, age = 6, heightCm = 118.0, weightKg = 20.0).copy(id = 3L)

    @Test
    fun `each member gets independent target portion factor and merged procurement`() {
        val dish = recipe(id = 10, name = "清炒菜心", calories = 500.0, protein = 25.0, ingredientIds = listOf(101L))
        val report = FamilyNutritionPlanner.buildHouseholdReport(
            members = listOf(dad, mom, kid),
            dishes = listOf(SharedDishEntry(recipe = dish, standardServings = 1.0))
        )

        assertEquals(3, report.memberReports.size)
        val dadReport = report.memberReports[0]
        val momReport = report.memberReports[1]
        val kidReport = report.memberReports[2]

        // 每个人拥有独立营养目标与份量系数
        assertTrue(dadReport.target.caloriesKcal > momReport.target.caloriesKcal)
        assertTrue(momReport.target.caloriesKcal > kidReport.target.caloriesKcal)
        assertTrue(dadReport.portionFactor > momReport.portionFactor)
        assertTrue(momReport.portionFactor > kidReport.portionFactor)

        // 采购量 = 原料单份克重 * 三人份量系数之和
        val factorSum = dadReport.portionFactor + momReport.portionFactor + kidReport.portionFactor
        assertEquals(100.0 * factorSum, report.householdProcurementGrams[101L]!!, delta)
    }

    @Test
    fun `member avoid tokens are merged without overwriting each other`() {
        val report = FamilyNutritionPlanner.buildHouseholdReport(
            members = listOf(dad, mom, kid),
            dishes = emptyList(),
            memberAvoidTokens = mapOf(
                1L to listOf("香菜", "花生"),
                2L to listOf("虾", "花生"),
                3L to listOf("辣椒")
            )
        )

        assertEquals(listOf("香菜", "花生", "虾", "辣椒"), report.combinedAvoidTokens)
        assertEquals(listOf("香菜", "花生"), report.memberReports[0].avoidTokens)
        assertEquals(listOf("虾", "花生"), report.memberReports[1].avoidTokens)
        assertEquals(listOf("辣椒"), report.memberReports[2].avoidTokens)
    }

    @Test
    fun `household meeting target does not imply every member meets target`() {
        // 构造一道总热量刚好接近家庭总目标的菜，但人工把爸爸份量调很高、孩子调很低
        val dish = recipe(id = 20, name = "炖牛肉", calories = 2000.0, protein = 100.0, ingredientIds = listOf(201L))
        val totalTarget = listOf(dad, mom, kid).sumOf {
            com.xiangmeal.planner.domain.NutritionCalculator.calculateTargetForMember(it).caloriesKcal
        }
        val dadFactor = (totalTarget * 0.70) / 2000.0
        val momFactor = (totalTarget * 0.28) / 2000.0
        val kidFactor = (totalTarget * 0.02) / 2000.0

        val report = FamilyNutritionPlanner.buildHouseholdReport(
            members = listOf(dad, mom, kid),
            dishes = listOf(
                SharedDishEntry(
                    recipe = dish,
                    standardServings = 1.0,
                    memberFactorOverrides = mapOf(1L to dadFactor, 2L to momFactor, 3L to kidFactor)
                )
            )
        )

        assertTrue("家庭总量应基本达标", report.householdCaloriesOnTrack)
        assertFalse("不能把家庭达标等同于全员达标", report.allMembersOnTrack)
        assertTrue("爸爸偏高、孩子偏低应出现在未达标名单", report.membersNotOnTrack.contains("爸爸"))
        assertTrue(report.membersNotOnTrack.contains("孩子"))
        assertEquals(NutritionAchievementStatus.OVER, report.memberReports[0].caloriesStatus)
        assertEquals(NutritionAchievementStatus.UNDER, report.memberReports[2].caloriesStatus)
    }

    @Test
    fun `incomplete nutrition data marks status as insufficient instead of under`() {
        val unknownRecipe = com.xiangmeal.planner.data.local.dao.RecipeWithIngredients(
            recipe = com.xiangmeal.planner.data.local.entity.RecipeEntity(
                id = 30, name = "未知营养菜", mealType = "LUNCH", spiceLevel = 0,
                isCuredOrHighSodium = false, flavorTag = "", cookMinutes = 10, tip = ""
            ),
            ingredients = listOf(
                com.xiangmeal.planner.data.local.dao.RecipeIngredientDetail(
                    com.xiangmeal.planner.data.local.entity.RecipeIngredientCrossRef(30, 301, 100.0),
                    ingredient(id = 301, unknownNutrition = true)
                )
            )
        )

        val report = FamilyNutritionPlanner.buildHouseholdReport(
            members = listOf(dad),
            dishes = listOf(SharedDishEntry(unknownRecipe))
        )

        val dadReport = report.memberReports.single()
        assertNull(dadReport.verifiedCaloriesRatio)
        assertEquals(NutritionAchievementStatus.INSUFFICIENT_DATA, dadReport.caloriesStatus)
        assertFalse(report.householdCaloriesOnTrack)
        assertFalse(report.allMembersOnTrack)
    }
}
