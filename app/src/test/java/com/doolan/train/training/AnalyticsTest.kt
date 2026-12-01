package com.doolan.train.training

import com.doolan.train.data.Importers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AnalyticsTest {
    private val today = LocalDate.of(2026, 12, 3) // a Thursday
    private val program = ProgramGenerator.generate(LiftGoal.HYPERTROPHY, 3, LocalDate.of(2026, 11, 2))
    private fun idFor(g: MuscleGroup) =
        program.days.flatMap { it.slots }.map { it.exerciseId }.first { ProgramGenerator.groupOf(it) == g }

    private fun session(date: String, vararg work: Pair<MuscleGroup, Int>) = Session(
        date, 0, "Day", 1,
        work.map { (g, n) -> ExerciseLog(idFor(g), n, 8, 12, List(n) { SetLog(50.0, 10) }) },
    )

    @Test
    fun bodyMapStates() {
        val s = listOf(
            session("2026-12-01", MuscleGroup.CHEST to 12, MuscleGroup.QUADS to 4),
            session("2026-12-03", MuscleGroup.BACK to 3),
        )
        val m = Analytics.muscleStates(s, today, null)
        assertEquals(MuscleState.TRAINED, m[MuscleGroup.CHEST])
        assertEquals(MuscleState.LOW, m[MuscleGroup.QUADS])
        assertEquals(MuscleState.RECOVERING, m[MuscleGroup.BACK])
        assertEquals(MuscleState.UNTRAINED, m[MuscleGroup.CALVES])
    }

    @Test
    fun heatmapAndWeeksInARow() {
        val runs = listOf(RunLog("2026-11-25", 1, 0, RunType.EASY, 5.0, 5.0, 1800))
        val days = Analytics.activity(listOf(session("2026-12-01"), session("2026-11-18")), runs, today, weeks = 4)
        assertEquals(28, days.size)
        assertEquals(1, days.first().date.dayOfWeek.value) // starts on a Monday
        assertEquals(3, days.sumOf { it.total })
        assertEquals(3, Analytics.activeWeeksInARow(days, today))
    }

    @Test
    fun weightTrendAndGoalDate() {
        // Losing 0.5 kg a week for 4 weeks.
        val w = (0..28).map { WeightLog(today.minusDays((28 - it).toLong()).toString(), 84.0 - it * 0.5 / 7) }
        val t = Analytics.weightTrend(w, today, 30, 80.0)
        assertEquals(29, t.points.size)
        assertEquals(-0.5, t.perWeek!!, 0.08)
        assertNotNull(t.goalDate)
        assertTrue(t.goalDate!!.isAfter(today))
        // Goal in the other direction: no projection.
        assertNull(Analytics.weightTrend(w, today, 30, 90.0).goalDate)
        assertEquals(1.25, Analytics.percentOfBodyweight(100.0, 80.0)!!, 0.001)
    }

    @Test
    fun holdProgressionAndPerSide() {
        val plank = Session(
            "2026-12-01", 0, "Day", 1,
            listOf(ExerciseLog("Plank", 3, 8, 12, listOf(SetLog(0.0, 45), SetLog(0.0, 47), SetLog(0.0, 45)), true)),
        )
        assertEquals(50, Analytics.nextHold("Plank", listOf(plank))!!.first)
        assertTrue(Analytics.isPerSide("Dumbbell Bulgarian Split Squat"))
        assertTrue(Analytics.isPerSide("One-Arm Dumbbell Row"))
        assertFalse(Analytics.isPerSide("Barbell Bench Press"))
        assertTrue(Analytics.bigJump(10.0, 2.5))
        assertFalse(Analytics.bigJump(60.0, 2.5))
    }

    @Test
    fun importStrongHevyFitNotes() {
        val match = Importers.matcher(mapOf("Barbell_Bench_Press" to "Barbell Bench Press", "Plank" to "Plank"))
        val strong = "Date;Workout Name;Duration;Exercise Name;Set Order;Weight;Reps;Distance;Seconds;Notes;Workout Notes;RPE\n" +
            "2025-03-01 07:00:00;Push;45m;Bench Press (Barbell);W;40;10;0;0;;;\n" +
            "2025-03-01 07:00:00;Push;45m;Bench Press (Barbell);1;80;8;0;0;;;\n" +
            "2025-03-01 07:00:00;Push;45m;Bench Press (Barbell);2;80;7;0;0;;;\n" +
            "2025-03-01 07:00:00;Push;45m;Plank;1;0;0;0;60;;;\n"
        val r = Importers.parse(strong, match)!!
        assertEquals(Importers.Source.STRONG, r.source)
        assertEquals(1, r.sessions.size)
        val bench = r.sessions[0].exercises.first { it.exerciseId == "Barbell_Bench_Press" }
        assertEquals(2, bench.sets.size) // warm-up left out
        assertTrue(r.sessions[0].exercises.first { it.exerciseId == "Plank" }.timed)

        val hevy = "\"title\",\"start_time\",\"end_time\",\"description\",\"exercise_title\",\"superset_id\"," +
            "\"exercise_notes\",\"set_index\",\"set_type\",\"weight_kg\",\"reps\",\"distance_km\",\"duration_seconds\",\"rpe\"\n" +
            "\"Legs, heavy\",\"2 Mar 2025, 06:00\",\"2 Mar 2025, 07:00\",\"\",\"Leg Press\",,\"\",0,\"normal\",120,10,,,\n" +
            "\"Legs, heavy\",\"2 Mar 2025, 06:00\",\"2 Mar 2025, 07:00\",\"\",\"Leg Press\",,\"\",1,\"dropset\",90,12,,,\n"
        val h = Importers.parse(hevy, match)!!
        assertEquals(Importers.Source.HEVY, h.source)
        assertEquals("Legs, heavy", h.sessions[0].dayName)
        assertEquals("2025-03-02", h.sessions[0].date)
        assertTrue(h.sessions[0].exercises[0].sets[1].drop)
        assertEquals("Leg_Press", h.sessions[0].exercises[0].exerciseId) // no match: kept under its own name

        val fit = "Date,Exercise,Category,Weight (lbs),Reps,Distance,Distance Unit,Time\n2025-03-03,Barbell Bench Press,Chest,135,5,,,\n"
        val f = Importers.parse(fit, match)!!
        assertEquals(61.25, f.sessions[0].exercises[0].sets[0].weightKg, 0.01)

        assertNull(Importers.parse("a,b,c\n1,2,3", match))
        assertEquals(2, Importers.merge(r.sessions, r.sessions + h.sessions).size)
    }
}
