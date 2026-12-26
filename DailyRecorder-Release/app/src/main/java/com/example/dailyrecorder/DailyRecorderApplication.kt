package com.example.dailyrecorder

import android.app.Application
import com.example.dailyrecorder.alarm.ScheduleAlarmNotifier
import com.example.dailyrecorder.alarm.ScheduleAlarmScheduler
import com.example.dailyrecorder.ui.ThemeModeHelper

/**
 * Makes sure the reminder channel exists and registered alarms stay in sync
 * with the events on disk, including after a process restart.
 */
class DailyRecorderApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        ThemeModeHelper.applySaved(this)
        ScheduleAlarmNotifier.ensureChannel(this)
        Thread {
            runCatching { ScheduleAlarmScheduler.sync(this) }
        }.start()
    }
}
