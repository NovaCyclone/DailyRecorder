package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit

/** Persists the border color used by the diary, home, footprint, schedule and settings cards. */
object BorderColorStore {

    private const val PREFS_NAME = "appearance"
    private const val KEY_BORDER_COLOR = "border_color"

    /** Default border colour: a soft sage grey. */
    private const val DEFAULT_COLOR = 0xFF8AA88C.toInt()

    fun color(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_BORDER_COLOR, DEFAULT_COLOR)
        return stored or 0xFF000000.toInt()
    }

    fun save(context: Context, color: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_BORDER_COLOR, color or 0xFF000000.toInt()) }
    }
}
