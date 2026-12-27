package com.xiangmeal.planner.domain.nutrition

import com.xiangmeal.planner.domain.IngredientAmount
import com.xiangmeal.planner.testutil.ingredient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 每日与每周食物结构管理测试（对应技术规范 §5.1–§5.4）。
 */
class FoodGroupStructureTest {

    private val delta = 1e-6

    @Test
    fun `classifier assigns multiple groups to oats and spinach and respects overrides`() {
        val oats = ingredient(id = 5, name = "燕麦片")
        val spinach = ingredient(id = 42, name = "菠菜")
        val custom = ingredient(id = 999, name = "自定义食材")

        assertEquals(setOf(FoodGroup.GRAINS, FoodGroup.WHOLE_GRAINS), FoodGroupClassifier.classify(oats))
        assertEquals(setOf(FoodGroup.VEGETABLES, FoodGroup.DARK_VEGETABLES), FoodGroupClassifier.classify(spinach))
        assertEquals(setOf(FoodGroup.OTHER), FoodGroupClassifier.classify(custom))
        assertEquals(
            setOf(FoodGroup.FRUITS),
            FoodGroupClassifier.classify(custom, mapOf(999L to setOf(FoodGroup.FRUITS)))
        )
    }

    @Test
    fun `daily report avoids double counting and evaluates dark veg ratio and diversity`() {
        val rice = ingredient(id = 1, name = "大米")
        val oats = ingredient(id = 5, name = "燕麦片")
        val sweetPotato = ingredient(id = 4, name = "红薯")
        val spinach = ingredient(id = 42, name = "菠菜")
        val winterMelon = ingredient(id = 22, name = "冬瓜")
        val apple = ingredient(id = 33, name = "苹果")
        val milk = ingredient(id = 17, name = "纯牛奶")
        val chicken = ingredient(id = 9, name = "鸡胸肉")
        val fish = ingredient(id = 55, name = "三文鱼")
        val tofu = ingredient(id = 15, name = "嫩豆腐")
        val oil = ingredient(id = 32, name = "菜籽油")
        val salt = ingredient(id = 100, name = "食盐")

        val report = FoodGroupEvaluator.evaluateDaily(
            listOf(
                IngredientAmount(rice, 180.0),
                IngredientAmount(oats, 60.0),
                IngredientAmount(sweetPotato, 80.0),
                IngredientAmount(spinach, 200.0),
                IngredientAmount(winterMelon, 150.0),
                IngredientAmount(apple, 220.0),
                IngredientAmount(milk, 300.0),
                IngredientAmount(chicken, 80.0),
                IngredientAmount(fish, 70.0),
                IngredientAmount(tofu, 30.0),
                IngredientAmount(oil, 25.0),
                IngredientAmount(salt, 4.0)
            )
        )

        // 燕麦同时属于谷物和全谷物
        assertEquals(240.0, report.groupGrams[FoodGroup.GRAINS]!!, delta)
        assertEquals(60.0, report.groupGrams[FoodGroup.WHOLE_GRAINS]!!, delta)
        // 鱼 + 禽 合计不重复计算
        assertEquals(150.0, report.animalFoodTotalGrams, delta)
        // 深色蔬菜占比 = 200 / 350 ≈ 0.571
        assertEquals(200.0 / 350.0, report.darkVegetableRatio, 1e-4)
        // 排除油和盐后共有 10 种食物，低于 12 种目标
        assertEquals(10, report.distinctFoodCount)
        assertFalse(report.isDiversityMet)
        assertEquals(StructureStatus.IN_RANGE, report.evaluations.first { it.key == "vegetables" }.status)
        assertEquals(StructureStatus.IN_RANGE, report.evaluations.first { it.key == "animalTotal" }.status)
        assertEquals(StructureStatus.IN_RANGE, report.evaluations.first { it.key == "salt" }.status)
    }

    @Test
    fun `daily report flags low vegetables and high salt`() {
        val pork = ingredient(id = 6, name = "猪瘦肉")
        val salt = ingredient(id = 100, name = "食盐")
        val report = FoodGroupEvaluator.evaluateDaily(
            listOf(IngredientAmount(pork, 150.0), IngredientAmount(salt, 8.0))
        )

        assertEquals(StructureStatus.LOW, report.evaluations.first { it.key == "vegetables" }.status)
        assertEquals(StructureStatus.LOW, report.evaluations.first { it.key == "dairy" }.status)
        assertEquals(StructureStatus.HIGH, report.evaluations.first { it.key == "salt" }.status)
        assertTrue(report.suggestions.any { it.contains("蔬菜") })
        assertTrue(report.suggestions.any { it.contains("食盐") })
    }

    @Test
    fun `weekly report tracks fish days eggs livestock poultry and deduplicates same ingredient`() {
        val salmon = ingredient(id = 55, name = "三文鱼")
        val egg = ingredient(id = 13, name = "鸡蛋")
        val pork = ingredient(id = 6, name = "猪瘦肉")
        val spinach = ingredient(id = 42, name = "菠菜")
        val oats = ingredient(id = 5, name = "燕麦片")

        val report = FoodGroupEvaluator.evaluateWeekly(
            mapOf(
                1L to listOf(
                    IngredientAmount(salmon, 160.0),
                    IngredientAmount(egg, 100.0),
                    IngredientAmount(spinach, 200.0),
                    IngredientAmount(oats, 50.0)
                ),
                2L to listOf(
                    IngredientAmount(salmon, 160.0), // 同一食材不同天，种类只计 1 次，但鱼类天数计为 2 天
                    IngredientAmount(pork, 200.0),
                    IngredientAmount(egg, 100.0)
                ),
                3L to listOf(
                    IngredientAmount(pork, 150.0),
                    IngredientAmount(egg, 120.0),
                    IngredientAmount(spinach, 150.0)
                )
            )
        )

        assertEquals(2, report.fishDays)
        assertEquals(320.0, report.groupGrams[FoodGroup.FISH]!!, delta)
        assertEquals(320.0, report.eggsTotalGrams, delta)
        assertEquals(350.0, report.livestockPoultryTotalGrams, delta)
        assertEquals(1, report.wholeGrainDays)
        assertEquals(1, report.distinctVegetableCount)
        assertEquals(5, report.distinctFoodCount)
        assertEquals(StructureStatus.IN_RANGE, report.evaluations.first { it.key == "fish" }.status)
        assertEquals(StructureStatus.IN_RANGE, report.evaluations.first { it.key == "eggs" }.status)
        assertEquals(StructureStatus.IN_RANGE, report.evaluations.first { it.key == "livestockPoultry" }.status)
    }

    @Test
    fun `target scale scales daily and weekly thresholds proportionally`() {
        val report = FoodGroupEvaluator.evaluateDaily(
            items = listOf(IngredientAmount(ingredient(id = 17, name = "纯牛奶"), 450.0)),
            targetScale = 2.0
        )
        val dairy = report.evaluations.first { it.key == "dairy" }
        assertEquals(600.0, dairy.minTargetGrams!!, delta)
        assertEquals(StructureStatus.LOW, dairy.status)
    }
}
