package com.example.dailyrecorder.widget

import com.example.dailyrecorder.data.DiaryDates

/**
 * The Monday-first week grid shared by the schedule month view and the 4x3
 * widget.
 *
 * Only the weeks a month actually needs are returned (four to six), so a month
 * that fits in five weeks is not padded with an empty sixth row. The widget
 * stretches those weeks over the whole card instead of leaving it blank.
 * Cells before the 1st and after the last day are null.
 */
object ScheduleMonthCalendar {

    const val COLUMNS = 7

    data class Day(
        val date: String,
        val dayOfMonth: Int,
        val isToday: Boolean
    )

    /** Week rows the month needs: 4, 5 or 6; 0 for an invalid month. */
    fun weeks(year: Int, month: Int): Int {
        if (month !in 1..12) return 0
        val offset = DiaryDates.firstWeekdayOffsetMonday(year, month)
        val days = DiaryDates.daysInMonth(year, month)
        return (offset + days + COLUMNS - 1) / COLUMNS
    }

    fun cells(year: Int, month: Int, today: String): List<Day?> {
        val rows = weeks(year, month)
        if (rows == 0) return emptyList()
        val offset = DiaryDates.firstWeekdayOffsetMonday(year, month)
        val days = DiaryDates.daysInMonth(year, month)
        return List(rows * COLUMNS) { index ->
            val dayOfMonth = index - offset + 1
            if (dayOfMonth < 1 || dayOfMonth > days) {
                null
            } else {
                val date = DiaryDates.dateOf(year, month, dayOfMonth)
                Day(
                    date = date,
                    dayOfMonth = dayOfMonth,
                    isToday = date == today
                )
            }
        }
    }
}
