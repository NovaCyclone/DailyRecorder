package com.example.dailyrecorder.alarm

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.dailyrecorder.AlarmRingingActivity
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.ScheduleEvent

/**
 * Builds the high-priority alarm notification with a full-screen intent that
 * opens [AlarmRingingActivity]. The notification channel itself is silent
 * because the ringing screen owns sound playback; this avoids playing two
 * sounds at once.
 */
object ScheduleAlarmNotifier {

    private const val CHANNEL_ID = "schedule_alarm_reminders"
    private const val FALLBACK_CHANNEL_ID = "schedule_alarm_reminders_fallback"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.alarm_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.alarm_channel_description)
                setSound(null, null)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 600, 500, 600)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(true)
            }
            manager.createNotificationChannel(channel)
        }

        // Used when the system will not let the app show a full-screen reminder:
        // the notification itself then plays the default alarm sound.
        if (manager.getNotificationChannel(FALLBACK_CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                FALLBACK_CHANNEL_ID,
                context.getString(R.string.alarm_channel_fallback_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.alarm_channel_description)
                AlarmSound.defaultAlarmUri()?.let { uri ->
                    setSound(
                        uri,
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                }
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 600, 500, 600)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(true)
            }
            manager.createNotificationChannel(channel)
        }
    }

    /** Shows the reminder and asks the system for the ringing screen. */
    fun show(context: Context, event: ScheduleEvent) {
        ensureChannel(context)
        val fullScreenAllowed = ReminderPermissions.canUseFullScreenIntent(context)
        val channelId = if (fullScreenAllowed) CHANNEL_ID else FALLBACK_CHANNEL_ID

        val ringingIntent = AlarmRingingActivity.createIntent(context, event.id)
        val contentIntent = PendingIntent.getActivity(
            context,
            notificationId(event.id),
            ringingIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_alarm_clock)
            .setContentTitle(event.name)
            .setContentText(
                context.getString(R.string.alarm_notification_text, event.startLabel)
            )
            .setSubText(DiaryDates.display(event.date))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent)
            .setFullScreenIntent(contentIntent, true)
            .setAutoCancel(false)
            .setOngoing(true)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .build()

        postNotification(context, notificationId(event.id), notification)

        // A full-screen intent only takes over while the screen is off or the
        // device is locked; when it is unlocked the system shows the heads-up
        // notification instead. With "display over other apps" granted the app
        // may open the ringing screen from the background, so try that as well
        // (singleTop keeps it to one screen).
        runCatching { context.startActivity(ringingIntent) }
    }

    /**
     * Posts the reminder only when notifications are allowed. [canPostNotifications]
     * checks POST_NOTIFICATIONS and the app-level notification switch, which lint
     * cannot see through the helper, hence the explicit suppression.
     */
    @SuppressLint("MissingPermission")
    private fun postNotification(context: Context, id: Int, notification: Notification) {
        if (!canPostNotifications(context)) return
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    fun cancel(context: Context, eventId: String) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(notificationId(eventId))
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        val permissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        return permissionGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun notificationId(eventId: String): Int = eventId.hashCode() and 0x7FFFFFFF
}
