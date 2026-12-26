package com.example.dailyrecorder.data

enum class RepeatFrequency {
    DAILY,
    WEEKLY,
    MONTHLY
}

enum class RepeatPreset {
    NONE,
    DAILY_WEEK,
    WEEKLY_MONTH,
    MONTHLY_YEAR,
    WEEKLY_YEAR,
    CUSTOM
}

/**
 * Expands a repeat preset into concrete dates. Ranges start at the selected
 * date and move forward; "a week", "a month" and "a year" are measured from
 * that date, not from the calendar week/month/year.
 *
 * The custom count is the total number of occurrences, including the first one.
 */
object RepeatSchedule {

    const val MAX_CUSTOM_COUNT = 1000

    fun dates(
        baseDate: String,
        preset: RepeatPreset,
        customCount: Int = 0,
        frequency: RepeatFrequency = RepeatFrequency.DAILY
    ): List<String> {
        if (!DiaryDates.isValid(baseDate)) return emptyList()

        val dates = when (preset) {
            RepeatPreset.NONE -> listOf(baseDate)
            RepeatPreset.DAILY_WEEK -> generateDays(baseDate, 7, 1)

            RepeatPreset.WEEKLY_MONTH -> {
                val end = DiaryDates.plusMonths(baseDate, 1) ?: return listOf(baseDate)
                generateUntil(baseDate, end, 7)
            }

            RepeatPreset.MONTHLY_YEAR -> {
                val end = DiaryDates.plusYears(baseDate, 1) ?: return listOf(baseDate)
                generateMonthly(baseDate, end)
            }

            RepeatPreset.WEEKLY_YEAR -> {
                val end = DiaryDates.plusYears(baseDate, 1) ?: return listOf(baseDate)
                generateUntil(baseDate, end, 7)
            }

            RepeatPreset.CUSTOM -> generateCustom(baseDate, customCount, frequency)
        }

        return dates.filter(::isSupportedDate).distinct()
    }

    private fun generateDays(baseDate: String, count: Int, stepDays: Int): List<String> =
        (0 until count).mapNotNull { index ->
            DiaryDates.plusDays(baseDate, index * stepDays)
        }

    private fun generateUntil(
        baseDate: String,
        endDate: String,
        stepDays: Int
    ): List<String> {
        val result = mutableListOf<String>()
        var index = 0
        while (result.size <= MAX_CUSTOM_COUNT) {
            val date = DiaryDates.plusDays(baseDate, index * stepDays) ?: break
            if (date >= endDate) break
            result += date
            index++
        }
        return result
    }

    private fun generateMonthly(baseDate: String, endDate: String): List<String> {
        val result = mutableListOf<String>()
        var index = 0
        while (result.size <= MAX_CUSTOM_COUNT) {
            val date = DiaryDates.plusMonths(baseDate, index) ?: break
            if (date >= endDate) break
            result += date
            index++
        }
        return result
    }

    private fun generateCustom(
        baseDate: String,
        count: Int,
        frequency: RepeatFrequency
    ): List<String> {
        if (count !in 1..MAX_CUSTOM_COUNT) return emptyList()
        return (0 until count).mapNotNull { index ->
            when (frequency) {
                RepeatFrequency.DAILY -> DiaryDates.plusDays(baseDate, index)
                RepeatFrequency.WEEKLY -> DiaryDates.plusDays(baseDate, index * 7)
                RepeatFrequency.MONTHLY -> DiaryDates.plusMonths(baseDate, index)
            }
        }
    }

    private fun isSupportedDate(date: String): Boolean {
        val year = DiaryDates.yearOf(date)
        return year in DiaryDates.MIN_YEAR..DiaryDates.MAX_YEAR
    }
}
