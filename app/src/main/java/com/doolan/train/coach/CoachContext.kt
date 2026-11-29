package com.doolan.train.coach

import com.doolan.train.food.FoodEntry
import com.doolan.train.food.FoodMath
import com.doolan.train.macros.MacroTargets
import com.doolan.train.macros.Profile
import com.doolan.train.training.Program
import com.doolan.train.training.Progression
import com.doolan.train.training.RunLog
import com.doolan.train.training.RunPlanner
import com.doolan.train.training.RunProgram
import com.doolan.train.training.Session
import com.doolan.train.training.WeekPlan
import com.doolan.train.training.WeekPlanner
import com.doolan.train.training.formatDuration
import com.doolan.train.training.formatKg
import com.doolan.train.training.formatKm
import com.doolan.train.training.formatPace
import java.time.LocalDate
import kotlin.math.roundToInt

/** Everything the coach is told about you, gathered from the app. */
data class CoachData(
    val today: LocalDate,
    val profile: Profile?,
    val targets: MacroTargets?,
    val week: WeekPlan?,
    val program: Program?,
    val sessions: List<Session>,
    val runPlan: RunProgram?,
    val runs: List<RunLog>,
    val food: List<FoodEntry>,
    val exerciseName: (String) -> String,
)

object CoachContext {

    fun systemPrompt(data: CoachData): String = listOf(
        "You are a friendly coach for strength training, running and nutrition, inside the user's own training app.",
        "Use plain English and short, practical steps. Use real numbers from the user's data below.",
        "Keep answers under about 150 words unless the user asks for more. Use simple lists where they help.",
        "Write plain text with no markdown symbols like ** or #. Start bullet points with \"• \".",
        "If the user mentions pain, injury, dizziness, chest symptoms, an eating problem or a medical condition, " +
            "don't diagnose or prescribe: suggest they see a GP or physio, and keep any advice general and gentle.",
        "You can't change the app yourself. Tell them which button to use: \"Swap\" on an exercise during a workout, " +
            "\"Re-plan my week\" on the Week tab, \"Change running plan\" on the Run tab, or \"Edit targets\" on the Food tab.",
        "Today is ${data.today} (${data.today.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}).",
        "",
        "USER DATA",
        summary(data),
    ).joinToString("\n")

    fun summary(d: CoachData): String = buildString {
        d.profile?.let { p ->
            appendLine(
                "About: ${p.age}, ${p.sex.label.lowercase()}, ${formatKm(p.heightCm)} cm, ${formatKm(p.weightKg)} kg. " +
                    "Goal: ${p.goal.label}.",
            )
        } ?: appendLine("About: not filled in yet.")

        d.targets?.let { t ->
            appendLine("Daily targets: ${t.calories} kcal, protein ${t.proteinG} g, fat ${t.fatG} g, carbs ${t.carbsG} g.")
        }

        d.week?.let { w ->
            val days = w.days.joinToString("; ") { day ->
                val name = WeekPlanner.DAY_NAMES[day.dayOfWeek - 1].take(3)
                "$name ${day.kind?.label ?: if (day.available) "rest" else "not training"}"
            }
            appendLine("Week plan: $days.")
            if (w.notes.isNotEmpty()) appendLine("Week plan notes: ${w.notes.joinToString(" ")}")
        }

        d.program?.let { p ->
            val wk = Progression.weekNumber(p, d.today)
            appendLine("Weights: ${p.goal.label}, ${p.days.size} days a week, week $wk of ${p.weeks}.")
            p.days.forEach { day ->
                appendLine(
                    "  ${day.name}: " + day.slots.joinToString(", ") {
                        "${d.exerciseName(it.exerciseId)} ${it.sets}x${it.repMin}-${it.repMax}"
                    },
                )
            }
        }
        val recentLifts = d.sessions.takeLast(5)
        if (recentLifts.isNotEmpty()) {
            appendLine("Recent workouts:")
            recentLifts.forEach { s ->
                appendLine(
                    "  ${s.date} ${s.dayName}: " + s.exercises.joinToString("; ") { e ->
                        d.exerciseName(e.exerciseId) + " " + e.sets.joinToString(",") { "${formatKg(it.weightKg)}kg x${it.reps}" }
                    },
                )
            }
        }

        d.runPlan?.let { r ->
            val wk = RunPlanner.weekNumber(r, d.today).coerceIn(1, r.weeks.size)
            val week = r.weeks[wk - 1]
            appendLine(
                "Running: ${r.target.label} plan, ${r.runsPerWeek} runs a week, week $wk of ${r.weeks.size} " +
                    "(${formatKm(week.totalKm)} km): " +
                    week.runs.joinToString("; ") { "${it.type.label} ${formatKm(it.distanceKm)} km" } + ".",
            )
        }
        val recentRuns = d.runs.takeLast(5)
        if (recentRuns.isNotEmpty()) {
            appendLine(
                "Recent runs: " + recentRuns.joinToString("; ") {
                    "${it.date} ${it.type.label} ${formatKm(it.distanceKm)} km in ${formatDuration(it.durationSec)} " +
                        "(${formatPace(it.distanceKm, it.durationSec)})"
                } + ".",
            )
        }

        val todayFood = FoodMath.total(d.food.filter { it.date == d.today.toString() })
        if (todayFood.kcal > 0) {
            appendLine(
                "Food today so far: ${todayFood.kcal.roundToInt()} kcal, protein ${todayFood.protein.roundToInt()} g, " +
                    "fat ${todayFood.fat.roundToInt()} g, carbs ${todayFood.carbs.roundToInt()} g.",
            )
        }
        val lastWeek = (1..7).map { d.today.minusDays(it.toLong()).toString() }
        val logged = lastWeek.map { day -> d.food.filter { it.date == day } }.filter { it.isNotEmpty() }
        if (logged.isNotEmpty()) {
            val avg = logged.map { FoodMath.total(it) }
            appendLine(
                "Food, last 7 days (${logged.size} days logged), daily average: " +
                    "${avg.map { it.kcal }.average().roundToInt()} kcal, protein ${avg.map { it.protein }.average().roundToInt()} g.",
            )
        }
    }.trim()
}
