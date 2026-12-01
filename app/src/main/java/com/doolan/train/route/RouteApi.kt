package com.doolan.train.route

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@kotlinx.serialization.Serializable
data class LatLng(val lat: Double, val lng: Double)

/** A planned route. [heights] are metres above sea level along it (for the hill profile). */
data class Route(
    val points: List<LatLng>,
    val distanceKm: Double,
    val climbM: Int?,
    val heights: List<Double> = emptyList(),
    val descentM: Int? = null,
    /** Anything the runner should know, e.g. preferences couldn't be applied. */
    val note: String? = null,
)

/** How you'd like routes planned. */
@kotlinx.serialization.Serializable
data class RoutePrefs(val quiet: Boolean = false, val green: Boolean = false, val avoidSteps: Boolean = false) {
    val any: Boolean get() = quiet || green || avoidSteps
}

enum class Hills(val label: String) { ANY("Any"), FLATTER("Flatter"), HILLIER("Hillier") }

/** A route you kept, to run again. */
@kotlinx.serialization.Serializable
data class SavedRoute(
    val id: String,
    val name: String,
    val kind: String,
    val points: List<LatLng>,
    val distanceKm: Double,
    val climbM: Int? = null,
    val heights: List<Double> = emptyList(),
) {
    fun toRoute() = Route(points, distanceKm, climbM, heights)
}

class RouteException(message: String) : Exception(message)

/** Plans running loops with OpenRouteService (free key). */
object RouteApi {
    const val SIGNUP_URL = "https://openrouteservice.org/dev/#/signup"
    // OpenRouteService moved from api.openrouteservice.org (switched off 28 Sep 2026) to api.heigit.org.
    private const val URL_FOOT = "https://api.heigit.org/openrouteservice/v2/directions/foot-walking/geojson"
    private const val TIMEOUT_MS = 30_000

    /** Close enough: within this share of the distance asked for. */
    const val CLOSE_ENOUGH = 0.04

    /** Most requests for one loop (each adjusts the length asked for). Well inside the 2,000-a-day free limit. */
    const val MAX_TRIES = 4

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * A loop of about [km] from [start]. Each [seed] gives a different loop.
     * OpenRouteService's loops often come out shorter or longer than asked (4.2 km for 5 km is common),
     * so it keeps asking with the length scaled by how far off the last one was, up to [MAX_TRIES]
     * times, and returns the closest loop.
     */
    suspend fun loop(
        start: LatLng,
        km: Double,
        seed: Int,
        apiKey: String,
        prefs: RoutePrefs = RoutePrefs(),
        hills: Hills = Hills.ANY,
    ): Route = withPrefs(prefs) { p ->
        if (hills == Hills.ANY) {
            loopOnce(start, km, seed, apiKey, p, MAX_TRIES)
        } else {
            // Try three different loops and keep the flattest or hilliest that's close to the distance.
            val options = (0 until 3).mapNotNull { i ->
                runCatching { loopOnce(start, km, seed + i * 101, apiKey, p, 2) }.getOrNull()
            }
            if (options.isEmpty()) throw RouteException("Couldn't plan a route. Try again.")
            val close = options.filter { abs(it.distanceKm - km) / km <= 0.1 }.ifEmpty { options }
            if (hills == Hills.FLATTER) close.minBy { it.climbM ?: 0 } else close.maxBy { it.climbM ?: 0 }
        }
    }

    private suspend fun loopOnce(start: LatLng, km: Double, seed: Int, apiKey: String, prefs: RoutePrefs, tries: Int): Route {
        var askM = km * 1000
        var best = post(requestBody(start, askM, seed, prefs), apiKey)
        var last = best
        repeat(tries - 1) {
            if (abs(best.distanceKm - km) / km <= CLOSE_ENOUGH) return best
            askM = adjustedLengthM(km, last.distanceKm, askM)
            last = runCatching { post(requestBody(start, askM, seed, prefs), apiKey) }.getOrNull() ?: return best
            if (abs(last.distanceKm - km) < abs(best.distanceKm - km)) best = last
        }
        return best
    }

    /**
     * Out and back: run half the distance, turn round and come back the same way. Picks a direction from
     * [seed], then adjusts how far out to go until the total is close to [km].
     */
    suspend fun outAndBack(start: LatLng, km: Double, seed: Int, apiKey: String, prefs: RoutePrefs = RoutePrefs()): Route =
        withPrefs(prefs) { p ->
            var bearing = (seed * 137 % 360).toDouble()
            var crowM = km * 1000 / 2 * 0.7
            var best: Route? = null
            var failures = 0
            var tries = 0
            while (tries < MAX_TRIES + 2 && failures < 3) {
                tries++
                val dest = project(start, crowM, bearing)
                val one = runCatching { post(pathBody(listOf(start, dest), p), apiKey) }.getOrElse {
                    failures++
                    bearing = (bearing + 45) % 360 // that way ends somewhere you can't run (water, a fence); turn
                    null
                } ?: continue
                val there = doubled(one)
                if (best == null || abs(there.distanceKm - km) < abs(best.distanceKm - km)) best = there
                if (abs(there.distanceKm - km) / km <= CLOSE_ENOUGH) break
                crowM = (crowM * km / there.distanceKm.coerceAtLeast(0.1)).coerceIn(crowM * 0.5, crowM * 1.5)
            }
            best ?: throw RouteException("Couldn't find an out-and-back from here. Try a loop instead.")
        }

    /** A route along the roads and paths through [points] in order (for drawing your own). */
    suspend fun through(points: List<LatLng>, apiKey: String, prefs: RoutePrefs = RoutePrefs()): Route =
        withPrefs(prefs) { p -> post(pathBody(points, p), apiKey) }

    /** Goes there and back on the same path. */
    fun doubled(one: Route): Route = Route(
        points = one.points + one.points.reversed().drop(1),
        distanceKm = one.distanceKm * 2,
        climbM = (one.climbM ?: 0) + (one.descentM ?: 0),
        heights = if (one.heights.isEmpty()) emptyList() else one.heights + one.heights.reversed().drop(1),
        descentM = (one.climbM ?: 0) + (one.descentM ?: 0),
    )

    /** A point [metres] away from [from] in compass direction [bearing] (0 = north). */
    fun project(from: LatLng, metres: Double, bearing: Double): LatLng {
        val b = Math.toRadians(bearing)
        val dLat = metres * kotlin.math.cos(b) / 111_320.0
        val dLng = metres * kotlin.math.sin(b) / (111_320.0 * kotlin.math.cos(Math.toRadians(from.lat)))
        return LatLng(from.lat + dLat, from.lng + dLng)
    }

    /** Tries with your preferences; if the service won't accept them, plans a normal route and says so. */
    private suspend fun withPrefs(prefs: RoutePrefs, plan: suspend (RoutePrefs) -> Route): Route {
        if (!prefs.any) return plan(prefs)
        return try {
            plan(prefs)
        } catch (e: RouteException) {
            if (e.message?.contains("key") == true || e.message?.contains("free routes") == true) throw e
            plan(RoutePrefs()).copy(note = "Your route preferences couldn't be used here, so this is a standard route.")
        }
    }

    private suspend fun post(body: String, apiKey: String): Route =
        withContext(Dispatchers.IO) {
            val conn = URL(URL_FOOT).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = TIMEOUT_MS
                conn.readTimeout = TIMEOUT_MS
                conn.doOutput = true
                conn.setRequestProperty("Authorization", apiKey)
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept", "application/geo+json, application/json")
                conn.outputStream.use { it.write(body.toByteArray()) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) throw RouteException(friendlyError(code, text))
                parseRoute(text) ?: throw RouteException("The route service sent back something unreadable. Try again.")
            } catch (e: RouteException) {
                throw e
            } catch (e: Exception) {
                throw RouteException("Couldn't reach the route service. Check your internet and try again.")
            } finally {
                conn.disconnect()
            }
        }

    // ---- Pure parts (tested without the internet) ----

    fun requestBody(start: LatLng, lengthM: Double, seed: Int, prefs: RoutePrefs = RoutePrefs()): String =
        body(listOf(start), prefs, roundTrip = Triple(lengthM.roundToInt(), 5, seed))

    /** A route from the first point through the rest. */
    fun pathBody(points: List<LatLng>, prefs: RoutePrefs = RoutePrefs()): String = body(points, prefs, roundTrip = null)

    private fun body(points: List<LatLng>, prefs: RoutePrefs, roundTrip: Triple<Int, Int, Int>?): String = buildJsonObject {
        putJsonArray("coordinates") {
            points.forEach { p ->
                addJsonArray {
                    add(p.lng)
                    add(p.lat)
                }
            }
        }
        put("elevation", true)
        if (roundTrip != null || prefs.any) {
            putJsonObject("options") {
                roundTrip?.let { (length, count, seed) ->
                    putJsonObject("round_trip") {
                        put("length", length)
                        put("points", count)
                        put("seed", seed)
                    }
                }
                if (prefs.avoidSteps) putJsonArray("avoid_features") { add("steps") }
                if (prefs.quiet || prefs.green) {
                    putJsonObject("profile_params") {
                        putJsonObject("weightings") {
                            if (prefs.quiet) put("quiet", 1.0)
                            if (prefs.green) put("green", 1.0)
                        }
                    }
                }
            }
        }
    }.toString()

    /** Asks for more or less to land closer to [targetKm], given the [gotKm] the first ask gave. */
    fun adjustedLengthM(targetKm: Double, gotKm: Double, askedM: Double): Double =
        if (gotKm <= 0) askedM else (askedM * targetKm / gotKm).coerceIn(askedM * 0.5, askedM * 1.5)

    fun parseRoute(text: String): Route? {
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val feature = (root["features"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val coords = (feature["geometry"] as? JsonObject)?.get("coordinates") as? JsonArray ?: return null
        val heights = mutableListOf<Double>()
        val points = coords.mapNotNull { c ->
            val a = c as? JsonArray ?: return@mapNotNull null
            val lng = (a.getOrNull(0) as? JsonPrimitive)?.content?.toDoubleOrNull()
            val lat = (a.getOrNull(1) as? JsonPrimitive)?.content?.toDoubleOrNull()
            (a.getOrNull(2) as? JsonPrimitive)?.content?.toDoubleOrNull()?.let { heights += it }
            if (lat == null || lng == null) null else LatLng(lat, lng)
        }
        if (points.size < 2) return null
        val props = feature["properties"] as? JsonObject ?: return null
        val summary = props["summary"] as? JsonObject
        val metres = (summary?.get("distance") as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return null
        val ascent = (props["ascent"] as? JsonPrimitive)?.content?.toDoubleOrNull()
        val descent = (props["descent"] as? JsonPrimitive)?.content?.toDoubleOrNull()
        return Route(
            points, metres / 1000.0, ascent?.roundToInt(),
            heights = if (heights.size == points.size) heights else emptyList(),
            descentM = descent?.roundToInt(),
        )
    }

    fun friendlyError(code: Int, text: String): String {
        val message = runCatching {
            when (val err = (json.parseToJsonElement(text) as JsonObject)["error"]) {
                is JsonObject -> (err["message"] as? JsonPrimitive)?.content
                is JsonPrimitive -> err.content
                else -> null
            }
        }.getOrNull()
        return when {
            code == 401 || code == 403 -> "The route service didn't accept your key. Check it in Route settings."
            code == 429 -> "You've used today's free routes. Try again tomorrow."
            code == 410 -> "The route service has moved. Update the app to the latest version."
            message?.contains("routable point", ignoreCase = true) == true ->
                "Your start point isn't near a footpath or road the map knows. Move a little and try again."
            message != null -> "The route service said: $message"
            else -> "The route service had a problem (error $code). Try again."
        }
    }

    /**
     * A Google Maps walking link that follows the route: up to [maxStops] points along it, finishing at the
     * end (or back at the start for a loop). Google Maps then gives spoken turn-by-turn directions.
     * With [fromHere], the start is left out so Google Maps starts from wherever you are standing.
     */
    fun googleMapsUrl(route: Route, maxStops: Int = 8, fromHere: Boolean = false): String =
        googleMapsUrl(route.points, maxStops, fromHere)

    fun googleMapsUrl(points: List<LatLng>, maxStops: Int = 8, fromHere: Boolean = false): String {
        val start = points.first()
        val end = points.last()
        val loop = distanceM(start, end) < 150.0
        val finish = if (loop) start else end
        val inner = points.drop(1).dropLast(1)
        val stops = if (inner.isEmpty()) {
            emptyList()
        } else {
            (1..maxStops).map { i -> inner[((inner.size - 1) * i / (maxStops + 1.0)).roundToInt()] }.distinct()
        }
        fun f(p: LatLng) = String.format(Locale.ROOT, "%.6f,%.6f", p.lat, p.lng)
        return "https://www.google.com/maps/dir/?api=1" +
            (if (fromHere) "" else "&origin=${f(start)}") +
            "&destination=${f(finish)}" +
            (if (stops.isEmpty()) "" else "&waypoints=" + stops.joinToString("%7C") { f(it) }) +
            "&travelmode=walking"
    }

    private fun distanceM(a: LatLng, b: LatLng): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLng = Math.toRadians(b.lng - a.lng)
        val h = Math.sin(dLat / 2).let { it * it } +
            Math.cos(Math.toRadians(a.lat)) * Math.cos(Math.toRadians(b.lat)) * Math.sin(dLng / 2).let { it * it }
        return 2 * r * Math.asin(Math.sqrt(h))
    }
}
