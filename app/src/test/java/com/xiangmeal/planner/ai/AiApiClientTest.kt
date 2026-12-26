package com.xiangmeal.planner.ai

import com.xiangmeal.planner.domain.AiDataRules
import com.xiangmeal.planner.testutil.ingredient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiApiClientTest {

    private val client = AiApiClient()

    private fun assertParseFailure(json: String, expectedMessage: String) {
        val error = runCatching { client.parsePantryCommandsResponse(json) }.exceptionOrNull()
        assertNotNull("Expected parse failure for: $json", error)
        assertTrue(error.toString(), error.toString().contains(expectedMessage))
    }

    @Test
    fun `missing or unsupported action is rejected`() {
        assertParseFailure(
            """{"actions":[{"name":"芹菜","grams":100,"unitLabel":"克"}]}""",
            "缺少 action"
        )
        assertParseFailure(
            """{"actions":[{"action":"MERGE","name":"芹菜","grams":100,"unitLabel":"克"}]}""",
            "不支持"
        )
    }

    @Test
    fun `ADD and UPDATE require positive finite quantity and explicit unit`() {
        listOf(
            """{"actions":[{"action":"ADD","name":"芹菜","unitLabel":"克"}]}""" to "缺少 grams",
            """{"actions":[{"action":"ADD","name":"芹菜","grams":-1,"unitLabel":"克"}]}""" to "有限正数",
            """{"actions":[{"action":"ADD","name":"芹菜","grams":NaN,"unitLabel":"克"}]}""" to "grams",
            """{"actions":[{"action":"UPDATE","name":"芹菜","grams":Infinity,"unitLabel":"克"}]}""" to "grams",
            """{"actions":[{"action":"ADD","name":"芹菜","grams":100}]}""" to "缺少 unitLabel"
        ).forEach { (json, expected) -> assertParseFailure(json, expected) }
    }

    @Test
    fun `explicit ADD UPDATE DELETE and mixed commands parse without inventing values`() {
        val commands = client.parsePantryCommandsResponse(
            """{"actions":[{"action":"ADD","name":"芹菜","grams":100,"unitLabel":"克"},{"action":"UPDATE","name":"牛肉","grams":0.5,"unitLabel":"斤"},{"action":"DELETE","name":"番茄"}]}"""
        )

        assertEquals(listOf("ADD", "UPDATE", "DELETE"), commands.map { it.action })
        assertEquals(listOf(100.0, 0.5, 0.0), commands.map { it.grams })
        assertEquals(listOf("克", "斤", ""), commands.map { it.unitLabel })

        val normalization = AiDataRules.normalizePantryCommands(
            commands,
            listOf(ingredient(1, name = "芹菜"), ingredient(2, name = "牛肉"))
        )
        assertTrue(normalization.rejected.isEmpty())
        assertEquals(listOf(100.0, 250.0, 0.0), normalization.accepted.map { it.grams })
    }

    @Test
    fun `unsupported unit and malformed JSON are rejected with readable errors`() {
        val unsupported = client.parsePantryCommandsResponse(
            """{"actions":[{"action":"ADD","name":"鸡蛋","grams":2,"unitLabel":"个"}]}"""
        )
        val normalization = AiDataRules.normalizePantryCommands(unsupported, emptyList())
        assertTrue(normalization.accepted.isEmpty())
        assertTrue(normalization.rejected.single().contains("无法换算"))

        assertParseFailure("this is not JSON", "不是有效 JSON")
        assertParseFailure("""{"result":[]}""", "缺少 actions 数组")
    }
}
