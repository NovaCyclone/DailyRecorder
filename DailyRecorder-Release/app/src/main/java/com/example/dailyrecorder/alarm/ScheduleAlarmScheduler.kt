package com.example.dailyrecorder.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.edit
import androidx.core.net.toUri
import com.example.dailyrecorder.ScheduleActivity
import com.example.dailyrecorder.data.EventRepository
import com.example.dailyrecorder.data.ScheduleEvent

/**
 * Registers exact [AlarmManager] alarms for future alarm-type events.
 *
 * Every occurrence of a repeating event is a separate [ScheduleEvent], so each
 * one gets its own pending intent. [sync] is called after events change, after
 * a reboot, and when the system clock or time zone changes.
 */
object ScheduleAlarmScheduler {

    const val ACTION_FIRE = "com.example.dailyrecorder.action.SCHEDULE_ALARM"
    const val EXTRA_EVENT_ID = "extra_event_id"

    private const val PREFS_NAME = "schedule_alarms"
    private const val KEY_SCHEDULED_IDS = "scheduled_event_ids"
    private const val URI_SCHEME = "dailyrecorder"
    private const val URI_HOST = "schedule-alarm"

    /** Brings the registered alarms in line with the events stored on disk. */
    @Synchronized
    fun sync(context: Context) {
        val appContext = context.applicationContext
        val repository = EventRepository.from(appContext)
        val previouslyScheduled = readScheduledIds(appContext)
        val now = System.currentTimeMillis()
        val scheduledNow = mutableSetOf<String>()

        repository.events()
            .filter { event -> event.isAlarm }
            .forEach { event ->
                if (schedule(appContext, event, now)) {
                    scheduledNow += event.id
                }
            }

        // Cancel alarms whose event was deleted, changed away from ALARM, or
        // whose moment has already passed.
        (previouslyScheduled - scheduledNow).forEach { id -> cancel(appContext, id) }

        writeScheduledIds(appContext, scheduledNow)
    }

    /** Cancels a single event's alarm; used when an event is deleted or edited. */
    @Synchronized
    fun cancel(context: Context, eventId: String) {
        val appContext = context.applicationContext
        val operation = pendingIntent(
            appContext,
            eventId,
            PendingIntent.FLAG_NO_CREATE
        )
        if (operation != null) {
            alarmManager(appContext)?.cancel(operation)
            operation.cancel()
        }

        val remaining = readScheduledIds(appContext).toMutableSet()
        if (remaining.remove(eventId)) {
            writeScheduledIds(appContext, remaining)
        }
    }

    /** Removes an id from the tracked set once its alarm has been delivered. */
    @Synchronized
    fun markFired(context: Context, eventId: String) {
        val appContext = context.applicationContext
        val remaining = readScheduledIds(appContext).toMutableSet()
        if (remaining.remove(eventId)) {
            writeScheduledIds(appContext, remaining)
        }
    }

    /** Re-arms a ringing alarm a few minutes later. */
    fun snooze(context: Context, eventId: String, minutes: Int = 5) {
        val appContext = context.applicationContext
        val manager = alarmManager(appContext) ?: return
        val triggerAt = System.currentTimeMillis() + minutes.coerceAtLeast(1) * 60_000L

        val intent = Intent(appContext, ScheduleAlarmReceiver::class.java).apply {
            action = ACTION_FIRE
            data = "$URI_SCHEME://$URI_HOST/$eventId/snooze/${System.currentTimeMillis()}"
                .toUri()
            putExtra(EXTRA_EVENT_ID, eventId)
        }
        val operation = PendingIntent.getBroadcast(
            appContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        runCatching {
            if (canScheduleExact(manager)) {
                manager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerAt, showIntent(appContext)),
                    operation
                )
            } else {
                manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAt,
                    operation
                )
            }
        }
    }

    private fun schedule(context: Context, event: ScheduleEvent, now: Long): Boolean {
        val triggerAt = AlarmTiming.triggerAtMillis(event.date, event.startMinute)
            ?: return false
        if (triggerAt <= now) return false

        val manager = alarmManager(context) ?: return false
        val operation = pendingIntent(
            context,
            event.id,
            PendingIntent.FLAG_UPDATE_CURRENT
        ) ?: return false
        return runCatching {
            if (canScheduleExact(manager)) {
                manager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerAt, showIntent(context)),
                    operation
                )
            } else {
                manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAt,
                    operation
                )
            }
            true
        }.getOrDefault(false)
    }

    private fun pendingIntent(
        context: Context,
        eventId: String,
        extraFlags: Int
    ): PendingIntent? {
        val intent = Intent(context, ScheduleAlarmReceiver::class.java).apply {
            action = ACTION_FIRE
            data = "$URI_SCHEME://$URI_HOST/$eventId".toUri()
            putExtra(EXTRA_EVENT_ID, eventId)
        }
        return PendingIntent.getBroadcast(
            context,
            0,
            intent,
            extraFlags or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun showIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, ScheduleActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun alarmManager(context: Context): AlarmManager? =
        context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    private fun canScheduleExact(manager: AlarmManager): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()

    private fun readScheduledIds(context: Context): Set<String> =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_SCHEDULED_IDS, emptySet())
            ?.toSet()
            .orEmpty()

    private fun writeScheduledIds(context: Context, ids: Set<String>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putStringSet(KEY_SCHEDULED_IDS, ids) }
    }
}
