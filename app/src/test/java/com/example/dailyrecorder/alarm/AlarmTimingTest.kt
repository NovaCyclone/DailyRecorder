package com.example.dailyrecorder.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AlarmTimingTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    @Test
    fun `trigger uses the event date and minute of day`() {
        val millis = AlarmTiming.triggerAtMillis("2026-10-23", 7 * 60 + 30, utc)
            ?: error("expected a trigger time")

        val calendar = Calendar.getInstance(utc).apply { timeInMillis = millis }
        assertEquals(2026, calendar.get(Calendar.YEAR))
        assertEquals(Calendar.OCTOBER, calendar.get(Calendar.MONTH))
        assertEquals(23, calendar.get(Calendar.DAY_OF_MONTH))
        assertEquals(7, calendar.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, calendar.get(Calendar.MINUTE))
        assertEquals(0, calendar.get(Calendar.SECOND))
    }

    @Test
    fun `trigger respects the time zone`() {
        val utcTrigger = AlarmTiming.triggerAtMillis("2026-10-23", 7 * 60 + 30, utc)
            ?: error("expected a trigger time")
        val shanghai = TimeZone.getTimeZone("Asia/Shanghai")
        val shanghaiTrigger = AlarmTiming.triggerAtMillis("2026-10-23", 7 * 60 + 30, shanghai)
            ?: error("expected a trigger time")

        // Shanghai is eight hours ahead, so the same wall-clock time is earlier
        // in UTC by eight hours.
        assertEquals(8 * 60 * 60 * 1000L, utcTrigger - shanghaiTrigger)
    }

    @Test
    fun `invalid date or time has no trigger`() {
        assertNull(AlarmTiming.triggerAtMillis("2026-13-01", 0, utc))
        assertNull(AlarmTiming.triggerAtMillis("2026-02-30", 0, utc))
        assertNull(AlarmTiming.triggerAtMillis("not-a-date", 0, utc))
        assertNull(AlarmTiming.triggerAtMillis("2026-10-23", -1, utc))
        assertNull(AlarmTiming.triggerAtMillis("2026-10-23", 1440, utc))
    }

    @Test
    fun `future check compares against the given instant`() {
        val trigger = AlarmTiming.triggerAtMillis("2026-10-23", 7 * 60 + 30, utc)
            ?: error("expected a trigger time")

        assertFalse(
            AlarmTiming.isFuture("2026-10-23", 7 * 60 + 30, trigger, utc)
        )
        assertTrue(
            AlarmTiming.isFuture("2026-10-23", 7 * 60 + 30, trigger - 1, utc)
        )
        assertFalse(
            AlarmTiming.isFuture("2026-10-23", 7 * 60 + 30, trigger + 1, utc)
        )
    }
}
