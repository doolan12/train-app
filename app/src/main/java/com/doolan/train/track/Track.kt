package com.doolan.train.track

import kotlinx.serialization.Serializable
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One GPS fix. [s] is moving time in seconds since the start (pauses not counted).
 * [gap] marks the first point after a pause, so no distance is counted across the pause.
 */
@Serializable
data class TrackPoint(
    val lat: Double,
    val lng: Double,
    val s: Int,
    val alt: Double? = null,
    val gap: Boolean = false,
)

/** A recorded run. [id] is the local start time, e.g. "2026-11-30T18:05:12". */
@Serializable
data class Track(val id: String, val points: List<TrackPoint>)

/** Time for one kilometre (the last one may be partial: [km] < 1). */
data class Split(val number: Int, val km: Double, val seconds: Int) {
    val paceSec: Int get() = if (km > 0) (seconds / km).roundToInt() else 0
}

/** A fastest stretch within a run, e.g. your best 5 km. */
data class BestEffort(val km: Double, val seconds: Int, val trackId: String)

object TrackMath {
    private const val EARTH_M = 6_371_000.0

    /** Metres between two points. */
    fun metres(aLat: Double, aLng: Double, bLat: Double, bLng: Double): Double {
        val dLat = Math.toRadians(bLat - aLat)
        val dLng = Math.toRadians(bLng - aLng)
        val h = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLng / 2).let { it * it }
        return 2 * EARTH_M * asin(sqrt(min(1.0, h)))
    }

    fun metres(a: TrackPoint, b: TrackPoint) = metres(a.lat, a.lng, b.lat, b.lng)

    /** Distance from the start to each point, in metres. Nothing is counted across pauses. */
    fun cumulative(points: List<TrackPoint>): List<Double> {
        var total = 0.0
        return points.mapIndexed { i, p ->
            if (i > 0 && !p.gap) total += metres(points[i - 1], p)
            total
        }
    }

    fun distanceKm(points: List<TrackPoint>): Double = (cumulative(points).lastOrNull() ?: 0.0) / 1000

    fun movingSeconds(points: List<TrackPoint>): Int = points.lastOrNull()?.s ?: 0

    /** Time for each whole kilometre, plus the part-kilometre at the end. */
    fun splits(points: List<TrackPoint>): List<Split> {
        if (points.size < 2) return emptyList()
        val dist = cumulative(points)
        val out = mutableListOf<Split>()
        var lastSec = 0.0
        var nextKm = 1
        for (i in 1 until points.size) {
            while (dist[i] >= nextKm * 1000.0) {
                // Where between the two points the km mark falls.
                val span = dist[i] - dist[i - 1]
                val f = if (span > 0) (nextKm * 1000.0 - dist[i - 1]) / span else 1.0
                val sec = points[i - 1].s + f * (points[i].s - points[i - 1].s)
                out += Split(nextKm, 1.0, (sec - lastSec).roundToInt())
                lastSec = sec
                nextKm++
            }
        }
        val rest = (dist.last() - (nextKm - 1) * 1000.0) / 1000
        if (rest >= 0.05) out += Split(nextKm, rest, (points.last().s - lastSec).roundToInt())
        return out
    }

    /** Metres climbed, ignoring wobbles under 3 m (GPS height is noisy). */
    fun climbM(points: List<TrackPoint>): Int {
        var climb = 0.0
        var base: Double? = null
        for (p in points) {
            val a = p.alt ?: continue
            val b = base
            if (b == null || a < b) {
                base = a
            } else if (a - b >= 3) {
                climb += a - b
                base = a
            }
        }
        return climb.roundToInt()
    }

    /** Fastest time over [km] anywhere in the run, or null if the run is shorter. */
    fun bestEffortSec(points: List<TrackPoint>, km: Double): Int? {
        val dist = cumulative(points)
        // 5 m of leeway, so a run measured at 4,999.99 m still counts as a 5 km.
        val target = km * 1000 - 5
        if (dist.isEmpty() || dist.last() < target) return null
        var best = Int.MAX_VALUE
        var j = 0
        for (i in points.indices) {
            if (j <= i) j = i + 1
            while (j < points.size && dist[j] - dist[i] < target) j++
            if (j >= points.size) break
            val span = dist[j] - dist[j - 1]
            val f = if (span > 0) (target - (dist[j - 1] - dist[i])) / span else 1.0
            val sec = points[j - 1].s + f * (points[j].s - points[j - 1].s) - points[i].s
            best = min(best, sec.roundToInt())
        }
        return best.takeIf { it != Int.MAX_VALUE }
    }

    /** Pace (seconds per km) at each point, smoothed over about 200 m. */
    fun paces(points: List<TrackPoint>): List<Int?> {
        val dist = cumulative(points)
        return points.indices.map { i ->
            if (i == 0) return@map null
            var k = i
            while (k > 0 && dist[i] - dist[k] < 200) k--
            val d = dist[i] - dist[k]
            val t = points[i].s - points[k].s
            if (d < 50 || t <= 0) null else (t / (d / 1000)).roundToInt()
        }
    }

    /** Fixes less sure than this (in metres) aren't used for distance. */
    const val MAX_ACCURACY_M = 35f

    /** Whether a new GPS fix is good enough to keep (not a jump, poor accuracy or standing-still jitter). */
    fun accept(last: TrackPoint?, lat: Double, lng: Double, s: Int, accuracyM: Float?): Boolean {
        if (accuracyM != null && accuracyM > MAX_ACCURACY_M) return false
        if (last == null) return true
        val d = metres(last.lat, last.lng, lat, lng)
        val dt = max(1, s - last.s)
        if (d / dt > 12) return false // faster than 43 km/h: a GPS jump, not running
        return d >= 3 || s - last.s >= 10
    }

    val PB_DISTANCES = listOf(1.0, 5.0, 10.0, 21.1, 42.2)

    /** Fastest 1 km, 5 km, 10 km, half and full marathon across all tracks. */
    fun personalBests(tracks: List<Track>): Map<Double, BestEffort> {
        val out = mutableMapOf<Double, BestEffort>()
        for (t in tracks) for (km in PB_DISTANCES) {
            val sec = bestEffortSec(t.points, km) ?: continue
            val cur = out[km]
            if (cur == null || sec < cur.seconds) out[km] = BestEffort(km, sec, t.id)
        }
        return out
    }
}
