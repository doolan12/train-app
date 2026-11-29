package com.doolan.train.coach

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.net.HttpURLConnection
import java.net.URL

/** AI providers that accept the common "chat completions" request format. */
enum class Provider(val label: String, val baseUrl: String, val fallbackModel: String, val note: String) {
    GEMINI(
        "Google Gemini",
        "https://generativelanguage.googleapis.com/v1beta/openai/",
        "gemini-2.5-flash",
        "Free tier available. Google may use free-tier conversations to improve its products.",
    ),
    GROQ("Groq", "https://api.groq.com/openai/v1/", "openai/gpt-oss-120b", "Free tier available."),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1/", "openrouter/free", "Free models only cost nothing; their names end in :free."),
    OPENAI("OpenAI", "https://api.openai.com/v1/", "gpt-4o-mini", "Paid per use."),
    CLAUDE("Claude (Anthropic)", "https://api.anthropic.com/v1/", "claude-haiku-5-5", "Paid per use."),
    CUSTOM("Other", "", "", "Any other free service with an OpenAI-compatible address."),
}

@Serializable
data class ChatMessage(
    /** "user" or "assistant" */
    val role: String,
    val content: String,
    /** Local date-time, e.g. 2026-11-29T14:53 */
    val time: String = "",
    /** Changes the coach suggested in this reply, as JSON (see CoachActions). */
    val actions: String? = null,
    /** Which of those changes were applied (0-based). */
    val applied: List<Int> = emptyList(),
)

class CoachException(message: String, val code: Int = 0) : Exception(message)

object CoachApi {
    private val json = Json { ignoreUnknownKeys = true }

    /** How many earlier messages are sent with each question. */
    const val HISTORY = 12

    fun endpoint(base: String, path: String): String = base.trimEnd('/') + "/" + path

    data class ChatResult(val text: String, val model: String)

    /** Errors worth retrying or trying another model for: busy, rate-limited or server trouble. */
    val BUSY = setOf(429, 500, 502, 503, 504, 408)

    /** Code used when the AI didn't answer in time. */
    const val TIMED_OUT = 408

    /** How long one chat request may take before moving on. */
    const val CHAT_TIMEOUT_MS = 45_000

    private fun isGemini(base: String) = base.contains("generativelanguage.googleapis.com")

    suspend fun chat(
        base: String,
        apiKey: String,
        model: String,
        system: String,
        history: List<ChatMessage>,
        onAttempt: (String) -> Unit = {},
    ): String = chatDetailed(base, apiKey, model, system, history, onAttempt).text

    /**
     * Sends the chat. If the model is busy it retries, then (for Gemini) tries the key's next-best models.
     * Returns the reply and the model that answered.
     */
    suspend fun chatDetailed(
        base: String,
        apiKey: String,
        model: String,
        system: String,
        history: List<ChatMessage>,
        onAttempt: (String) -> Unit = {},
    ): ChatResult {
        val (text, used) = withFallback(
            primary = model,
            fallbacks = { if (isGemini(base)) geminiFallbacksFor(base, apiKey, model) else emptyList() },
            wait = { delay(it) },
            onAttempt = onAttempt,
        ) { m -> sendChat(base, apiKey, m, system, history.takeLast(HISTORY), lowThinking = true) }
        val reply = parseReply(text) ?: throw CoachException(
            "The AI sent back an empty answer" +
                (finishReason(text)?.let { " (reason: $it)" } ?: "") +
                ". Try again, or pick a different model in Coach settings.",
        )
        return ChatResult(reply, used)
    }

    /** One request. Asks thinking models to think less; if the model refuses that setting, sends again without it. */
    private suspend fun sendChat(
        base: String,
        apiKey: String,
        model: String,
        system: String,
        messages: List<ChatMessage>,
        lowThinking: Boolean,
    ): String {
        val url = endpoint(base, "chat/completions")
        return try {
            send(url, apiKey, requestBody(model, system, messages, if (lowThinking) "low" else null), CHAT_TIMEOUT_MS)
        } catch (e: CoachException) {
            if (lowThinking && e.code == 400) {
                send(url, apiKey, requestBody(model, system, messages, null), CHAT_TIMEOUT_MS)
            } else {
                throw e
            }
        }
    }

    /**
     * Tries [primary] up to [retries] times while it's busy, then each fallback model the same way.
     * Any other error stops straight away.
     */
    suspend fun <T> withFallback(
        primary: String,
        fallbacks: suspend () -> List<String>,
        retries: Int = 2,
        wait: suspend (Long) -> Unit,
        onAttempt: (String) -> Unit = {},
        call: suspend (String) -> T,
    ): Pair<T, String> {
        val models = mutableListOf(primary)
        var fetched = false
        var last: CoachException? = null
        var i = 0
        while (i < models.size) {
            val m = models[i]
            for (attempt in 1..retries) {
                onAttempt(m)
                try {
                    return call(m) to m
                } catch (e: CoachException) {
                    if (e.code !in BUSY) throw e
                    last = e
                    // A model that hung (timed out) is skipped; one that said "busy" gets another go.
                    if (e.code == TIMED_OUT || attempt == retries) break
                    wait(2000L * attempt)
                }
            }
            if (!fetched) {
                fetched = true
                models += runCatching { fallbacks() }.getOrDefault(emptyList()).filter { it != primary }.distinct()
            }
            i++
        }
        throw if (models.size > 1) {
            CoachException(
                "Google's AI is busy right now (tried ${models.size} models). Try again in a few minutes, " +
                    "or pick a different model in Coach settings.",
                last?.code ?: 503,
            )
        } else {
            last ?: CoachException("The AI is busy right now. Try again in a few minutes.", 503)
        }
    }

    private var fallbackCache: Pair<String, List<String>>? = null

    private suspend fun geminiFallbacksFor(base: String, apiKey: String, model: String): List<String> {
        val cacheKey = "$base|$model"
        fallbackCache?.takeIf { it.first == cacheKey }?.let { return it.second }
        val list = geminiFallbacks(listModels(base, apiKey), model)
        fallbackCache = cacheKey to list
        return list
    }

    suspend fun listModels(base: String, apiKey: String): List<String> =
        parseModels(send(endpoint(base, "models"), apiKey, null, 30_000))

    private suspend fun send(url: String, apiKey: String, body: String?, readTimeoutMs: Int): String = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = readTimeoutMs
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
            conn.setRequestProperty("Content-Type", "application/json")
            if (body != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw CoachException(friendlyError(code, text), code)
            text
        } catch (e: CoachException) {
            throw e
        } catch (e: java.net.SocketTimeoutException) {
            throw CoachException("The AI took too long to answer. Try again in a few minutes.", TIMED_OUT)
        } catch (e: java.net.UnknownHostException) {
            throw CoachException("No internet connection. Check your Wi-Fi or mobile data.")
        } catch (e: Exception) {
            throw CoachException("Couldn't reach the AI (${e.javaClass.simpleName}: ${e.message?.take(150) ?: "no details"}).")
        } finally {
            conn.disconnect()
        }
    }

    // ---- Pure parts (tested without the internet) ----

    fun requestBody(model: String, system: String, history: List<ChatMessage>, reasoningEffort: String? = null): String = buildJsonObject {
        put("model", model)
        put("max_tokens", MAX_TOKENS)
        if (reasoningEffort != null) put("reasoning_effort", reasoningEffort)
        putJsonArray("messages") {
            addJsonObject {
                put("role", "system")
                put("content", system)
            }
            history.forEach { m ->
                addJsonObject {
                    put("role", if (m.role == "assistant") "assistant" else "user")
                    put("content", m.content)
                }
            }
        }
    }.toString()

    /** Room for a full answer, including any thinking the model does first. */
    const val MAX_TOKENS = 8192

    fun parseReply(text: String): String? {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val message = choice["message"] as? JsonObject ?: return null
        val content = when (val c = message["content"]) {
            is JsonPrimitive -> if (c.isString) c.content else null
            // Some services send the answer as a list of parts: [{"type":"text","text":"..."}]
            is JsonArray -> c.mapNotNull { part -> ((part as? JsonObject)?.get("text") as? JsonPrimitive)?.content }
                .joinToString("")
            else -> null
        }
        return content?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** Why the service stopped, e.g. "length" when it ran out of room. */
    fun finishReason(text: String): String? {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        return (choice["finish_reason"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }

    fun parseModels(text: String): List<String> {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return emptyList()
        val data = root["data"] as? JsonArray ?: return emptyList()
        return data.mapNotNull { ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.content?.removePrefix("models/") }
    }

    /** Pulls the provider's own error message out of a reply, if there is one. */
    fun errorMessage(text: String): String? {
        val el: JsonElement = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return null
        val obj = (if (el is JsonArray) el.firstOrNull() else el) as? JsonObject ?: return null
        return when (val err = obj["error"]) {
            is JsonObject -> (err["message"] as? JsonPrimitive)?.content
            is JsonPrimitive -> err.content
            else -> null
        }
    }

    fun friendlyError(code: Int, text: String): String {
        val detail = errorMessage(text)?.take(200)
        val plain = when (code) {
            400 -> "The AI didn't accept the request. Check the model name in Coach settings."
            401, 403 -> "The key wasn't accepted. Check it in Coach settings."
            404 -> "That model or address wasn't found. Use Check key in Coach settings to pick a model."
            429 -> "You've hit the AI's usage limit for now. Wait a bit and try again."
            in 500..599 -> "The AI service is having problems. Try again shortly."
            else -> "Something went wrong (error $code)."
        }
        return if (detail != null) "$plain\n($detail)" else plain
    }

    /** Removes markdown symbols (**bold**, # headings, * bullets) so replies read cleanly on a phone. */
    fun plainText(text: String): String = text.lines().joinToString("\n") { line ->
        var l = line.replace(Regex("\\*\\*(.+?)\\*\\*"), "$1").replace(Regex("__(.+?)__"), "$1")
        l = l.replace(Regex("^(\\s*)#{1,6}\\s+"), "$1")
        l = l.replace(Regex("^(\\s*)[*-]\\s+"), "$1• ")
        l
    }.trim()

    private val NOT_CHAT = listOf(
        "whisper", "tts", "guard", "embed", "playai", "orpheus", "audio", "image", "vision",
        "moderation", "transcribe", "distil", "search", "rerank",
    )

    /** Preferred free chat models, best first, for services other than Gemini. */
    private val PREFERRED = listOf("gpt-oss-120b", "llama-3.3-70b", "llama-4", "qwen3", "deepseek", "gpt-oss-20b")

    /** Leaves out speech, safety, embedding and image models. */
    fun chatModels(ids: List<String>): List<String> =
        ids.map { it.removePrefix("models/") }.distinct().filter { id -> NOT_CHAT.none { it in id.lowercase() } }

    /** For OpenRouter only models ending in ":free" cost nothing. */
    private fun usable(provider: Provider, ids: List<String>): List<String> {
        val chat = chatModels(ids)
        return if (provider == Provider.OPENROUTER) chat.filter { it.endsWith(":free") } else chat
    }

    /** The model Check key picks for [provider], or null if none fit. */
    fun chooseChatModel(provider: Provider, ids: List<String>): String? {
        if (provider == Provider.GEMINI) return chooseGeminiModel(ids)
        val list = usable(provider, ids)
        return PREFERRED.firstNotNullOfOrNull { p -> list.firstOrNull { p in it } } ?: list.firstOrNull()
    }

    /** Models offered as chips after Check key, chosen one first. */
    fun modelChoices(provider: Provider, ids: List<String>, chosen: String?): List<String> {
        if (chosen == null) return emptyList()
        if (provider == Provider.GEMINI) return listOf(chosen) + geminiFallbacks(ids, chosen)
        val ranked = usable(provider, ids).sortedBy { id ->
            PREFERRED.indexOfFirst { it in id }.let { if (it < 0) PREFERRED.size else it }
        }
        return (listOf(chosen) + ranked.filter { it != chosen }).take(6)
    }

    /**
     * Backup models for when [chosen] is busy: the next two standard Flash models, newest first,
     * then the newest Flash-Lite.
     */
    fun geminiFallbacks(ids: List<String>, chosen: String): List<String> {
        val skip = listOf("image", "tts", "live", "audio", "embedding", "thinking", "exp", "preview", "vision")
        val version = Regex("^gemini-(\\d+(?:\\.\\d+)?)-flash")
        val flash = ids.map { it.removePrefix("models/") }.distinct()
            .filter { id -> version.containsMatchIn(id) && skip.none { it in id } && id != chosen }
        fun v(id: String) = version.find(id)!!.groupValues[1].toDouble()
        val (lite, standard) = flash.partition { "lite" in it }
        return standard.sortedByDescending { v(it) }.take(2) + lite.sortedByDescending { v(it) }.take(1)
    }

    /**
     * Picks the newest standard Gemini "Flash" model from a models list, skipping lite, image,
     * audio, preview and similar variants. Returns null if none fit.
     */
    fun chooseGeminiModel(ids: List<String>): String? {
        val skip = listOf("lite", "image", "tts", "live", "audio", "embedding", "thinking", "exp", "preview", "vision")
        val version = Regex("^gemini-(\\d+(?:\\.\\d+)?)-flash")
        val candidates = ids.map { it.removePrefix("models/") }
            .filter { id -> version.containsMatchIn(id) && skip.none { it in id } }
        return candidates.maxWithOrNull(
            compareBy<String> { version.find(it)!!.groupValues[1].toDouble() }.thenByDescending { it.length },
        )
    }
}
