package com.example.dailyrecorder.data

import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Date helpers for diary file names and Chinese display text.
 *
 * File names deliberately use the ISO-style [yyyy-MM-dd] pattern so that a plain
 * lexicographical sort is also a chronological sort.
 */
object DiaryDates {

    const val FILE_DATE_PATTERN = "yyyy-MM-dd"

    /** Supported range for the calendar and the date filter. */
    const val MIN_YEAR = 2020
    const val MAX_YEAR = 2100

    private val fileDateFormat = SimpleDateFormat(FILE_DATE_PATTERN, Locale.US).apply {
        isLenient = false
    }
    private var displayLocale: Locale? = null
    private var displayDateFormat: DateFormat? = null
    private var displayWithWeekdayFormat: DateFormat? = null

    private val dateRegex = Regex("""\d{4}-\d{2}-\d{2}""")
    private val monthRegex = Regex("""\d{4}-\d{2}""")

    fun today(): String = synchronized(fileDateFormat) {
        fileDateFormat.format(Date())
    }

    /** File-style `yyyy-MM-dd` of a timestamp in the device time zone. */
    fun dateOfMillis(millis: Long): String = synchronized(fileDateFormat) {
        fileDateFormat.format(Date(millis))
    }

    fun isValid(date: String): Boolean {
        if (!dateRegex.matches(date)) return false
        return parse(date) != null
    }

    /** Valid `yyyy-MM` month inside the supported range. */
    fun isValidMonth(month: String): Boolean {
        if (!monthRegex.matches(month)) return false
        val year = month.take(4).toIntOrNull() ?: return false
        val number = month.drop(5).toIntOrNull() ?: return false
        return year in MIN_YEAR..MAX_YEAR && number in 1..12
    }

    /** True when [date] is valid and later than today. */
    fun isFuture(date: String): Boolean = isValid(date) && date > today()

    fun monthOf(date: String): String = date.take(7)

    fun yearOf(date: String): Int = date.take(4).toIntOrNull() ?: 0

    /** Month of [date] as 1..12. */
    fun monthNumber(date: String): Int = date.drop(5).take(2).toIntOrNull() ?: 0

    fun dayOf(date: String): Int = date.drop(8).take(2).toIntOrNull() ?: 0

    fun dateOf(year: Int, month: Int, day: Int): String =
        String.format(Locale.US, "%04d-%02d-%02d", year, month, day)

    fun daysInMonth(year: Int, month: Int): Int {
        if (month !in 1..12) return 0
        return calendarOf(year, month, 1).getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    /**
     * Number of blank cells before the 1st of the month when a week starts on
     * Monday. Monday returns 0 and Sunday returns 6.
     */
    fun firstWeekdayOffsetMonday(year: Int, month: Int): Int {
        if (month !in 1..12) return 0
        val dayOfWeek = calendarOf(year, month, 1).get(Calendar.DAY_OF_WEEK)
        return (dayOfWeek + 5) % 7
    }

    fun display(date: String): String {
        val formatter = displayFormatters().first
        return synchronized(formatter) {
            parse(date)?.let { parsed -> formatter.format(parsed) } ?: date
        }
    }

    fun displayWithWeekday(date: String): String {
        val formatter = displayFormatters().second
        return synchronized(formatter) {
            parse(date)?.let { parsed -> formatter.format(parsed) } ?: date
        }
    }

    private fun displayFormatters(): Pair<DateFormat, DateFormat> {
        val locale = Locale.getDefault()
        synchronized(this) {
            if (locale != displayLocale) {
                displayLocale = locale
                displayDateFormat = DateFormat.getDateInstance(DateFormat.LONG, locale)
                displayWithWeekdayFormat = DateFormat.getDateInstance(DateFormat.FULL, locale)
            }
            return displayDateFormat!! to displayWithWeekdayFormat!!
        }
    }

    fun plusDays(date: String, days: Int): String? =
        shift(date) { calendar -> calendar.add(Calendar.DAY_OF_MONTH, days) }

    fun plusMonths(date: String, months: Int): String? =
        shift(date) { calendar -> calendar.add(Calendar.MONTH, months) }

    fun plusYears(date: String, years: Int): String? =
        shift(date) { calendar -> calendar.add(Calendar.YEAR, years) }

    /** Monday-based week start for a yyyy-MM-dd date. */
    fun startOfWeek(date: String): String? {
        if (!isValid(date)) return null
        val parsed = parse(date) ?: return null
        val calendar = Calendar.getInstance().apply { time = parsed }
        val mondayOffset = (calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7
        calendar.add(Calendar.DAY_OF_MONTH, -mondayOffset)
        return synchronized(fileDateFormat) { fileDateFormat.format(calendar.time) }
    }

    /** yyyy-MM-dd -> MM-dd for compact chart labels. */
    fun shortDate(date: String): String = if (isValid(date)) date.substring(5) else date

    private fun shift(date: String, block: (Calendar) -> Unit): String? {
        if (!isValid(date)) return null
        val parsed = parse(date) ?: return null
        val calendar = Calendar.getInstance().apply { time = parsed }
        block(calendar)
        return synchronized(fileDateFormat) { fileDateFormat.format(calendar.time) }
    }

    private fun parse(date: String): Date? = synchronized(fileDateFormat) {
        runCatching { fileDateFormat.parse(date) }.getOrNull()
    }

    private fun calendarOf(year: Int, month: Int, day: Int): Calendar =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day)
        }
}
