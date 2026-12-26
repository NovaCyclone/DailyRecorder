package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit

/**
 * Persists the alternative light color used by light accents such as the home
 * card icon plates.
 */
object AlternativeLightColorStore {

    private const val PREFS_NAME = "appearance"
    private const val KEY_LIGHT_COLOR = "alternative_light_color"

    /** Default light alternative: pale mint. */
    private const val DEFAULT_COLOR = 0xFFB8E0C3.toInt()

    fun color(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_LIGHT_COLOR, DEFAULT_COLOR)
        return stored or 0xFF000000.toInt()
    }

    fun save(context: Context, color: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_LIGHT_COLOR, color or 0xFF000000.toInt()) }
    }
}
