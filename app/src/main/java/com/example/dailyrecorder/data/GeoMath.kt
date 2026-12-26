package com.example.dailyrecorder.data

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Spherical geometry helpers for the check-in location picker.
 *
 * The distances are accurate enough for the 5 km editing range around a
 * check-in; no Android classes are used so they can be unit tested on the JVM.
 */
object GeoMath {

    /** Mean earth radius in meters. */
    const val EARTH_RADIUS_METERS = 6_371_008.8

    /** Default number of points used to approximate a circle. */
    const val DEFAULT_STEPS = 96

    /** Great-circle distance between two coordinates, in meters. */
    fun distanceMeters(
        fromLatitude: Double,
        fromLongitude: Double,
        toLatitude: Double,
        toLongitude: Double
    ): Double {
        val deltaLatitude = Math.toRadians(toLatitude - fromLatitude)
        val deltaLongitude = Math.toRadians(toLongitude - fromLongitude)
        val fromLatRadians = Math.toRadians(fromLatitude)
        val toLatRadians = Math.toRadians(toLatitude)

        val sinLat = sin(deltaLatitude / 2)
        val sinLng = sin(deltaLongitude / 2)
        val a = sinLat * sinLat + cos(fromLatRadians) * cos(toLatRadians) * sinLng * sinLng
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_METERS * c
    }

    /** True when the two coordinates are no farther apart than [radiusMeters]. */
    fun isWithinRange(
        centerLatitude: Double,
        centerLongitude: Double,
        targetLatitude: Double,
        targetLongitude: Double,
        radiusMeters: Double
    ): Boolean = distanceMeters(
        centerLatitude,
        centerLongitude,
        targetLatitude,
        targetLongitude
    ) <= radiusMeters

    /** Coordinate reached by travelling [distanceMeters] along [bearingDegrees]. */
    fun destination(
        latitude: Double,
        longitude: Double,
        bearingDegrees: Double,
        distanceMeters: Double
    ): Pair<Double, Double> {
        val angularDistance = distanceMeters / EARTH_RADIUS_METERS
        val bearing = Math.toRadians(bearingDegrees)
        val latitudeRadians = Math.toRadians(latitude)
        val longitudeRadians = Math.toRadians(longitude)

        val targetLatitude = asin(
            sin(latitudeRadians) * cos(angularDistance) +
                cos(latitudeRadians) * sin(angularDistance) * cos(bearing)
        )
        val targetLongitude = longitudeRadians + atan2(
            sin(bearing) * sin(angularDistance) * cos(latitudeRadians),
            cos(angularDistance) - sin(latitudeRadians) * sin(targetLatitude)
        )
        return Math.toDegrees(targetLatitude) to normalizeLongitude(
            Math.toDegrees(targetLongitude)
        )
    }

    /**
     * Closed ring of [steps] coordinates that approximates a circle of
     * [radiusMeters] around the center. The first coordinate is repeated at the
     * end so the ring can be used as a GeoJSON polygon directly.
     */
    fun circleRing(
        centerLatitude: Double,
        centerLongitude: Double,
        radiusMeters: Double,
        steps: Int = DEFAULT_STEPS
    ): List<Pair<Double, Double>> {
        require(steps >= 3) { "A circle needs at least 3 points" }
        val points = (0 until steps).map { index ->
            destination(
                centerLatitude,
                centerLongitude,
                bearingDegrees = index * 360.0 / steps,
                distanceMeters = radiusMeters
            )
        }
        return points + points.first()
    }

    private fun normalizeLongitude(longitude: Double): Double {
        var value = longitude
        while (value > 180.0) value -= 360.0
        while (value < -180.0) value += 360.0
        return value
    }
}
