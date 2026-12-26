package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit

/** Persists the toolbar color chosen in 外观设置. */
object ThemeColorStore {

    private const val PREFS_NAME = "appearance"
    private const val KEY_THEME_COLOR = "theme_color"

    /** Default toolbar colour: a deep pine green. */
    private const val DEFAULT_COLOR = 0xFF415D4F.toInt()

    fun color(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_THEME_COLOR, DEFAULT_COLOR)
        return stored or 0xFF000000.toInt()
    }

    fun save(context: Context, color: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_THEME_COLOR, color or 0xFF000000.toInt()) }
    }
}
