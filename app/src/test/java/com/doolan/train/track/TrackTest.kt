package com.doolan.train.track

import com.doolan.train.route.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackTest {

    // About 0.0009° of latitude = 100 m.
    private val degPer100m = 100.0 / 111_195.0

    /** A straight run north at a steady pace: one point every 100 m. */
    private fun straight(km: Double, secPerKm: Int, startLat: Double = -33.92): List<TrackPoint> {
        val n = (km * 10).toInt()
        return (0..n).map { i -> TrackPoint(startLat + i * degPer100m, 151.18, i * secPerKm / 10, alt = 10.0) }
    }

    @Test
    fun distanceAndTime() {
        val pts = straight(5.0, 300)
        assertEquals(5.0, TrackMath.distanceKm(pts), 0.02)
        assertEquals(1500, TrackMath.movingSeconds(pts))
    }

    @Test
    fun pausesDontAddDistance() {
        val a = straight(1.0, 300)
        // Walked 500 m north while paused, then ran another 1 km.
        val b = straight(1.0, 300, startLat = a.last().lat + 5 * degPer100m)
            .mapIndexed { i, p -> p.copy(s = a.last().s + p.s, gap = i == 0) }
        assertEquals(2.0, TrackMath.distanceKm(a + b), 0.02)
    }

    @Test
    fun splitsPerKilometre() {
        val splits = TrackMath.splits(straight(3.5, 300))
        assertEquals(4, splits.size)
        splits.take(3).forEach { assertEquals(300.0, it.paceSec.toDouble(), 3.0) }
        assertEquals(0.5, splits.last().km, 0.02)
    }

    @Test
    fun bestFiveKmInsideALongerRun() {
        // 2 km slow, 5 km fast, 1 km slow.
        val slow1 = straight(2.0, 360)
        val fast = straight(5.0, 270, startLat = slow1.last().lat).drop(1).map { it.copy(s = slow1.last().s + it.s) }
        val slow2 = straight(1.0, 360, startLat = fast.last().lat).drop(1).map { it.copy(s = fast.last().s + it.s) }
        val best = TrackMath.bestEffortSec(slow1 + fast + slow2, 5.0)!!
        assertEquals(1350.0, best.toDouble(), 10.0)
        assertNull(TrackMath.bestEffortSec(slow1, 5.0))
    }

    @Test
    fun climbIgnoresSmallWobbles() {
        val pts = listOf(10.0, 11.0, 10.5, 15.0, 14.0, 20.0, 12.0, 16.0).mapIndexed { i, a ->
            TrackPoint(-33.92 + i * degPer100m, 151.18, i * 30, alt = a)
        }
        // 10 → 15 (+5), 14 → 20 (+6), 12 → 16 (+4) = 15
        assertEquals(15, TrackMath.climbM(pts))
    }

    @Test
    fun gpsJumpsAndBadFixesAreIgnored() {
        val last = TrackPoint(-33.92, 151.18, 100)
        assertFalse(TrackMath.accept(last, -33.92 + 10 * degPer100m, 151.18, 101, 5f)) // 1 km in 1 s
        assertFalse(TrackMath.accept(last, -33.92 + degPer100m / 10, 151.18, 105, 60f)) // poor accuracy
        assertTrue(TrackMath.accept(last, -33.92 + degPer100m / 5, 151.18, 105, 8f)) // 20 m in 5 s
    }

    @Test
    fun personalBestsAcrossRuns() {
        val a = Track("2026-11-01T07:00:00", straight(5.0, 300))
        val b = Track("2026-11-08T07:00:00", straight(5.0, 290))
        val pbs = TrackMath.personalBests(listOf(a, b))
        assertEquals("2026-11-08T07:00:00", pbs[5.0]!!.trackId)
        assertEquals(290.0, pbs[1.0]!!.seconds.toDouble(), 3.0)
        assertNull(pbs[10.0])
    }

    @Test
    fun distanceFromARoute() {
        val route = listOf(LatLng(-33.92, 151.18), LatLng(-33.91, 151.18))
        assertEquals(0.0, RouteFollow.distanceToRouteM(-33.915, 151.18, route), 1.0)
        // 0.0005° of longitude at this latitude ≈ 46 m.
        val away = RouteFollow.distanceToRouteM(-33.915, 151.1805, route)
        assertTrue("$away", away in 40.0..52.0)
    }

    @Test
    fun segmentsAreTimedOnLaterRuns() {
        val first = Track("2026-11-01T07:00:00", straight(3.0, 300))
        val seg = Segments.fromTrack("s1", "Middle km", first.points, 1.0, 2.0)!!
        assertEquals(1.0, seg.distanceKm, 0.02)
        assertEquals(300.0, Segments.effort(seg, first)!!.seconds.toDouble(), 5.0)

        // A faster run over the same ground.
        val second = Track("2026-11-08T07:00:00", straight(3.0, 270))
        val efforts = Segments.efforts(seg, listOf(second, first))
        assertEquals(listOf("2026-11-01T07:00:00", "2026-11-08T07:00:00"), efforts.map { it.trackId })
        assertEquals(270.0, efforts.last().seconds.toDouble(), 5.0)

        // A run somewhere else doesn't count.
        val elsewhere = Track("2026-11-09T07:00:00", straight(3.0, 300, startLat = -33.80))
        assertNull(Segments.effort(seg, elsewhere))
    }

    @Test
    fun newStreetsShare() {
        val ran = Segments.covered(listOf(Track("a", straight(2.0, 300))))
        val same = straight(2.0, 300).map { LatLng(it.lat, it.lng) }
        val other = straight(2.0, 300, startLat = -33.80).map { LatLng(it.lat, it.lng) }
        assertEquals(0.0, Segments.newShare(same, ran), 0.01)
        assertEquals(1.0, Segments.newShare(other, ran), 0.01)
        assertTrue(Segments.uniqueKm(ran) in 1.5..3.0)
    }

    @Test
    fun coachSaysSpeedUpOrEaseOff() {
        val range = 375 to 420 // 6:15-7:00 /km
        assertEquals(PaceAdvice.SPEED_UP, RunCoach.advice(440, range))
        assertEquals(PaceAdvice.SLOW_DOWN, RunCoach.advice(340, range))
        assertEquals(PaceAdvice.ON_PACE, RunCoach.advice(400, range))
        assertEquals(PaceAdvice.ON_PACE, RunCoach.advice(424, range)) // within 5 s leeway
        assertNull(RunCoach.advice(400, null))
    }

    @Test
    fun coachKmLineReadsNaturally() {
        val line = RunCoach.kmLine(3, 1025, 341, 375 to 420)
        assertEquals("3 kilometres. Time 17 minutes 5 seconds. Last kilometre 5 41. Ease off. Aim for 6 15 or slower.", line)
        assertTrue(RunCoach.kmLine(1, 400, 400, 375 to 420).startsWith("1 kilometre. "))
        assertTrue(RunCoach.kmLine(1, 400, 400, 375 to 420).endsWith("Right on pace."))
        assertTrue(RunCoach.kmLine(2, 900, 450, 375 to 420).contains("Pick up the pace. Aim for 7 minutes or quicker."))
        assertTrue(RunCoach.kmLine(2, 900, 450, null).endsWith("Last kilometre 7 30."))
    }

    @Test
    fun coachHalfwayNudgeOnlyWhenOffPace() {
        assertNull(RunCoach.halfLine(400, 375 to 420))
        assertEquals("Running 7 30. Speed up a little.", RunCoach.halfLine(450, 375 to 420))
        assertEquals("1 hour 2 minutes 5 seconds", RunCoach.spokenDuration(3725))
        assertEquals("5 oh 5", RunCoach.spokenPace(305))
    }

    @Test
    fun coachSkipsMixedPaceRuns() {
        val goal = com.doolan.train.training.RunTarget.HALF
        assertNull(RunCoach.target(com.doolan.train.training.RunType.TEMPO, goal, 5.0, 1500))
        assertNull(RunCoach.target(com.doolan.train.training.RunType.EASY, goal, null, null))
        assertTrue(RunCoach.target(com.doolan.train.training.RunType.EASY, goal, 5.0, 1500) != null)
    }
}
