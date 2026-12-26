package com.example.dailyrecorder.alarm

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri

/** Helpers for the permissions an alarm reminder needs. */
object ReminderPermissions {

    fun notificationPermissionGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

    /**
     * Android 14+ lets the user turn off full-screen intents for apps that are
     * not primarily alarm or calling apps. Without it the reminder still shows
     * as a heads-up notification but cannot take over the lock screen.
     */
    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return true
        return manager.canUseFullScreenIntent()
    }

    /** Settings screen where the user can allow full-screen intents, if any. */
    fun fullScreenIntentSettingsIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        return Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
            data = "package:${context.packageName}".toUri()
        }
    }

    /**
     * "Display over other apps". Android only launches a full-screen intent while
     * the screen is off or the device is locked; with this permission the alarm
     * receiver may open [com.example.dailyrecorder.AlarmRingingActivity] directly
     * from the background, so the ringing screen also appears while unlocked.
     * Before Android 10 background activity starts were not restricted, so the
     * permission is only asked for there.
     */
    fun canDrawOverlays(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || Settings.canDrawOverlays(context)

    /** Settings screen where the user can allow drawing over other apps. */
    fun overlaySettingsIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        return Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
            data = "package:${context.packageName}".toUri()
        }
    }

    /** MIUI/HyperOS manufacturers need one more switch: 后台弹出界面. */
    fun isXiaomi(): Boolean {
        val manufacturer = Build.MANUFACTURER.lowercase()
        val brand = Build.BRAND.lowercase()
        return manufacturer == "xiaomi" || brand == "xiaomi" ||
            brand == "redmi" || brand == "poco"
    }

    /**
     * MIUI blocks alarm screens from the background on its own, even with
     * SYSTEM_ALERT_WINDOW granted, until "后台弹出界面" is allowed. That state
     * is not visible through a public API, so the hint is shown once.
     */
    fun needsXiaomiPopupPrompt(context: Context): Boolean {
        if (!isXiaomi()) return false
        return !context.getSharedPreferences(OEM_PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_XIAOMI_POPUP_PROMPTED, false)
    }

    fun markXiaomiPopupPromptShown(context: Context) {
        context.getSharedPreferences(OEM_PREFS, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_XIAOMI_POPUP_PROMPTED, true) }
    }

    /** MIUI's app permission editor, where "后台弹出界面" and "锁屏显示" live. */
    fun xiaomiPermissionSettingsIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        return Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.permissions.PermissionsEditorActivity"
            )
            putExtra("extra_pkgname", context.packageName)
        }
    }

    /** Fallback settings page: the app's system info screen. */
    fun appDetailsSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = "package:${context.packageName}".toUri()
        }

    private const val OEM_PREFS = "alarm_permission_prompts"
    private const val KEY_XIAOMI_POPUP_PROMPTED = "xiaomi_popup_prompted"
}
