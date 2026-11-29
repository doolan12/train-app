package com.doolan.train.training

import com.doolan.train.food.FoodEntry
import com.doolan.train.food.FoodMath
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** One point on a chart. [label] is shown under it; [value] can be null for "nothing logged". */
data class ChartPoint(val label: String, val date: LocalDate, val value: Double?)

/** Turns your logs into chart series. */
object Progress {

    /** Estimated one-rep max (Epley formula). One rep counts as itself. */
    fun oneRepMax(weightKg: Double, reps: Int): Double =
        if (reps <= 1) weightKg else weightKg * (1 + reps / 30.0)

    /** Exercises you've logged, most-logged first. */
    fun loggedExercises(sessions: List<Session>): List<String> =
        sessions.flatMap { s -> s.exercises.filter { it.sets.isNotEmpty() }.map { it.exerciseId } }
            .groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key }

    /** Heaviest weight lifted for [exerciseId] each day it was logged, oldest first. */
    fun heaviest(sessions: List<Session>, exerciseId: String): List<ChartPoint> =
        perDay(sessions, exerciseId) { sets -> sets.maxOf { it.weightKg } }

    /** Best estimated one-rep max for [exerciseId] each day it was logged. */
    fun bestOneRepMax(sessions: List<Session>, exerciseId: String): List<ChartPoint> =
        perDay(sessions, exerciseId) { sets -> sets.maxOf { oneRepMax(it.weightKg, it.reps) } }

    private fun perDay(sessions: List<Session>, exerciseId: String, pick: (List<SetLog>) -> Double): List<ChartPoint> =
        sessions.mapNotNull { s ->
            val sets = s.exercises.filter { it.exerciseId == exerciseId }.flatMap { it.sets }
            val date = runCatching { LocalDate.parse(s.date) }.getOrNull()
            if (sets.isEmpty() || date == null) null else date to pick(sets)
        }
            .groupBy({ it.first }, { it.second })
            .map { (date, values) -> ChartPoint(shortDate(date), date, values.max()) }
            .sortedBy { it.date }

    /** Kilometres run in each of the last [weeks] weeks (Monday to Sunday), oldest first. */
    fun weeklyKm(runs: List<RunLog>, today: LocalDate, weeks: Int = 8): List<ChartPoint> {
        val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return (weeks - 1 downTo 0).map { back ->
            val start = thisMonday.minusWeeks(back.toLong())
            val end = start.plusDays(6)
            val km = runs.filter { r ->
                val d = runCatching { LocalDate.parse(r.date) }.getOrNull()
                d != null && !d.isBefore(start) && !d.isAfter(end)
            }.sumOf { it.distanceKm }
            ChartPoint(shortDate(start), start, km)
        }
    }

    /** Pace of each run in seconds per km, oldest first. */
    fun pace(runs: List<RunLog>): List<ChartPoint> =
        runs.mapNotNull { r ->
            val d = runCatching { LocalDate.parse(r.date) }.getOrNull()
            if (d == null || r.distanceKm <= 0 || r.durationSec <= 0) null
            else ChartPoint(shortDate(d), d, r.durationSec / r.distanceKm)
        }.sortedBy { it.date }

    /** Calories for each of the last [days] days, oldest first. Days with nothing logged are null. */
    fun dailyCalories(entries: List<FoodEntry>, today: LocalDate, days: Int = 14): List<ChartPoint> =
        (days - 1 downTo 0).map { back ->
            val d = today.minusDays(back.toLong())
            val dayEntries = entries.filter { it.date == d.toString() }
            ChartPoint(shortDate(d), d, if (dayEntries.isEmpty()) null else FoodMath.total(dayEntries).kcal)
        }

    /** Average daily protein over the days in the last [days] that have food logged, or null. */
    fun averageProtein(entries: List<FoodEntry>, today: LocalDate, days: Int = 14): Double? {
        val logged = (0 until days).map { today.minusDays(it.toLong()).toString() }
            .map { day -> entries.filter { it.date == day } }
            .filter { it.isNotEmpty() }
        return if (logged.isEmpty()) null else logged.map { FoodMath.total(it).protein }.average()
    }

    /** e.g. 29/11 */
    fun shortDate(d: LocalDate): String = "${d.dayOfMonth}/${d.monthValue}"
}
