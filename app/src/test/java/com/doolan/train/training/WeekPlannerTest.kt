package com.doolan.train.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeekPlannerTest {

    private val legsEveryLift = ProgramGenerator.legDays(3)

    @Test
    fun legDaysComeFromTheLiftTemplates() {
        assertEquals(listOf(true, true, true), ProgramGenerator.legDays(3))
        assertEquals(listOf(false, true, false, true), ProgramGenerator.legDays(4))
    }

    @Test
    fun easyRunIsDroppedFirstThenLiftDays() {
        val five = WeekPlanner.fit(wantsLift = true, liftDays = 3, wantsRun = true, availableDays = 5)
        assertEquals(3, five.liftDays)
        assertEquals(2, five.runsPerWeek)
        assertEquals(1, five.notes.size)

        val four = WeekPlanner.fit(true, 3, true, 4)
        assertEquals(2, four.liftDays)
        assertEquals(2, four.runsPerWeek)
        assertEquals(2, four.notes.size)

        val six = WeekPlanner.fit(true, 3, true, 6)
        assertEquals(3, six.liftDays)
        assertEquals(3, six.runsPerWeek)
        assertTrue(six.notes.isEmpty())
    }

    @Test
    fun tooFewDaysGivesAPlainMessage() {
        assertNotNull(WeekPlanner.fit(true, 3, true, 2).error)
        assertNotNull(WeekPlanner.fit(false, 3, false, 7).error)
        assertNotNull(WeekPlanner.fit(false, 0, true, 1).error)
        assertNull(WeekPlanner.fit(true, 3, false, 2).error)
        assertEquals(2, WeekPlanner.fit(true, 3, false, 2).liftDays)
        assertEquals(2, WeekPlanner.fit(false, 0, true, 2).runsPerWeek)
    }

    @Test
    fun oneSessionADayAndUntickedDaysStayFree() {
        // Soccer on Monday and Thursday; train Tue, Wed, Fri, Sat, Sun.
        val available = listOf(1, 2, 4, 5, 6)
        val week = WeekPlanner.layout(available, 3, 2, legsEveryLift)
        assertEquals(7, week.size)
        assertNull(week[0])
        assertNull(week[3])
        assertEquals(3, week.count { it == SessionKind.LIFT })
        assertEquals(1, week.count { it == SessionKind.QUALITY_RUN })
        assertEquals(1, week.count { it == SessionKind.LONG_RUN })
    }

    @Test
    fun noHardRunTheDayBeforeALegDay() {
        val available = listOf(1, 2, 4, 5, 6)
        val week = WeekPlanner.layout(available, 3, 2, legsEveryLift)
        // Only 5 free days for 5 sessions, so some rule has to give: at most one hard run lands before a lift.
        val hardBeforeLift = (0 until 7).count { d ->
            val hard = week[d] == SessionKind.QUALITY_RUN || week[d] == SessionKind.LONG_RUN
            hard && week[(d + 1) % 7] == SessionKind.LIFT
        }
        assertTrue("Too many hard runs before lifts: $week", hardBeforeLift <= 1)
        val longDay = week.indexOf(SessionKind.LONG_RUN)
        assertTrue("Long run should be at the weekend, was day $longDay", longDay >= 5)
    }

    @Test
    fun fullWeekFitsEverything() {
        val week = WeekPlanner.layout((0..6).toList(), 3, 3, legsEveryLift)
        assertEquals(6, week.count { it != null })
        assertEquals(1, week.count { it == SessionKind.EASY_RUN })
    }

    @Test
    fun buildNumbersLiftsAndRunsInOrder() {
        val fit = WeekPlanner.fit(true, 3, true, 5)
        val plan = WeekPlanner.build(setOf(1, 2, 4, 5, 6), fit, legsEveryLift, "2026-11-29", "2026-11-29")
        assertEquals(listOf(0, 1, 2), plan.days.mapNotNull { it.liftOrder })
        val quality = plan.days.first { it.kind == SessionKind.QUALITY_RUN }
        val long = plan.days.first { it.kind == SessionKind.LONG_RUN }
        assertEquals(0, quality.runIndex) // 2-run weeks: [harder, long]
        assertEquals(1, long.runIndex)
        assertFalse(plan.days[0].available)
        assertTrue(plan.days[1].available)
    }

    @Test
    fun liftOnlyAndRunOnlyWeeksWork() {
        val lifts = WeekPlanner.layout(listOf(0, 2, 4), 3, 0, legsEveryLift)
        assertEquals(listOf(SessionKind.LIFT, null, SessionKind.LIFT, null, SessionKind.LIFT, null, null), lifts)
        val runsOnly = WeekPlanner.layout((0..6).toList(), 0, 3, emptyList())
        assertEquals(3, runsOnly.count { it != null })
    }

    @Test
    fun soccerDaysKeepHardRunsAndLegDaysAway() {
        // Soccer Monday and Thursday (indexes 0 and 3), training any day.
        val sport = setOf(0, 3)
        val week = WeekPlanner.layout((0..6).toList(), 3, 3, listOf(true, false, true), sport)
        fun hard(k: SessionKind?) = k == SessionKind.QUALITY_RUN || k == SessionKind.LONG_RUN
        sport.forEach { d ->
            assertFalse("hard run on sport day $d: $week", hard(week[d]))
            assertFalse("hard run the day after sport $d: $week", hard(week[(d + 1) % 7]))
        }
        val plan = WeekPlanner.build((0..6).toSet(), WeekPlanner.fit(true, 3, true, 7), listOf(true, false, true), null, null, sport)
        assertEquals(listOf(1, 4), plan.sportDays)
        assertTrue(plan.notes.any { it.contains("Sport days") })
    }

    @Test
    fun legDayNotTheDayBeforeTheLongRun() {
        val week = WeekPlanner.layout((0..6).toList(), 3, 3, listOf(true, false, true))
        var lift = 0
        week.forEachIndexed { d, k ->
            if (k == SessionKind.LIFT) {
                val legs = listOf(true, false, true)[lift++ % 3]
                if (legs) assertTrue(week[(d + 1) % 7] != SessionKind.LONG_RUN)
            }
        }
    }

    @Test
    fun fullBodyDaysAreSpreadOutAroundRuns() {
        // 3 full-body days + 3 runs, any day: no two full-body days in a row.
        val week = WeekPlanner.layout((0..6).toList(), 3, 3, listOf(true, true, true))
        for (d in 0 until 7) {
            assertFalse(
                "Full-body days back to back: $week",
                week[d] == SessionKind.LIFT && week[(d + 1) % 7] == SessionKind.LIFT,
            )
        }
    }
}
