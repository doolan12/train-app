package com.doolan.train.training

import com.doolan.train.food.FoodEntry
import com.doolan.train.food.FoodItem
import com.doolan.train.food.Meal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ProgressTest {

    private fun session(date: String, vararg sets: Pair<Double, Int>, id: String = "Bench") =
        Session(date, 0, "A", 1, listOf(ExerciseLog(id, 3, 6, 10, sets.map { SetLog(it.first, it.second) })))

    @Test
    fun oneRepMaxEstimate() {
        assertEquals(100.0, Progress.oneRepMax(100.0, 1), 1e-9)
        assertEquals(120.0, Progress.oneRepMax(100.0, 6), 1e-9) // 100 * (1 + 6/30)
    }

    @Test
    fun heaviestPerSessionOldestFirst() {
        val sessions = listOf(
            session("2026-11-26", 62.5 to 8, 65.0 to 6),
            session("2026-11-19", 60.0 to 10, 60.0 to 9),
        )
        val pts = Progress.heaviest(sessions, "Bench")
        assertEquals(listOf(60.0, 65.0), pts.map { it.value })
        assertEquals(listOf("19/11", "26/11"), pts.map { it.label })
        // best 1RM on 26/11: max(62.5*(1+8/30)=79.17, 65*(1+6/30)=78)
        assertEquals(79.17, Progress.bestOneRepMax(sessions, "Bench").last().value!!, 0.01)
    }

    @Test
    fun mostLoggedExercisesFirst() {
        val sessions = listOf(
            session("2026-11-19", 60.0 to 10),
            session("2026-11-20", 100.0 to 5, id = "Squat"),
            session("2026-11-26", 62.5 to 8),
        )
        assertEquals(listOf("Bench", "Squat"), Progress.loggedExercises(sessions))
    }

    @Test
    fun weeklyKmAndPace() {
        val today = LocalDate.of(2026, 11, 29) // Sunday
        val runs = listOf(
            RunLog("2026-11-24", 1, 0, RunType.EASY, 5.0, 5.0, 1800), // this week
            RunLog("2026-11-29", 1, 1, RunType.LONG, 10.0, 10.0, 3900), // this week
            RunLog("2026-11-20", 1, 0, RunType.EASY, 4.0, 4.0, 1500), // last week
        )
        val weeks = Progress.weeklyKm(runs, today, weeks = 3)
        assertEquals(listOf(0.0, 4.0, 15.0), weeks.map { it.value })
        assertEquals("23/11", weeks.last().label) // Monday 23 Nov
        val pace = Progress.pace(runs)
        assertEquals(375.0, pace.first().value!!, 1e-9) // 1500 s / 4 km
        assertEquals("20/11", pace.first().label)
    }

    @Test
    fun dailyCaloriesAndProtein() {
        val today = LocalDate.of(2026, 11, 29)
        val oats = FoodItem("Oats", "USDA", 380.0, 13.0, 6.0, 68.0)
        val entries = listOf(
            FoodEntry("2026-11-29", Meal.BREAKFAST, oats, 100.0),
            FoodEntry("2026-11-27", Meal.BREAKFAST, oats, 200.0),
        )
        val days = Progress.dailyCalories(entries, today, days = 3)
        assertEquals(listOf(760.0, null, 380.0), days.map { it.value })
        assertEquals(19.5, Progress.averageProtein(entries, today, 3)!!, 1e-9) // (26 + 13) / 2
        assertNull(Progress.averageProtein(emptyList(), today))
    }
}
