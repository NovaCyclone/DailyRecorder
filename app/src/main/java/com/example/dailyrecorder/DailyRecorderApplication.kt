package com.example.dailyrecorder

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.example.dailyrecorder.alarm.ScheduleAlarmNotifier
import com.example.dailyrecorder.alarm.ScheduleAlarmScheduler
import com.example.dailyrecorder.data.DiaryRepository
import com.example.dailyrecorder.data.LongNoteRepository
import com.example.dailyrecorder.data.PresetFortunes
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.security.Vault
import com.example.dailyrecorder.ui.ThemeModeHelper

/**
 * Makes sure the reminder channel exists and registered alarms stay in sync
 * with the events on disk, including after a process restart.
 *
 * It also owns the process-wide "went to the background" clock used by the
 * optional app lock.  A short grace period keeps a system file picker or the
 * camera from immediately re-locking the app.
 */
class DailyRecorderApplication : Application(), Application.ActivityLifecycleCallbacks {

    private var startedActivities = 0

    override fun onCreate() {
        super.onCreate()
        ThemeModeHelper.applySaved(this)
        Vault.init(this)
        // A preset APK carries its fortunes as assets; install them before any
        // screen can draw.
        PresetFortunes.materializeIfNeeded(this)
        ScheduleAlarmNotifier.ensureChannel(this)
        registerActivityLifecycleCallbacks(this)
        Thread {
            runCatching { ScheduleAlarmScheduler.sync(this) }
        }.start()
        // Enforce the recently-deleted retention even if the user never opens
        // its category page during this process.
        Thread {
            runCatching {
                DiaryRepository.from(this).purgeTrash()
                LongNoteRepository.from(this).purgeTrash()
            }
        }.start()
    }

    override fun onActivityStarted(activity: Activity) {
        if (startedActivities == 0) {
            if (SecurityStore.hasPin(this) &&
                SecurityStore.isAppLockEnabled(this) &&
                SecuritySession.wasBackgroundLongEnough(LOCK_GRACE_MILLIS)
            ) {
                SecuritySession.lockAll()
            }
            SecuritySession.resetBackgroundTimer()
        }
        startedActivities++
    }

    override fun onActivityStopped(activity: Activity) {
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        if (startedActivities == 0 && !activity.isChangingConfigurations) {
            SecuritySession.onBackground()
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit

    private companion object {
        /** A quick trip to the camera or document picker keeps the session. */
        const val LOCK_GRACE_MILLIS = 10_000L
    }
}
