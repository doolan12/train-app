package com.doolan.train.health

import com.doolan.train.training.Measurement
import com.doolan.train.training.RunLog
import com.doolan.train.training.RunPlanner
import com.doolan.train.training.RunTarget
import com.doolan.train.training.RunType
import com.doolan.train.training.WeightLog
import com.doolan.train.training.watchText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WatchImportTest {
    private val start = LocalDate.of(2026, 11, 30)
    private val plan = RunPlanner.generate(RunTarget.TEN_K, 15.0, start, 3)

    private fun watch(id: String, date: LocalDate, km: Double) =
        WatchRun(id, date, (km * 330).toInt(), km, 20, 150, 172, "Garmin")

    @Test
    fun runsTickOffTheClosestPlannedRun() {
        val planned = plan.weeks.first().runs
        val target = planned.withIndex().maxBy { it.value.distanceKm }
        val added = WatchImport.newRunLogs(listOf(watch("a", start.plusDays(1), target.value.distanceKm + 0.3)), emptyList(), plan)
        assertEquals(1, added.size)
        assertEquals(1, added[0].week)
        assertEquals(target.index, added[0].runIndex)
        assertEquals(target.value.type, added[0].type)
        assertEquals("Garmin", added[0].source)
        assertEquals(150, added[0].avgHr)
        assertTrue(added[0].watchText().contains("avg HR 150"))
    }

    @Test
    fun farOffDistanceIsAnExtraRun() {
        val added = WatchImport.newRunLogs(listOf(watch("a", start.plusDays(1), 30.0)), emptyList(), plan)
        assertEquals(-1, added[0].runIndex)
        assertEquals(RunType.EASY, added[0].type)
    }

    @Test
    fun noDoubles() {
        val first = WatchImport.newRunLogs(listOf(watch("a", start, 5.0)), emptyList(), null)
        assertTrue(WatchImport.newRunLogs(listOf(watch("a", start, 5.0)), first, null).isEmpty())
        // Already recorded with the phone's GPS on the same day.
        val phone = RunLog(start.toString(), 1, 0, RunType.EASY, 5.0, 5.05, 1650)
        assertTrue(WatchImport.newRunLogs(listOf(watch("b", start, 5.0)), listOf(phone), null).isEmpty())
        // Short walks or warm-ups are ignored.
        assertTrue(WatchImport.newRunLogs(listOf(watch("c", start, 0.3)), emptyList(), null).isEmpty())
    }

    @Test
    fun yourOwnWeighInsWin() {
        val mine = listOf(WeightLog("2026-11-28", 81.0))
        val merged = WatchImport.mergeWeights(mine, mapOf(LocalDate.of(2026, 11, 28) to 80.2, LocalDate.of(2026, 11, 29) to 80.86))
        assertEquals(2, merged.size)
        assertEquals(81.0, merged.first { it.date == "2026-11-28" }.kg, 0.0)
        assertEquals(80.9, merged.first { it.date == "2026-11-29" }.kg, 0.0)
    }

    @Test
    fun bodyFatAddsToMeasurements() {
        val old = listOf(Measurement("2026-11-29", waistCm = 85.0))
        val merged = WatchImport.mergeBodyFat(old, mapOf(LocalDate.of(2026, 11, 29) to 18.44))
        assertEquals(1, merged.size)
        assertEquals(85.0, merged[0].waistCm!!, 0.0)
        assertEquals(18.4, merged[0].bodyFatPct!!, 0.0)
    }

    @Test
    fun readiness() {
        assertTrue(WatchImport.readiness(WatchDay(450, 52, 51, null, null))!!.good)
        val tired = WatchImport.readiness(WatchDay(320, 60, 52, null, null))!!
        assertFalse(tired.good)
        assertTrue(tired.text.contains("5h 20m"))
        assertTrue(tired.text.contains("resting heart rate 60"))
        assertNull(WatchImport.readiness(WatchDay(null, null, null, 5000, 8000)))
        assertEquals("Garmin", WatchImport.sourceName(WatchImport.GARMIN_PACKAGE))
    }
}
