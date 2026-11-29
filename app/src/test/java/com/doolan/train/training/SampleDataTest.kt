package com.doolan.train.training

import com.doolan.train.food.FoodMath
import com.doolan.train.macros.MacroTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SampleDataTest {

    private val today = LocalDate.of(2026, 11, 29)
    private val program = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, today)
    private val runPlan = RunPlanner.generate(RunTarget.TEN_K, 15.0, today, 3)
    private val sample = SampleData.generate(
        today = today,
        program = program,
        runPlan = runPlan,
        week = null,
        currentKg = 85.0,
        losing = true,
        targets = MacroTargets(2400, 170, 70, 270),
    )

    @Test
    fun coversEightWeeksBeforeToday() {
        val all = sample.sessions.map { it.date } + sample.runs.map { it.date } +
            sample.weights.map { it.date } + sample.food.map { it.date }
        assertTrue(all.all { it >= today.minusDays(56).toString() && it < today.toString() })
        assertTrue("${sample.sessions.size} workouts", sample.sessions.size in 16..24)
        assertTrue("${sample.runs.size} runs", sample.runs.size in 16..24)
        assertTrue(sample.weights.size > 30)
    }

    @Test
    fun liftsGoUpExceptTheStalledOne() {
        val main = program.days.flatMap { it.slots }.first { it.role == SlotRole.MAIN && it.lowerBody }.exerciseId
        val logs = sample.sessions.flatMap { s -> s.exercises.filter { it.exerciseId == main } }
        assertTrue(logs.last().sets.first().weightKg > logs.first().sets.first().weightKg)

        val stalled = program.days.flatMap { it.slots }.first { it.role == SlotRole.MAIN && !it.lowerBody }.exerciseId
        val lastWeeks = sample.sessions.filter { it.week > 6 }.flatMap { s -> s.exercises.filter { it.exerciseId == stalled } }
        assertEquals(1, lastWeeks.map { it.sets.first().weightKg }.distinct().size)
    }

    @Test
    fun bodyweightTrendsDownWhenLosing() {
        assertTrue(BodyWeight.twoWeekChange(sample.weights, today.minusDays(1))!! < 0)
    }

    @Test
    fun foodIsNearTheTargets() {
        val avg = sample.food.groupBy { it.date }.values.map { FoodMath.total(it).kcal }.average()
        assertTrue("average $avg", avg in 1800.0..2700.0)
    }
}
