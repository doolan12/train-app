package com.doolan.train.training

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Builds 8-week running plans with 3 runs a week. Rules:
 *  - No week is more than 10% above the biggest week before it.
 *  - Week 4 is a lighter recovery week.
 *  - Week 8: a lighter test week with a time trial (5K/10K), or an easy week (general fitness).
 *  - Each week: one easy run, one quality run, one long run.
 */
object RunPlanner {
    const val WEEKS = 8
    const val MAX_WEEKLY_RISE = 1.10
    const val MIN_RUN_KM = 1.5

    fun startKm(target: RunTarget): Double = when (target) {
        RunTarget.FIVE_K -> 6.0
        RunTarget.TEN_K -> 10.0
        RunTarget.GENERAL -> 6.0
    }

    fun capKm(target: RunTarget): Double = when (target) {
        RunTarget.FIVE_K -> 25.0
        RunTarget.TEN_K -> 40.0
        RunTarget.GENERAL -> 20.0
    }

    /** Rounds down to the nearest half kilometre. */
    fun floorHalf(x: Double): Double = floor(x * 2) / 2

    fun generate(target: RunTarget, currentWeeklyKm: Double, startDate: LocalDate): RunProgram {
        val beginner = currentWeeklyKm < 5.0
        val weeks = mutableListOf<RunWeek>()
        var biggest = 0.0
        for (w in 1..WEEKS) {
            val race = target.raceKm
            val runs = when {
                w == 1 -> buildWeek(target, w, floorHalf(min(max(currentWeeklyKm, startKm(target)), capKm(target))), beginner)
                w == 4 -> recoveryWeek(floorHalf(biggest * 0.8))
                w == WEEKS && race != null -> testWeek(target, race, biggest)
                w == WEEKS -> recoveryWeek(floorHalf(biggest * 0.8))
                else -> buildWeek(target, w, floorHalf(min(biggest * MAX_WEEKLY_RISE, capKm(target))), beginner)
            }
            val total = runs.sumOf { it.distanceKm }
            weeks += RunWeek(w, total, note(target, w), runs)
            biggest = max(biggest, total)
        }
        return RunProgram(target, currentWeeklyKm, startDate.toString(), weeks)
    }

    fun weekNumber(program: RunProgram, today: LocalDate): Int {
        val days = ChronoUnit.DAYS.between(LocalDate.parse(program.startDate), today).coerceAtLeast(0)
        return (days / 7).toInt() + 1
    }

    private fun split(total: Double): Triple<Double, Double, Double> {
        val easy = max(MIN_RUN_KM, floorHalf(total * 0.3))
        val quality = max(MIN_RUN_KM, floorHalf(total * 0.3))
        val long = max(MIN_RUN_KM, floorHalf(total - easy - quality))
        return Triple(easy, quality, long)
    }

    private fun qualityType(target: RunTarget, week: Int): RunType = when (target) {
        RunTarget.FIVE_K -> if (week % 2 == 1) RunType.INTERVALS else RunType.TEMPO
        RunTarget.TEN_K -> if (week % 2 == 1) RunType.TEMPO else RunType.INTERVALS
        RunTarget.GENERAL -> RunType.STEADY
    }

    private fun buildWeek(target: RunTarget, week: Int, total: Double, beginner: Boolean): List<PlannedRun> {
        val (easy, quality, long) = split(total)
        val qType = qualityType(target, week)
        return listOf(
            PlannedRun(RunType.EASY, easy, easyText(runWalk = beginner && week <= 3)),
            PlannedRun(qType, quality, qualityText(target, qType, week)),
            PlannedRun(RunType.LONG, long, LONG_TEXT),
        )
    }

    private fun recoveryWeek(total: Double): List<PlannedRun> {
        val (a, b, c) = split(total)
        return listOf(
            PlannedRun(RunType.RECOVERY, a, RECOVERY_TEXT),
            PlannedRun(RunType.RECOVERY, b, RECOVERY_TEXT),
            PlannedRun(RunType.LONG, c, LONG_TEXT),
        )
    }

    private fun testWeek(target: RunTarget, raceKm: Double, biggest: Double): List<PlannedRun> {
        val easy = max(MIN_RUN_KM, floorHalf((biggest * 0.8 - raceKm) / 2))
        return listOf(
            PlannedRun(RunType.EASY, easy, easyText(runWalk = false)),
            PlannedRun(RunType.EASY, easy, "Easy pace, finishing with 4 × 20 seconds of quick, relaxed strides."),
            PlannedRun(
                RunType.TIME_TRIAL,
                raceKm,
                "Test day: warm up with 10 minutes of easy jogging (not counted), then run ${target.label} " +
                    "as fast as you can hold evenly. Log your time to see how far you've come.",
            ),
        )
    }

    private fun note(target: RunTarget, week: Int): String = when {
        week == 1 -> "Week 1: settle in at an easy, comfortable effort."
        week == 4 -> "Recovery week: less distance so your body adapts and you come back stronger."
        week == WEEKS && target.raceKm != null -> "Test week: lighter running, then your ${target.label} time trial."
        week == WEEKS -> "Easy week to finish the block."
        else -> "Build week: no more than 10% above your biggest week so far."
    }

    private fun easyText(runWalk: Boolean): String =
        if (runWalk) {
            "Easy pace. Run/walk is fine: run 2 minutes, walk 1 minute, repeat."
        } else {
            "Easy pace: you should be able to talk in full sentences."
        }

    private fun qualityText(target: RunTarget, type: RunType, week: Int): String = when (type) {
        RunType.INTERVALS -> if (target == RunTarget.TEN_K) {
            val reps = 3 + (week - 1) / 3
            "Warm up 10 minutes easy. Then $reps × 1 km at 10K race effort, with 2 minutes of slow jogging " +
                "between. Cool down easy. The distance includes warm-up and cool-down."
        } else {
            val reps = 4 + (week - 1) / 2
            "Warm up 10 minutes easy. Then $reps × 400 m hard (5K race pace or a little faster), with 90 seconds " +
                "of walking or slow jogging between. Cool down easy. The distance includes warm-up and cool-down."
        }
        RunType.TEMPO -> {
            val minutes = min(10 + 2 * week, 25)
            "Warm up 10 minutes easy. Then $minutes minutes at comfortably hard pace: you can say a few words, " +
                "not full sentences. Cool down easy."
        }
        else -> "A little quicker than easy but still controlled. Finish feeling like you could do more."
    }

    private const val LONG_TEXT =
        "Your longest run of the week, at easy pace. Slow down or take walk breaks if you need to."

    private const val RECOVERY_TEXT = "Recovery week: keep this very easy."
}
