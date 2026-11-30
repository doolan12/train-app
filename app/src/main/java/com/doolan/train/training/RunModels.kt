package com.doolan.train.training

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class RunTarget(val label: String, val raceKm: Double?) {
    FIVE_K("5K", 5.0),
    TEN_K("10K", 10.0),
    HALF("Half marathon", 21.1),
    MARATHON("Marathon", 42.2),
    GENERAL("General fitness", null),
}

enum class RunType(val label: String) {
    EASY("Easy run"),
    INTERVALS("Intervals"),
    TEMPO("Tempo run"),
    STEADY("Steady run"),
    LONG("Long run"),
    RECOVERY("Recovery run"),
    TIME_TRIAL("Time trial"),
    HILLS("Hill repeats"),
    RACE("Race day"),
}

@Serializable
data class PlannedRun(
    val type: RunType,
    val distanceKm: Double,
    val description: String,
    /** Roughly how much of the run is hard running, for the 80/20 easy share. */
    val hardKm: Double = 0.0,
)

@Serializable
data class RunWeek(val week: Int, val totalKm: Double, val note: String, val runs: List<PlannedRun>)

@Serializable
data class RunProgram(
    val target: RunTarget,
    val startWeeklyKm: Double,
    /** ISO date, e.g. 2026-11-29 */
    val startDate: String,
    val weeks: List<RunWeek>,
    val runsPerWeek: Int = 3,
    /** A recent race or time trial, used to set paces. */
    val fitnessKm: Double? = null,
    val fitnessSec: Int? = null,
    /** ISO date of the race the plan counts down to, if any. */
    val raceDate: String? = null,
)

@Serializable
data class RunLog(
    /** ISO date, e.g. 2026-11-29 */
    val date: String,
    val week: Int,
    val runIndex: Int,
    val type: RunType,
    val plannedKm: Double,
    val distanceKm: Double,
    val durationSec: Int,
    /** The GPS recording of this run, if it was recorded in the app. */
    val trackId: String? = null,
    /** Metres climbed (recorded runs). */
    val climbM: Int? = null,
    /** Set when the run came from a watch via Health Connect, so it isn't imported twice. */
    val externalId: String? = null,
    /** Where it came from, e.g. "Garmin". */
    val source: String? = null,
    val avgHr: Int? = null,
    val maxHr: Int? = null,
)

/** 5.0 -> "5", 3.25 -> "3.3" (one decimal place) */
fun formatKm(km: Double): String {
    val r = (km * 10).roundToLong() / 10.0
    return if (r % 1.0 == 0.0) r.toLong().toString() else r.toString()
}

/** 1215 -> "20:15", 3725 -> "1:02:05" */
fun formatDuration(totalSec: Int): String {
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Minutes and seconds per km, e.g. "6:20 /km". */
fun formatPace(distanceKm: Double, durationSec: Int): String {
    if (distanceKm <= 0.0 || durationSec <= 0) return ""
    val perKm = (durationSec / distanceKm).roundToInt()
    return "%d:%02d /km".format(perKm / 60, perKm % 60)
}

/** " · avg HR 152 · Garmin" for runs from a watch, or "". */
fun RunLog.watchText(): String =
    listOfNotNull(avgHr?.let { "avg HR $it" }, source).joinToString(" · ").let { if (it.isEmpty()) "" else " · $it" }
