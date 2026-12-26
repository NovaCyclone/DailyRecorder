package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils

/** Persists the background color and opacity used by the schedule widgets. */
object WidgetColorStore {

    private const val PREFS_NAME = "widget_settings"
    private const val KEY_CARD_COLOR = "widget_card_color"
    private const val KEY_CARD_OPAQUE = "widget_card_opaque"

    /** White matches the original widget surface before it could be customized. */
    const val DEFAULT_COLOR: Int = 0xFFFFFFFF.toInt()

    /** 0xB3 keeps 70% of the color, i.e. the widget is 30% transparent. */
    const val TRANSPARENT_ALPHA = 0xB3

    fun color(context: Context): Int {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CARD_COLOR, DEFAULT_COLOR)
        return stored or 0xFF000000.toInt()
    }

    fun save(context: Context, color: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_CARD_COLOR, color or 0xFF000000.toInt()) }
    }

    /** Widgets keep the original solid card until the user picks 30% transparent. */
    fun isOpaque(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_CARD_OPAQUE, true)

    fun setOpaque(context: Context, opaque: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_CARD_OPAQUE, opaque) }
    }

    /** [color] with the opacity selected in 设置 → 小组件设置. */
    fun displayColor(context: Context, color: Int = color(context)): Int {
        val solid = color or 0xFF000000.toInt()
        return if (isOpaque(context)) {
            solid
        } else {
            ColorUtils.setAlphaComponent(solid, TRANSPARENT_ALPHA)
        }
    }

    fun reset(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { remove(KEY_CARD_COLOR) }
    }
}
