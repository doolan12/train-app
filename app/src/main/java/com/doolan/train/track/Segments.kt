package com.doolan.train.track

import com.doolan.train.route.LatLng
import kotlinx.serialization.Serializable
import kotlin.math.cos
import kotlin.math.floor

/** A stretch you run often and want to time, like Strava segments but just for you. */
@Serializable
data class Segment(
    val id: String,
    val name: String,
    val start: LatLng,
    val end: LatLng,
    val distanceKm: Double,
    val path: List<LatLng> = emptyList(),
)

/** One time on a segment. */
data class Effort(val trackId: String, val seconds: Int)

object Segments {
    /** How close you must pass to the start and finish (GPS is only good to about 10–20 m). */
    const val MATCH_M = 30.0

    /** Cuts a segment out of a track between two distances (in km from the start). */
    fun fromTrack(id: String, name: String, points: List<TrackPoint>, fromKm: Double, toKm: Double): Segment? {
        val dist = TrackMath.cumulative(points)
        val i = dist.indexOfFirst { it >= fromKm * 1000 }.takeIf { it >= 0 } ?: return null
        val j = dist.indexOfFirst { it >= toKm * 1000 }.let { if (it < 0) points.lastIndex else it }
        if (j <= i) return null
        val part = points.subList(i, j + 1)
        return Segment(
            id = id,
            name = name,
            start = LatLng(part.first().lat, part.first().lng),
            end = LatLng(part.last().lat, part.last().lng),
            distanceKm = (dist[j] - dist[i]) / 1000,
            path = part.map { LatLng(it.lat, it.lng) },
        )
    }

    /**
     * Your fastest pass along [segment] in one run, or null if you didn't run it.
     * You must pass near the start, then near the end, covering about the same distance (±15%).
     */
    fun effort(segment: Segment, track: Track): Effort? {
        val pts = track.points
        if (pts.size < 2) return null
        val dist = TrackMath.cumulative(pts)
        val want = segment.distanceKm * 1000
        var best: Int? = null
        for (i in pts.indices) {
            if (TrackMath.metres(pts[i].lat, pts[i].lng, segment.start.lat, segment.start.lng) > MATCH_M) continue
            for (j in i + 1 until pts.size) {
                val covered = dist[j] - dist[i]
                if (covered > want * 1.15) break
                if (covered < want * 0.85) continue
                if (TrackMath.metres(pts[j].lat, pts[j].lng, segment.end.lat, segment.end.lng) <= MATCH_M) {
                    val sec = pts[j].s - pts[i].s
                    if (sec > 0 && (best == null || sec < best)) best = sec
                    break
                }
            }
        }
        return best?.let { Effort(track.id, it) }
    }

    /** Every time you've run [segment], oldest first. */
    fun efforts(segment: Segment, tracks: List<Track>): List<Effort> =
        tracks.sortedBy { it.id }.mapNotNull { effort(segment, it) }

    // ---- Where you've been (for the heatmap and new streets) ----

    /** About 50 m squares, as keys. */
    fun cell(lat: Double, lng: Double): Long {
        val y = floor(lat / 0.00045).toLong()
        val x = floor(lng * cos(Math.toRadians(lat)) / 0.00045).toLong()
        return y * 10_000_000L + x
    }

    /** The squares a line passes through, filling in every 25 m between points (straight roads have few points). */
    fun cellsAlong(points: List<LatLng>): Set<Long> {
        val out = HashSet<Long>()
        points.forEachIndexed { i, p ->
            out += cell(p.lat, p.lng)
            if (i == 0) return@forEachIndexed
            val a = points[i - 1]
            val steps = (TrackMath.metres(a.lat, a.lng, p.lat, p.lng) / 25).toInt()
            for (k in 1 until steps) {
                val f = k.toDouble() / steps
                out += cell(a.lat + (p.lat - a.lat) * f, a.lng + (p.lng - a.lng) * f)
            }
        }
        return out
    }

    /** Every 50 m square you've run through (not joining across pauses). */
    fun covered(tracks: List<Track>): Set<Long> {
        val out = HashSet<Long>()
        for (t in tracks) {
            var part = mutableListOf<LatLng>()
            for (p in t.points) {
                if (p.gap) {
                    out += cellsAlong(part)
                    part = mutableListOf()
                }
                part += LatLng(p.lat, p.lng)
            }
            out += cellsAlong(part)
        }
        return out
    }

    /** Share of a route (0 to 1) through squares you've never run. */
    fun newShare(route: List<LatLng>, covered: Set<Long>): Double {
        val cells = cellsAlong(route)
        if (cells.isEmpty()) return 0.0
        return cells.count { it !in covered }.toDouble() / cells.size
    }

    /** About how many km of different ground you've covered (each 50 m square counted once). */
    fun uniqueKm(covered: Set<Long>): Double = covered.size * 0.05
}
