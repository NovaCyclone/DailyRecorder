package com.example.dailyrecorder.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GeoMathTest {

    private val centerLatitude = 31.274321
    private val centerLongitude = 120.138049

    @Test
    fun `distance from a point to itself is zero`() {
        assertEquals(
            0.0,
            GeoMath.distanceMeters(centerLatitude, centerLongitude, centerLatitude, centerLongitude),
            0.000001
        )
    }

    @Test
    fun `one degree of latitude is about 111 km`() {
        val distance = GeoMath.distanceMeters(0.0, 0.0, 1.0, 0.0)

        assertTrue("was $distance", abs(distance - 111_195.0) < 100.0)
    }

    @Test
    fun `a point four kilometers away is inside the five kilometer range`() {
        val (latitude, longitude) = GeoMath.destination(
            centerLatitude,
            centerLongitude,
            bearingDegrees = 45.0,
            distanceMeters = 4_000.0
        )

        assertTrue(
            GeoMath.isWithinRange(
                centerLatitude,
                centerLongitude,
                latitude,
                longitude,
                5_000.0
            )
        )
    }

    @Test
    fun `a point six kilometers away is outside the five kilometer range`() {
        val (latitude, longitude) = GeoMath.destination(
            centerLatitude,
            centerLongitude,
            bearingDegrees = 200.0,
            distanceMeters = 6_000.0
        )

        assertFalse(
            GeoMath.isWithinRange(
                centerLatitude,
                centerLongitude,
                latitude,
                longitude,
                5_000.0
            )
        )
    }

    @Test
    fun `destination lies exactly the requested distance away`() {
        val (latitude, longitude) = GeoMath.destination(
            centerLatitude,
            centerLongitude,
            bearingDegrees = 123.0,
            distanceMeters = 5_000.0
        )

        val distance = GeoMath.distanceMeters(
            centerLatitude,
            centerLongitude,
            latitude,
            longitude
        )
        assertTrue("was $distance", abs(distance - 5_000.0) < 1.0)
    }

    @Test
    fun `circle ring is closed and every point sits on the radius`() {
        val radius = 5_000.0
        val ring = GeoMath.circleRing(centerLatitude, centerLongitude, radius, steps = 24)

        assertEquals(25, ring.size)
        assertEquals(ring.first(), ring.last())
        ring.forEach { (latitude, longitude) ->
            val distance = GeoMath.distanceMeters(
                centerLatitude,
                centerLongitude,
                latitude,
                longitude
            )
            assertTrue("was $distance", abs(distance - radius) < 1.0)
        }
    }

    @Test
    fun `destination keeps longitudes inside minus 180 to 180`() {
        val (_, longitude) = GeoMath.destination(
            latitude = 0.0,
            longitude = 179.999,
            bearingDegrees = 90.0,
            distanceMeters = 5_000.0
        )

        assertTrue("was $longitude", longitude in -180.0..180.0)
    }
}
