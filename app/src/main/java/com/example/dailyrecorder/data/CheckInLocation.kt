package com.example.dailyrecorder.data

import java.io.File

/**
 * Where a check-in was recorded. Stored next to the check-in txt as
 * `<id>.location` so the map can rebuild all points without a database.
 */
data class CheckInLocation(
    val latitude: Double,
    val longitude: Double
) {
    val isValid: Boolean
        get() = latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0
}

/** One saved check-in, backed by a txt/place/location file triplet. */
data class CheckInEntry(
    val id: String,
    val placeName: String,
    val body: String,
    val location: CheckInLocation,
    val createdAt: Long,
    val txtFile: File
) {
    val hasPlaceName: Boolean
        get() = placeName.isNotBlank()
}
