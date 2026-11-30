package com.doolan.train.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class GymToolsTest {
    private val bench = Slot(
        exerciseId = "Barbell_Bench_Press_-_Medium_Grip", role = SlotRole.MAIN,
        sets = 3, repMin = 6, repMax = 10, incrementKg = 2.5,
    )

    private fun session(vararg sets: SetLog, timed: Boolean = false, id: String = bench.exerciseId) = Session(
        date = "2026-11-29", dayIndex = 0, dayName = "Day", week = 1,
        exercises = listOf(ExerciseLog(id, 3, 6, 10, sets.toList(), timed)),
    )

    @Test
    fun platesForSeventyKg() {
        val load = Plates.perSide(70.0)
        assertEquals(listOf(25.0), load.perSide)
        assertTrue(load.exact)
    }

    @Test
    fun platesForOddWeightRoundDown() {
        val load = Plates.perSide(101.0)
        assertEquals(listOf(25.0, 15.0), load.perSide)
        assertEquals(100.0, load.loadedKg, 0.0)
        assertFalse(load.exact)
        assertEquals("Just the bar", Plates.text(Plates.perSide(20.0)))
    }

    @Test
    fun prBadgeOnlyWhenBeatingHistory() {
        val history = listOf(session(SetLog(60.0, 8)))
        assertEquals("PR! Heaviest ever", Records.badge(bench.exerciseId, DraftSet("62.5", "5", true), history, false))
        assertEquals("PR! Best estimated max", Records.badge(bench.exerciseId, DraftSet("60", "10", true), history, false))
        assertNull(Records.badge(bench.exerciseId, DraftSet("60", "8", true), history, false))
        assertNull(Records.badge(bench.exerciseId, DraftSet("62.5", "5", false), history, false))
        assertNull(Records.badge(bench.exerciseId, DraftSet("100", "5", true), emptyList(), false))
    }

    @Test
    fun longestHoldPr() {
        val history = listOf(session(SetLog(0.0, 45), timed = true, id = "Plank"))
        assertEquals("PR! Longest hold", Records.badge("Plank", DraftSet("", "60", true), history, true))
    }

    @Test
    fun dropSetIsAboutEightyPercent() {
        val d = SetTricks.dropSet(DraftSet("100", "8", true))
        assertEquals("80", d.weight)
        assertTrue(d.drop)
        assertFalse(d.done)
    }

    @Test
    fun supersetLinkAndUnlink() {
        val list = listOf(DraftExercise("a", emptyList()), DraftExercise("b", emptyList()), DraftExercise("c", emptyList()))
        val linked = SetTricks.toggleSuperset(list, 0)
        assertNotNull(linked[0].group)
        assertEquals(linked[0].group, linked[1].group)
        assertNull(linked[2].group)
        assertEquals("A1", SetTricks.label(linked, 0))
        assertEquals("A2", SetTricks.label(linked, 1))
        val unlinked = SetTricks.toggleSuperset(linked, 0)
        assertTrue(unlinked.all { it.group == null })
    }

    @Test
    fun movingSplitsASuperset() {
        val list = SetTricks.toggleSuperset(
            listOf(DraftExercise("a", emptyList()), DraftExercise("b", emptyList()), DraftExercise("c", emptyList())), 0,
        )
        val moved = SetTricks.move(list, 1, 1)
        assertEquals(listOf("a", "c", "b"), moved.map { it.exerciseId })
        assertTrue(moved.all { it.group == null })
    }

    @Test
    fun easySetsMeanMoreWeight() {
        val s = session(SetLog(60.0, 8, rir = 5), SetLog(60.0, 8, rir = 4), SetLog(60.0, 8, rir = 4))
        val sug = Progression.suggestion(bench, listOf(s))!!
        assertEquals(62.5, sug.weightKg, 0.0)
        assertTrue(sug.note!!.contains("easy"))
    }

    @Test
    fun dropSetsDoNotBlockProgress() {
        val s = session(SetLog(60.0, 10), SetLog(60.0, 10), SetLog(60.0, 10), SetLog(47.5, 9, drop = true))
        assertEquals(62.5, Progression.suggestedWeight(bench, listOf(s))!!, 0.0)
    }

    @Test
    fun extrasTimedAndMinutesAreSaved() {
        val start = LocalDate.of(2026, 11, 29)
        val program = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, start)
        val base = Progression.newDraft(program, 0, emptyList(), start)
        val first = base.exercises[0].copy(sets = listOf(DraftSet("50", "8", true, rir = "2")))
        val plank = DraftExercise("Plank", listOf(DraftSet("", "60", true)), slotIndex = -1)
        // Reordered: plank first, then the programme exercise.
        val draft = base.copy(
            exercises = listOf(plank, first) + base.exercises.drop(1),
            startedAt = "2026-11-29T06:00:00",
        )
        val s = Progression.toSession(program, draft, setOf("Plank"), LocalDateTime.parse("2026-11-29T06:55:00"))
        assertEquals(55, s.minutes)
        val p = s.exercises.first { it.exerciseId == "Plank" }
        assertTrue(p.timed)
        assertEquals(60, p.sets[0].reps)
        val main = s.exercises.first { it.exerciseId == first.exerciseId }
        assertEquals(program.days[0].slots[0].repMax, main.repMax)
        assertEquals(2, main.sets[0].rir)
    }

    @Test
    fun fillDownSkipsDropSets() {
        val sets = listOf(DraftSet("60", "8"), DraftSet("60", "8"), DraftSet("47.5", "8", drop = true))
        val out = Progression.fillDown(sets, 0, DraftSet("65", "8"))
        assertEquals("65", out[1].weight)
        assertEquals("47.5", out[2].weight)
    }
}
