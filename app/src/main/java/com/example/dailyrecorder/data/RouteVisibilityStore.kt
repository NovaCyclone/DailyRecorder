package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit

/**
 * Remembers which saved routes are hidden on the map.
 *
 * Routes are identified by their date, the same key used by the route files.
 * Every route is visible by default; only routes the user hid from the detail
 * screen are listed here.
 */
object RouteVisibilityStore {

    private const val PREFS_NAME = "route_visibility"
    private const val KEY_HIDDEN_DATES = "hidden_route_dates"

    fun isVisible(context: Context, date: String): Boolean =
        date !in hiddenDates(context)

    fun setVisible(context: Context, date: String, visible: Boolean) {
        val hidden = hiddenDates(context).toMutableSet()
        if (visible) {
            hidden.remove(date)
        } else {
            hidden.add(date)
        }
        prefs(context).edit { putStringSet(KEY_HIDDEN_DATES, hidden) }
    }

    private fun hiddenDates(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_HIDDEN_DATES, emptySet())
            ?.toSet()
            .orEmpty()

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
