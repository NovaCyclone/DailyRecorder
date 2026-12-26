package com.example.dailyrecorder.alarm

import com.example.dailyrecorder.data.DiaryDates
import java.util.Calendar
import java.util.TimeZone

/**
 * Converts an alarm event (date + minute of day) into an absolute trigger
 * time. Kept free of Android classes so the time-zone and DST handling can be
 * covered by JVM unit tests.
 */
object AlarmTiming {

    /**
     * Trigger time for [date] at [startMinute] in [timeZone], or null when the
     * date or time is invalid. During a DST gap the platform calendar picks the
     * next valid instant, which is what a real clock should do.
     */
    fun triggerAtMillis(
        date: String,
        startMinute: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long? {
        if (!DiaryDates.isValid(date)) return null
        if (startMinute !in 0..1439) return null

        val calendar = Calendar.getInstance(timeZone).apply {
            clear()
            set(
                DiaryDates.yearOf(date),
                DiaryDates.monthNumber(date) - 1,
                DiaryDates.dayOf(date),
                startMinute / 60,
                startMinute % 60,
                0
            )
        }
        return calendar.timeInMillis
    }

    /** True when the event's moment is still ahead of [nowMillis]. */
    fun isFuture(
        date: String,
        startMinute: Int,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val trigger = triggerAtMillis(date, startMinute, timeZone) ?: return false
        return trigger > nowMillis
    }
}
