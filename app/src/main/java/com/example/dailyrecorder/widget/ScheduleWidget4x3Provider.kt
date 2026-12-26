package com.example.dailyrecorder.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

/** 4x3 schedule widget: the current month with every day's events. */
class ScheduleWidget4x3Provider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        ScheduleWidgetUpdater.update(
            context,
            appWidgetManager,
            appWidgetIds,
            ScheduleWidgetUpdater.Style.MONTH_4X3
        )
    }
}
