package com.doolan.train.training

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** How a muscle stands right now, for the body map. */
enum class MuscleState(val label: String) {
    RECOVERING("Recovering (trained in the last 2 days)"),
    TRAINED("Trained enough this week"),
    LOW("Some work, below target"),
    UNTRAINED("Not trained this week"),
}

/** One day on the activity heatmap. */
data class ActivityDay(val date: LocalDate, val lifts: Int, val runs: Int) {
    val total get() = lifts + runs
}

/** Bodyweight trend for the progress chart. */
data class WeightTrend(
    /** Each weigh-in in range, oldest first. */
    val points: List<Pair<LocalDate, Double>>,
    /** Smoothed 7-day average for each weigh-in day. */
    val average: List<Pair<LocalDate, Double>>,
    /** kg per week over the range (negative = losing). */
    val perWeek: Double?,
    /** Date you'd reach the goal at this rate, if heading towards it. */
    val goalDate: LocalDate?,
)

object Analytics {
    // ---- Body map ----

    /** Body-map colour for each muscle group: recovering beats everything, then this week's sets. */
    fun muscleStates(
        sessions: List<Session>,
        today: LocalDate,
        repo: ExerciseRepo?,
        priority: Set<MuscleGroup> = emptySet(),
    ): Map<MuscleGroup, MuscleState> {
        val weekly = Insights.weeklySets(sessions, Insights.weekStart(today), repo, priority).associateBy { it.group }
        val recent = sessions.filter { s ->
            val d = runCatching { LocalDate.parse(s.date) }.getOrNull() ?: return@filter false
            ChronoUnit.DAYS.between(d, today) in 0..1
        }.flatMap { Insights.groupsIn(it, repo) }.toSet()
        return MuscleGroup.entries.associateWith { g ->
            val sets = weekly[g]?.sets ?: 0
            val range = weekly[g]?.range ?: Insights.range(g, priority)
            when {
                g in recent -> MuscleState.RECOVERING
                sets == 0 -> MuscleState.UNTRAINED
                sets < range.first -> MuscleState.LOW
                else -> MuscleState.TRAINED
            }
        }
    }

    // ---- Activity heatmap ----

    /** The last [weeks] whole weeks (Monday start) up to today, one entry per day. */
    fun activity(sessions: List<Session>, runs: List<RunLog>, today: LocalDate, weeks: Int = 26): List<ActivityDay> {
        val start = Insights.weekStart(today).minusWeeks((weeks - 1).toLong())
        val lifts = sessions.groupingBy { it.date }.eachCount()
        val runCount = runs.groupingBy { it.date }.eachCount()
        return (0 until weeks * 7).map { i ->
            val d = start.plusDays(i.toLong())
            ActivityDay(d, lifts[d.toString()] ?: 0, runCount[d.toString()] ?: 0)
        }
    }

    /** Weeks in a row with at least one session, counting back from this week (an empty current week doesn't break it). */
    fun activeWeeksInARow(days: List<ActivityDay>, today: LocalDate): Int {
        val byWeek = days.groupBy { Insights.weekStart(it.date) }.toSortedMap()
        var count = 0
        for (wk in byWeek.keys.reversed()) {
            val active = byWeek[wk]!!.any { it.total > 0 }
            if (active) count++ else if (wk != Insights.weekStart(today)) break
        }
        return count
    }

    // ---- Strength vs bodyweight ----

    /** Best estimated one-rep max as a fraction of your current bodyweight, e.g. 1.25 = 125%. */
    fun percentOfBodyweight(e1rmKg: Double?, bodyKg: Double?): Double? =
        if (e1rmKg == null || bodyKg == null || bodyKg <= 0) null else e1rmKg / bodyKg

    // ---- Bodyweight trend ----

    /** Weigh-ins over the last [days] days (all of them when null), with a 7-day average and weekly rate. */
    fun weightTrend(list: List<WeightLog>, today: LocalDate, days: Int?, goalKg: Double?): WeightTrend {
        val all = list.mapNotNull { w -> runCatching { LocalDate.parse(w.date) to w.kg }.getOrNull() }.sortedBy { it.first }
        val from = days?.let { today.minusDays(it.toLong()) }
        val points = all.filter { from == null || !it.first.isBefore(from) }
        val avg = points.map { (d, _) ->
            val window = all.filter { !it.first.isAfter(d) && it.first.isAfter(d.minusDays(7)) }
            d to window.map { it.second }.average()
        }
        val perWeek = if (avg.size >= 2) {
            val spanDays = ChronoUnit.DAYS.between(avg.first().first, avg.last().first)
            if (spanDays >= 7) (avg.last().second - avg.first().second) / spanDays * 7 else null
        } else {
            null
        }
        val goalDate = if (goalKg != null && perWeek != null && avg.isNotEmpty()) {
            val gap = goalKg - avg.last().second
            // Only project when the trend is heading towards the goal and moving at a sensible pace.
            if (gap != 0.0 && (gap > 0) == (perWeek > 0) && kotlin.math.abs(perWeek) >= 0.05) {
                today.plusDays((gap / perWeek * 7).roundToInt().toLong())
            } else {
                null
            }
        } else {
            null
        }
        return WeightTrend(points, avg, perWeek, goalDate)
    }

    // ---- Progression styles ----

    /**
     * Time-based progression for holds like planks: hold the target on every set and it goes up
     * 5 seconds (10 s once you're past a minute). Returns (target seconds, note).
     */
    fun nextHold(exerciseId: String, sessions: List<Session>): Pair<Int, String>? {
        val last = sessions.lastOrNull { s -> s.exercises.any { it.exerciseId == exerciseId && it.timed } }
            ?.exercises?.firstOrNull { it.exerciseId == exerciseId && it.timed } ?: return null
        val held = last.sets.map { it.reps }
        if (held.isEmpty()) return null
        val worst = held.min()
        val step = if (worst >= 60) 10 else 5
        return if (held.size >= 2 && held.max() - worst <= step) {
            val target = worst + step
            target to "You held $worst s or more on every set last time, so aim for $target s."
        } else {
            worst to "Aim to hold at least $worst s on every set before going longer."
        }
    }

    /**
     * Triple progression for big jumps: when the next weight is more than a 10% step (common with
     * dumbbells), add a set first, then move the weight up the time after.
     */
    fun bigJump(workKg: Double, incrementKg: Double): Boolean = workKg > 0 && incrementKg / workKg > 0.10

    // ---- Per-side exercises ----

    private val ONE_SIDE = listOf(
        "single", "one-arm", "one arm", "one-leg", "one leg", "unilateral", "split squat", "lunge",
        "step-up", "step up", "bulgarian", "pistol", "alternating",
    )

    /** True when an exercise is done one side at a time, so reps are counted per side. */
    fun isPerSide(name: String): Boolean = ONE_SIDE.any { name.contains(it, ignoreCase = true) }
}
