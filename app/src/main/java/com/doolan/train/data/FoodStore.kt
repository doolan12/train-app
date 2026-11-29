package com.doolan.train.data

import android.content.Context
import com.doolan.train.coach.DayPlan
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

    private val weekFile = File(context.filesDir, "meal_week.json")
    private val weekSerializer = ListSerializer(DayPlan.serializer())

    /** The AI meal plan being worked on (one or more days), so it survives leaving the screen. */
    fun loadMealWeek(): List<DayPlan> = runCatching {
        if (weekFile.exists()) json.decodeFromString(weekSerializer, weekFile.readText()) else emptyList()
    }.getOrDefault(emptyList())

    fun saveMealWeek(days: List<DayPlan>) {
        if (days.isEmpty()) weekFile.delete() else weekFile.writeText(json.encodeToString(weekSerializer, days))
    }

    /** Food likes, dislikes and things to avoid, given to the AI meal planner. */
    var mealPrefs: String
        get() = prefs.getString("meal_prefs", "") ?: ""
        set(v) { prefs.edit().putString("meal_prefs", v.take(500)).apply() }

    var usdaKey: String
        get() = prefs.getString("usda_key", "") ?: ""
        set(v) { prefs.edit().putString("usda_key", v.trim()).apply() }
}
