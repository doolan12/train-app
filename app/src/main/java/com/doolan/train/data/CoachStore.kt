package com.doolan.train.data

import android.content.Context
import com.doolan.train.coach.ChatMessage
import com.doolan.train.coach.Provider
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Coach settings (your key stays on this phone) and the chat history. */
class CoachStore(context: Context) {
    private val prefs = context.getSharedPreferences("coach_prefs", Context.MODE_PRIVATE)
    private val chatFile = File(context.filesDir, "coach_chat.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(ChatMessage.serializer())

    var provider: Provider
        get() = runCatching { Provider.valueOf(prefs.getString("provider", Provider.GEMINI.name)!!) }
            .getOrDefault(Provider.GEMINI)
        set(v) { prefs.edit().putString("provider", v.name).apply() }

    var apiKey: String
        get() = prefs.getString("api_key", "") ?: ""
        set(v) { prefs.edit().putString("api_key", v.trim()).apply() }

    var model: String
        get() = prefs.getString("model", "") ?: ""
        set(v) { prefs.edit().putString("model", v.trim()).apply() }

    /** Only used for the "Other" provider. */
    var customBaseUrl: String
        get() = prefs.getString("base_url", "") ?: ""
        set(v) { prefs.edit().putString("base_url", v.trim()).apply() }

    val baseUrl: String
        get() = if (provider == Provider.CUSTOM) customBaseUrl else provider.baseUrl

    val isSetUp: Boolean
        get() = apiKey.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank()

    fun loadChat(): List<ChatMessage> = runCatching {
        if (chatFile.exists()) json.decodeFromString(listSerializer, chatFile.readText()) else emptyList()
    }.getOrDefault(emptyList())

    fun saveChat(list: List<ChatMessage>) {
        if (list.isEmpty()) chatFile.delete() else chatFile.writeText(json.encodeToString(listSerializer, list.takeLast(200)))
    }
}
