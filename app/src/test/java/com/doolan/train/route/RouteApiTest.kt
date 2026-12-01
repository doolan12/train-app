package com.doolan.train.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteApiTest {

    private val start = LatLng(-33.9249, 151.1869)

    @Test
    fun requestAsksForALoopFromTheStart() {
        val body = RouteApi.requestBody(start, 5000.4, 7)
        assertTrue(body, body.contains("\"coordinates\":[[151.1869,-33.9249]]"))
        assertTrue(body, body.contains("\"length\":5000"))
        assertTrue(body, body.contains("\"seed\":7"))
        assertTrue(body, body.contains("\"elevation\":true"))
    }

    private val reply = """
        {"type":"FeatureCollection","features":[{"type":"Feature",
          "properties":{"ascent":42.6,"descent":42.1,"summary":{"distance":5123.4,"duration":3600}},
          "geometry":{"type":"LineString","coordinates":[
            [151.1869,-33.9249,10.0],[151.1900,-33.9260,12.0],[151.1950,-33.9230,15.0],[151.1869,-33.9249,10.0]
          ]}}]}
    """.trimIndent()

    @Test
    fun readsTheRoute() {
        val r = RouteApi.parseRoute(reply)!!
        assertEquals(4, r.points.size)
        assertEquals(-33.9249, r.points[0].lat, 1e-9)
        assertEquals(151.1869, r.points[0].lng, 1e-9)
        assertEquals(5.1234, r.distanceKm, 1e-6)
        assertEquals(43, r.climbM)
        assertNull(RouteApi.parseRoute("{}"))
        assertNull(RouteApi.parseRoute("not json"))
    }

    @Test
    fun adjustsTheLengthTowardsTheTarget() {
        assertEquals(4000.0, RouteApi.adjustedLengthM(5.0, 6.25, 5000.0), 0.1)
        assertEquals(7500.0, RouteApi.adjustedLengthM(5.0, 1.0, 5000.0), 0.1) // capped at 1.5x
        assertEquals(5000.0, RouteApi.adjustedLengthM(5.0, 0.0, 5000.0), 0.1)
    }

    @Test
    fun errorsAreInPlainEnglish() {
        assertTrue(RouteApi.friendlyError(403, "").contains("key"))
        assertTrue(RouteApi.friendlyError(429, "").contains("Try again tomorrow"))
        val far = """{"error":{"code":2010,"message":"Could not find routable point within a radius of 350.0 meters"}}"""
        assertTrue(RouteApi.friendlyError(404, far).contains("footpath"))
        assertTrue(RouteApi.friendlyError(500, "{\"error\":\"Oops\"}").contains("Oops"))
    }

    @Test
    fun googleMapsLinkLoopsBackToTheStart() {
        val url = RouteApi.googleMapsUrl(RouteApi.parseRoute(reply)!!)
        assertTrue(url, url.startsWith("https://www.google.com/maps/dir/?api=1&origin=-33.924900,151.186900"))
        assertTrue(url, url.contains("&destination=-33.924900,151.186900"))
        assertTrue(url, url.contains("&waypoints="))
        assertTrue(url, url.endsWith("&travelmode=walking"))
    }

    @Test
    fun preferencesGoIntoTheRequest() {
        val body = RouteApi.requestBody(start, 5000.0, 3, RoutePrefs(quiet = true, green = true, avoidSteps = true))
        assertTrue(body, body.contains("\"avoid_features\":[\"steps\"]"))
        assertTrue(body, body.contains("\"quiet\":1.0"))
        assertTrue(body, body.contains("\"green\":1.0"))
        assertTrue(body, body.contains("\"round_trip\""))
        val plain = RouteApi.pathBody(listOf(start, LatLng(-33.92, 151.19)))
        assertTrue(plain, !plain.contains("options"))
        assertTrue(plain, plain.contains("[[151.1869,-33.9249],[151.19,-33.92]]"))
    }

    @Test
    fun outAndBackDoublesThePath() {
        val one = RouteApi.parseRoute(reply)!!.copy(descentM = 40)
        val both = RouteApi.doubled(one)
        assertEquals(one.distanceKm * 2, both.distanceKm, 1e-9)
        assertEquals(one.points.size * 2 - 1, both.points.size)
        assertEquals(one.points.first(), both.points.last())
        assertEquals(43 + 40, both.climbM)
    }

    @Test
    fun projectsAPointInADirection() {
        val north = RouteApi.project(start, 1000.0, 0.0)
        assertEquals(start.lat + 1000 / 111_320.0, north.lat, 1e-6)
        assertEquals(start.lng, north.lng, 1e-9)
        val east = RouteApi.project(start, 1000.0, 90.0)
        assertTrue(east.lng > start.lng)
    }

    @Test
    fun heightsAreReadWithTheRoute() {
        val r = RouteApi.parseRoute(reply)!!
        assertEquals(listOf(10.0, 12.0, 15.0, 10.0), r.heights)
    }

    @Test
    fun googleMapsOneWayRouteFinishesAtTheEnd() {
        val pts = listOf(LatLng(-33.95, 151.00), LatLng(-33.94, 151.03), LatLng(-33.93, 151.06), LatLng(-33.92, 151.09))
        val url = RouteApi.googleMapsUrl(pts, fromHere = true)
        assertTrue(url, url.contains("&destination=-33.920000,151.090000"))
        assertTrue(url, !url.contains("origin="))
        assertTrue(url, url.contains("&waypoints="))
    }
}
