package com.example.dailyrecorder.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleEventTest {

    @Test
    fun `time labels are formatted as 24 hour clock`() {
        assertEquals("00:00", ScheduleEvent.formatTime(0))
        assertEquals("09:05", ScheduleEvent.formatTime(9 * 60 + 5))
        assertEquals("23:59", ScheduleEvent.formatTime(23 * 60 + 59))
        assertEquals("24:00", ScheduleEvent.formatTime(24 * 60))
    }

    @Test
    fun `event exposes start end and duration`() {
        val event = ScheduleEvent(
            id = "id",
            name = "写日记",
            date = "2026-10-23",
            startMinute = 9 * 60 + 30,
            endMinute = 11 * 60 + 15
        )

        assertEquals("09:30", event.startLabel)
        assertEquals("11:15", event.endLabel)
        assertEquals("09:30 - 11:15", event.timeRangeLabel)
        assertEquals(105, event.durationMinutes)
        assertEquals(9, event.startHour)
        assertEquals(30, event.startMinuteOfHour)
    }

    @Test
    fun `alarm events show only their start time`() {
        val event = ScheduleEvent(
            id = "alarm",
            name = "起床",
            date = "2026-10-23",
            startMinute = 7 * 60 + 30,
            endMinute = 7 * 60 + 30,
            type = ScheduleEventType.ALARM
        )

        assertEquals("07:30", event.timeLabel)
        assertEquals(true, event.isAlarm)
        assertEquals(false, event.isAllDay)
        assertEquals(ScheduleRingtone.DEFAULT, event.ringtone)
        assertEquals("", event.ringtoneName)
    }

    @Test
    fun `deadline events keep a single time and never count as alarms`() {
        val event = ScheduleEvent(
            id = "deadline",
            name = "交作业",
            date = "2026-10-23",
            startMinute = 18 * 60,
            endMinute = 18 * 60,
            type = ScheduleEventType.DEADLINE
        )

        assertEquals("18:00", event.timeLabel)
        assertEquals(false, event.isAlarm)
        assertEquals(true, event.isPointEvent)
        assertEquals(false, event.isAllDay)
        assertEquals(0, event.durationMinutes)
    }

    @Test
    fun `all day events have no timed label`() {
        val event = ScheduleEvent(
            id = "all-day",
            name = "旅行",
            date = "2026-10-23",
            startMinute = 0,
            endMinute = 0,
            type = ScheduleEventType.ALL_DAY
        )

        assertEquals("", event.timeLabel)
        assertEquals(true, event.isAllDay)
        assertEquals(false, event.isAlarm)
    }
}
