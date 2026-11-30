package com.doolan.train.training

import kotlinx.serialization.Serializable

enum class SessionKind(val label: String) {
    LIFT("Weights"),
    EASY_RUN("Easy run"),
    QUALITY_RUN("Harder run"),
    LONG_RUN("Long run"),
}

/** One day of the week. [dayOfWeek] is 1 = Monday … 7 = Sunday. A null [kind] is a rest day. */
@Serializable
data class PlannedDay(
    val dayOfWeek: Int,
    val available: Boolean,
    val kind: SessionKind? = null,
    /** 0-based order of this lift within the week. */
    val liftOrder: Int? = null,
    /** Position of this run in the running plan's week. */
    val runIndex: Int? = null,
)

@Serializable
data class WeekPlan(
    val days: List<PlannedDay>,
    val liftDays: Int,
    val runsPerWeek: Int,
    val notes: List<String>,
    /** ISO dates of the plans this week was built with, to spot later changes. */
    val liftStartDate: String? = null,
    val runStartDate: String? = null,
    /** Days you play sport (e.g. soccer), 1 = Monday … 7 = Sunday. Treated as hard days. */
    val sportDays: List<Int> = emptyList(),
)

/** How many sessions fit, and what had to be dropped. */
data class WeekFit(val liftDays: Int, val runsPerWeek: Int, val notes: List<String>, val error: String? = null)

/**
 * Fits weights and runs into the days you can train, one session a day.
 * If there isn't room: drop the easy run first, then lift days.
 * Then tries every arrangement and keeps the one with the lowest penalty score.
 */
object WeekPlanner {
    val DAY_NAMES = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    fun fit(wantsLift: Boolean, liftDays: Int, wantsRun: Boolean, availableDays: Int): WeekFit {
        if (!wantsLift && !wantsRun) return WeekFit(0, 0, emptyList(), "Choose weights, running or both.")
        val notes = mutableListOf<String>()
        if (wantsLift && wantsRun) {
            if (availableDays < 3) return WeekFit(0, 0, emptyList(), "Pick at least 3 days for weights and running together.")
            var runs = 3
            var lifts = liftDays
            if (lifts + runs > availableDays) {
                runs = 2
                notes += "Not enough days for 3 runs, so the easy run is dropped: 2 runs a week."
            }
            if (lifts + runs > availableDays) {
                val fitted = availableDays - runs
                notes += "Only room for $fitted lift ${if (fitted == 1) "day" else "days"} (you asked for $lifts)."
                lifts = fitted
            }
            return WeekFit(lifts, runs, notes)
        }
        if (wantsRun) {
            if (availableDays < 2) return WeekFit(0, 0, emptyList(), "Pick at least 2 days for running.")
            val runs = minOf(3, availableDays)
            if (runs < 3) notes += "Only 2 days, so the easy run is dropped: 2 runs a week."
            return WeekFit(0, runs, notes)
        }
        if (availableDays < 1) return WeekFit(0, 0, emptyList(), "Pick at least 1 day.")
        val lifts = minOf(liftDays, availableDays)
        if (lifts < liftDays) notes += "Only room for $lifts lift ${if (lifts == 1) "day" else "days"} (you asked for $liftDays)."
        return WeekFit(lifts, 0, notes)
    }

    fun runKinds(runsPerWeek: Int): List<SessionKind> = when (runsPerWeek) {
        0 -> emptyList()
        2 -> listOf(SessionKind.QUALITY_RUN, SessionKind.LONG_RUN)
        else -> listOf(SessionKind.EASY_RUN, SessionKind.QUALITY_RUN, SessionKind.LONG_RUN)
    }

    /**
     * @param available day indexes 0 = Monday … 6 = Sunday
     * @param legDays for each lift in order, whether it trains legs
     * @return 7 entries, Monday to Sunday; null = rest
     */
    fun layout(
        available: List<Int>,
        liftDays: Int,
        runsPerWeek: Int,
        legDays: List<Boolean>,
        sport: Set<Int> = emptySet(),
    ): List<SessionKind?> {
        val days = available.distinct().sorted()
        val sessions = List(liftDays) { SessionKind.LIFT } + runKinds(runsPerWeek)
        require(sessions.size <= days.size) { "More sessions than days" }
        val pool: List<SessionKind?> = sessions + List(days.size - sessions.size) { null }

        var best: List<SessionKind?>? = null
        var bestScore = Int.MAX_VALUE
        distinctPermutations(pool) { perm ->
            val week = MutableList<SessionKind?>(7) { null }
            days.forEachIndexed { i, d -> week[d] = perm[i] }
            val s = score(week, legDays, sport)
            if (s < bestScore) {
                bestScore = s
                best = week.toList()
            }
        }
        return best ?: List(7) { null }
    }

    /**
     * Lower is better. [sport] holds day indexes (0 = Monday) with soccer or other sport, which counts
     * as a hard session for the legs: no hard runs or leg days on it, and ideally not the day either side.
     */
    fun score(week: List<SessionKind?>, legDays: List<Boolean>, sport: Set<Int> = emptySet()): Int {
        val legs = BooleanArray(7)
        var liftCount = 0
        week.forEachIndexed { d, k ->
            if (k == SessionKind.LIFT) {
                legs[d] = if (legDays.isEmpty()) true else legDays[liftCount % legDays.size]
                liftCount++
            }
        }
        fun hard(k: SessionKind?) = k == SessionKind.QUALITY_RUN || k == SessionKind.LONG_RUN
        var s = 0
        for (d in 0 until 7) {
            val n = (d + 1) % 7
            val a = week[d]
            val b = week[n]
            if (hard(a) && b == SessionKind.LIFT && legs[n]) s += 10 // tired legs for leg day
            if (a == SessionKind.LIFT && legs[d] && hard(b)) s += 3 // heavy legs into a hard run
            // Back-to-back lifting: fine-ish for upper then lower, poor when both days work the legs.
            if (a == SessionKind.LIFT && b == SessionKind.LIFT) s += if (legs[d] && legs[n]) 14 else 4
            if (hard(a) && hard(b)) s += 6 // back-to-back hard runs
            if (a == SessionKind.LONG_RUN && d < 5) s += 2 // long run best at the weekend
            val n2 = (d + 2) % 7
            // Heavy legs need about 48 hours before a long run or a quality session.
            if (a == SessionKind.LIFT && legs[d] && week[n] == SessionKind.LONG_RUN) s += 6
            if (a == SessionKind.LIFT && legs[d] && week[n2] == SessionKind.LONG_RUN) s += 2
            // Hard day hard, easy day easy: an easy run the day after legs flushes them out (small bonus).
            if (a == SessionKind.LIFT && legs[d] && b == SessionKind.EASY_RUN) s -= 1
        }
        for (d in sport) {
            val k = week[d]
            val before = week[(d + 6) % 7]
            val after = week[(d + 1) % 7]
            if (hard(k)) s += 20 // hard run on top of a match
            if (k == SessionKind.LIFT) s += if (legs[d]) 8 else 1 // legs are busy at sport; upper body is fine
            if (k == SessionKind.EASY_RUN) s += 3
            if (hard(before)) s += 5 // tired legs going into sport
            if (before == SessionKind.LIFT && legs[(d + 6) % 7]) s += 4
            if (hard(after)) s += 12 // still recovering from sport
            if (after == SessionKind.LIFT && legs[(d + 1) % 7]) s += 3
        }
        return s
    }

    fun build(
        available: Set<Int>,
        fit: WeekFit,
        legDays: List<Boolean>,
        liftStartDate: String?,
        runStartDate: String?,
        sportDays: Set<Int> = emptySet(),
    ): WeekPlan {
        val week = layout(available.toList(), fit.liftDays, fit.runsPerWeek, legDays, sportDays)
        val runOrder = runKinds(fit.runsPerWeek)
        var liftOrder = 0
        val days = (0 until 7).map { d ->
            val k = week[d]
            PlannedDay(
                dayOfWeek = d + 1,
                available = d in available,
                kind = k,
                liftOrder = if (k == SessionKind.LIFT) liftOrder++ else null,
                runIndex = k?.let { runOrder.indexOf(it) }?.takeIf { it >= 0 },
            )
        }
        val notes = fit.notes + if (sportDays.isEmpty()) emptyList() else listOf(
            "Sport days count as hard days: hard runs and leg workouts are kept off them, and off the days " +
                "either side where possible.",
        )
        return WeekPlan(
            days, fit.liftDays, fit.runsPerWeek, notes, liftStartDate, runStartDate,
            sportDays = sportDays.map { it + 1 }.sorted(),
        )
    }

    /** Calls [visit] once for each distinct ordering of [items]. */
    private fun <T> distinctPermutations(items: List<T>, visit: (List<T>) -> Unit) {
        val counts = LinkedHashMap<T, Int>()
        items.forEach { counts[it] = (counts[it] ?: 0) + 1 }
        val keys = counts.keys.toList()
        val current = ArrayList<T>(items.size)
        fun go() {
            if (current.size == items.size) {
                visit(current)
                return
            }
            for (k in keys) {
                val c = counts.getValue(k)
                if (c == 0) continue
                counts[k] = c - 1
                current.add(k)
                go()
                current.removeAt(current.size - 1)
                counts[k] = c
            }
        }
        go()
    }
}
