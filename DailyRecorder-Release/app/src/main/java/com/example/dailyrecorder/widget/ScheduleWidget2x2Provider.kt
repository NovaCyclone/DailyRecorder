package com.example.dailyrecorder.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

/** 2x2 schedule widget, up to three events. */
class ScheduleWidget2x2Provider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        ScheduleWidgetUpdater.update(
            context,
            appWidgetManager,
            appWidgetIds,
            ScheduleWidgetUpdater.Style.COMPACT_2X2
        )
    }
}
