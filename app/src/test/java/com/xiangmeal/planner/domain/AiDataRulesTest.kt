package com.xiangmeal.planner.domain

import com.xiangmeal.planner.ai.AiPantryCommand
import com.xiangmeal.planner.testutil.ingredient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI 数据进入本地库前的规则：名称标准化、单位换算、指令合并、草稿闸门 */
class AiDataRulesTest {

    private val existing = listOf(ingredient(21, name = "芹菜"), ingredient(34, name = "燕麦片"))

    private fun cmd(action: String, name: String, grams: Double, unit: String = "克") =
        AiPantryCommand(action = action, name = name, grams = grams, unitLabel = unit)

    // ---------- 名称标准化与关联 ----------

    @Test
    fun `normalizeName drops spaces and lowercases and folds fullwidth letters`() {
        assertEquals("燕麦片", AiDataRules.normalizeName(" 燕麦 片 "))
        assertEquals("oatmeal", AiDataRules.normalizeName("ＯａｔＭｅａｌ"))
        assertEquals("低脂牛奶", AiDataRules.normalizeName("低脂 牛奶"))
    }

    @Test
    fun `findByName matches exact name first then normalized name and returns null when absent`() {
        assertEquals(21L, AiDataRules.findByName(existing, "芹菜") { it.name }?.id)
        assertEquals(21L, AiDataRules.findByName(existing, " 芹菜 ") { it.name }?.id)
        assertNull(AiDataRules.findByName(existing, "香菜") { it.name })
    }

    @Test
    fun `normalization links the command to the existing ingredient and records matchedName`() {
        val result = AiDataRules.normalizePantryCommands(listOf(cmd("ADD", "芹 菜", 300.0)), existing)
        assertEquals(1, result.accepted.size)
        assertEquals("芹菜", result.accepted.single().name)
        assertEquals("芹菜", result.accepted.single().matchedName)
        assertTrue(result.rejected.isEmpty())
    }

    @Test
    fun `an unknown ingredient is kept as a new ingredient with matchedName null`() {
        val result = AiDataRules.normalizePantryCommands(listOf(cmd("ADD", "秋葵", 200.0)), existing)
        assertNull(result.accepted.single().matchedName)
        assertEquals("秋葵", result.accepted.single().name)
    }

    // ---------- 单位换算与校验 ----------

    @Test
    fun `weight units are converted to grams`() {
        assertEquals(250.0, AiDataRules.toGrams(0.5, "斤")!!, 1e-9)
        assertEquals(500.0, AiDataRules.toGrams(1.0, "斤")!!, 1e-9)
        assertEquals(50.0, AiDataRules.toGrams(1.0, "两")!!, 1e-9)
        assertEquals(1000.0, AiDataRules.toGrams(1.0, "千克")!!, 1e-9)
        assertEquals(1000.0, AiDataRules.toGrams(1.0, "kg")!!, 1e-9)
        assertEquals(300.0, AiDataRules.toGrams(300.0, "克")!!, 1e-9)
    }

    @Test
    fun `count units and out-of-range quantities cannot be converted`() {
        assertNull(AiDataRules.toGrams(3.0, "个"))
        assertNull(AiDataRules.toGrams(2.0, "盒"))
        assertNull(AiDataRules.toGrams(500.0, "毫升"))
        assertNull(AiDataRules.toGrams(0.0, "克"))
        assertNull(AiDataRules.toGrams(-5.0, "克"))
        assertNull(AiDataRules.toGrams(6000.0, "克"))
        assertNull(AiDataRules.toGrams(Double.NaN, "克"))
        assertNull(AiDataRules.toGrams(Double.POSITIVE_INFINITY, "克"))
    }

    @Test
    fun `a command with a non-weight unit is rejected with a reason and nothing is accepted`() {
        val result = AiDataRules.normalizePantryCommands(listOf(cmd("ADD", "鸡蛋", 3.0, "个")), existing)
        assertTrue(result.accepted.isEmpty())
        assertEquals(1, result.rejected.size)
        assertTrue(result.rejected.single().contains("鸡蛋"))
        assertTrue(result.rejected.single().contains("无法换算"))
    }

    @Test
    fun `a command with an absurd quantity is rejected with the range in the reason`() {
        val result = AiDataRules.normalizePantryCommands(listOf(cmd("ADD", "芹菜", 9000.0)), existing)
        assertTrue(result.accepted.isEmpty())
        assertTrue(result.rejected.single().contains("不超过 5000"))
    }

    @Test
    fun `missing and unsupported actions are rejected instead of becoming ADD`() {
        listOf("", "MERGE", "ADD_NOW").forEach { action ->
            val result = AiDataRules.normalizePantryCommands(listOf(cmd(action, "芹菜", 100.0)), existing)
            assertTrue(result.accepted.isEmpty())
            assertTrue(result.rejected.single().contains("无法识别的操作"))
        }
    }

    @Test
    fun `missing or unsupported units and invalid quantities are rejected`() {
        listOf(
            cmd("ADD", "芹菜", 100.0, ""),
            cmd("UPDATE", "芹菜", 100.0, "个"),
            cmd("ADD", "芹菜", Double.NEGATIVE_INFINITY),
            cmd("ADD", "芹菜", Double.NaN)
        ).forEach { command ->
            val result = AiDataRules.normalizePantryCommands(listOf(command), existing)
            assertTrue(result.accepted.isEmpty())
            assertEquals(1, result.rejected.size)
        }
    }

    @Test
    fun `accepted commands are stored in grams regardless of the unit the AI used`() {
        val result = AiDataRules.normalizePantryCommands(listOf(cmd("ADD", "芹菜", 0.5, "斤")), existing)
        val c = result.accepted.single()
        assertEquals(250.0, c.grams, 1e-9)
        assertEquals("克", c.unitLabel)
    }

    @Test
    fun `delete needs no convertible unit`() {
        val result = AiDataRules.normalizePantryCommands(listOf(cmd("DELETE", "鸡蛋", 3.0, "个")), existing)
        assertEquals("DELETE", result.accepted.single().action)
        assertEquals(0.0, result.accepted.single().grams, 1e-9)
    }

    @Test
    fun `UPDATE to zero is rejected and never inferred as DELETE`() {
        val result = AiDataRules.normalizePantryCommands(listOf(cmd("UPDATE", "芹菜", 0.0)), existing)
        assertTrue(result.accepted.isEmpty())
        assertTrue(result.rejected.single().contains("必须大于 0"))
    }

    // ---------- 同批合并 ----------

    @Test
    fun `two ADD commands for the same ingredient are summed into one`() {
        val result = AiDataRules.normalizePantryCommands(
            listOf(cmd("ADD", "芹菜", 100.0), cmd("ADD", "芹 菜", 50.0)), existing
        )
        assertEquals(1, result.accepted.size)
        assertEquals(150.0, result.accepted.single().grams, 1e-9)
    }

    @Test
    fun `a later UPDATE overrides an earlier ADD for the same ingredient`() {
        val result = AiDataRules.normalizePantryCommands(
            listOf(cmd("ADD", "芹菜", 100.0), cmd("UPDATE", "芹菜", 40.0)), existing
        )
        val c = result.accepted.single()
        assertEquals("UPDATE", c.action)
        assertEquals(40.0, c.grams, 1e-9)
    }

    @Test
    fun `different ingredients are never merged`() {
        val result = AiDataRules.normalizePantryCommands(
            listOf(cmd("ADD", "芹菜", 100.0), cmd("ADD", "燕麦片", 40.0)), existing
        )
        assertEquals(2, result.accepted.size)
    }

    @Test
    fun `new ingredient names normalize and mixed explicit actions remain distinct`() {
        val result = AiDataRules.normalizePantryCommands(
            listOf(
                cmd("ADD", "秋葵", 100.0),
                cmd("ADD", "秋 葵", 50.0),
                cmd("UPDATE", "芹菜", 80.0),
                cmd("DELETE", "燕麦片", 0.0)
            ),
            existing
        )

        assertTrue(result.rejected.isEmpty())
        assertEquals(3, result.accepted.size)
        assertEquals(150.0, result.accepted[0].grams, 1e-9)
        assertEquals("UPDATE", result.accepted[1].action)
        assertEquals("DELETE", result.accepted[2].action)
    }

    @Test
    fun `combined ADD quantity above the limit rejects the whole ingredient key`() {
        val result = AiDataRules.normalizePantryCommands(
            listOf(cmd("ADD", "芹菜", 3000.0), cmd("ADD", "芹菜", 2500.0)),
            existing
        )

        assertTrue(result.accepted.isEmpty())
        assertTrue(result.rejected.single().contains("总量超过"))
    }

    // ---------- 草稿闸门（A-05） ----------

    @Test
    fun `a draft can only be taken once so the same commands never accumulate twice`() = runTest {
        val gate = AiPantryDraftGate()
        gate.setDraft(listOf(cmd("ADD", "芹菜", 200.0)))
        val taken = gate.tryTake()
        assertEquals(200.0, taken!!.single().grams, 1e-9)
        assertNull(gate.tryTake())
        gate.release()
        assertNull(gate.tryTake())
    }

    @Test
    fun `concurrent takes of one draft yield exactly one batch`() = runTest {
        val gate = AiPantryDraftGate()
        gate.setDraft(listOf(cmd("ADD", "芹菜", 200.0)))
        val results = (1..4).map { async { gate.tryTake() } }.awaitAll()
        assertEquals(1, results.count { it != null })
        gate.release()
    }

    @Test
    fun `a draft arriving while the previous batch is still running is not taken`() = runTest {
        val gate = AiPantryDraftGate()
        gate.setDraft(listOf(cmd("ADD", "芹菜", 200.0)))
        assertTrue(gate.tryTake() != null) // 第一批执行中，未 release
        gate.setDraft(listOf(cmd("ADD", "燕麦片", 100.0)))
        assertNull(gate.tryTake())
        gate.release()
        val next = gate.tryTake() // 上一批结束后，新草稿可以执行
        assertEquals("燕麦片", next!!.single().name)
        gate.release()
        assertFalse(gate.tryTake() != null)
    }
}
