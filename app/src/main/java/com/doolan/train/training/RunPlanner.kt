package com.doolan.train.training

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Builds 8-week running plans with 3 runs a week (or 2 when there isn't room for the easy run). Rules:
 *  - No week is more than 10% above the biggest week before it.
 *  - Week 4 is a lighter recovery week.
 *  - Week 8: 5K/10K get a lighter test week with a time trial; the rest get an easy week.
 *  - Half marathon and marathon build over several 8-week blocks, with a cap on the long run.
 */
object RunPlanner {
    const val WEEKS = 8
    const val MAX_WEEKLY_RISE = 1.10
    const val MIN_RUN_KM = 1.5

    fun startKm(target: RunTarget): Double = when (target) {
        RunTarget.FIVE_K -> 6.0
        RunTarget.TEN_K -> 10.0
        RunTarget.HALF -> 15.0
        RunTarget.MARATHON -> 20.0
        RunTarget.GENERAL -> 6.0
    }

    /** Longest single run the plan will ask for. */
    fun longRunCapKm(target: RunTarget): Double = when (target) {
        RunTarget.FIVE_K -> 12.0
        RunTarget.TEN_K -> 18.0
        RunTarget.HALF -> 21.0
        RunTarget.MARATHON -> 32.0
        RunTarget.GENERAL -> 12.0
    }

    /** Long run at which the app says you're close to race-ready (long targets only). */
    fun readyLongRunKm(target: RunTarget): Double? = when (target) {
        RunTarget.HALF -> 18.0
        RunTarget.MARATHON -> 30.0
        else -> null
    }

    fun capKm(target: RunTarget, runsPerWeek: Int = 3): Double {
        val base = when (target) {
            RunTarget.FIVE_K -> 25.0
            RunTarget.TEN_K -> 40.0
            RunTarget.HALF -> 50.0
            RunTarget.MARATHON -> 70.0
            RunTarget.GENERAL -> 20.0
        }
        return if (runsPerWeek >= 3) base else min(base, floorHalf(longRunCapKm(target) * 1.6))
    }

    fun isLongTarget(target: RunTarget): Boolean = target == RunTarget.HALF || target == RunTarget.MARATHON

    /** Rounds down to the nearest half kilometre. */
    fun floorHalf(x: Double): Double = floor(x * 2) / 2

    fun generate(
        target: RunTarget,
        currentWeeklyKm: Double,
        startDate: LocalDate,
        runsPerWeek: Int = 3,
    ): RunProgram {
        val runs = runsPerWeek.coerceIn(2, 3)
        val beginner = currentWeeklyKm < 5.0
        val cap = capKm(target, runs)
        val race = target.raceKm
        val weeks = mutableListOf<RunWeek>()
        var biggest = 0.0
        for (w in 1..WEEKS) {
            val planned = when {
                w == 1 -> buildWeek(target, w, floorHalf(min(max(currentWeeklyKm, startKm(target)), cap)), beginner, runs)
                w == 4 -> recoveryWeek(target, floorHalf(biggest * 0.8), runs)
                w == WEEKS && race != null && !isLongTarget(target) -> testWeek(target, race, biggest, runs)
                w == WEEKS -> recoveryWeek(target, floorHalf(biggest * 0.8), runs)
                else -> buildWeek(target, w, floorHalf(min(biggest * MAX_WEEKLY_RISE, cap)), beginner, runs)
            }
            val total = planned.sumOf { it.distanceKm }
            weeks += RunWeek(w, total, note(target, w), planned)
            biggest = max(biggest, total)
        }
        return RunProgram(target, currentWeeklyKm, startDate.toString(), weeks, runs)
    }

    fun weekNumber(program: RunProgram, today: LocalDate): Int {
        val days = ChronoUnit.DAYS.between(LocalDate.parse(program.startDate), today).coerceAtLeast(0)
        return (days / 7).toInt() + 1
    }

    /** Distances for the week's runs, in order. Never adds up to more than [total]. */
    private fun split(total: Double, target: RunTarget, runs: Int): List<Double> {
        val longCap = longRunCapKm(target)
        return if (runs >= 3) {
            val share = if (isLongTarget(target)) 0.25 else 0.3
            var easy = max(MIN_RUN_KM, floorHalf(total * share))
            val quality = max(MIN_RUN_KM, floorHalf(total * share))
            var long = max(MIN_RUN_KM, floorHalf(total - easy - quality))
            if (long > longCap) {
                easy += floorHalf(long - longCap)
                long = longCap
            }
            listOf(easy, quality, long)
        } else {
            var quality = max(MIN_RUN_KM, floorHalf(total * 0.4))
            var long = max(MIN_RUN_KM, floorHalf(total - quality))
            if (long > longCap) {
                quality += floorHalf(long - longCap)
                long = longCap
            }
            listOf(quality, long)
        }
    }

    private fun qualityType(target: RunTarget, week: Int): RunType = when (target) {
        RunTarget.FIVE_K -> if (week % 2 == 1) RunType.INTERVALS else RunType.TEMPO
        RunTarget.TEN_K, RunTarget.HALF -> if (week % 2 == 1) RunType.TEMPO else RunType.INTERVALS
        RunTarget.MARATHON -> if (week % 2 == 1) RunType.TEMPO else RunType.STEADY
        RunTarget.GENERAL -> RunType.STEADY
    }

    private fun buildWeek(target: RunTarget, week: Int, total: Double, beginner: Boolean, runs: Int): List<PlannedRun> {
        val km = split(total, target, runs)
        val qType = qualityType(target, week)
        val quality = PlannedRun(qType, km[km.size - 2], qualityText(target, qType, week))
        val long = PlannedRun(RunType.LONG, km.last(), longText(target))
        return if (runs >= 3) {
            listOf(PlannedRun(RunType.EASY, km[0], easyText(runWalk = beginner && week <= 3)), quality, long)
        } else {
            listOf(quality, long)
        }
    }

    private fun recoveryWeek(target: RunTarget, total: Double, runs: Int): List<PlannedRun> {
        val km = split(total, target, runs)
        return km.dropLast(1).map { PlannedRun(RunType.RECOVERY, it, RECOVERY_TEXT) } +
            PlannedRun(RunType.LONG, km.last(), longText(target))
    }

    private fun testWeek(target: RunTarget, raceKm: Double, biggest: Double, runs: Int): List<PlannedRun> {
        val strides = "Easy pace, finishing with 4 × 20 seconds of quick, relaxed strides."
        val trial = PlannedRun(
            RunType.TIME_TRIAL,
            raceKm,
            "Test day: warm up with 10 minutes of easy jogging (not counted), then run ${target.label} " +
                "as fast as you can hold evenly. Log your time to see how far you've come.",
        )
        return if (runs >= 3) {
            val easy = max(MIN_RUN_KM, floorHalf((biggest * 0.8 - raceKm) / 2))
            listOf(PlannedRun(RunType.EASY, easy, easyText(runWalk = false)), PlannedRun(RunType.EASY, easy, strides), trial)
        } else {
            val easy = max(MIN_RUN_KM, floorHalf(biggest * 0.8 - raceKm))
            listOf(PlannedRun(RunType.EASY, easy, strides), trial)
        }
    }

    private fun note(target: RunTarget, week: Int): String {
        val ready = readyLongRunKm(target)
        return when {
            week == 1 -> "Week 1: settle in at an easy, comfortable effort."
            week == 4 -> "Recovery week: less distance so your body adapts and you come back stronger."
            week == WEEKS && ready != null ->
                "Easy week to finish the block. Your long run keeps building over the next blocks; " +
                    "you're close to ${target.label.lowercase()}-ready when it reaches about ${formatKm(ready)} km."
            week == WEEKS && target.raceKm != null -> "Test week: lighter running, then your ${target.label} time trial."
            week == WEEKS -> "Easy week to finish the block."
            else -> "Build week: no more than 10% above your biggest week so far."
        }
    }

    private fun easyText(runWalk: Boolean): String =
        if (runWalk) {
            "Easy pace. Run/walk is fine: run 2 minutes, walk 1 minute, repeat."
        } else {
            "Easy pace: you should be able to talk in full sentences."
        }

    private fun longText(target: RunTarget): String =
        if (isLongTarget(target)) {
            "Your long run. Go slow and steady, and practise drinking (and eating on runs over 90 minutes)."
        } else {
            "Your longest run of the week, at easy pace. Slow down or take walk breaks if you need to."
        }

    private fun qualityText(target: RunTarget, type: RunType, week: Int): String = when (type) {
        RunType.INTERVALS -> if (target == RunTarget.FIVE_K) {
            val reps = 4 + (week - 1) / 2
            "Warm up 10 minutes easy. Then $reps × 400 m hard (5K race pace or a little faster), with 90 seconds " +
                "of walking or slow jogging between. Cool down easy. The distance includes warm-up and cool-down."
        } else {
            val reps = 3 + (week - 1) / 3
            val effort = if (target == RunTarget.HALF) "half-marathon" else "10K"
            "Warm up 10 minutes easy. Then $reps × 1 km at $effort race effort, with 2 minutes of slow jogging " +
                "between. Cool down easy. The distance includes warm-up and cool-down."
        }
        RunType.TEMPO -> {
            val minutes = min(10 + 2 * week, 25)
            "Warm up 10 minutes easy. Then $minutes minutes at comfortably hard pace: you can say a few words, " +
                "not full sentences. Cool down easy."
        }
        else -> if (target == RunTarget.MARATHON) {
            "Marathon-pace run: 10 minutes easy, then the middle of the run at the pace you'd hope to hold " +
                "for a marathon, then easy to finish."
        } else {
            "A little quicker than easy but still controlled. Finish feeling like you could do more."
        }
    }

    private const val RECOVERY_TEXT = "Recovery week: keep this very easy."
}
