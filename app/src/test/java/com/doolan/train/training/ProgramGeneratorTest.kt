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

    @Test
    fun avoidedMovementsAreSwappedOut() {
        val p = ProgramGenerator.generate(
            LiftGoal.HYPERTROPHY, 4, start,
            ProgramOptions(avoid = listOf(Avoid.DEADLIFT, Avoid.OVERHEAD, Avoid.SPLIT_SQUAT)),
        )
        val ids = p.days.flatMap { d -> d.slots.map { it.exerciseId } }
        assertTrue(ids.none { it == "Barbell_Deadlift" || it.contains("Shoulder_Press") || it == "Split_Squat_with_Dumbbells" })
        p.days.forEach { d -> assertEquals(d.slots.size, d.slots.map { it.exerciseId }.distinct().size) }
    }

    @Test
    fun priorityMusclesGetMoreSetsAndAtLeastTwoDays() {
        val plain = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 4, start)
        val focused = ProgramGenerator.generate(
            LiftGoal.HYPERTROPHY, 4, start,
            ProgramOptions(priority = listOf(MuscleGroup.CHEST, MuscleGroup.CALVES)),
        )
        fun weeklySets(p: Program, g: MuscleGroup) =
            p.days.flatMap { it.slots }.filter { ProgramGenerator.groupOf(it.exerciseId) == g }.sumOf { it.sets }
        assertTrue(weeklySets(focused, MuscleGroup.CHEST) > weeklySets(plain, MuscleGroup.CHEST))
        assertTrue(weeklySets(focused, MuscleGroup.CALVES) > weeklySets(plain, MuscleGroup.CALVES))
        assertTrue(focused.days.count { d -> d.slots.any { ProgramGenerator.groupOf(it.exerciseId) == MuscleGroup.CHEST } } >= 2)
        assertTrue(focused.days.flatMap { it.slots }.filter { ProgramGenerator.groupOf(it.exerciseId) == MuscleGroup.CHEST }.all { it.priority })
    }

    @Test
    fun beginnersGetLessVolumeAndAdvancedMore() {
        fun total(e: Experience) = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, start, ProgramOptions(experience = e))
            .days.flatMap { it.slots }.sumOf { it.sets }
        assertTrue(total(Experience.BEGINNER) < total(Experience.INTERMEDIATE))
        assertTrue(total(Experience.ADVANCED) > total(Experience.INTERMEDIATE))
    }

    @Test
    fun sessionsFitTheTimeAvailable() {
        val p = ProgramGenerator.generate(LiftGoal.STRENGTH, 3, start, ProgramOptions(sessionMinutes = 45))
        p.days.forEach { assertTrue("${it.name}: ${ProgramGenerator.estimateMinutes(it)} min", ProgramGenerator.estimateMinutes(it) <= 45) }
        assertTrue(p.days.all { d -> d.slots.any { it.role == SlotRole.MAIN } })
    }

    @Test
    fun eightWeekCycleBuildsAndDeloads() {
        val p = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, start)
        val raise = p.days[0].slots.first { it.role == SlotRole.ACCESSORY }
        val main = p.days[0].slots.first { it.role == SlotRole.MAIN }
        assertEquals(raise.sets, ProgramGenerator.setsFor(p, raise, 1))
        assertEquals(raise.sets + 1, ProgramGenerator.setsFor(p, raise, 3))
        assertEquals(main.sets, ProgramGenerator.setsFor(p, main, 3))
        assertEquals((main.sets + 1) / 2, ProgramGenerator.setsFor(p, main, 4))
        assertTrue(ProgramGenerator.week(p, 4).deload)
        assertTrue(ProgramGenerator.week(p, 8).deload)
        assertEquals("3", ProgramGenerator.week(p, 1).rir)
        assertTrue(ProgramGenerator.week(p, 7).rir.startsWith("0"))
        assertTrue(main.restSec > raise.restSec)
    }

    @Test
    fun oldSavedProgrammesStillLoad() {
        val json = Json { ignoreUnknownKeys = true }
        val old = """{"goal":"STRENGTH","daysPerWeek":1,"startDate":"2026-11-01","days":[{"name":"Full body A","slots":[
            {"exerciseId":"Hack_Squat","role":"MAIN","lowerBody":true,"sets":5,"repMin":3,"repMax":5,"incrementKg":5.0}]}]}"""
        val p = json.decodeFromString(Program.serializer(), old)
        assertEquals(Experience.INTERMEDIATE, p.options.experience)
        assertEquals(90, p.days[0].slots[0].restSec)
    }

    @Test
    fun shortSessionsUseSupersetsAndDropSetsBeforeCuttingExercises() {
        val start = LocalDate.of(2026, 11, 30)
        val quick = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, start, ProgramOptions(sessionMinutes = 45))
        val plain = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, start, ProgramOptions(sessionMinutes = 45, timeSavers = false))
        quick.days.forEach { d ->
            assertTrue("${d.name}: ${ProgramGenerator.estimateMinutes(d)} min", ProgramGenerator.estimateMinutes(d) <= 45)
            // Main lifts are never supersetted.
            assertTrue(d.slots.filter { it.role == SlotRole.MAIN }.all { it.pair == null })
            // Superset partners sit next to each other and train different muscles.
            d.slots.mapNotNull { it.pair }.distinct().forEach { p ->
                val idx = d.slots.indices.filter { d.slots[it].pair == p }
                assertEquals(2, idx.size)
                assertEquals(idx[0] + 1, idx[1])
                val g = idx.map { ProgramGenerator.groupOf(d.slots[it].exerciseId) }
                assertTrue(g[0] == null || g[1] == null || g[0] != g[1])
            }
        }
        assertTrue(quick.days.any { d -> d.slots.any { it.pair != null } })
        // Time savers keep more exercises than plain trimming.
        assertTrue(quick.days.sumOf { it.slots.size } >= plain.days.sumOf { it.slots.size })
        assertTrue(plain.days.all { d -> d.slots.none { it.pair != null || it.dropSet } })
    }

    @Test
    fun longSessionsDontNeedTimeSavers() {
        val p = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, LocalDate.of(2026, 11, 30), ProgramOptions(sessionMinutes = 90))
        assertTrue(p.days.all { d -> d.slots.none { it.pair != null || it.dropSet } })
    }

    @Test
    fun strengthGetsNoDropSets() {
        val p = ProgramGenerator.generate(LiftGoal.STRENGTH, 3, LocalDate.of(2026, 11, 30), ProgramOptions(sessionMinutes = 45))
        assertTrue(p.days.all { d -> d.slots.none { it.dropSet } })
    }

    @Test
    fun draftCarriesSupersetsAndDropSets() {
        val start = LocalDate.of(2026, 11, 30)
        val p = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, start, ProgramOptions(sessionMinutes = 45))
        val di = p.days.indexOfFirst { d -> d.slots.any { it.dropSet } }.takeIf { it >= 0 } ?: return
        val draft = Progression.newDraft(p, di, emptyList(), start)
        p.days[di].slots.forEachIndexed { i, slot ->
            assertEquals(slot.pair, draft.exercises[i].group)
            assertEquals(slot.dropSet, draft.exercises[i].sets.last().drop)
        }
    }

    @Test
    fun threeDayPushPullLegs() {
        val p = ProgramGenerator.generate(
            LiftGoal.HYPERTROPHY, 3, LocalDate.of(2026, 11, 30),
            ProgramOptions(split = Split.PUSH_PULL_LEGS, priority = listOf(MuscleGroup.CHEST)),
        )
        assertEquals(listOf("Push A", "Pull A", "Legs A"), p.days.map { it.name })
        assertEquals(listOf(false, false, true), ProgramGenerator.legDays(3, Split.PUSH_PULL_LEGS))
        // Priority chest still trained on at least two days.
        assertTrue(p.days.count { d -> d.slots.any { ProgramGenerator.groupOf(it.exerciseId) == MuscleGroup.CHEST } } >= 2)
        assertEquals(listOf("Full body A", "Full body B", "Full body C"), ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, LocalDate.of(2026, 11, 30)).days.map { it.name })
        assertTrue(Split.PUSH_PULL_LEGS in ProgramGenerator.splitsFor(3))
        assertEquals(listOf(Split.AUTO), ProgramGenerator.splitsFor(1))
    }

    @Test
    fun runningTrimsLegVolumeAndTapersBeforeARace() {
        val start = LocalDate.of(2026, 11, 30)
        val base = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, start)
        val legAcc = base.days.flatMap { it.slots }.first { it.lowerBody && it.role != SlotRole.MAIN }
        val legMain = base.days.flatMap { it.slots }.firstOrNull { it.lowerBody && it.role == SlotRole.MAIN }
        val upper = base.days.flatMap { it.slots }.first { !it.lowerBody }
        val plain = ProgramGenerator.setsFor(base, legAcc, 2)

        val marathon = base.copy(options = base.options.copy(running = RunTarget.MARATHON, runKmPerWeek = 35.0))
        assertEquals(ProgramGenerator.RunLoad.HIGH, ProgramGenerator.runLoad(marathon, 2))
        assertEquals(maxOf(2, plain - 1), ProgramGenerator.setsFor(marathon, legAcc, 2))
        legMain?.let { assertEquals(ProgramGenerator.setsFor(base, it, 2), ProgramGenerator.setsFor(marathon, it, 2)) }
        assertEquals(ProgramGenerator.setsFor(base, upper, 2), ProgramGenerator.setsFor(marathon, upper, 2))
        assertTrue(ProgramGenerator.runningNote(marathon, 2)!!.contains("leg"))

        // Race at the end of week 3: week 3 tapers the legs.
        val race = marathon.copy(options = marathon.options.copy(raceDate = start.plusDays(20).toString()))
        assertEquals(ProgramGenerator.RunLoad.TAPER, ProgramGenerator.runLoad(race, 3))
        assertTrue(ProgramGenerator.setsFor(race, legAcc, 3) <= (ProgramGenerator.setsFor(base, legAcc, 3) + 1) / 2)

        val fiveK = base.copy(options = base.options.copy(running = RunTarget.FIVE_K, runKmPerWeek = 15.0))
        assertEquals(ProgramGenerator.RunLoad.LOW, ProgramGenerator.runLoad(fiveK, 2))
        assertEquals(plain, ProgramGenerator.setsFor(fiveK, legAcc, 2))
        assertEquals(ProgramGenerator.RunLoad.NONE, ProgramGenerator.runLoad(base, 2))
    }

    @Test fun calvesAndSideRaisesUseHighReps() {
        val start = LocalDate.of(2026, 1, 5)
        val high = setOf("Standing_Calf_Raises", "Seated_Calf_Raise", "Side_Lateral_Raise")
        val build = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 4, start).days.flatMap { it.slots }
        assertTrue(build.any { it.exerciseId in high })
        build.filter { it.exerciseId in high }.forEach {
            assertEquals(12, it.repMin); assertEquals(20, it.repMax)
        }
        build.filter { it.role == SlotRole.ACCESSORY && it.exerciseId !in high }.forEach {
            assertEquals(10, it.repMin); assertEquals(15, it.repMax)
        }
        val strength = ProgramGenerator.generate(LiftGoal.STRENGTH, 4, start).days.flatMap { it.slots }
        strength.filter { it.exerciseId in high }.forEach { assertEquals(12, it.repMax) }
    }

    @Test fun savedPlanMovesToHighReps() {
        val p = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 4, LocalDate.of(2026, 1, 5))
        val old = p.copy(days = p.days.map { d -> d.copy(slots = d.slots.map {
            if (it.exerciseId == "Side_Lateral_Raise") it.copy(repMin = 10, repMax = 15) else it }) })
        val fixed = ProgramGenerator.withHighReps(old).days.flatMap { it.slots }.filter { it.exerciseId == "Side_Lateral_Raise" }
        assertTrue(fixed.isNotEmpty())
        fixed.forEach { assertEquals(20, it.repMax) }
    }
}
