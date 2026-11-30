package com.doolan.train.health

import com.doolan.train.training.BodyWeight
import com.doolan.train.training.Measurement
import com.doolan.train.training.Measurements
import com.doolan.train.training.RunLog
import com.doolan.train.training.RunPlanner
import com.doolan.train.training.RunProgram
import com.doolan.train.training.RunType
import com.doolan.train.training.WeightLog
import java.time.LocalDate
import kotlin.math.abs

/** A run read from Health Connect (from Garmin or any other app). */
data class WatchRun(
    val id: String,
    val date: LocalDate,
    val durationSec: Int,
    val km: Double,
    val climbM: Int?,
    val avgHr: Int?,
    val maxHr: Int?,
    val source: String,
)

/** Today's recovery numbers from the watch. Any can be missing. */
data class WatchDay(
    val sleepMin: Int?,
    val restingHr: Int?,
    /** Average resting heart rate over the last 30 days, to compare against. */
    val restingBaseline: Int?,
    val stepsToday: Long?,
    val stepsAvg7: Long?,
)

/** Plain-English verdict on whether to push or go easier today. */
data class Readiness(val good: Boolean, val text: String)

object WatchImport {
    const val GARMIN_PACKAGE = "com.garmin.android.apps.connectmobile"

    fun sourceName(packageName: String): String = when (packageName) {
        GARMIN_PACKAGE -> "Garmin"
        "com.google.android.apps.fitness" -> "Google Fit"
        "com.strava" -> "Strava"
        "com.sec.android.app.shealth" -> "Samsung Health"
        else -> packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    /**
     * Turns watch runs into run log entries, skipping any already imported and any you also
     * recorded in the app (same day, distance within 5%). If you have a running plan, each run
     * ticks off the closest-matching planned run that week that isn't done yet.
     */
    fun newRunLogs(watch: List<WatchRun>, existing: List<RunLog>, plan: RunProgram?): List<RunLog> {
        val logs = existing.toMutableList()
        val added = mutableListOf<RunLog>()
        watch.sortedBy { it.date }.forEach { w ->
            if (w.km < 0.5) return@forEach
            if (logs.any { it.externalId == w.id }) return@forEach
            val dup = logs.any {
                it.date == w.date.toString() && it.externalId == null &&
                    abs(it.distanceKm - w.km) <= maxOf(0.2, w.km * 0.05)
            }
            if (dup) return@forEach
            val match = plan?.let { matchPlanned(it, w, logs) }
            val plannedKm = if (plan != null && match != null) {
                plan.weeks.first { wk -> wk.week == match.first }.runs[match.second].distanceKm
            } else {
                w.km
            }
            val log = RunLog(
                date = w.date.toString(),
                week = match?.first ?: 0,
                runIndex = match?.second ?: -1,
                type = match?.third ?: RunType.EASY,
                plannedKm = plannedKm,
                distanceKm = Math.round(w.km * 100) / 100.0,
                durationSec = w.durationSec,
                climbM = w.climbM,
                externalId = w.id,
                source = w.source,
                avgHr = w.avgHr,
                maxHr = w.maxHr,
            )
            logs += log
            added += log
        }
        return added
    }

    /** (week, run index, type) of the planned run this watch run most likely was. */
    private fun matchPlanned(plan: RunProgram, w: WatchRun, logs: List<RunLog>): Triple<Int, Int, RunType>? {
        if (w.date.isBefore(LocalDate.parse(plan.startDate))) return null
        val weekNo = RunPlanner.weekNumber(plan, w.date)
        val week = plan.weeks.firstOrNull { it.week == weekNo } ?: return null
        val open = week.runs.withIndex().filter { (i, _) -> logs.none { it.week == weekNo && it.runIndex == i } }
        val best = open.minByOrNull { abs(it.value.distanceKm - w.km) } ?: return null
        // Only tick it off if the distance is roughly right (within 40%).
        if (abs(best.value.distanceKm - w.km) > best.value.distanceKm * 0.4) return null
        return Triple(weekNo, best.index, best.value.type)
    }

    /** Adds watch/scale weigh-ins for days you haven't logged yourself. */
    fun mergeWeights(existing: List<WeightLog>, watch: Map<LocalDate, Double>): List<WeightLog> {
        var list = existing
        watch.forEach { (d, kg) ->
            if (list.none { it.date == d.toString() }) list = BodyWeight.upsert(list, d, BodyWeight.oneDecimal(kg))
        }
        return list
    }

    /** Adds body fat % readings from a smart scale. */
    fun mergeBodyFat(existing: List<Measurement>, watch: Map<LocalDate, Double>): List<Measurement> {
        var list = existing
        watch.forEach { (d, pct) ->
            if (list.none { it.date == d.toString() && it.bodyFatPct != null }) {
                list = Measurements.upsert(list, Measurement(d.toString(), bodyFatPct = Math.round(pct * 10) / 10.0))
            }
        }
        return list
    }

    /** Simple readiness check from sleep and resting heart rate. */
    fun readiness(day: WatchDay): Readiness? {
        val reasons = mutableListOf<String>()
        day.sleepMin?.let { if (it < 6 * 60) reasons += "only ${it / 60}h ${it % 60}m sleep" }
        if (day.restingHr != null && day.restingBaseline != null && day.restingHr >= day.restingBaseline + 5) {
            reasons += "resting heart rate ${day.restingHr} (usually about ${day.restingBaseline})"
        }
        if (day.sleepMin == null && day.restingHr == null) return null
        return if (reasons.isEmpty()) {
            Readiness(true, "Recovered. Train as planned.")
        } else {
            Readiness(
                false,
                "Take it a bit easier today: " + reasons.joinToString(" and ") +
                    ". Keep the weights but stop 1–2 reps earlier, or swap a hard run for an easy one.",
            )
        }
    }
}
