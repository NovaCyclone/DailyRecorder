package com.example.dailyrecorder.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

/**
 * 4x2 schedule widget: the left half lists today's events, the right half the
 * next three events starting tomorrow.
 */
class ScheduleWidget4x2Provider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        ScheduleWidgetUpdater.update(
            context,
            appWidgetManager,
            appWidgetIds,
            ScheduleWidgetUpdater.Style.WIDE_4X2
        )
    }
}
