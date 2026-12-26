package com.example.dailyrecorder.data

/**
 * Encodes the ringtone chosen for an alarm event inside
 * [ScheduleEvent.ringtone].
 *
 * The value is intentionally a plain string so it can be written to
 * `events.json` without any Android dependency:
 *
 * ```
 * ""                     system default alarm sound
 * "silent"               no sound
 * "system:<content-uri>" one of the system alarm tones
 * "custom:<file-name>"   audio copied to schedule/ringtones/<file-name>
 * ```
 *
 * The helpers below are pure so they can be covered by JVM unit tests.
 */
object ScheduleRingtone {

    /** Empty value: the device's default alarm sound. */
    const val DEFAULT: String = ""

    /** No sound is played; the reminder is still shown. */
    const val SILENT: String = "silent"

    private const val SYSTEM_PREFIX = "system:"
    private const val CUSTOM_PREFIX = "custom:"

    fun system(uri: String): String = SYSTEM_PREFIX + uri

    fun custom(fileName: String): String = CUSTOM_PREFIX + fileName

    fun isDefault(value: String): Boolean = value.isBlank()

    fun isSilent(value: String): Boolean = value == SILENT

    fun isSystem(value: String): Boolean = value.startsWith(SYSTEM_PREFIX)

    fun isCustom(value: String): Boolean = value.startsWith(CUSTOM_PREFIX)

    fun systemUri(value: String): String? {
        if (!isSystem(value)) return null
        return value.removePrefix(SYSTEM_PREFIX).takeIf { uri -> uri.isNotBlank() }
    }

    fun customFileName(value: String): String? {
        if (!isCustom(value)) return null
        return value.removePrefix(CUSTOM_PREFIX).takeIf { name -> name.isNotBlank() }
    }
}
