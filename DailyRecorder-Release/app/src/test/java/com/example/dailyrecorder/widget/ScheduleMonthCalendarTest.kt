package com.example.dailyrecorder.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the Monday-first week grid the schedule month widget draws. */
class ScheduleMonthCalendarTest {

    @Test
    fun `december uses five rows and leaves no empty week`() {
        val cells = ScheduleMonthCalendar.cells(2026, 12, "2026-12-01")

        assertEquals(35, cells.size)
        assertNull(cells[0])
        assertEquals("2026-12-01", cells[1]?.date)
        assertEquals(31, cells.count { day -> day != null })
        // One blank before Dec 1 (a Tuesday) and three after Dec 31.
        assertEquals(4, cells.count { day -> day == null })
    }

    @Test
    fun `a month that starts on sunday still uses five rows`() {
        val cells = ScheduleMonthCalendar.cells(2026, 2, "2026-02-10")

        assertEquals(35, cells.size)
        assertEquals(6, cells.indexOfFirst { day -> day != null })
        assertEquals("2026-02-28", cells.filterNotNull().last().date)
        assertEquals(28, cells.count { day -> day != null })
    }

    @Test
    fun `february of 2021 fits in four rows`() {
        val cells = ScheduleMonthCalendar.cells(2021, 2, "2021-02-01")

        assertEquals(28, cells.size)
        assertEquals(28, cells.count { day -> day != null })
        assertEquals(4, ScheduleMonthCalendar.weeks(2021, 2))
    }

    @Test
    fun `august needs six rows`() {
        val cells = ScheduleMonthCalendar.cells(2026, 8, "2026-08-01")

        assertEquals(42, cells.size)
        assertEquals(5, cells.indexOfFirst { day -> day != null })
        assertEquals(6, ScheduleMonthCalendar.weeks(2026, 8))
    }

    @Test
    fun `a leap february keeps its twenty ninth day`() {
        val cells = ScheduleMonthCalendar.cells(2028, 2, "2028-02-29")
        val days = cells.filterNotNull()

        assertEquals(35, cells.size)
        assertEquals(29, days.size)
        assertEquals("2028-02-29", days.last().date)
        assertEquals(1, days.count { day -> day.isToday })
        assertTrue(days.last().isToday)
    }

    @Test
    fun `a known friday lands in the friday column`() {
        val cells = ScheduleMonthCalendar.cells(2026, 12, "2026-12-01")
        val christmas = cells.withIndex().single { entry ->
            entry.value?.date == "2026-12-25"
        }

        assertEquals(4, christmas.index % ScheduleMonthCalendar.COLUMNS)
    }

    @Test
    fun `only today is marked`() {
        val cells = ScheduleMonthCalendar.cells(2026, 12, "2026-12-25")
        val today = cells.filterNotNull().single { day -> day.isToday }

        assertEquals("2026-12-25", today.date)
    }

    @Test
    fun `an invalid month is empty`() {
        assertTrue(ScheduleMonthCalendar.cells(2026, 13, "2026-01-01").isEmpty())
        assertEquals(0, ScheduleMonthCalendar.weeks(2026, 13))
    }
}
