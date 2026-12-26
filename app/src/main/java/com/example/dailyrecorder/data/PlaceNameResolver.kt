package com.example.dailyrecorder.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Handler
import android.os.Looper
import java.util.Locale

/**
 * Resolves a check-in coordinate to a concise place name.
 *
 * Only names that are at least as precise as a city/district are returned.
 * Province- or country-only results are treated as unavailable and hidden by
 * the caller.
 */
object PlaceNameResolver {

    fun resolve(
        context: Context,
        latitude: Double,
        longitude: Double,
        callback: (String?) -> Unit
    ) {
        if (!Geocoder.isPresent()) {
            callback(null)
            return
        }

        val appContext = context.applicationContext
        val handler = Handler(Looper.getMainLooper())
        Thread {
            val name = runCatching {
                @Suppress("DEPRECATION")
                val addresses = Geocoder(appContext, Locale.getDefault())
                    .getFromLocation(latitude, longitude, 1)
                addresses?.firstOrNull()?.let { address -> format(address) }
            }.getOrNull()
            handler.post { callback(name) }
        }.start()
    }

    private fun format(address: Address): String? {
        val locality = address.locality.orEmpty().trim()
        val subAdminArea = address.subAdminArea.orEmpty().trim()
        val subLocality = address.subLocality.orEmpty().trim()
        val thoroughfare = address.thoroughfare.orEmpty().trim()
        val featureName = address.featureName.orEmpty().trim()
        val premises = address.premises.orEmpty().trim()

        // Require a city, district/county or neighbourhood name. A result that
        // only knows the province/country is less precise than requested.
        if (locality.isBlank() && subAdminArea.isBlank() && subLocality.isBlank()) {
            return null
        }

        val parts = mutableListOf<String>()
        fun add(part: String) {
            val value = part.trim()
            if (value.isEmpty()) return
            if (parts.any { existing ->
                    existing == value || existing.contains(value) || value.contains(existing)
                }
            ) {
                return
            }
            parts += value
        }

        add(locality)
        add(subLocality.ifBlank { subAdminArea })
        add(thoroughfare.ifBlank { featureName })
        add(premises)

        if (parts.isEmpty()) return null
        return parts.joinToString("·")
    }
}
