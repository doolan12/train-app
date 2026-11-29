package com.doolan.train.training

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RunPlannerTest {

    private val start = LocalDate.of(2026, 11, 29)

    @Test
    fun noWeekRisesMoreThanTenPercentAboveTheBiggestSoFar() {
        for (target in RunTarget.entries) {
            for (half in 0..140) {
                val km = half / 2.0
                val plan = RunPlanner.generate(target, km, start)
                var biggest = plan.weeks[0].totalKm
                for (w in plan.weeks.drop(1)) {
                    assertTrue(
                        "$target from $km km: week ${w.week} is ${w.totalKm} km, biggest before was $biggest",
                        w.totalKm <= biggest * RunPlanner.MAX_WEEKLY_RISE + 1e-9,
                    )
                    biggest = maxOf(biggest, w.totalKm)
                }
            }
        }
    }

    @Test
    fun plansStayUnderTheCapAndRunsAreNotTooShort() {
        for (target in RunTarget.entries) {
            for (km in listOf(0.0, 5.0, 15.0, 30.0, 80.0)) {
                val plan = RunPlanner.generate(target, km, start)
                assertEquals(8, plan.weeks.size)
                plan.weeks.forEach { w ->
                    assertEquals(3, w.runs.size)
                    assertTrue(w.totalKm <= RunPlanner.capKm(target) + 1e-9)
                    w.runs.forEach { assertTrue(it.distanceKm >= RunPlanner.MIN_RUN_KM) }
                    assertEquals(w.runs.sumOf { it.distanceKm }, w.totalKm, 1e-9)
                }
            }
        }
    }

    @Test
    fun beginnerFiveKPlanMatchesTheRules() {
        val plan = RunPlanner.generate(RunTarget.FIVE_K, 0.0, start)
        assertEquals(listOf(6.0, 6.5, 7.0, 5.5, 7.5, 8.0, 8.5, 8.0), plan.weeks.map { it.totalKm })
        assertTrue(plan.weeks[0].runs[0].description.contains("Run/walk"))
        assertTrue(plan.weeks[3].runs.take(2).all { it.type == RunType.RECOVERY })
        val trial = plan.weeks[7].runs.last()
        assertEquals(RunType.TIME_TRIAL, trial.type)
        assertEquals(5.0, trial.distanceKm, 0.0)
    }

    @Test
    fun tenKPlanEndsWithATenKTrial() {
        val plan = RunPlanner.generate(RunTarget.TEN_K, 10.0, start)
        assertEquals(listOf(10.0, 11.0, 12.0, 9.5, 13.0, 14.0, 15.0, 13.0), plan.weeks.map { it.totalKm })
        assertEquals(10.0, plan.weeks[7].runs.last().distanceKm, 0.0)
    }

    @Test
    fun generalFitnessUsesSteadyRunsAndNoTrial() {
        val plan = RunPlanner.generate(RunTarget.GENERAL, 8.0, start)
        assertEquals(RunType.STEADY, plan.weeks[0].runs[1].type)
        assertTrue(plan.weeks.flatMap { it.runs }.none { it.type == RunType.TIME_TRIAL })
    }

    @Test
    fun weeksCountFromStart() {
        val plan = RunPlanner.generate(RunTarget.FIVE_K, 10.0, start)
        assertEquals(1, RunPlanner.weekNumber(plan, start))
        assertEquals(2, RunPlanner.weekNumber(plan, LocalDate.of(2026, 12, 6)))
        assertEquals(9, RunPlanner.weekNumber(plan, LocalDate.of(2027, 1, 24)))
    }

    @Test
    fun planSurvivesSaveAndLoad() {
        val json = Json { ignoreUnknownKeys = true }
        val plan = RunPlanner.generate(RunTarget.TEN_K, 20.0, start)
        val back = json.decodeFromString(RunProgram.serializer(), json.encodeToString(RunProgram.serializer(), plan))
        assertEquals(plan, back)
    }

    @Test
    fun paceAndTimeFormatting() {
        assertEquals("6:00 /km", formatPace(5.0, 1800))
        assertEquals("5:30 /km", formatPace(2.0, 660))
        assertEquals("", formatPace(0.0, 600))
        assertEquals("20:15", formatDuration(1215))
        assertEquals("1:02:05", formatDuration(3725))
        assertEquals("3.3", formatKm(3.25 + 0.0001))
        assertEquals("5", formatKm(5.0))
    }
}
