package com.doolan.train.data

import android.content.Context
import com.doolan.train.food.FoodEntry
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** The food diary, kept on the phone, plus your own USDA key if you add one. */
class FoodStore(context: Context) {
    private val file = File(context.filesDir, "food_log.json")
    private val prefs = context.getSharedPreferences("food_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(FoodEntry.serializer())

    fun loadEntries(): List<FoodEntry> = runCatching {
        if (file.exists()) json.decodeFromString(listSerializer, file.readText()) else emptyList()
    }.getOrDefault(emptyList())

    fun saveEntries(list: List<FoodEntry>) {
        val text = json.encodeToString(listSerializer, list)
        val tmp = File(file.parentFile, "food_log.json.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.writeText(text)
            tmp.delete()
        }
    }

    /** fatsecret OAuth 1.0 Consumer Key and Secret. Kept on this phone only. */
    var fatSecretKey: String
        get() = prefs.getString("fatsecret_key", "") ?: ""
        set(v) { prefs.edit().putString("fatsecret_key", v.trim()).apply() }

    var fatSecretSecret: String
        get() = prefs.getString("fatsecret_secret", "") ?: ""
        set(v) { prefs.edit().putString("fatsecret_secret", v.trim()).apply() }

    val hasFatSecret: Boolean get() = fatSecretKey.isNotBlank() && fatSecretSecret.isNotBlank()

    var usdaKey: String
        get() = prefs.getString("usda_key", "") ?: ""
        set(v) { prefs.edit().putString("usda_key", v.trim()).apply() }
}
