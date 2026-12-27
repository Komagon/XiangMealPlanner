package com.xiangmeal.planner.domain

import com.xiangmeal.planner.data.local.entity.IngredientEntity
import com.xiangmeal.planner.testutil.ingredient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「补全营养」入口：数值必须带来源与出处，不合法整体拒绝 */
class NutritionFillRulesTest {

    private fun input(
        calories: String = "20", protein: String = "1.2", carbs: String = "3", fat: String = "0.2",
        fiber: String = "", sodium: String = "",
        source: String = "中国食物成分表（第6版）", reference: String = "第6版 第一册 表1-1 芹菜茎",
        sourceTag: String = ""
    ) = NutritionFillInput(calories, protein, carbs, fat, fiber, sodium, source, reference, sourceTag)

    @Test
    fun `a complete input with a real source is accepted and fiber and sodium stay unknown when blank`() {
        val values = NutritionFillRules.validate(input()).getOrThrow()
        assertEquals(20.0, values.caloriesPer100g, 1e-9)
        assertEquals(1.2, values.proteinPer100g, 1e-9)
        assertNull(values.fiberPer100g)
        assertNull(values.sodiumMgPer100g)
    }

    @Test
    fun `optional fiber and sodium are kept when given`() {
        val values = NutritionFillRules.validate(input(fiber = "1.5", sodium = "80")).getOrThrow()
        assertEquals(1.5, values.fiberPer100g!!, 1e-9)
        assertEquals(80.0, values.sodiumMgPer100g!!, 1e-9)
    }

    @Test
    fun `missing required nutrients are rejected`() {
        val error = NutritionFillRules.validate(input(calories = "")).exceptionOrNull()!!.message!!
        assertTrue(error.contains("热量 未填写"))
        assertTrue(NutritionFillRules.validate(input(fat = " ")).isFailure)
    }

    @Test
    fun `non-numeric or out-of-range values are rejected`() {
        val notNumber = NutritionFillRules.validate(input(protein = "一点")).exceptionOrNull()!!.message!!
        assertTrue(notNumber.contains("蛋白质 不是数字"))
        val tooMuch = NutritionFillRules.validate(input(calories = "5000")).exceptionOrNull()!!.message!!
        assertTrue(tooMuch.contains("热量 应在"))
        assertTrue(NutritionFillRules.validate(input(fat = "-1")).isFailure)
        assertTrue(NutritionFillRules.validate(input(sodium = "999999")).isFailure)
    }

    @Test
    fun `a blank unverified or AI-generated source is rejected`() {
        assertTrue(NutritionFillRules.validate(input(source = "")).exceptionOrNull()!!.message!!.contains("数据来源"))
        assertTrue(NutritionFillRules.validate(input(source = "未核实")).isFailure)
        val ai = NutritionFillRules.validate(input(source = "AI生成")).exceptionOrNull()!!.message!!
        assertTrue(ai.contains("AI 生成"))
        assertTrue(NutritionFillRules.validate(input(source = "我猜的")).isFailure)
    }

    @Test
    fun `a missing or guessed reference is rejected even when the source is fine`() {
        val error = NutritionFillRules.validate(input(reference = "")).exceptionOrNull()!!.message!!
        assertTrue(error.contains("具体出处"))
        assertTrue(NutritionFillRules.validate(input(reference = "随便写的")).isFailure)
    }

    @Test
    fun `no source tag selected records the default verified tag`() {
        val unknown = ingredient(21, name = "芹菜", unknownNutrition = true)
        val values = NutritionFillRules.validate(input()).getOrThrow()
        val updated = NutritionFillRules.apply(unknown, values, input().source, input().reference, nowMillis = 1L)
        assertEquals(IngredientEntity.NUTRITION_TAG_VERIFIED_DEFAULT, updated.nutritionSourceTag)
        assertEquals("已核实", updated.nutritionSourceTag)
        assertEquals(IngredientEntity.NUTRITION_STATUS_VERIFIED, updated.nutritionVerificationStatus)
        assertEquals("已核实", NutritionFillRules.displayTag(updated))
    }

    @Test
    fun `source tag options are a fixed list of three to five authoritative Chinese labels`() {
        val options = NutritionSourceTags.OPTIONS
        assertTrue(options.size in 3..5)
        assertEquals(options.size, options.toSet().size)
        assertTrue(options.all { it.isNotBlank() })
        assertTrue(options.contains("中国食物成分表"))
        assertTrue(options.contains("包装营养成分表"))
        assertEquals("中国食物成分表", NutritionSourceTags.CHINA_FOOD_COMPOSITION)
    }

    @Test
    fun `every fixed source tag option is accepted, recorded and displayed`() {
        NutritionSourceTags.OPTIONS.forEach { option ->
            val unknown = ingredient(21, name = "芹菜", unknownNutrition = true)
            val tagged = input(sourceTag = option)
            val values = NutritionFillRules.validate(tagged).getOrThrow()
            val updated = NutritionFillRules.apply(unknown, values, tagged.source, tagged.reference, nowMillis = 1L, sourceTag = tagged.sourceTag)
            assertEquals(option, updated.nutritionSourceTag)
            assertEquals(option, NutritionFillRules.displayTag(updated))
            assertEquals(IngredientEntity.NUTRITION_STATUS_VERIFIED, updated.nutritionVerificationStatus)
        }
    }

    @Test
    fun `free-form source tags outside the fixed options are rejected`() {
        val error = NutritionFillRules.validate(input(sourceTag = "手动录入")).exceptionOrNull()!!.message!!
        assertTrue(error.contains("固定选项"))
        assertTrue(NutritionFillRules.validate(input(sourceTag = "包装标签")).isFailure)
        assertTrue(NutritionFillRules.validate(input(sourceTag = "随便写的")).isFailure)
        // 大小写/空白：首尾空白容忍，选项本身不可改写
        assertTrue(NutritionFillRules.validate(input(sourceTag = " 中国食物成分表 ")).isSuccess)
    }

    @Test
    fun `choosing a fixed tag does not relax the source and reference rules`() {
        val option = NutritionSourceTags.OPTIONS.first()
        assertTrue(NutritionFillRules.validate(input(sourceTag = option, source = "未核实")).isFailure)
        assertTrue(NutritionFillRules.validate(input(sourceTag = option, reference = "")).isFailure)
        assertTrue(NutritionFillRules.validate(input(sourceTag = option, source = "")).isFailure)
    }

    @Test
    fun `an unverified or guessed source tag is rejected`() {
        assertTrue(NutritionFillRules.validate(input(sourceTag = "未核实")).isFailure)
        assertTrue(NutritionFillRules.validate(input(sourceTag = "AI生成")).isFailure)
        assertTrue(NutritionFillRules.validate(input(sourceTag = "我猜的")).isFailure)
        assertTrue(NutritionFillRules.validate(input(sourceTag = "估计")).isFailure)
        assertTrue(NutritionFillRules.validate(input(sourceTag = "第三方权威数据库（估计）")).isFailure)
    }

    @Test
    fun `a legacy free-form tag already stored is still displayed as recorded`() {
        val legacy = ingredient(21, name = "芹菜").copy(nutritionSourceTag = "手动录入")
        // 历史数据不静默改写，仍按原记录展示；新录入只能选固定枚举
        assertEquals("手动录入", NutritionFillRules.displayTag(legacy))
    }

    @Test
    fun `an unverified ingredient has no tag to display`() {
        val unknown = ingredient(21, name = "芹菜", unknownNutrition = true)
        assertNull(NutritionFillRules.displayTag(unknown))
    }

    @Test
    fun `apply writes every value with the source and marks the ingredient verified`() {
        val unknown = ingredient(21, name = "芹菜", unknownNutrition = true)
        assertTrue(unknown.isNutritionUnknown)
        val values = NutritionFillRules.validate(input()).getOrThrow()
        val updated = NutritionFillRules.apply(unknown, values, input().source, input().reference, nowMillis = 1234567L)
        assertEquals(20.0, updated.caloriesPer100g!!, 1e-9)
        assertEquals(0.2, updated.fatPer100g!!, 1e-9)
        assertNull(updated.fiberPer100g)
        assertEquals("中国食物成分表（第6版）", updated.nutritionSource)
        assertEquals("第6版 第一册 表1-1 芹菜茎", updated.nutritionReference)
        assertEquals(IngredientEntity.NUTRITION_STATUS_VERIFIED, updated.nutritionVerificationStatus)
        assertEquals(1234567L, updated.nutritionUpdatedAt)
        assertEquals("芹菜", updated.name)
        assertEquals(unknown.shelfLifeDays, updated.shelfLifeDays)
    }

    @Test
    fun `edible portion must be within 0 exclusive to 1 inclusive`() {
        assertEquals(0.85, NutritionFillRules.validate(input(sourceTag = "").copy(ediblePortion = "0.85")).getOrThrow().ediblePortion!!, 1e-9)
        assertTrue(NutritionFillRules.validate(input().copy(ediblePortion = "0")).isFailure)
        assertTrue(NutritionFillRules.validate(input().copy(ediblePortion = "1.2")).isFailure)
        assertTrue(NutritionFillRules.validate(input().copy(ediblePortion = "-0.5")).isFailure)
        assertTrue(NutritionFillRules.validate(input().copy(ediblePortion = "abc")).isFailure)
    }

    @Test
    fun `modifying verified nutrition values or foodState resets verification status`() {
        val verified = ingredient(10, name = "大米").copy(
            nutritionVerificationStatus = IngredientEntity.NUTRITION_STATUS_VERIFIED,
            nutritionUpdatedAt = 999L,
            verifiedBy = "审核员"
        )
        // 未变更营养基础字段时保留核实状态
        val renamedOnly = NutritionFillRules.resetVerificationIfChanged(verified, verified.copy(name = "东北大米"))
        assertEquals(IngredientEntity.NUTRITION_STATUS_VERIFIED, renamedOnly.nutritionVerificationStatus)
        assertEquals("审核员", renamedOnly.verifiedBy)

        // 修改营养数值 -> 自动撤回核实状态
        val modifiedMacro = NutritionFillRules.resetVerificationIfChanged(verified, verified.copy(caloriesPer100g = 350.0))
        assertEquals(IngredientEntity.NUTRITION_STATUS_UNVERIFIED, modifiedMacro.nutritionVerificationStatus)
        assertNull(modifiedMacro.nutritionUpdatedAt)
        assertNull(modifiedMacro.verifiedBy)

        // 修改食物状态 -> 自动撤回核实状态
        val modifiedState = NutritionFillRules.resetVerificationIfChanged(verified, verified.copy(foodState = "COOKED"))
        assertEquals(IngredientEntity.NUTRITION_STATUS_UNVERIFIED, modifiedState.nutritionVerificationStatus)
    }
}
