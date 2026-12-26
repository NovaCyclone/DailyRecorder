package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit
import java.util.Locale

/**
 * Per-category colors for the accounting charts.
 *
 * A category without a stored color keeps the automatic chart palette, so the
 * color only has to be set when the user wants to override it.
 */
object CategoryColorStore {

    private const val PREFS_NAME = "accounting_category_colors"
    private const val KEY_PREFIX = "color:"

    /** Stored color of [category], or null when it follows the automatic palette. */
    fun color(context: Context, category: String): Int? {
        val stored = prefs(context).getInt(key(category), 0)
        return if (stored == 0) null else stored or 0xFF000000.toInt()
    }

    fun save(context: Context, category: String, color: Int) {
        prefs(context).edit { putInt(key(category), color or 0xFF000000.toInt()) }
    }

    fun remove(context: Context, category: String) {
        prefs(context).edit { remove(key(category)) }
    }

    /** Moves the color along when a category is renamed. */
    fun rename(context: Context, from: String, to: String) {
        val color = color(context, from) ?: return
        prefs(context).edit {
            remove(key(from))
            putInt(key(to), color)
        }
    }

    private fun key(category: String): String =
        KEY_PREFIX + category.trim().lowercase(Locale.ROOT)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
