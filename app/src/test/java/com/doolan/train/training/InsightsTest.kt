package com.doolan.train.training

import com.doolan.train.data.CsvExport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class InsightsTest {
    private val monday = LocalDate.of(2026, 11, 30)
    private val start = LocalDate.of(2026, 11, 2)
    private val program = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, start)

    /** Picks real programme exercises so the muscle groups are known. */
    private fun idFor(g: MuscleGroup): String =
        program.days.flatMap { it.slots }.map { it.exerciseId }.first { ProgramGenerator.groupOf(it) == g }

    private fun session(date: String, vararg work: Pair<MuscleGroup, Int>) = Session(
        date = date, dayIndex = 0, dayName = "Day", week = 1,
        exercises = work.map { (g, n) -> ExerciseLog(idFor(g), n, 8, 12, List(n) { SetLog(50.0, 10) }) },
    )

    @Test
    fun weeklySetsCountOnlyThisWeekAndSkipDrops() {
        val s = session("2026-12-01", MuscleGroup.CHEST to 3).let { x ->
            x.copy(exercises = x.exercises.map { it.copy(sets = it.sets + SetLog(40.0, 10, drop = true)) })
        }
        val old = session("2026-11-25", MuscleGroup.CHEST to 5)
        val sets = Insights.weeklySets(listOf(s, old), monday, null, setOf(MuscleGroup.CHEST))
        val chest = sets.first { it.group == MuscleGroup.CHEST }
        assertEquals(3, chest.sets)
        assertEquals(12..22, chest.range)
        assertEquals("Low", chest.status)
    }

    @Test
    fun balanceRewardsPullingAtLeastAsMuchAsPushing() {
        val even = listOf(
            session("2026-11-28", MuscleGroup.CHEST to 6, MuscleGroup.BACK to 6, MuscleGroup.QUADS to 4, MuscleGroup.HAMSTRINGS_GLUTES to 3),
        )
        assertEquals(100, Insights.balance(even, monday, null)!!.score)
        val pushy = listOf(
            session("2026-11-28", MuscleGroup.CHEST to 10, MuscleGroup.BACK to 5, MuscleGroup.QUADS to 4, MuscleGroup.HAMSTRINGS_GLUTES to 3),
        )
        val b = Insights.balance(pushy, monday, null)!!
        assertEquals(75, b.score)
        assertTrue(b.tips.first().contains("back"))
        assertNull(Insights.balance(listOf(session("2026-11-28", MuscleGroup.CHEST to 3)), monday, null))
    }

    @Test
    fun recoveryAdjustsSetsWithinLimits() {
        val chestSlot = program.days.flatMap { it.slots }.first { ProgramGenerator.groupOf(it.exerciseId) == MuscleGroup.CHEST }
        val before = ProgramGenerator.setsFor(program, chestSlot, 1)
        val sore = Insights.applyRecovery(program, mapOf(MuscleGroup.CHEST to Recovery.SORE))
        assertEquals(maxOf(1, before - 1), ProgramGenerator.setsFor(sore, chestSlot, 1))
        var easy = program
        repeat(4) { easy = Insights.applyRecovery(easy, mapOf(MuscleGroup.CHEST to Recovery.EASY)) }
        assertEquals(before + 2, ProgramGenerator.setsFor(easy, chestSlot, 1))
        val fine = Insights.applyRecovery(program, mapOf(MuscleGroup.CHEST to Recovery.GOOD))
        assertTrue(fine.setAdjust.isEmpty())
        assertTrue(Insights.recoveryNote(mapOf(MuscleGroup.CHEST to Recovery.SORE)).contains("Chest"))
    }

    @Test
    fun reportFindsNewBests() {
        val id = idFor(MuscleGroup.CHEST)
        val old = Session("2026-11-24", 0, "Day", 1, listOf(ExerciseLog(id, 3, 8, 12, listOf(SetLog(60.0, 8)))))
        val now = Session("2026-12-01", 0, "Day", 2, listOf(ExerciseLog(id, 3, 8, 12, listOf(SetLog(62.5, 8)))), minutes = 50)
        val r = Insights.report(monday, listOf(old, now), 3, emptyList(), emptyList(), emptyList())
        assertEquals(1, r.workouts)
        assertEquals(listOf(id), r.prs)
        assertEquals(50, r.minutes)
        assertEquals(500.0, r.volumeKg, 0.01)
    }

    @Test
    fun csvQuotesCommas() {
        assertEquals("\"Oats, rolled\"", CsvExport.cell("Oats, rolled"))
        assertEquals("62.5", CsvExport.cell(62.5))
        assertEquals("", CsvExport.cell(null))
        val text = CsvExport.workouts(listOf(session("2026-12-01", MuscleGroup.CHEST to 1))) { "Bench" }
        assertTrue(text.lines()[1].startsWith("2026-12-01,Day,1,,Bench,1,50,10"))
    }

    @Test
    fun measurementsMergeSameDay() {
        val a = Measurements.upsert(emptyList(), Measurement("2026-11-01", waistCm = 86.0))
        val b = Measurements.upsert(a, Measurement("2026-11-01", armCm = 37.0))
        assertEquals(1, b.size)
        assertEquals(86.0, b[0].waistCm!!, 0.0)
        val c = Measurements.upsert(b, Measurement("2026-11-29", waistCm = 84.0))
        val (now, diff) = Measurements.change(c) { it.waistCm }!!
        assertEquals(84.0, now, 0.0)
        assertEquals(-2.0, diff, 0.0)
    }
}
