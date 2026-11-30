package com.doolan.train.training

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RunPlannerTest {

    private val start = LocalDate.of(2026, 11, 29)

    @Test
    fun noWeekRisesMoreThanTenPercentAboveTheBiggestSoFar() {
        for (target in RunTarget.entries) {
            for (runs in listOf(2, 3)) {
                for (half in 0..200) {
                    val km = half / 2.0
                    val plan = RunPlanner.generate(target, km, start, runs)
                    var biggest = plan.weeks[0].totalKm
                    for (w in plan.weeks.drop(1)) {
                        assertTrue(
                            "$target, $runs runs, from $km km: week ${w.week} is ${w.totalKm} km, biggest before was $biggest",
                            w.totalKm <= biggest * RunPlanner.MAX_WEEKLY_RISE + 1e-9,
                        )
                        biggest = maxOf(biggest, w.totalKm)
                    }
                }
            }
        }
    }

    @Test
    fun plansStayUnderTheCapsAndRunsAreNotTooShort() {
        for (target in RunTarget.entries) {
            for (runs in listOf(2, 3)) {
                for (km in listOf(0.0, 5.0, 15.0, 30.0, 80.0)) {
                    val plan = RunPlanner.generate(target, km, start, runs)
                    assertEquals(8, plan.weeks.size)
                    assertEquals(runs, plan.runsPerWeek)
                    plan.weeks.forEach { w ->
                        assertEquals(runs, w.runs.size)
                        assertTrue(w.totalKm <= RunPlanner.capKm(target, runs) + 1e-9)
                        w.runs.forEach { assertTrue(it.distanceKm >= RunPlanner.MIN_RUN_KM) }
                        w.runs.filter { it.type == RunType.LONG }.forEach {
                            assertTrue(it.distanceKm <= RunPlanner.longRunCapKm(target) + 1e-9)
                        }
                        assertEquals(w.runs.sumOf { it.distanceKm }, w.totalKm, 1e-9)
                    }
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
    fun twoRunWeeksDropTheEasyRun() {
        val plan = RunPlanner.generate(RunTarget.FIVE_K, 0.0, start, runsPerWeek = 2)
        assertEquals(listOf(6.0, 6.5, 7.0, 5.5, 7.5, 8.0, 8.5, 6.5), plan.weeks.map { it.totalKm })
        assertEquals(RunType.LONG, plan.weeks[0].runs.last().type)
        assertTrue(plan.weeks[0].runs.none { it.type == RunType.EASY })
        assertEquals(RunType.TIME_TRIAL, plan.weeks[7].runs.last().type)
    }

    @Test
    fun tenKPlanEndsWithATenKTrial() {
        val plan = RunPlanner.generate(RunTarget.TEN_K, 10.0, start)
        assertEquals(listOf(10.0, 11.0, 12.0, 9.5, 13.0, 14.0, 15.0, 13.0), plan.weeks.map { it.totalKm })
        assertEquals(10.0, plan.weeks[7].runs.last().distanceKm, 0.0)
    }

    @Test
    fun halfAndFullMarathonBuildWithoutATrial() {
        val half = RunPlanner.generate(RunTarget.HALF, 0.0, start)
        assertEquals(listOf(15.0, 16.5, 18.0, 14.0, 19.5, 21.0, 23.0, 18.0), half.weeks.map { it.totalKm })
        val full = RunPlanner.generate(RunTarget.MARATHON, 0.0, start)
        assertEquals(listOf(20.0, 22.0, 24.0, 19.0, 26.0, 28.5, 31.0, 24.5), full.weeks.map { it.totalKm })
        listOf(half, full).forEach { p ->
            assertTrue(p.weeks.flatMap { it.runs }.none { it.type == RunType.TIME_TRIAL })
            assertTrue(p.weeks[7].note.contains("ready"))
        }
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
        val plan = RunPlanner.generate(RunTarget.MARATHON, 20.0, start, 2)
        val back = json.decodeFromString(RunProgram.serializer(), json.encodeToString(RunProgram.serializer(), plan))
        assertEquals(plan, back)
    }

    @Test
    fun oldSavedPlansWithoutRunsPerWeekStillLoad() {
        val json = Json { ignoreUnknownKeys = true }
        val old = """{"target":"FIVE_K","startWeeklyKm":0.0,"startDate":"2026-11-29","weeks":[]}"""
        assertEquals(3, json.decodeFromString(RunProgram.serializer(), old).runsPerWeek)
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

    @Test
    fun racePlanCountsDownAndTapers() {
        val race = start.plusWeeks(11) // race in week 12
        val plan = RunPlanner.generate(RunTarget.HALF, 20.0, start, 3, raceDate = race)
        assertEquals(12, plan.weeks.size)
        assertEquals(race.toString(), plan.raceDate)
        val last = plan.weeks.last()
        assertEquals(RunType.RACE, last.runs.last().type)
        assertEquals(21.1, last.runs.last().distanceKm, 0.0)
        val peak = plan.weeks.dropLast(2).maxOf { it.totalKm }
        assertTrue("taper week is lighter", plan.weeks[10].totalKm < peak)
        assertTrue(plan.weeks[10].note.contains("Taper"))
        // Still no week more than 10% above the biggest before it, until the taper.
        var biggest = plan.weeks[0].totalKm
        plan.weeks.drop(1).dropLast(2).forEach {
            assertTrue(it.totalKm <= biggest * RunPlanner.MAX_WEEKLY_RISE + 1e-9)
            biggest = maxOf(biggest, it.totalKm)
        }
    }

    @Test
    fun raceTooSoonStillWorks() {
        val plan = RunPlanner.generate(RunTarget.MARATHON, 30.0, start, 3, raceDate = start.plusWeeks(2))
        assertEquals(3, plan.weeks.size)
        assertEquals(RunType.RACE, plan.weeks.last().runs.last().type)
        assertNotNull(RunPlanner.readinessWarning(plan))
    }

    @Test
    fun generalFitnessIgnoresRaceDate() {
        val plan = RunPlanner.generate(RunTarget.GENERAL, 8.0, start, 3, raceDate = start.plusWeeks(12))
        assertEquals(8, plan.weeks.size)
        assertNull(plan.raceDate)
    }

    @Test
    fun qualityRotatesAndMostRunningIsEasy() {
        val plan = RunPlanner.generate(RunTarget.TEN_K, 25.0, start)
        val types = plan.weeks.take(3).map { it.runs[1].type }
        assertEquals(listOf(RunType.TEMPO, RunType.INTERVALS, RunType.HILLS), types)
        plan.weeks.dropLast(1).forEach { w ->
            assertTrue("week ${w.week}: ${RunPlanner.easyShare(w)}", RunPlanner.easyShare(w) >= 0.7)
        }
        assertTrue(plan.weeks[1].runs[0].description.contains("strides"))
    }

    @Test
    fun pacesComeFromARecentRace() {
        // 25:00 5K = 5:00 /km.
        val easy = RunPaces.range(RunType.EASY, RunTarget.FIVE_K, 5.0, 1500)!!
        assertEquals(375, easy.first)
        assertEquals(420, easy.second)
        val tempo = RunPaces.range(RunType.TEMPO, RunTarget.FIVE_K, 5.0, 1500)!!
        assertTrue(tempo.first in 315..320)
        assertEquals("Pace: 6:15–7:00 /km", RunPaces.text(RunType.EASY, RunTarget.FIVE_K, 5.0, 1500))
        assertNull(RunPaces.range(RunType.HILLS, RunTarget.FIVE_K, 5.0, 1500))
        // Riegel: a 25:00 5K predicts about 52:07 for 10K.
        assertEquals(3127.0, RunPaces.predictSec(5.0, 1500, 10.0), 5.0)
        assertTrue(RunPaces.predictionText(RunTarget.TEN_K, 5.0, 1500)!!.contains("52:"))
    }

    @Test
    fun oldPlansWithoutPacesStillLoad() {
        val json = Json { ignoreUnknownKeys = true }
        val old = """{"target":"FIVE_K","startWeeklyKm":0.0,"startDate":"2026-11-29","weeks":[
            {"week":1,"totalKm":6.0,"note":"n","runs":[{"type":"EASY","distanceKm":6.0,"description":"d"}]}]}"""
        val p = json.decodeFromString(RunProgram.serializer(), old)
        assertNull(p.fitnessKm)
        assertNull(p.raceDate)
        assertEquals(0.0, p.weeks[0].runs[0].hardKm, 0.0)
    }
}
