package com.example.dailyrecorder.ui

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import com.example.dailyrecorder.R

/**
 * App-wide light / dark mode selection. "Follow system" is the default; the
 * other two force AppCompat's night mode regardless of the system setting.
 */
object ThemeModeHelper {

    enum class Mode(
        val value: String,
        val nightMode: Int,
        val labelRes: Int
    ) {
        SYSTEM(
            "system",
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            R.string.appearance_theme_mode_system
        ),
        LIGHT(
            "light",
            AppCompatDelegate.MODE_NIGHT_NO,
            R.string.appearance_theme_mode_light
        ),
        DARK(
            "dark",
            AppCompatDelegate.MODE_NIGHT_YES,
            R.string.appearance_theme_mode_dark
        )
    }

    private const val PREFS_NAME = "appearance"
    private const val KEY_THEME_MODE = "theme_mode"

    fun current(context: Context): Mode {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_THEME_MODE, null)
        return Mode.values().firstOrNull { mode -> mode.value == stored } ?: Mode.SYSTEM
    }

    /** Applies the stored mode; call this before any activity is created. */
    fun applySaved(context: Context) {
        AppCompatDelegate.setDefaultNightMode(current(context).nightMode)
    }

    fun setMode(context: Context, mode: Mode) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putString(KEY_THEME_MODE, mode.value) }
        AppCompatDelegate.setDefaultNightMode(mode.nightMode)
    }
}
