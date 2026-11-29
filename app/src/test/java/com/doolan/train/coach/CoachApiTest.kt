package com.doolan.train.coach

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoachApiTest {

    @Test
    fun requestHasSystemMessageThenConversation() {
        val body = CoachApi.requestBody(
            "gemini-2.5-flash",
            "Be helpful",
            listOf(ChatMessage("user", "Hi"), ChatMessage("assistant", "Hello"), ChatMessage("user", "Plan?")),
        )
        val root = Json.parseToJsonElement(body).jsonObject
        assertEquals("gemini-2.5-flash", root["model"]!!.jsonPrimitive.content)
        val roles = root["messages"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content }
        assertEquals(listOf("system", "user", "assistant", "user"), roles)
    }

    @Test
    fun lowThinkingIsOnlySentWhenAsked() {
        val fast = Json.parseToJsonElement(CoachApi.requestBody("m", "s", emptyList(), "low")).jsonObject
        assertEquals("low", fast["reasoning_effort"]!!.jsonPrimitive.content)
        val plain = Json.parseToJsonElement(CoachApi.requestBody("m", "s", emptyList())).jsonObject
        assertNull(plain["reasoning_effort"])
    }

    @Test
    fun readsTheReply() {
        val text = """{"choices":[{"index":0,"message":{"role":"assistant","content":"  Eat more protein.  "}}]}"""
        assertEquals("Eat more protein.", CoachApi.parseReply(text))
        assertNull(CoachApi.parseReply("""{"choices":[]}"""))
        assertNull(CoachApi.parseReply("not json"))
    }

    @Test
    fun readsModelListAndStripsPrefix() {
        val text = """{"object":"list","data":[{"id":"models/gemini-2.5-flash"},{"id":"gpt-4o-mini"}]}"""
        assertEquals(listOf("gemini-2.5-flash", "gpt-4o-mini"), CoachApi.parseModels(text))
    }

    @Test
    fun readsProviderErrors() {
        assertEquals("API key not valid", CoachApi.errorMessage("""{"error":{"code":400,"message":"API key not valid"}}"""))
        assertEquals("Quota exceeded", CoachApi.errorMessage("""[{"error":{"code":429,"message":"Quota exceeded"}}]"""))
        assertNull(CoachApi.errorMessage("oops"))
        val friendly = CoachApi.friendlyError(401, """{"error":{"message":"bad key"}}""")
        assertTrue(friendly.contains("key wasn't accepted"))
        assertTrue(friendly.contains("bad key"))
        assertTrue(CoachApi.friendlyError(429, "").contains("usage limit"))
    }

    @Test
    fun picksTheNewestStandardFlashModel() {
        val ids = listOf(
            "models/gemini-2.0-flash",
            "models/gemini-2.5-flash",
            "models/gemini-3.5-flash",
            "models/gemini-3.5-flash-lite",
            "models/gemini-3.8-flash-preview-11-2026",
            "models/gemini-3.5-flash-image",
            "models/gemini-2.5-pro",
            "models/text-embedding-004",
        )
        assertEquals("gemini-3.5-flash", CoachApi.chooseGeminiModel(ids))
        assertNull(CoachApi.chooseGeminiModel(listOf("gpt-4o-mini")))
    }

    @Test
    fun removesMarkdownSymbols() {
        val reply = "## Your week\n**Good news:** you're on track.\n* Eat 160 g protein\n- Sleep 8 hours"
        assertEquals("Your week\nGood news: you're on track.\n• Eat 160 g protein\n• Sleep 8 hours", CoachApi.plainText(reply))
    }

    @Test
    fun endpointsJoinCleanly() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            CoachApi.endpoint(Provider.GEMINI.baseUrl, "chat/completions"),
        )
        assertEquals("https://x.com/v1/models", CoachApi.endpoint("https://x.com/v1", "models"))
    }
}
