package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit

/** Persists the alternative dark color that pairs with the light alternative. */
object AlternativeDarkColorStore {

    private const val PREFS_NAME = "appearance"
    private const val KEY_DARK_COLOR = "alternative_dark_color"

    /** Default dark alternative: the same deep pine green as the toolbar. */
    private const val DEFAULT_COLOR = 0xFF415D4F.toInt()

    fun color(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_DARK_COLOR, DEFAULT_COLOR)
        return stored or 0xFF000000.toInt()
    }

    fun save(context: Context, color: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_DARK_COLOR, color or 0xFF000000.toInt()) }
    }
}
