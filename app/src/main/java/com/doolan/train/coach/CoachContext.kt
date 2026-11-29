package com.doolan.train.coach

import com.doolan.train.food.FoodEntry
import com.doolan.train.food.FoodMath
import com.doolan.train.macros.MacroTargets
import com.doolan.train.macros.Profile
import com.doolan.train.training.BodyWeight
import com.doolan.train.training.Program
import com.doolan.train.training.Progress
import com.doolan.train.training.Progression
import com.doolan.train.training.RunLog
import com.doolan.train.training.RunPlanner
import com.doolan.train.training.RunProgram
import com.doolan.train.training.Session
import com.doolan.train.training.WeekPlan
import com.doolan.train.training.WeekPlanner
import com.doolan.train.training.WeightLog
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
    val weights: List<WeightLog> = emptyList(),
    /** Exercises that could replace this one (same main muscle), by name. */
    val swapOptions: (String) -> List<String> = { emptyList() },
    val exerciseName: (String) -> String,
)

object CoachContext {

    fun systemPrompt(data: CoachData): String = listOf(
        "You are the personal coach for strength training, running and nutrition inside this user's own training app.",
        "Every answer must be about THIS user. Base it on USER DATA below and quote their real numbers: weights and reps, " +
            "best sets, km, paces, bodyweight trend, calories and protein, and dates. Never give advice that could apply to anyone.",
        "If the data you need isn't there, say exactly what to log in the app (for example \"log two weeks of food\" or " +
            "\"weigh in each morning on the History tab\").",
        "Use plain English and short, practical steps. Keep answers under about 200 words unless the user asks for more.",
        "Write plain text with no markdown symbols like ** or #. Start bullet points with \"• \".",
        "If the user mentions pain, injury, dizziness, chest symptoms, an eating problem or a medical condition, " +
            "don't diagnose or prescribe: suggest they see a GP or physio, and keep any advice general and gentle.",
        "",
        "CHANGING THE APP",
        "You can suggest changes the user applies with one tap. Do this when they ask for a change, or when a change is " +
            "clearly the right fix and you explain why. Put the changes at the very end of your reply as a JSON array inside " +
            "<actions></actions> tags. Use only these forms:",
        "{\"type\":\"swap_exercise\",\"day\":\"<workout day name, or null for every day>\",\"from\":\"<exercise in their programme>\",\"to\":\"<an exercise from its swap options>\"}",
        "{\"type\":\"set_targets\",\"calories\":2500,\"protein\":180,\"fat\":70,\"carbs\":280}  (protein*4 + fat*9 + carbs*4 must equal calories)",
        "{\"type\":\"change_run\",\"week\":3,\"run\":2,\"km\":8}  (week and run numbers as listed in USER DATA)",
        "{\"type\":\"move_day\",\"from\":\"Thursday\",\"to\":\"Saturday\"}  (moves that day's session; swaps if both days have one)",
        "{\"type\":\"set_week\",\"days\":[\"weights\",\"rest\",\"easy run\",\"weights\",\"harder run\",\"rest\",\"long run\"]}  " +
            "(Monday to Sunday; keep the same number of weights days and the same runs)",
        "In your text, say what each change does and that they can tap Apply below. Never say a change is already done. " +
            "Only swap to exercises named in the swap options. If they want more or fewer sessions, tell them to use " +
            "\"Re-plan my week\" on the Week tab.",
        "",
        "Today is ${data.today} (${data.today.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}).",
        "",
        "USER DATA",
        summary(data),
    ).joinToString("\n")

    fun summary(d: CoachData): String = buildString {
        d.profile?.let { p ->
            appendLine(
                "About: ${p.age}, ${p.sex.label.lowercase()}, ${formatKm(p.heightCm)} cm, ${formatKm(p.weightKg)} kg. " +
                    "Goal: ${p.goal.label}. Activity: ${p.activity.label}.",
            )
        } ?: appendLine("About: not filled in yet.")

        val avg = BodyWeight.average7(d.weights, d.today)
        if (avg != null) {
            val change = BodyWeight.twoWeekChange(d.weights, d.today)
            appendLine(
                "Bodyweight: 7-day average ${formatKm(avg)} kg" +
                    (change?.let { " (${if (it >= 0) "+" else ""}${formatKm(it)} kg over 2 weeks)" } ?: "") +
                    ", ${d.weights.size} weigh-ins logged.",
            )
        } else {
            appendLine("Bodyweight: no weigh-ins logged.")
        }

        d.targets?.let { t ->
            appendLine("Daily targets: ${t.calories} kcal, protein ${t.proteinG} g, fat ${t.fatG} g, carbs ${t.carbsG} g.")
        }

        d.week?.let { w ->
            val days = w.days.joinToString("; ") { day ->
                val name = WeekPlanner.DAY_NAMES[day.dayOfWeek - 1].take(3)
                val what = when {
                    day.kind == null -> if (day.available) "rest" else "not training"
                    day.liftOrder != null && d.program != null ->
                        "${day.kind.label} (${d.program.days.getOrNull(day.liftOrder % d.program.days.size)?.name})"
                    else -> day.kind.label
                }
                "$name $what"
            }
            appendLine("Week plan: $days.")
            if (w.notes.isNotEmpty()) appendLine("Week plan notes: ${w.notes.joinToString(" ")}")
        } ?: appendLine("Week plan: not set up.")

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
            val ids = p.days.flatMap { day -> day.slots.map { it.exerciseId } }.distinct()
            val logs = d.sessions.flatMap { s -> s.exercises.map { s.date to it } }
            appendLine("Lift history (best set by estimated 1-rep max):")
            ids.forEach { id ->
                val mine = logs.filter { it.second.exerciseId == id && it.second.sets.isNotEmpty() }
                if (mine.isEmpty()) {
                    appendLine("  ${d.exerciseName(id)}: not logged yet")
                } else {
                    fun best(e: com.doolan.train.training.ExerciseLog) =
                        e.sets.maxBy { Progress.oneRepMax(it.weightKg, it.reps) }
                    val first = mine.first()
                    val last = mine.last()
                    val top = mine.maxBy { (_, e) -> best(e).let { Progress.oneRepMax(it.weightKg, it.reps) } }
                    val b = best(top.second)
                    val l = best(last.second)
                    val f = best(first.second)
                    appendLine(
                        "  ${d.exerciseName(id)}: ${mine.size} sessions; best ${formatKg(b.weightKg)}kg x${b.reps} on ${top.first}; " +
                            "latest ${formatKg(l.weightKg)}kg x${l.reps} on ${last.first}; first ${formatKg(f.weightKg)}kg x${f.reps} on ${first.first}",
                    )
                }
            }
            val swaps = ids.mapNotNull { id ->
                d.swapOptions(id).take(8).takeIf { it.isNotEmpty() }?.let { "  ${d.exerciseName(id)}: ${it.joinToString(", ")}" }
            }
            if (swaps.isNotEmpty()) {
                appendLine("Swap options (same main muscle):")
                swaps.forEach { appendLine(it) }
            }
        } ?: appendLine("Weights: no programme yet.")

        val recentLifts = d.sessions.takeLast(8)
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
            appendLine("Running plan weeks (for change_run):")
            r.weeks.filter { it.week >= wk && it.week <= wk + 2 }.forEach { w ->
                appendLine(
                    "  Week ${w.week} (${formatKm(w.totalKm)} km): " +
                        w.runs.mapIndexed { i, run -> "run ${i + 1} ${run.type.label} ${formatKm(run.distanceKm)} km" }.joinToString("; "),
                )
            }
        } ?: appendLine("Running: no plan yet.")
        val recentRuns = d.runs.takeLast(8)
        if (recentRuns.isNotEmpty()) {
            appendLine(
                "Recent runs: " + recentRuns.joinToString("; ") {
                    "${it.date} ${it.type.label} ${formatKm(it.distanceKm)} km in ${formatDuration(it.durationSec)} " +
                        "(${formatPace(it.distanceKm, it.durationSec)}), planned ${formatKm(it.plannedKm)} km"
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
            val avgs = logged.map { FoodMath.total(it) }
            appendLine(
                "Food, last 7 days (${logged.size} days logged), daily average: " +
                    "${avgs.map { it.kcal }.average().roundToInt()} kcal, protein ${avgs.map { it.protein }.average().roundToInt()} g, " +
                    "fat ${avgs.map { it.fat }.average().roundToInt()} g, carbs ${avgs.map { it.carbs }.average().roundToInt()} g.",
            )
            val foods = logged.flatten().groupBy { it.food.name }.entries.sortedByDescending { it.value.size }.take(8)
            appendLine("Foods they log most: ${foods.joinToString(", ") { it.key }}.")
        } else {
            appendLine("Food: nothing logged in the last 7 days.")
        }
    }.trim()
}
