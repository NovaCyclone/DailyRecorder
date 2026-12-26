package com.example.dailyrecorder.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class DiaryDatesTest {

    @Test
    fun `today uses the file name pattern`() {
        val today = DiaryDates.today()

        assertTrue(DiaryDates.isValid(today))
        assertTrue(Regex("""\d{4}-\d{2}-\d{2}""").matches(today))
    }

    @Test
    fun `impossible dates are rejected`() {
        assertFalse(DiaryDates.isValid("2026-13-01"))
        assertFalse(DiaryDates.isValid("2026-02-30"))
        assertFalse(DiaryDates.isValid("not-a-date"))
    }

    @Test
    fun `display text uses a readable Chinese date`() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.CHINA)
            assertTrue(DiaryDates.display("2026-10-23").contains("2026年10月23日"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun `dates can be shifted by days months and years`() {
        assertEquals("2026-10-30", DiaryDates.plusDays("2026-10-23", 7))
        assertEquals("2026-11-23", DiaryDates.plusMonths("2026-10-23", 1))
        assertEquals("2027-10-23", DiaryDates.plusYears("2026-10-23", 1))
        assertEquals("2026-02-28", DiaryDates.plusMonths("2026-01-31", 1))
    }

    @Test
    fun `week starts on monday and short date omits the year`() {
        assertEquals("2026-10-19", DiaryDates.startOfWeek("2026-10-23"))
        assertEquals("2026-10-12", DiaryDates.startOfWeek("2026-10-18"))
        assertEquals("10-23", DiaryDates.shortDate("2026-10-23"))
    }

    @Test
    fun `only dates after today are future`() {
        assertFalse(DiaryDates.isFuture(DiaryDates.today()))
        assertFalse(DiaryDates.isFuture("2000-01-01"))
        assertTrue(DiaryDates.isFuture("2999-12-31"))
        assertFalse(DiaryDates.isFuture("not-a-date"))
    }
}
