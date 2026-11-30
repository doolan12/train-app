package com.doolan.train.training

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Builds running plans the way a running coach would. No AI.
 *  - Mostly easy running (about 80%), with one quality session a week that rotates between
 *    tempo, intervals and hills, and strides on easy runs to keep your legs quick.
 *  - No week more than 10% above the biggest week before it, and every 4th week lighter.
 *  - Without a race date: 8-week blocks. 5K/10K finish with a time trial; longer targets build over several blocks.
 *  - With a race date: builds until the taper, then eases off (1 week for 5K/10K, 2 for a half, 3 for a marathon)
 *    and finishes with race day.
 */
object RunPlanner {
    const val WEEKS = 8
    const val MAX_WEEKLY_RISE = 1.10
    const val MIN_RUN_KM = 1.5
    const val MAX_WEEKS = 24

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

    /** Share of each taper week's distance compared with the biggest week; the last one is race week. */
    fun taperFractions(target: RunTarget): List<Double> = when (target) {
        RunTarget.FIVE_K, RunTarget.TEN_K -> listOf(0.6)
        RunTarget.HALF -> listOf(0.75, 0.55)
        RunTarget.MARATHON -> listOf(0.8, 0.65, 0.45)
        RunTarget.GENERAL -> emptyList()
    }

    /** Weeks from [start] to [raceDate], counting race week as the last one. */
    fun weeksToRace(start: LocalDate, raceDate: LocalDate): Int =
        (ChronoUnit.DAYS.between(start, raceDate).coerceAtLeast(0) / 7).toInt() + 1

    fun generate(
        target: RunTarget,
        currentWeeklyKm: Double,
        startDate: LocalDate,
        runsPerWeek: Int = 3,
        raceDate: LocalDate? = null,
        fitnessKm: Double? = null,
        fitnessSec: Int? = null,
    ): RunProgram {
        val runs = runsPerWeek.coerceIn(2, 3)
        val beginner = currentWeeklyKm < 5.0
        val cap = capKm(target, runs)
        val race = target.raceKm
        val racing = raceDate != null && race != null
        val total = if (racing) weeksToRace(startDate, raceDate!!).coerceIn(2, MAX_WEEKS) else WEEKS
        val taper = if (racing) taperFractions(target).takeLast(min(taperFractions(target).size, total - 1)) else emptyList()
        val buildWeeks = total - taper.size

        val weeks = mutableListOf<RunWeek>()
        var biggest = 0.0
        for (w in 1..total) {
            val taperIndex = w - buildWeeks - 1
            val planned: List<PlannedRun>
            val note: String
            when {
                w == 1 && buildWeeks >= 1 -> {
                    planned = buildWeek(target, w, floorHalf(min(max(currentWeeklyKm, startKm(target)), cap)), beginner, runs)
                    note = note(target, w, racing)
                }
                racing && taperIndex == taper.size - 1 -> {
                    planned = raceWeek(target, race!!, floorHalf(max(biggest, startKm(target)) * taper.last()), runs)
                    note = "Race week! Short, easy runs to stay loose, with a few strides. Trust your training: " +
                        "the hard work is done, and resting now is what makes you fast on the day."
                }
                racing && taperIndex >= 0 -> {
                    planned = buildWeek(target, w, floorHalf(biggest * taper[taperIndex]), false, runs, taper = true)
                    note = "Taper week: less distance so you arrive at race day fresh, but keep a little speed " +
                        "so your legs stay sharp."
                }
                (w % 4 == 0 && w != buildWeeks) || (!racing && w == WEEKS && (race == null || isLongTarget(target))) -> {
                    planned = recoveryWeek(target, floorHalf(biggest * 0.8), runs)
                    note = note(target, w, racing, recovery = true)
                }
                !racing && w == WEEKS && race != null -> {
                    planned = testWeek(target, race, biggest, runs)
                    note = note(target, w, racing)
                }
                else -> {
                    planned = buildWeek(target, w, floorHalf(min(biggest * MAX_WEEKLY_RISE, cap)), beginner, runs)
                    note = note(target, w, racing)
                }
            }
            val km = planned.sumOf { it.distanceKm }
            weeks += RunWeek(w, km, note, planned)
            if (taperIndex < 0) biggest = max(biggest, km)
        }
        return RunProgram(
            target = target,
            startWeeklyKm = currentWeeklyKm,
            startDate = startDate.toString(),
            weeks = weeks,
            runsPerWeek = runs,
            fitnessKm = fitnessKm,
            fitnessSec = fitnessSec,
            raceDate = if (racing) raceDate.toString() else null,
        )
    }

    fun weekNumber(program: RunProgram, today: LocalDate): Int {
        val days = ChronoUnit.DAYS.between(LocalDate.parse(program.startDate), today).coerceAtLeast(0)
        return (days / 7).toInt() + 1
    }

    /** Share of the week's distance at easy effort (aim: about 80%). */
    fun easyShare(week: RunWeek): Double =
        if (week.totalKm <= 0) 1.0 else (1 - week.runs.sumOf { it.hardKm } / week.totalKm).coerceIn(0.0, 1.0)

    /** The biggest long run before race day, with a warning if it's short of what the race needs. */
    fun readinessWarning(plan: RunProgram): String? {
        val ready = readyLongRunKm(plan.target) ?: return null
        if (plan.raceDate == null) return null
        val longest = plan.weeks.flatMap { it.runs }.filter { it.type == RunType.LONG }.maxOfOrNull { it.distanceKm } ?: 0.0
        return if (longest + 1e-9 < ready) {
            "Your long run only reaches ${formatKm(longest)} km before race day. Coaches like it to reach about " +
                "${formatKm(ready)} km for a ${plan.target.label.lowercase()}, so think about a later race or run it " +
                "as a steady effort, not flat out."
        } else {
            null
        }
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

    /** The week's one quality session, rotating so each kind of fitness gets worked. */
    fun qualityType(target: RunTarget, week: Int): RunType {
        val rotation = when (target) {
            RunTarget.FIVE_K -> listOf(RunType.INTERVALS, RunType.TEMPO, RunType.HILLS)
            RunTarget.TEN_K, RunTarget.HALF -> listOf(RunType.TEMPO, RunType.INTERVALS, RunType.HILLS)
            RunTarget.MARATHON -> listOf(RunType.TEMPO, RunType.STEADY, RunType.HILLS)
            RunTarget.GENERAL -> listOf(RunType.STEADY, RunType.HILLS)
        }
        return rotation[(week - 1) % rotation.size]
    }

    private fun buildWeek(
        target: RunTarget,
        week: Int,
        total: Double,
        beginner: Boolean,
        runs: Int,
        taper: Boolean = false,
    ): List<PlannedRun> {
        val km = split(total, target, runs)
        // In taper weeks, keep the speed but swap hills for tempo (less tiring).
        val qType = qualityType(target, week).let { if (taper && it == RunType.HILLS) RunType.TEMPO else it }
        val quality = qualityRun(target, qType, week, km[km.size - 2], taper)
        val long = PlannedRun(RunType.LONG, km.last(), longText(target))
        return if (runs >= 3) {
            val runWalk = beginner && week <= 3
            listOf(PlannedRun(RunType.EASY, km[0], easyText(runWalk, strides = !runWalk)), quality, long)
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
        val trial = PlannedRun(
            RunType.TIME_TRIAL,
            raceKm,
            "Test day: warm up with 10 minutes of easy jogging (not counted), then run ${target.label} " +
                "as fast as you can hold evenly. Log your time: the app uses it to update your paces.",
            hardKm = raceKm,
        )
        return if (runs >= 3) {
            val easy = max(MIN_RUN_KM, floorHalf((biggest * 0.8 - raceKm) / 2))
            listOf(
                PlannedRun(RunType.EASY, easy, easyText(runWalk = false, strides = false)),
                PlannedRun(RunType.EASY, easy, STRIDES_TEXT),
                trial,
            )
        } else {
            val easy = max(MIN_RUN_KM, floorHalf(biggest * 0.8 - raceKm))
            listOf(PlannedRun(RunType.EASY, easy, STRIDES_TEXT), trial)
        }
    }

    private fun raceWeek(target: RunTarget, raceKm: Double, total: Double, runs: Int): List<PlannedRun> {
        val raceRun = PlannedRun(
            RunType.RACE,
            raceKm,
            "Race day! Warm up with 10 minutes of easy jogging and a few strides (not counted). Start a little " +
                "slower than goal pace for the first km, settle in, then push in the last third. Log your time " +
                "afterwards and the app updates your paces.",
            hardKm = raceKm,
        )
        val left = max(0.0, total - raceKm)
        return if (runs >= 3) {
            val easy = max(MIN_RUN_KM, min(5.0, floorHalf(left / 2)))
            listOf(
                PlannedRun(RunType.EASY, easy, "Easy, short and relaxed. Nothing hard this week."),
                PlannedRun(RunType.EASY, easy, "2 to 3 days before the race: easy, with 4 × 20 seconds of strides. $STRIDES_WHY"),
                raceRun,
            )
        } else {
            val easy = max(MIN_RUN_KM, min(5.0, floorHalf(left)))
            listOf(PlannedRun(RunType.EASY, easy, STRIDES_TEXT), raceRun)
        }
    }

    private fun note(target: RunTarget, week: Int, racing: Boolean, recovery: Boolean = false): String {
        val ready = readyLongRunKm(target)
        return when {
            week == 1 -> "Week 1: settle in at an easy, comfortable effort. About 80% of your running is easy on " +
                "purpose: it builds your engine with little injury risk, so the hard sessions count."
            recovery && (racing || week != WEEKS) ->
                "Recovery week: less distance so your body adapts and you come back stronger."
            !racing && week == WEEKS && ready != null ->
                "Easy week to finish the block. Your long run keeps building over the next blocks; " +
                    "you're close to ${target.label.lowercase()}-ready when it reaches about ${formatKm(ready)} km."
            !racing && week == WEEKS && target.raceKm != null -> "Test week: lighter running, then your ${target.label} time trial."
            !racing && week == WEEKS -> "Easy week to finish the block."
            else -> "Build week: no more than 10% above your biggest week so far, so your legs, tendons and " +
                "bones keep up with your fitness."
        }
    }

    private fun easyText(runWalk: Boolean, strides: Boolean): String = when {
        runWalk -> "Easy pace. Run/walk is fine: run 2 minutes, walk 1 minute, repeat. " +
            "Why: builds the habit and your base without overdoing it."
        strides -> "Easy pace: you can talk in full sentences. Finish with 6 × 20 seconds of strides. $STRIDES_WHY"
        else -> "Easy pace: you should be able to talk in full sentences."
    }

    private fun longText(target: RunTarget): String =
        if (isLongTarget(target)) {
            "Your long run. Go slow and steady, and practise drinking (and eating on runs over 90 minutes). " +
                "Why: the most important run for longer races; it trains your body to keep going."
        } else {
            "Your longest run of the week, at easy pace. Slow down or take walk breaks if you need to. " +
                "Why: builds endurance, which helps at every distance."
        }

    private fun qualityRun(target: RunTarget, type: RunType, week: Int, km: Double, taper: Boolean): PlannedRun = when (type) {
        RunType.INTERVALS -> if (target == RunTarget.FIVE_K) {
            val reps = if (taper) 4 else min(4 + (week - 1) / 2, 10)
            PlannedRun(
                type, km,
                "Warm up 10 minutes easy. Then $reps × 400 m hard (5K race pace or a little faster), with 90 seconds " +
                    "of walking or slow jogging between. Cool down easy. The distance includes warm-up and cool-down. " +
                    "Why: builds speed and your top-end fitness.",
                hardKm = min(km, reps * 0.4),
            )
        } else {
            val reps = if (taper) 3 else min(3 + (week - 1) / 3, 6)
            val effort = if (target == RunTarget.HALF) "half-marathon" else "10K"
            PlannedRun(
                type, km,
                "Warm up 10 minutes easy. Then $reps × 1 km at $effort race effort, with 2 minutes of slow jogging " +
                    "between. Cool down easy. The distance includes warm-up and cool-down. " +
                    "Why: teaches you to hold race pace and lifts your top-end fitness.",
                hardKm = min(km, reps * 1.0),
            )
        }
        RunType.TEMPO -> {
            val minutes = if (taper) 12 else min(10 + 2 * week, 25)
            PlannedRun(
                type, km,
                "Warm up 10 minutes easy. Then $minutes minutes at comfortably hard pace: you can say a few words, " +
                    "not full sentences. Cool down easy. Why: raises the pace you can hold for a long time.",
                hardKm = min(km, minutes / 5.5),
            )
        }
        RunType.HILLS -> {
            val reps = min(6 + (week - 1) / 2, 10)
            PlannedRun(
                type, km,
                "Warm up 10 to 15 minutes easy to a hill. Then $reps × 60 seconds hard uphill (strong, not a sprint), " +
                    "jogging back down to recover. Cool down easy. Why: builds leg strength and power with less " +
                    "pounding than fast running on the flat.",
                hardKm = min(km, reps * 0.25),
            )
        }
        else -> if (target == RunTarget.MARATHON) {
            PlannedRun(
                type, km,
                "Marathon-pace run: 10 minutes easy, then the middle of the run at the pace you'd hope to hold " +
                    "for a marathon, then easy to finish. Why: practises race pace, fuelling and pacing.",
                hardKm = km * 0.5,
            )
        } else {
            PlannedRun(
                type, km,
                "A little quicker than easy but still controlled. Finish feeling like you could do more. " +
                    "Why: builds fitness without needing recovery days afterwards.",
                hardKm = km * 0.3,
            )
        }
    }

    private const val STRIDES_WHY =
        "Strides are smooth, fast running (not a sprint) with a walk back between. Why: keeps your legs quick " +
            "and your form good, without tiring you."
    private const val STRIDES_TEXT = "Easy pace, finishing with 4 × 20 seconds of quick, relaxed strides."
    private const val RECOVERY_TEXT = "Recovery week: keep this very easy. Why: your body gets fitter while it rests."
}

/**
 * Pace targets from a recent race or time trial, using the Riegel formula to predict other distances
 * and coaching pace bands (easy, steady, tempo/threshold, intervals) based on predicted 5K pace.
 */
object RunPaces {

    /** Predicted time over [targetKm] from a [knownSec] effort over [knownKm]. */
    fun predictSec(knownKm: Double, knownSec: Int, targetKm: Double): Double =
        knownSec * (targetKm / knownKm).pow(1.06)

    /** Seconds per km for a run of [type], as a (fast, slow) range, or null when pace doesn't apply. */
    fun range(type: RunType, target: RunTarget, knownKm: Double, knownSec: Int): Pair<Int, Int>? {
        if (knownKm <= 0 || knownSec <= 0) return null
        val p5 = predictSec(knownKm, knownSec, 5.0) / 5.0
        fun band(fast: Double, slow: Double) = (p5 * fast).roundToInt() to (p5 * slow).roundToInt()
        fun racePace(km: Double): Pair<Int, Int> {
            val p = predictSec(knownKm, knownSec, km) / km
            return (p - 3).roundToInt() to (p + 3).roundToInt()
        }
        return when (type) {
            RunType.EASY -> band(1.25, 1.40)
            RunType.RECOVERY -> band(1.35, 1.50)
            RunType.LONG -> band(1.25, 1.38)
            RunType.STEADY -> if (target == RunTarget.MARATHON) racePace(42.2) else band(1.15, 1.22)
            RunType.TEMPO -> band(1.06, 1.10)
            RunType.INTERVALS -> if (target == RunTarget.FIVE_K) band(0.96, 1.00) else racePace(target.raceKm ?: 10.0)
            RunType.TIME_TRIAL, RunType.RACE -> target.raceKm?.let { racePace(it) }
            RunType.HILLS -> null
        }
    }

    /** "6:15–7:00 /km", or a short note when pace doesn't apply. */
    fun text(type: RunType, target: RunTarget, knownKm: Double, knownSec: Int): String? {
        if (type == RunType.HILLS) return "Hills go by effort, not pace."
        val (fast, slow) = range(type, target, knownKm, knownSec) ?: return null
        fun f(s: Int) = "%d:%02d".format(s / 60, s % 60)
        val label = when (type) {
            RunType.TEMPO -> "Tempo part"
            RunType.INTERVALS -> "Fast reps"
            RunType.STEADY -> if (target == RunTarget.MARATHON) "Marathon-pace part" else "Pace"
            RunType.TIME_TRIAL, RunType.RACE -> "Goal pace"
            else -> "Pace"
        }
        return "$label: ${f(fast)}–${f(slow)} /km"
    }

    /** Predicted race time for [target] from a known effort, e.g. "about 52:30". */
    fun predictionText(target: RunTarget, knownKm: Double, knownSec: Int): String? {
        val km = target.raceKm ?: return null
        return "Predicted ${target.label}: about ${formatDuration(predictSec(knownKm, knownSec, km).roundToInt())}"
    }
}
