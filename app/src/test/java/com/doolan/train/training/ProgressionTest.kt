package com.doolan.train.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ProgressionTest {

    private val start = LocalDate.of(2026, 11, 29)
    private val program = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, start)
    private val bench = Slot(
        exerciseId = "Barbell_Bench_Press_-_Medium_Grip", role = SlotRole.MAIN,
        sets = 3, repMin = 6, repMax = 10, incrementKg = 2.5,
    )

    private fun session(date: String, dayIndex: Int, vararg sets: Pair<Double, Int>) = Session(
        date = date, dayIndex = dayIndex, dayName = "Day", week = 1,
        exercises = listOf(
            ExerciseLog(bench.exerciseId, bench.sets, bench.repMin, bench.repMax, sets.map { SetLog(it.first, it.second) }),
        ),
    )

    @Test
    fun noSuggestionFirstTime() {
        assertNull(Progression.suggestedWeight(bench, emptyList()))
    }

    @Test
    fun weightGoesUpWhenEverySetHitsTheTop() {
        val s = session("2026-11-29", 0, 60.0 to 10, 60.0 to 10, 60.0 to 10)
        assertEquals(62.5, Progression.suggestedWeight(bench, listOf(s))!!, 0.0)
    }

    @Test
    fun weightStaysWhenOneSetFallsShort() {
        val s = session("2026-11-29", 0, 60.0 to 10, 60.0 to 10, 60.0 to 8)
        assertEquals(60.0, Progression.suggestedWeight(bench, listOf(s))!!, 0.0)
    }

    @Test
    fun weightStaysWhenSetsWereMissed() {
        val s = session("2026-11-29", 0, 60.0 to 10, 60.0 to 10)
        assertEquals(60.0, Progression.suggestedWeight(bench, listOf(s))!!, 0.0)
    }

    @Test
    fun usesTheMostRecentSession() {
        val older = session("2026-11-29", 0, 50.0 to 10, 50.0 to 10, 50.0 to 10)
        val newer = session("2026-12-02", 0, 55.0 to 7, 55.0 to 7, 55.0 to 6)
        assertEquals(55.0, Progression.suggestedWeight(bench, listOf(older, newer))!!, 0.0)
    }

    @Test
    fun daysRotateAndWrapAround() {
        assertEquals(0, Progression.nextDayIndex(program, emptyList()))
        assertEquals(1, Progression.nextDayIndex(program, listOf(session("2026-11-29", 0))))
        assertEquals(0, Progression.nextDayIndex(program, listOf(session("2026-12-03", 2))))
    }

    @Test
    fun sessionsBeforeTheProgrammeDoNotAffectRotation() {
        assertEquals(0, Progression.nextDayIndex(program, listOf(session("2026-11-01", 1))))
    }

    @Test
    fun weeksCountFromTheStartDate() {
        assertEquals(1, Progression.weekNumber(program, start))
        assertEquals(1, Progression.weekNumber(program, LocalDate.of(2026, 12, 5)))
        assertEquals(2, Progression.weekNumber(program, LocalDate.of(2026, 12, 6)))
        assertFalse(Progression.blockFinished(program, LocalDate.of(2027, 1, 23)))
        assertTrue(Progression.blockFinished(program, LocalDate.of(2027, 1, 24)))
    }

    @Test
    fun onlyTickedSetsWithNumbersAreSaved() {
        val draft = Draft(
            dayIndex = 0,
            date = "2026-11-30",
            exercises = listOf(
                DraftExercise(
                    program.days[0].slots[0].exerciseId,
                    listOf(
                        DraftSet("100", "8", true),
                        DraftSet("100", "", true),
                        DraftSet("100", "8", false),
                    ),
                ),
                DraftExercise(program.days[0].slots[1].exerciseId, listOf(DraftSet("", "", false))),
            ),
        )
        val s = Progression.toSession(program, draft)
        assertEquals(1, s.exercises.size)
        assertEquals(listOf(SetLog(100.0, 8)), s.exercises[0].sets)
        assertEquals("Full body A", s.dayName)
        assertEquals(1, s.week)
    }

    @Test
    fun newWorkoutFillsSuggestedWeights() {
        val first = program.days[0].slots[0]
        val past = Session(
            "2026-11-29", 0, "Full body A", 1,
            listOf(ExerciseLog(first.exerciseId, first.sets, first.repMin, first.repMax,
                List(first.sets) { SetLog(100.0, first.repMax) })),
        )
        val d = Progression.newDraft(program, 0, listOf(past), LocalDate.of(2026, 12, 1))
        assertEquals("105", d.exercises[0].sets[0].weight) // lower body main: +5 kg
        assertEquals(first.sets, d.exercises[0].sets.size)
        assertEquals("", d.exercises[1].sets[0].weight)
    }

    @Test
    fun kgFormatting() {
        assertEquals("60", formatKg(60.0))
        assertEquals("62.5", formatKg(62.5))
    }

    private fun at(week: Int, date: String, vararg sets: Pair<Double, Int>) = session(date, 0, *sets).copy(week = week)

    @Test
    fun stalledLiftDropsTenPercent() {
        val history = listOf(
            at(1, "2026-11-01", 100.0 to 8, 100.0 to 7, 100.0 to 7),
            at(2, "2026-11-08", 100.0 to 8, 100.0 to 7, 100.0 to 6),
            at(3, "2026-11-15", 100.0 to 7, 100.0 to 7, 100.0 to 7),
        )
        val s = Progression.suggestion(bench, history)!!
        assertEquals(90.0, s.weightKg, 0.01)
        assertTrue(s.note!!.contains("10%"))
    }

    @Test
    fun slowProgressIsNotAStall() {
        val history = listOf(
            at(1, "2026-11-01", 100.0 to 7, 100.0 to 7, 100.0 to 6),
            at(2, "2026-11-08", 100.0 to 8, 100.0 to 7, 100.0 to 7),
            at(3, "2026-11-15", 100.0 to 9, 100.0 to 8, 100.0 to 8),
        )
        assertEquals(100.0, Progression.suggestedWeight(bench, history)!!, 0.0)
    }

    @Test
    fun deloadSessionsAreIgnored() {
        val history = listOf(
            at(3, "2026-11-15", 100.0 to 10, 100.0 to 10, 100.0 to 10),
            at(4, "2026-11-22", 100.0 to 6, 100.0 to 6),
        )
        assertEquals(102.5, Progression.suggestedWeight(bench, history)!!, 0.0)
    }

    @Test
    fun warmupsBuildToTheWorkingWeight() {
        val w = Progression.warmups("Barbell_Bench_Press_-_Medium_Grip", 100.0)
        assertEquals(listOf(20.0, 40.0, 60.0, 80.0), w.map { it.weightKg })
        assertTrue(Progression.warmups("Side_Lateral_Raise", 10.0).isEmpty())
        assertEquals(listOf(40.0, 60.0, 80.0), Progression.warmups("Leg_Press", 100.0).map { it.weightKg })
    }

    @Test
    fun deloadWeekDraftHasHalfTheSets() {
        val first = program.days[0].slots[0]
        val d = Progression.newDraft(program, 0, emptyList(), start.plusWeeks(3))
        assertEquals((first.sets + 1) / 2, d.exercises[0].sets.size)
    }

    @Test
    fun firstSetFillsTheRest() {
        val blank = List(4) { DraftSet() }
        val filled = Progression.fillDown(blank, 0, DraftSet(weight = "20"))
        assertEquals(List(4) { "20" }, filled.map { it.weight })
        val withReps = Progression.fillDown(filled, 0, filled[0].copy(reps = "10"))
        assertEquals(List(4) { "10" }, withReps.map { it.reps })
    }

    @Test
    fun fillDownLeavesChangedAndTickedSetsAlone() {
        val sets = listOf(
            DraftSet("60", "8", done = true),
            DraftSet("60", "8"),
            DraftSet("60", "7", done = true),
            DraftSet("55", "8"), // changed by hand
            DraftSet("60", ""),
        )
        val out = Progression.fillDown(sets, 1, DraftSet("62.5", "8"))
        assertEquals(listOf("60", "62.5", "60", "55", "62.5"), out.map { it.weight })
        // Sets above the edited one never change.
        assertEquals(sets[0], out[0])
    }

    @Test
    fun newWorkoutRemembersLastTimesReps() {
        // Same weight as last time: each set starts with last time's reps.
        val history = listOf(session("2026-11-01", 0, 100.0 to 9, 100.0 to 8, 100.0 to 7))
        val same = Progression.prefill(bench, history, 4)
        assertEquals(List(4) { "100" }, same.map { it.weight })
        assertEquals(listOf("9", "8", "7", "7"), same.map { it.reps })
        assertTrue(same.none { it.done })

        // Hit every rep: weight goes up and reps start at the bottom of the range.
        val top = listOf(session("2026-11-01", 0, 100.0 to 10, 100.0 to 10, 100.0 to 10))
        val up = Progression.prefill(bench, top, 3)
        assertEquals(List(3) { "102.5" }, up.map { it.weight })
        assertEquals(List(3) { bench.repMin.toString() }, up.map { it.reps })

        // Never done: blank.
        assertTrue(Progression.prefill(bench, emptyList(), 3).all { it.weight.isEmpty() && it.reps.isEmpty() })
    }
}
