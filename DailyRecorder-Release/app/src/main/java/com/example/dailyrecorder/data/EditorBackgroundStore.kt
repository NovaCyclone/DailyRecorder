package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit

/**
 * Controls whether the background picture is drawn on pages that use the
 * tutorial-style scrim ("背景图应用至编辑页"). When it is off those pages paint
 * the scrim as an opaque white (light mode) or black (dark mode) surface.
 */
object EditorBackgroundStore {

    private const val PREFS_NAME = "appearance"
    private const val KEY_EDITOR_BACKGROUND = "editor_background"

    /** The background picture is applied to those pages by default. */
    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EDITOR_BACKGROUND, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_EDITOR_BACKGROUND, enabled) }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
