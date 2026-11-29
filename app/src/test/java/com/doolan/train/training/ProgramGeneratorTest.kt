package com.doolan.train.training

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class ProgramGeneratorTest {

    private val start = LocalDate.of(2026, 11, 29)

    private fun bundled(): ExerciseRepo =
        ExerciseRepo(ExerciseLibrary.parse(File("src/main/assets/exercises.json").readText()))

    @Test
    fun everyTemplateExerciseIsInTheBundledList() {
        val repo = bundled()
        val missing = ProgramGenerator.allTemplateIds().filter { repo.get(it) == null }
        assertTrue("Missing exercises: $missing", missing.isEmpty())
    }

    @Test
    fun bundledListLoads() {
        assertTrue(bundled().all.size > 800)
    }

    @Test
    fun daysPerWeekPickTheRightSplit() {
        assertEquals(listOf("Full body A", "Full body B", "Full body C"),
            ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, start).days.map { it.name })
        assertEquals(4, ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 4, start).days.size)
        assertEquals(5, ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 5, start).days.size)
        assertEquals(6, ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 7, start).days.size)
        assertEquals(1, ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 1, start).days.size)
    }

    @Test
    fun strengthMainLiftsAreHeavyAndLowRep() {
        val p = ProgramGenerator.generate(LiftGoal.STRENGTH, 3, start)
        val hack = p.days[0].slots.first { it.exerciseId == "Hack_Squat" }
        assertEquals(5, hack.sets)
        assertEquals(3, hack.repMin)
        assertEquals(5, hack.repMax)
        assertEquals(5.0, hack.incrementKg, 0.0)
        val bench = p.days[0].slots.first { it.exerciseId == "Barbell_Bench_Press_-_Medium_Grip" }
        assertEquals(2.5, bench.incrementKg, 0.0)
    }

    @Test
    fun hypertrophyAccessoriesAreHigherRep() {
        val p = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, start)
        val raise = p.days[0].slots.first { it.exerciseId == "Side_Lateral_Raise" }
        assertEquals(3, raise.sets)
        assertEquals(10, raise.repMin)
        assertEquals(15, raise.repMax)
    }

    @Test
    fun programmeStartsTodayAndLastsEightWeeks() {
        val p = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, start)
        assertEquals("2026-11-29", p.startDate)
        assertEquals(8, p.weeks)
    }

    @Test
    fun swapOptionsShareTheMainMuscle() {
        val alts = bundled().alternatives("Hack_Squat").map { it.id }
        assertTrue("Leg_Press" in alts)
        assertTrue("Hack_Squat" !in alts)
    }

    @Test
    fun programmeSurvivesSaveAndLoad() {
        val json = Json { ignoreUnknownKeys = true }
        val p = ProgramGenerator.generate(LiftGoal.STRENGTH, 4, start)
        val back = json.decodeFromString(Program.serializer(), json.encodeToString(Program.serializer(), p))
        assertEquals(p, back)
    }
}
