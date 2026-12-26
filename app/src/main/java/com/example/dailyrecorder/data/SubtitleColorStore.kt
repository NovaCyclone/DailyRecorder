package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit

/**
 * Persists the subtitle color used by dates on the list cards and by the small
 * labels above inputs on the diary, footprint and schedule editors.
 */
object SubtitleColorStore {

    private const val PREFS_NAME = "appearance"
    private const val KEY_SUBTITLE_COLOR = "subtitle_color"

    /** Default subtitle colour: a muted pine green. */
    private const val DEFAULT_COLOR = 0xFF55886E.toInt()

    fun color(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_SUBTITLE_COLOR, DEFAULT_COLOR)
        return stored or 0xFF000000.toInt()
    }

    fun save(context: Context, color: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_SUBTITLE_COLOR, color or 0xFF000000.toInt()) }
    }
}
