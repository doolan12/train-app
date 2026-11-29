package com.doolan.train.coach

import kotlinx.coroutines.Dispatchers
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
    GROQ("Groq", "https://api.groq.com/openai/v1/", "llama-3.3-70b-versatile", "Free tier available."),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1/", "openrouter/auto", "Some models are free (names end in :free)."),
    OPENAI("OpenAI", "https://api.openai.com/v1/", "gpt-4o-mini", "Paid per use."),
    CLAUDE("Claude (Anthropic)", "https://api.anthropic.com/v1/", "claude-haiku-5-5", "Paid per use."),
    CUSTOM("Other", "", "", "Any service with an OpenAI-compatible address."),
}

@Serializable
data class ChatMessage(
    /** "user" or "assistant" */
    val role: String,
    val content: String,
    /** Local date-time, e.g. 2026-11-29T14:53 */
    val time: String = "",
)

class CoachException(message: String, val code: Int = 0) : Exception(message)

object CoachApi {
    private val json = Json { ignoreUnknownKeys = true }

    /** How many earlier messages are sent with each question. */
    const val HISTORY = 12

    fun endpoint(base: String, path: String): String = base.trimEnd('/') + "/" + path

    /**
     * @param lowThinking ask "thinking" models (like newer Gemini) to think less, so answers come much faster.
     *        If the model doesn't accept that setting, the request is sent again without it.
     */
    suspend fun chat(
        base: String,
        apiKey: String,
        model: String,
        system: String,
        history: List<ChatMessage>,
        lowThinking: Boolean = base.contains("generativelanguage.googleapis.com"),
    ): String {
        val url = endpoint(base, "chat/completions")
        val messages = history.takeLast(HISTORY)
        val text = try {
            send(url, apiKey, requestBody(model, system, messages, if (lowThinking) "low" else null))
        } catch (e: CoachException) {
            if (lowThinking && e.code == 400) send(url, apiKey, requestBody(model, system, messages, null)) else throw e
        }
        return parseReply(text) ?: throw CoachException("The AI sent back an empty answer. Try again.")
    }

    suspend fun listModels(base: String, apiKey: String): List<String> =
        parseModels(send(endpoint(base, "models"), apiKey, null))

    private suspend fun send(url: String, apiKey: String, body: String?): String = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 150_000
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
            throw CoachException("The AI took too long to answer. Try again; it's usually quicker the second time.")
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

    fun parseReply(text: String): String? {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val message = choice["message"] as? JsonObject ?: return null
        return (message["content"] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }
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
