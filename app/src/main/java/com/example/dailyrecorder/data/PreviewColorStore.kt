package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit

/** Persists the card color chosen in 外观设置. */
object PreviewColorStore {

    private const val PREFS_NAME = "appearance"
    private const val KEY_PREVIEW_COLOR = "preview_color"

    /** Default card color: pale spring green. */
    private const val DEFAULT_COLOR = 0xFFDAF7C6.toInt()

    fun color(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_PREVIEW_COLOR, DEFAULT_COLOR)
        return stored or 0xFF000000.toInt()
    }

    fun save(context: Context, color: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_PREVIEW_COLOR, color or 0xFF000000.toInt()) }
    }
}
