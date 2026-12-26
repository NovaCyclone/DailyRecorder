package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit

/**
 * Remembers the last view used by the footprint and schedule screens so the
 * next launch opens directly in the same view.
 */
object LastViewStore {

    private const val PREFS_NAME = "view_state"
    private const val KEY_MAP_VIEW = "map_view"
    private const val KEY_SCHEDULE_VIEW = "schedule_view"
    private const val KEY_SCHEDULE_DATE = "schedule_date"

    fun mapView(context: Context): String? =
        prefs(context).getString(KEY_MAP_VIEW, null)

    fun saveMapView(context: Context, view: String) {
        prefs(context).edit { putString(KEY_MAP_VIEW, view) }
    }

    fun scheduleView(context: Context): String? =
        prefs(context).getString(KEY_SCHEDULE_VIEW, null)

    fun scheduleDate(context: Context): String? =
        prefs(context).getString(KEY_SCHEDULE_DATE, null)

    fun saveScheduleView(context: Context, view: String, date: String?) {
        prefs(context).edit {
            putString(KEY_SCHEDULE_VIEW, view)
            if (date == null) {
                remove(KEY_SCHEDULE_DATE)
            } else {
                putString(KEY_SCHEDULE_DATE, date)
            }
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
