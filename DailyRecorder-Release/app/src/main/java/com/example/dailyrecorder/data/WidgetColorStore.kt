package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit

/** Persists the background color used by the home-screen schedule widgets. */
object WidgetColorStore {

    private const val PREFS_NAME = "widget_settings"
    private const val KEY_CARD_COLOR = "widget_card_color"

    /** White matches the original widget surface before it could be customized. */
    const val DEFAULT_COLOR: Int = 0xFFFFFFFF.toInt()

    fun color(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CARD_COLOR, DEFAULT_COLOR)
        return stored or 0xFF000000.toInt()
    }

    fun save(context: Context, color: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_CARD_COLOR, color or 0xFF000000.toInt()) }
    }

    fun reset(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { remove(KEY_CARD_COLOR) }
    }
}
