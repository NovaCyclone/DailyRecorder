package com.example.dailyrecorder.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.dailyrecorder.data.EventRepository

/**
 * Receives alarm deliveries and the system broadcasts that invalidate them
 * (reboot, clock or time-zone change, app update).
 */
class ScheduleAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ScheduleAlarmScheduler.ACTION_FIRE -> deliverAlarm(context, intent)
            // Reboot, app update, clock/time-zone changes and exact-alarm
            // permission changes all require the registered alarms to be rebuilt.
            else -> ScheduleAlarmScheduler.sync(context)
        }
    }

    private fun deliverAlarm(context: Context, intent: Intent) {
        val eventId = intent.getStringExtra(ScheduleAlarmScheduler.EXTRA_EVENT_ID) ?: return
        val event = EventRepository.from(context).eventById(eventId) ?: return
        if (!event.isAlarm) return

        ScheduleAlarmNotifier.show(context, event)
        ScheduleAlarmScheduler.markFired(context, eventId)
    }
}
