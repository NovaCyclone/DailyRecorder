package com.example.dailyrecorder.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

/** 2x3 schedule widget, up to five events. */
class ScheduleWidget2x3Provider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        ScheduleWidgetUpdater.update(
            context,
            appWidgetManager,
            appWidgetIds,
            ScheduleWidgetUpdater.Style.TALL_2X3
        )
    }
}
