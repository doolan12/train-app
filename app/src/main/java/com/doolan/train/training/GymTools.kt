package com.doolan.train.training

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.floor

/** Your own note on an exercise, e.g. "seat on notch 4". [timed] means you log seconds held instead of reps. */
@Serializable
data class ExerciseNote(
    val text: String = "",
    val timed: Boolean = false,
    /** Reps counted per side (single-leg or single-arm). Null = guess from the exercise name. */
    val perSide: Boolean? = null,
)

/** The bar and plates at a gym, so the plate calculator only uses what's really there. */
@Serializable
data class GymProfile(
    val name: String,
    val barKg: Double = 20.0,
    val plates: List<Double> = Plates.STANDARD,
)

/** What plates to put on each side of the bar. */
data class PlateLoad(val perSide: List<Double>, val loadedKg: Double, val exact: Boolean)

object Plates {
    /** Standard gym plates, heaviest first. */
    val STANDARD = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)

    /** Plates for each side to reach [targetKg] on a [barKg] bar. Rounds down if it can't be made exactly. */
    fun perSide(targetKg: Double, barKg: Double = 20.0, plates: List<Double> = STANDARD): PlateLoad {
        if (targetKg <= barKg) return PlateLoad(emptyList(), barKg, abs(targetKg - barKg) < 0.01)
        var left = (targetKg - barKg) / 2
        val out = mutableListOf<Double>()
        for (p in plates.sortedDescending()) {
            val n = floor((left + 1e-6) / p).toInt()
            repeat(n) { out += p }
            left -= n * p
        }
        val loaded = barKg + out.sum() * 2
        return PlateLoad(out, loaded, abs(loaded - targetKg) < 0.01)
    }

    /** "20 + 10 + 2.5" style text for one side. */
    fun text(load: PlateLoad): String =
        if (load.perSide.isEmpty()) "Just the bar" else load.perSide.joinToString(" + ") { formatKg(it) }

    /** Only exercises done with a barbell need the plate maths. */
    fun usesBar(exercise: Exercise?): Boolean = exercise?.equipment?.contains("barbell", ignoreCase = true) == true
}

/** Personal records, checked live as you tick sets. */
object Records {
    private fun logs(exerciseId: String, sessions: List<Session>, timed: Boolean) =
        sessions.flatMap { s -> s.exercises.filter { it.exerciseId == exerciseId && it.timed == timed } }

    /** Best estimated one-rep max ever logged for [exerciseId], ignoring drop sets. */
    fun bestE1rm(exerciseId: String, sessions: List<Session>): Double? =
        logs(exerciseId, sessions, false).flatMap { e -> e.sets.filter { !it.drop } }
            .maxOfOrNull { Progress.oneRepMax(it.weightKg, it.reps) }

    /** Heaviest weight ever lifted for [exerciseId]. */
    fun heaviest(exerciseId: String, sessions: List<Session>): Double? =
        logs(exerciseId, sessions, false).flatMap { it.sets }.maxOfOrNull { it.weightKg }

    /** Longest hold for a timed exercise, in seconds. */
    fun longestHold(exerciseId: String, sessions: List<Session>): Int? =
        logs(exerciseId, sessions, true).flatMap { it.sets }.maxOfOrNull { it.reps }

    /**
     * A short badge if this ticked set beats everything before it, or null.
     * Only counts once you have some history, so your first ever session isn't all "PRs".
     */
    fun badge(exerciseId: String, set: DraftSet, sessions: List<Session>, timed: Boolean): String? {
        if (!set.done || set.drop) return null
        val reps = set.reps.toIntOrNull() ?: return null
        if (reps <= 0) return null
        if (timed) {
            val best = longestHold(exerciseId, sessions) ?: return null
            return if (reps > best) "PR! Longest hold" else null
        }
        val w = set.weight.toDoubleOrNull() ?: return null
        if (w <= 0) return null
        val e1 = bestE1rm(exerciseId, sessions) ?: return null
        val heavy = heaviest(exerciseId, sessions)
        return when {
            heavy != null && w > heavy + 0.01 -> "PR! Heaviest ever"
            Progress.oneRepMax(w, reps) > e1 + 0.01 -> "PR! Best estimated max"
            else -> null
        }
    }
}

/** Drop sets, supersets and reordering. */
object SetTricks {
    /** A drop set straight after [after], at about 80% of the weight, rounded to 2.5 kg. */
    fun dropSet(after: DraftSet): DraftSet {
        val w = after.weight.toDoubleOrNull()
        val lighter = w?.let { Math.round(it * 0.8 / 2.5) * 2.5 }
        return DraftSet(weight = lighter?.let(::formatKg) ?: "", reps = after.reps, drop = true)
    }

    /** Links exercise [i] with the next one as a superset, or unlinks them if already linked. */
    fun toggleSuperset(list: List<DraftExercise>, i: Int): List<DraftExercise> {
        if (i !in 0 until list.size - 1) return list
        val a = list[i]
        val b = list[i + 1]
        if (a.group != null && a.group == b.group) {
            return tidy(list.mapIndexed { j, e -> if (j == i + 1) e.copy(group = -1 - j) else e })
        }
        val g = a.group ?: b.group ?: ((list.mapNotNull { it.group }.maxOrNull() ?: 0) + 1)
        return tidy(list.mapIndexed { j, e -> if (j == i || j == i + 1) e.copy(group = g) else e })
    }

    /** Moves exercise [i] up (by = -1) or down (by = +1). Superset links that split up are dropped. */
    fun move(list: List<DraftExercise>, i: Int, by: Int): List<DraftExercise> {
        val j = i + by
        if (i !in list.indices || j !in list.indices) return list
        val out = list.toMutableList()
        out[i] = list[j]
        out[j] = list[i]
        return tidy(out)
    }

    /** A group only counts while its exercises sit next to each other. */
    fun tidy(list: List<DraftExercise>): List<DraftExercise> = list.mapIndexed { k, e ->
        val g = e.group
        if (g != null && g > 0 && (list.getOrNull(k - 1)?.group == g || list.getOrNull(k + 1)?.group == g)) e else e.copy(group = null)
    }

    /** "A1", "A2"… labels for supersets, or null if the exercise isn't in one. */
    fun label(list: List<DraftExercise>, i: Int): String? {
        val g = list.getOrNull(i)?.group ?: return null
        val groups = list.mapNotNull { it.group }.distinct()
        val letter = 'A' + groups.indexOf(g)
        val pos = list.take(i + 1).count { it.group == g }
        return "$letter$pos"
    }
}
