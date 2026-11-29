package com.doolan.train.coach

import com.doolan.train.macros.MacroTargets
import com.doolan.train.training.LiftGoal
import com.doolan.train.training.ProgramGenerator
import com.doolan.train.training.RunPlanner
import com.doolan.train.training.RunTarget
import com.doolan.train.training.SessionKind
import com.doolan.train.training.WeekPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CoachActionsTest {

    private val today = LocalDate.of(2026, 11, 29)
    private val program = ProgramGenerator.generate(LiftGoal.STRENGTH, 3, today)
    private val week = WeekPlanner.build(
        setOf(1, 2, 4, 5, 6),
        WeekPlanner.fit(true, 3, true, 5),
        ProgramGenerator.legDays(3),
        null,
        null,
    )
    private val runPlan = RunPlanner.generate(RunTarget.MARATHON, 20.0, today, 2)
    private val state = AppState(program, week, runPlan, MacroTargets(2500, 180, 70, 280))
    private val name: (String) -> String = { it.replace('_', ' ') }
    private val library = listOf("Leg_Press", "Hack_Squat", "Barbell_Squat")
    private val find: (String) -> String? = { CoachActions.matchName(it, library, name) }

    private fun prep(a: CoachAction) = CoachActions.prepare(a, state, find, name)

    @Test
    fun splitTakesActionsOutOfTheText() {
        val (text, raw) = CoachActions.split(
            "Try leg press instead.\n<actions>[{\"type\":\"move_day\",\"from\":\"Thu\",\"to\":\"Sat\"}]</actions>",
        )
        assertEquals("Try leg press instead.", text)
        assertEquals(listOf(CoachAction.MoveDay(4, 6)), CoachActions.parse(raw))
    }

    @Test
    fun noActionsMeansPlainReply() {
        val (text, raw) = CoachActions.split("Eat more protein.")
        assertEquals("Eat more protein.", text)
        assertNull(raw)
        assertTrue(CoachActions.parse("not json").isEmpty())
    }

    @Test
    fun parsesEveryType() {
        val list = CoachActions.parse(
            """[
              {"type":"swap_exercise","day":null,"from":"Hack Squat","to":"Leg Press"},
              {"type":"set_targets","calories":2400,"protein":180,"fat":70,"carbs":262},
              {"type":"change_run","week":2,"run":1,"km":7.5},
              {"type":"set_week","days":["rest","weights","rest","weights","weights","harder run","long run"]},
              {"type":"unknown"}
            ]""",
        )
        assertEquals(4, list.size)
        assertEquals(CoachAction.SwapExercise(null, "Hack Squat", "Leg Press"), list[0])
        assertEquals(CoachAction.SetTargets(MacroTargets(2400, 180, 70, 262)), list[1])
        assertEquals(CoachAction.ChangeRun(2, 1, 7.5), list[2])
        assertEquals(SessionKind.LONG_RUN, (list[3] as CoachAction.SetWeek).days[6])
    }

    @Test
    fun swapReplacesTheExerciseButKeepsSetsAndReps() {
        val change = changeOf(prep(CoachAction.SwapExercise(null, "hack squat", "Leg Press")))
        assertTrue(change.summary, change.summary.startsWith("Swap Hack Squat for Leg Press"))
        val before = program.days.flatMap { it.slots }
        val after = change.program!!.days.flatMap { it.slots }
        assertTrue(after.none { it.exerciseId == "Hack_Squat" })
        before.zip(after).forEach { (b, a) ->
            if (b.exerciseId == "Hack_Squat") assertEquals("Leg_Press", a.exerciseId)
            assertEquals(b.copy(exerciseId = a.exerciseId), a)
        }
    }

    @Test
    fun swapRefusesExercisesNotInTheProgramme() {
        assertNotNull(prep(CoachAction.SwapExercise(null, "Cable Crossover", "Leg Press")).problem)
        assertNotNull(prep(CoachAction.SwapExercise(null, "Hack Squat", "Underwater Basket")).problem)
    }

    @Test
    fun targetsMustAddUp() {
        assertNotNull(prep(CoachAction.SetTargets(MacroTargets(2400, 180, 70, 262))).change)
        assertNotNull(prep(CoachAction.SetTargets(MacroTargets(2400, 300, 150, 400))).problem)
        assertNotNull(prep(CoachAction.SetTargets(MacroTargets(600, 50, 20, 50))).problem)
    }

    @Test
    fun changeRunUpdatesTheWeekTotal() {
        val first = runPlan.weeks[0]
        val change = changeOf(prep(CoachAction.ChangeRun(1, 1, first.runs[0].distanceKm + 2)))
        assertEquals(first.totalKm + 2, change.runPlan!!.weeks[0].totalKm, 0.01)
        assertNotNull(prep(CoachAction.ChangeRun(99, 1, 5.0)).problem)
    }

    @Test
    fun moveDayMovesTheSessionToARestDay() {
        // Sunday is the long run; Monday isn't a training day.
        val change = changeOf(prep(CoachAction.MoveDay(7, 1)))
        assertEquals("Move Long run from Sunday to Monday", change.summary)
        val days = change.week!!.days
        assertEquals(SessionKind.LONG_RUN, days[0].kind)
        assertEquals(true, days[0].available)
        assertNull(days[6].kind)
        assertNotNull(prep(CoachAction.MoveDay(1, 2)).problem) // Monday is a rest day
    }

    @Test
    fun setWeekKeepsTheSameSessions() {
        val ok = CoachAction.SetWeek(
            listOf(SessionKind.LIFT, null, SessionKind.LIFT, null, SessionKind.LIFT, SessionKind.QUALITY_RUN, SessionKind.LONG_RUN),
        )
        val days = changeOf(prep(ok)).week!!.days
        assertEquals(listOf(0, 1, 2), days.mapNotNull { it.liftOrder })
        assertEquals(1, days[6].runIndex) // long run is the 2nd run of a 2-run week
        assertNotNull(prep(CoachAction.SetWeek(List(7) { SessionKind.LIFT })).problem)
    }

    @Test
    fun dayNames() {
        assertEquals(1, CoachActions.dayNumber("Monday"))
        assertEquals(6, CoachActions.dayNumber("sat"))
        assertEquals(3, CoachActions.dayNumber("3"))
        assertNull(CoachActions.dayNumber("someday"))
    }

    private fun changeOf(p: Prepared): Change {
        assertNull(p.problem, p.problem)
        return p.change!!
    }
}
