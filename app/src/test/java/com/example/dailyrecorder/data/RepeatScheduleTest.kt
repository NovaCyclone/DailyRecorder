package com.example.dailyrecorder.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatScheduleTest {

    @Test
    fun `daily for a week creates seven occurrences`() {
        val dates = RepeatSchedule.dates(
            baseDate = "2026-10-23",
            preset = RepeatPreset.DAILY_WEEK
        )

        assertEquals(7, dates.size)
        assertEquals("2026-10-23", dates.first())
        assertEquals("2026-10-29", dates.last())
    }

    @Test
    fun `weekly for a month moves forward from the selected date`() {
        val dates = RepeatSchedule.dates(
            baseDate = "2026-10-23",
            preset = RepeatPreset.WEEKLY_MONTH
        )

        assertEquals(
            listOf("2026-10-23", "2026-10-30", "2026-11-06", "2026-11-13", "2026-11-20"),
            dates
        )
    }

    @Test
    fun `monthly for a year creates twelve occurrences`() {
        val dates = RepeatSchedule.dates(
            baseDate = "2026-10-23",
            preset = RepeatPreset.MONTHLY_YEAR
        )

        assertEquals(12, dates.size)
        assertEquals("2026-10-23", dates.first())
        assertEquals("2027-09-23", dates.last())
    }

    @Test
    fun `weekly for a year stays before the one year boundary`() {
        val dates = RepeatSchedule.dates(
            baseDate = "2026-10-23",
            preset = RepeatPreset.WEEKLY_YEAR
        )

        assertEquals("2026-10-23", dates.first())
        assertTrue(dates.all { it < "2027-10-23" })
        assertTrue(dates.size >= 52)
    }

    @Test
    fun `custom count includes the first occurrence`() {
        val dates = RepeatSchedule.dates(
            baseDate = "2026-10-23",
            preset = RepeatPreset.CUSTOM,
            customCount = 3,
            frequency = RepeatFrequency.WEEKLY
        )

        assertEquals(listOf("2026-10-23", "2026-10-30", "2026-11-06"), dates)
    }

    @Test
    fun `custom monthly keeps the original day where possible`() {
        val dates = RepeatSchedule.dates(
            baseDate = "2026-01-31",
            preset = RepeatPreset.CUSTOM,
            customCount = 3,
            frequency = RepeatFrequency.MONTHLY
        )

        assertEquals(listOf("2026-01-31", "2026-02-28", "2026-03-31"), dates)
    }

    @Test
    fun `invalid custom count creates nothing`() {
        assertTrue(
            RepeatSchedule.dates(
                baseDate = "2026-10-23",
                preset = RepeatPreset.CUSTOM,
                customCount = 0,
                frequency = RepeatFrequency.DAILY
            ).isEmpty()
        )
    }
}
