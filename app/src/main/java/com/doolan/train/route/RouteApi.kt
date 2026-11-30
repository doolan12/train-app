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

/** A loop that starts and finishes at the same place. */
data class Route(val points: List<LatLng>, val distanceKm: Double, val climbM: Int?)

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
    suspend fun loop(start: LatLng, km: Double, seed: Int, apiKey: String): Route {
        var askM = km * 1000
        var best = request(start, askM, seed, apiKey)
        var last = best
        repeat(MAX_TRIES - 1) {
            if (abs(best.distanceKm - km) / km <= CLOSE_ENOUGH) return best
            askM = adjustedLengthM(km, last.distanceKm, askM)
            last = runCatching { request(start, askM, seed, apiKey) }.getOrNull() ?: return best
            if (abs(last.distanceKm - km) < abs(best.distanceKm - km)) best = last
        }
        return best
    }

    private suspend fun request(start: LatLng, lengthM: Double, seed: Int, apiKey: String): Route =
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
                conn.outputStream.use { it.write(requestBody(start, lengthM, seed).toByteArray()) }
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

    fun requestBody(start: LatLng, lengthM: Double, seed: Int): String = buildJsonObject {
        putJsonArray("coordinates") {
            addJsonArray {
                add(start.lng)
                add(start.lat)
            }
        }
        put("elevation", true)
        putJsonObject("options") {
            putJsonObject("round_trip") {
                put("length", lengthM.roundToInt())
                put("points", 5)
                put("seed", seed)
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
        val points = coords.mapNotNull { c ->
            val a = c as? JsonArray ?: return@mapNotNull null
            val lng = (a.getOrNull(0) as? JsonPrimitive)?.content?.toDoubleOrNull()
            val lat = (a.getOrNull(1) as? JsonPrimitive)?.content?.toDoubleOrNull()
            if (lat == null || lng == null) null else LatLng(lat, lng)
        }
        if (points.size < 2) return null
        val props = feature["properties"] as? JsonObject ?: return null
        val summary = props["summary"] as? JsonObject
        val metres = (summary?.get("distance") as? JsonPrimitive)?.content?.toDoubleOrNull() ?: return null
        val ascent = (props["ascent"] as? JsonPrimitive)?.content?.toDoubleOrNull()
        return Route(points, metres / 1000.0, ascent?.roundToInt())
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
     * A Google Maps walking link that follows the loop: start, up to [maxStops] points along it, back to start.
     * Google Maps then gives turn-by-turn directions.
     */
    fun googleMapsUrl(route: Route, maxStops: Int = 8): String {
        val start = route.points.first()
        val inner = route.points.drop(1).dropLast(1)
        val stops = if (inner.isEmpty()) {
            emptyList()
        } else {
            (1..maxStops).map { i -> inner[((inner.size - 1) * i / (maxStops + 1.0)).roundToInt()] }.distinct()
        }
        fun f(p: LatLng) = String.format(Locale.ROOT, "%.6f,%.6f", p.lat, p.lng)
        return "https://www.google.com/maps/dir/?api=1&origin=${f(start)}&destination=${f(start)}" +
            (if (stops.isEmpty()) "" else "&waypoints=" + stops.joinToString("%7C") { f(it) }) +
            "&travelmode=walking"
    }
}
