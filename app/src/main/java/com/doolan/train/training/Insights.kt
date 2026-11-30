package com.doolan.train.training

import com.doolan.train.food.FoodEntry
import com.doolan.train.food.FoodMath
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/** How a muscle felt after training, used to adjust next week's sets. */
enum class Recovery(val label: String, val change: Int) {
    SORE("Still sore or tired", -1),
    GOOD("Recovered well", 0),
    EASY("Barely felt it", 1),
}

data class MuscleSets(val group: MuscleGroup, val sets: Int, val range: IntRange) {
    val status: String
        get() = when {
            sets < range.first -> "Low"
            sets > range.last -> "High"
            else -> "On target"
        }
}

data class Balance(val score: Int, val pullPerPush: Double?, val hamsPerQuads: Double?, val tips: List<String>)

data class WeekReport(
    val start: LocalDate,
    val workouts: Int,
    val planned: Int,
    val sets: Int,
    val volumeKg: Double,
    val minutes: Int,
    val prs: List<String>,
    val runs: Int,
    val runKm: Double,
    val avgKcal: Int?,
    val avgProtein: Int?,
    val weightChange: Double?,
)

/** Weekly training numbers, balance and the recovery check. */
object Insights {
    /** Most lifters grow well on 10–20 hard sets a muscle a week; priority muscles get a little more. */
    fun range(group: MuscleGroup, priority: Set<MuscleGroup>): IntRange = when {
        group in priority -> 12..22
        group == MuscleGroup.CALVES || group == MuscleGroup.ARMS -> 8..16
        else -> 10..20
    }

    /** Which group an exercise trains: the programme's own list first, then the library's main muscle. */
    fun groupOf(exerciseId: String, repo: ExerciseRepo?): MuscleGroup? =
        ProgramGenerator.groupOf(exerciseId) ?: repo?.get(exerciseId)?.primaryMuscles?.firstOrNull()?.let(::fromMuscle)

    fun fromMuscle(m: String): MuscleGroup? = when (m.lowercase()) {
        "chest" -> MuscleGroup.CHEST
        "lats", "middle back", "lower back", "traps" -> MuscleGroup.BACK
        "shoulders" -> MuscleGroup.SHOULDERS
        "biceps", "triceps", "forearms" -> MuscleGroup.ARMS
        "quadriceps" -> MuscleGroup.QUADS
        "hamstrings", "glutes", "adductors", "abductors" -> MuscleGroup.HAMSTRINGS_GLUTES
        "calves" -> MuscleGroup.CALVES
        else -> null
    }

    fun weekStart(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    private fun inWeek(date: String, start: LocalDate): Boolean {
        val d = runCatching { LocalDate.parse(date) }.getOrNull() ?: return false
        return !d.isBefore(start) && d.isBefore(start.plusDays(7))
    }

    /** Working sets (drop sets and timed holds left out) per muscle group, Monday to Sunday. */
    fun weeklySets(
        sessions: List<Session>,
        start: LocalDate,
        repo: ExerciseRepo?,
        priority: Set<MuscleGroup> = emptySet(),
    ): List<MuscleSets> {
        val counts = mutableMapOf<MuscleGroup, Int>()
        sessions.filter { inWeek(it.date, start) }.flatMap { it.exercises }.filter { !it.timed }.forEach { e ->
            val g = groupOf(e.exerciseId, repo) ?: return@forEach
            counts[g] = (counts[g] ?: 0) + e.sets.count { !it.drop }
        }
        return MuscleGroup.entries.map { MuscleSets(it, counts[it] ?: 0, range(it, priority)) }
    }

    /**
     * Balance over the last 4 weeks, out of 100. Pulling should at least match pushing (helps rounded
     * shoulders), and hamstrings/glutes should get about three-quarters of the quads' work.
     */
    fun balance(sessions: List<Session>, today: LocalDate, repo: ExerciseRepo?): Balance? {
        val from = today.minusDays(28)
        val sets = mutableMapOf<MuscleGroup, Int>()
        sessions.filter { s -> runCatching { LocalDate.parse(s.date) }.getOrNull()?.let { it.isAfter(from) } == true }
            .flatMap { it.exercises }.filter { !it.timed }.forEach { e ->
                val g = groupOf(e.exerciseId, repo) ?: return@forEach
                sets[g] = (sets[g] ?: 0) + e.sets.count { !it.drop }
            }
        val push = (sets[MuscleGroup.CHEST] ?: 0) + (sets[MuscleGroup.SHOULDERS] ?: 0)
        val pull = sets[MuscleGroup.BACK] ?: 0
        val quads = sets[MuscleGroup.QUADS] ?: 0
        val hams = sets[MuscleGroup.HAMSTRINGS_GLUTES] ?: 0
        if (push + pull + quads + hams < 12) return null
        val pp = if (push > 0) pull.toDouble() / push else null
        val hq = if (quads > 0) hams.toDouble() / quads else null
        val tips = mutableListOf<String>()
        // Each half is worth 50 points, full marks at or above the target ratio.
        val upper = if (pp == null || pp >= 1.0) 50.0 else 50.0 * pp
        val lower = if (hq == null || hq >= 0.75) 50.0 else 50.0 * hq / 0.75
        if (pp != null && pp < 1.0) tips += "Add a few more back sets (rows, pulldowns, face pulls). Pulling at least as much as you push helps rounded shoulders."
        if (hq != null && hq < 0.75) tips += "Add hamstring or glute work (RDLs, leg curls, hip thrusts) to balance your quads."
        if (tips.isEmpty()) tips += "Nicely balanced. Keep it up."
        return Balance((upper + lower).roundToInt(), pp, hq, tips)
    }

    /** Monday-to-Sunday summary. */
    fun report(
        start: LocalDate,
        sessions: List<Session>,
        plannedWorkouts: Int,
        runs: List<RunLog>,
        food: List<FoodEntry>,
        weights: List<WeightLog>,
    ): WeekReport {
        val week = sessions.filter { inWeek(it.date, start) }
        val before = sessions.filter { s -> runCatching { LocalDate.parse(s.date) }.getOrNull()?.isBefore(start) == true }
        val prs = mutableListOf<String>()
        week.flatMap { it.exercises }.filter { !it.timed }.map { it.exerciseId }.distinct().forEach { id ->
            val old = Records.bestE1rm(id, before) ?: return@forEach
            val new = week.flatMap { s -> s.exercises.filter { it.exerciseId == id } }
                .flatMap { e -> e.sets.filter { !it.drop } }
                .maxOfOrNull { Progress.oneRepMax(it.weightKg, it.reps) } ?: return@forEach
            if (new > old + 0.01) prs += id
        }
        val weekRuns = runs.filter { inWeek(it.date, start) }
        val days = food.filter { inWeek(it.date, start) }.groupBy { it.date }.values.map { FoodMath.total(it) }
        val endAvg = BodyWeight.average7(weights, start.plusDays(6))
        val startAvg = BodyWeight.average7(weights, start.minusDays(1))
        return WeekReport(
            start = start,
            workouts = week.size,
            planned = plannedWorkouts,
            sets = week.sumOf { s -> s.exercises.sumOf { e -> e.sets.count { !it.drop } } },
            volumeKg = week.sumOf { s -> s.exercises.filter { !it.timed }.sumOf { e -> e.sets.sumOf { it.weightKg * it.reps } } },
            minutes = week.sumOf { it.minutes ?: 0 },
            prs = prs,
            runs = weekRuns.size,
            runKm = weekRuns.sumOf { it.distanceKm },
            avgKcal = days.takeIf { it.isNotEmpty() }?.map { it.kcal }?.average()?.roundToInt(),
            avgProtein = days.takeIf { it.isNotEmpty() }?.map { it.protein }?.average()?.roundToInt(),
            weightChange = if (endAvg != null && startAvg != null) BodyWeight.oneDecimal(endAvg - startAvg) else null,
        )
    }

    /** Muscle groups trained in a session, for the recovery check. */
    fun groupsIn(session: Session, repo: ExerciseRepo?): List<MuscleGroup> =
        session.exercises.filter { !it.timed }.mapNotNull { groupOf(it.exerciseId, repo) }.distinct()
            .sortedBy { it.ordinal }

    /** Applies recovery answers: each muscle's extra sets move by -1, 0 or +1, kept between -2 and +2. */
    fun applyRecovery(program: Program, answers: Map<MuscleGroup, Recovery>): Program {
        val adj = program.setAdjust.toMutableMap()
        answers.forEach { (g, r) -> adj[g.name] = ((adj[g.name] ?: 0) + r.change).coerceIn(-2, 2) }
        return program.copy(setAdjust = adj.filterValues { it != 0 })
    }

    /** A plain sentence on what the recovery check changed. */
    fun recoveryNote(answers: Map<MuscleGroup, Recovery>): String {
        val down = answers.filterValues { it == Recovery.SORE }.keys.map { it.label }
        val up = answers.filterValues { it == Recovery.EASY }.keys.map { it.label }
        return buildList {
            if (down.isNotEmpty()) add("One less set next time for ${down.joinToString(", ")}.")
            if (up.isNotEmpty()) add("One more set next time for ${up.joinToString(", ")}.")
            if (isEmpty()) add("No changes. Sets stay as they are.")
        }.joinToString(" ")
    }
}
