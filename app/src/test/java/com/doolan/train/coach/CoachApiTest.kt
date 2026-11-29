package com.doolan.train.coach

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import org.junit.Assert.fail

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

    @Test
    fun backupModelsAreOlderFlashThenLite() {
        val ids = listOf(
            "models/gemini-2.0-flash", "models/gemini-2.5-flash", "models/gemini-3.5-flash", "models/gemini-3.8-flash",
            "models/gemini-3.5-flash-lite", "models/gemini-2.5-flash-lite", "models/gemini-3.8-flash-preview",
            "models/gemini-2.5-pro",
        )
        assertEquals(
            listOf("gemini-3.5-flash", "gemini-2.5-flash", "gemini-3.5-flash-lite"),
            CoachApi.geminiFallbacks(ids, "gemini-3.8-flash"),
        )
    }

    @Test
    fun busyModelIsRetriedThenSwapped() = runBlocking {
        val calls = mutableListOf<String>()
        val waits = mutableListOf<Long>()
        val (reply, used) = CoachApi.withFallback(
            primary = "busy-model",
            fallbacks = { listOf("busy-model", "calm-model") },
            wait = { waits += it },
        ) { m ->
            calls += m
            if (m == "busy-model") throw CoachException("busy", 503) else "plan"
        }
        assertEquals("plan", reply)
        assertEquals("calm-model", used)
        assertEquals(listOf("busy-model", "busy-model", "calm-model"), calls)
        assertEquals(listOf(2000L), waits)
    }

    @Test
    fun otherErrorsStopStraightAway() = runBlocking {
        var calls = 0
        try {
            CoachApi.withFallback("m", { listOf("other") }, wait = {}) { calls++; throw CoachException("bad key", 401) }
            fail("should have thrown")
        } catch (e: CoachException) {
            assertEquals(401, e.code)
        }
        assertEquals(1, calls)
    }

    @Test
    fun everythingBusyGivesAPlainMessage() = runBlocking {
        try {
            CoachApi.withFallback<String>("a", { listOf("b") }, wait = {}) { throw CoachException("busy", 503) }
            fail("should have thrown")
        } catch (e: CoachException) {
            assertTrue(e.message!!.contains("tried 2 models"))
        }
    }

    @Test
    fun hungModelIsSkippedNotRetried() = runBlocking {
        val calls = mutableListOf<String>()
        val seen = mutableListOf<String>()
        val (_, used) = CoachApi.withFallback(
            primary = "slow",
            fallbacks = { listOf("quick") },
            wait = { fail("should not wait after a timeout") },
            onAttempt = { seen += it },
        ) { m ->
            calls += m
            if (m == "slow") throw CoachException("timed out", CoachApi.TIMED_OUT) else "ok"
        }
        assertEquals("quick", used)
        assertEquals(listOf("slow", "quick"), calls)
        assertEquals(listOf("slow", "quick"), seen)
    }

    @Test
    fun groqAndOpenRouterGetARealChatModel() {
        val groq = listOf("whisper-large-v3", "llama-3.1-8b-instant", "openai/gpt-oss-120b", "meta-llama/llama-guard-4-12b", "playai-tts")
        assertEquals("openai/gpt-oss-120b", CoachApi.chooseChatModel(Provider.GROQ, groq))
        val choices = CoachApi.modelChoices(Provider.GROQ, groq, "openai/gpt-oss-120b")
        assertEquals(listOf("openai/gpt-oss-120b", "llama-3.1-8b-instant"), choices)

        val router = listOf("openai/gpt-5", "meta-llama/llama-3.3-70b-instruct:free", "qwen/qwen3-8b:free")
        assertEquals("meta-llama/llama-3.3-70b-instruct:free", CoachApi.chooseChatModel(Provider.OPENROUTER, router))
        assertNull(CoachApi.chooseChatModel(Provider.OPENROUTER, listOf("openai/gpt-5")))
    }

    @Test
    fun readsReplyPartsAndExplainsEmptyAnswers() {
        val parts = """{"choices":[{"message":{"role":"assistant","content":[{"type":"text","text":"Hello "},{"type":"text","text":"there"}]}}]}"""
        assertEquals("Hello there", CoachApi.parseReply(parts))
        val empty = """{"choices":[{"finish_reason":"length","message":{"role":"assistant","content":"","reasoning":"thinking..."}}]}"""
        assertNull(CoachApi.parseReply(empty))
        assertEquals("length", CoachApi.finishReason(empty))
        val nullContent = """{"choices":[{"message":{"role":"assistant","content":null}}]}"""
        assertNull(CoachApi.parseReply(nullContent))
    }

    @Test
    fun requestAsksForRoomToAnswer() {
        val root = Json.parseToJsonElement(CoachApi.requestBody("m", "s", emptyList())).jsonObject
        assertEquals(CoachApi.MAX_TOKENS.toString(), root["max_tokens"]!!.jsonPrimitive.content)
    }
}
