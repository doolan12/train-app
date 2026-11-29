package com.doolan.train.training

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class BodyWeightTest {

    private val today = LocalDate.of(2026, 11, 29)

    @Test
    fun oneWeighInPerDayOldestFirst() {
        var list = BodyWeight.upsert(emptyList(), today, 84.0)
        list = BodyWeight.upsert(list, today.minusDays(1), 84.4)
        list = BodyWeight.upsert(list, today, 83.8) // replaces today's
        assertEquals(listOf("2026-11-28", "2026-11-29"), list.map { it.date })
        assertEquals(83.8, list.last().kg, 0.0)
    }

    @Test
    fun sevenDayAverageSmoothsDailySwings() {
        val list = listOf(
            WeightLog("2026-11-22", 90.0), // 8 days before: outside the window
            WeightLog("2026-11-23", 84.0),
            WeightLog("2026-11-26", 85.0),
            WeightLog("2026-11-29", 83.0),
        )
        assertEquals(84.0, BodyWeight.average7(list, today)!!, 1e-9)
        assertNull(BodyWeight.average7(emptyList(), today))
    }

    @Test
    fun twoWeekChange() {
        val list = listOf(
            WeightLog("2026-11-14", 85.0),
            WeightLog("2026-11-15", 85.4),
            WeightLog("2026-11-28", 84.6),
            WeightLog("2026-11-29", 84.4),
        )
        // now avg 84.5, two weeks ago (7 days to 15 Nov) avg 85.2
        assertEquals(-0.7, BodyWeight.twoWeekChange(list, today)!!, 1e-9)
        assertNull(BodyWeight.twoWeekChange(list.takeLast(2), today))
    }

    @Test
    fun chartShowsRecentWeighIns() {
        val list = listOf(WeightLog("2026-08-01", 88.0), WeightLog("2026-11-20", 84.5), WeightLog("2026-11-29", 84.0))
        val pts = BodyWeight.series(list, today)
        assertEquals(listOf(84.5, 84.0), pts.map { it.value })
        assertEquals("29/11", pts.last().label)
        assertEquals(84.3, BodyWeight.oneDecimal(84.26), 1e-9)
    }
}
