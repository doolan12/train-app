package com.doolan.train.data

import android.content.Context
import com.doolan.train.macros.ActivityLevel
import com.doolan.train.macros.Goal
import com.doolan.train.macros.MacroTargets
import com.doolan.train.macros.Profile
import com.doolan.train.macros.Sex

/** Keeps the profile and macro settings on the phone only. */
class ProfileStore(context: Context) {
    private val prefs = context.getSharedPreferences("train_prefs", Context.MODE_PRIVATE)

    fun loadProfile(): Profile? {
        if (!prefs.contains("age")) return null
        return runCatching {
            Profile(
                age = prefs.getInt("age", 0),
                sex = Sex.valueOf(prefs.getString("sex", Sex.MALE.name)!!),
                heightCm = prefs.getFloat("height", 0f).toDouble(),
                weightKg = prefs.getFloat("weight", 0f).toDouble(),
                activity = ActivityLevel.valueOf(prefs.getString("activity", ActivityLevel.MODERATE.name)!!),
                goal = Goal.valueOf(prefs.getString("goal", Goal.MAINTAIN.name)!!),
                trainingDays = prefs.getInt("days", 3),
            )
        }.getOrNull()
    }

    fun saveProfile(p: Profile) {
        prefs.edit()
            .putInt("age", p.age)
            .putString("sex", p.sex.name)
            .putFloat("height", p.heightCm.toFloat())
            .putFloat("weight", p.weightKg.toFloat())
            .putString("activity", p.activity.name)
            .putString("goal", p.goal.name)
            .putInt("days", p.trainingDays)
            .apply()
    }

    var allowBelowFloor: Boolean
        get() = prefs.getBoolean("allow_below_floor", false)
        set(v) { prefs.edit().putBoolean("allow_below_floor", v).apply() }

    /** Work out activity from the Week plan instead of the ticked activity level. */
    var useWeekPlan: Boolean
        get() = prefs.getBoolean("use_week_plan", true)
        set(v) { prefs.edit().putBoolean("use_week_plan", v).apply() }

    /** Soccer or other sport sessions per week, not in the training plan. */
    var sportSessions: Int
        get() = prefs.getInt("sport_sessions", 0)
        set(v) { prefs.edit().putInt("sport_sessions", v).apply() }

    var useCustom: Boolean
        get() = prefs.getBoolean("use_custom", false)
        set(v) { prefs.edit().putBoolean("use_custom", v).apply() }

    fun loadCustom(): MacroTargets? {
        if (!prefs.contains("custom_cal")) return null
        return MacroTargets(
            calories = prefs.getInt("custom_cal", 0),
            proteinG = prefs.getInt("custom_protein", 0),
            fatG = prefs.getInt("custom_fat", 0),
            carbsG = prefs.getInt("custom_carbs", 0),
        )
    }

    fun saveCustom(t: MacroTargets) {
        prefs.edit()
            .putInt("custom_cal", t.calories)
            .putInt("custom_protein", t.proteinG)
            .putInt("custom_fat", t.fatG)
            .putInt("custom_carbs", t.carbsG)
            .apply()
    }
}
