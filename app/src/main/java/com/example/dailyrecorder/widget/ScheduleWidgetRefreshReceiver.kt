package com.example.dailyrecorder.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Refreshes schedule widgets at event boundaries, after a reboot, and when the
 * system clock or time zone changes.
 */
class ScheduleWidgetRefreshReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // Event boundaries use our own action; the rest are system-protected.
        // Both are checked so an unrelated broadcast cannot force a refresh.
        when (intent.action) {
            ScheduleWidgetUpdater.ACTION_REFRESH_WIDGETS,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> ScheduleWidgetUpdater.updateAll(context)
        }
    }
}
