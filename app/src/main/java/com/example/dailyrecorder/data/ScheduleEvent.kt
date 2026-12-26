package com.example.dailyrecorder.data

import java.util.Locale

enum class ScheduleEventType {
    TIMED,
    ALARM,
    DEADLINE,
    ALL_DAY
}

/**
 * One scheduled event. Times are stored as minutes from midnight so that a day
 * can be laid out without depending on the device time zone.
 *
 * [ScheduleEventType.ALARM] and [ScheduleEventType.DEADLINE] use [startMinute]
 * only and store the same value in [endMinute]; a deadline is shown like an
 * alarm but never registers an alarm. [ScheduleEventType.ALL_DAY] stores zero
 * for both times.
 *
 * [ringtone] is only meaningful for alarm events and uses the encoding defined
 * by [ScheduleRingtone]. [ringtoneName] keeps the title shown to the user, so a
 * renamed or removed system tone can still be displayed meaningfully.
 *
 * [updatedAt] is the time the event was last saved, used by the custom fortune
 * rules that count records modified on a day. Old events read as 0.
 */
data class ScheduleEvent(
    val id: String,
    val name: String,
    val date: String,
    val startMinute: Int,
    val endMinute: Int,
    val note: String = "",
    val type: ScheduleEventType = ScheduleEventType.TIMED,
    val color: Int = DEFAULT_COLOR,
    val ringtone: String = ScheduleRingtone.DEFAULT,
    val ringtoneName: String = "",
    val updatedAt: Long = 0L
) {
    val startHour: Int
        get() = startMinute / 60

    val startMinuteOfHour: Int
        get() = startMinute % 60

    val endHour: Int
        get() = endMinute / 60

    val endMinuteOfHour: Int
        get() = endMinute % 60

    val startLabel: String
        get() = formatTime(startMinute)

    val endLabel: String
        get() = formatTime(endMinute)

    val timeRangeLabel: String
        get() = "$startLabel - $endLabel"

    val timeLabel: String
        get() = when (type) {
            ScheduleEventType.TIMED -> timeRangeLabel
            ScheduleEventType.ALARM -> startLabel
            ScheduleEventType.DEADLINE -> startLabel
            ScheduleEventType.ALL_DAY -> ""
        }

    val isAlarm: Boolean
        get() = type == ScheduleEventType.ALARM

    /** A point in time (alarm or deadline) rather than a range. */
    val isPointEvent: Boolean
        get() = type == ScheduleEventType.ALARM || type == ScheduleEventType.DEADLINE

    val isAllDay: Boolean
        get() = type == ScheduleEventType.ALL_DAY

    val durationMinutes: Int
        get() = endMinute - startMinute

    companion object {
        /** Default label color, matching R.color.event_label_default. */
        const val DEFAULT_COLOR: Int = 0xFF2F5D8A.toInt()

        fun formatTime(totalMinutes: Int): String {
            val hour = totalMinutes / 60
            val minute = totalMinutes % 60
            return String.format(Locale.US, "%02d:%02d", hour, minute)
        }
    }
}
