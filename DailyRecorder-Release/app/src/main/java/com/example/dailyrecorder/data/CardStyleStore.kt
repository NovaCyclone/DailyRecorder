package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit

/**
 * Controls whether the app cards are drawn with 30% transparency (the default)
 * or with a fully opaque background.
 */
object CardStyleStore {

    private const val PREFS_NAME = "appearance"
    private const val KEY_CARD_OPAQUE = "card_opaque"

    /** `true` when every card should use a fully opaque background. */
    fun isOpaque(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CARD_OPAQUE, false)

    fun isTransparent(context: Context): Boolean = !isOpaque(context)

    fun setOpaque(context: Context, opaque: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_CARD_OPAQUE, opaque) }
    }
}
