package com.example.dailyrecorder.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FortuneEvaluatorTest {

    private fun context(
        diaryWordCount: Int = 0,
        diaryCount: Int = 1,
        longNoteCount: Int = 0,
        longNoteWordCount: Int = 0,
        checkInCount: Int = 0,
        checkIns: List<CheckInEntry> = emptyList(),
        routeCount: Int = 0,
        events: List<ScheduleEvent> = emptyList(),
        accountingCount: Int = 0,
        accountingAmount: Double = 0.0,
        diaryMood: Int? = null
    ) = FortuneContext(
        diaryWordCount = diaryWordCount,
        diaryCount = diaryCount,
        longNoteCount = longNoteCount,
        longNoteWordCount = longNoteWordCount,
        checkInCount = checkInCount,
        checkIns = checkIns,
        routeCount = routeCount,
        events = events,
        accountingCount = accountingCount,
        accountingAmount = accountingAmount,
        diaryMood = diaryMood
    )

    private fun logic(
        category: FortuneCategory,
        control: FortuneControl,
        comparator: FortuneComparator,
        value1: Double = 0.0,
        value2: Double = 0.0
    ) = FortuneLogic(
        id = "logic",
        category = category,
        control = control,
        comparator = comparator,
        weight = 1,
        fileName = "wordcount1.txt",
        value1 = value1,
        value2 = value2
    )

    private fun checkIn(
        place: String = "",
        latitude: Double = 0.0,
        longitude: Double = 0.0
    ) = CheckInEntry(
        id = "2026-10-23-1",
        placeName = place,
        body = "body",
        location = CheckInLocation(latitude, longitude),
        createdAt = 0L,
        txtFile = File("2026-10-23-1.txt")
    )

    private fun timed(startMinute: Int, endMinute: Int) = ScheduleEvent(
        id = "timed",
        name = "event",
        date = "2026-10-23",
        startMinute = startMinute,
        endMinute = endMinute
    )

    private fun alarm(startMinute: Int) = ScheduleEvent(
        id = "alarm",
        name = "alarm",
        date = "2026-10-23",
        startMinute = startMinute,
        endMinute = startMinute,
        type = ScheduleEventType.ALARM
    )

    private fun allDay() = ScheduleEvent(
        id = "all-day",
        name = "trip",
        date = "2026-10-23",
        startMinute = 0,
        endMinute = 0,
        type = ScheduleEventType.ALL_DAY
    )

    @Test
    fun `diary word count and record count`() {
        val wordCount = logic(
            FortuneCategory.DIARY,
            FortuneControl.WORD_COUNT,
            FortuneComparator.GREATER,
            value1 = 500.0
        )
        assertFalse(FortuneEvaluator.matches(wordCount, context(diaryWordCount = 500)))
        assertTrue(FortuneEvaluator.matches(wordCount, context(diaryWordCount = 501)))

        val between = logic(
            FortuneCategory.DIARY,
            FortuneControl.WORD_COUNT,
            FortuneComparator.BETWEEN,
            value1 = 100.0,
            value2 = 200.0
        )
        assertTrue(FortuneEvaluator.matches(between, context(diaryWordCount = 150)))
        assertFalse(FortuneEvaluator.matches(between, context(diaryWordCount = 201)))

        // A swapped range is still a range.
        val swapped = logic(
            FortuneCategory.DIARY,
            FortuneControl.WORD_COUNT,
            FortuneComparator.BETWEEN,
            value1 = 200.0,
            value2 = 100.0
        )
        assertTrue(FortuneEvaluator.matches(swapped, context(diaryWordCount = 150)))

        val count = logic(
            FortuneCategory.DIARY,
            FortuneControl.RECORD_COUNT,
            FortuneComparator.LESS,
            value1 = 2.0
        )
        assertTrue(FortuneEvaluator.matches(count, context(diaryCount = 1)))
        assertFalse(FortuneEvaluator.matches(count, context(diaryCount = 2)))
    }

    @Test
    fun `diary mood`() {
        val between = logic(
            FortuneCategory.DIARY,
            FortuneControl.MOOD,
            FortuneComparator.BETWEEN,
            value1 = 5.0,
            value2 = 7.0
        )
        assertTrue(FortuneEvaluator.matches(between, context(diaryMood = 5)))
        assertTrue(FortuneEvaluator.matches(between, context(diaryMood = 7)))
        assertFalse(FortuneEvaluator.matches(between, context(diaryMood = 4)))
        // A day without a mood cannot satisfy a mood condition.
        assertFalse(FortuneEvaluator.matches(between, context(diaryMood = null)))

        val greater = logic(
            FortuneCategory.DIARY,
            FortuneControl.MOOD,
            FortuneComparator.GREATER,
            value1 = 4.0
        )
        assertTrue(FortuneEvaluator.matches(greater, context(diaryMood = 5)))
        assertFalse(FortuneEvaluator.matches(greater, context(diaryMood = 4)))
    }

    @Test
    fun `long note words and edited count`() {
        val words = logic(
            FortuneCategory.LONG_NOTE,
            FortuneControl.WORD_COUNT,
            FortuneComparator.BETWEEN,
            value1 = 300.0,
            value2 = 600.0
        )
        assertTrue(
            FortuneEvaluator.matches(
                words,
                context(longNoteCount = 2, longNoteWordCount = 500)
            )
        )
        assertFalse(
            FortuneEvaluator.matches(
                words,
                context(longNoteCount = 2, longNoteWordCount = 700)
            )
        )

        val count = logic(
            FortuneCategory.LONG_NOTE,
            FortuneControl.RECORD_COUNT,
            FortuneComparator.GREATER,
            value1 = 1.0
        )
        assertTrue(FortuneEvaluator.matches(count, context(longNoteCount = 2)))
        assertFalse(FortuneEvaluator.matches(count, context(longNoteCount = 1)))
    }

    @Test
    fun `check in count latitude and longitude`() {
        val checkIns = listOf(
            checkIn(place = "西湖", latitude = 30.1, longitude = 120.1),
            checkIn(place = "灵隐寺", latitude = 30.3, longitude = 120.3)
        )

        val count = logic(
            FortuneCategory.CHECK_IN,
            FortuneControl.RECORD_COUNT,
            FortuneComparator.GREATER,
            value1 = 1.0
        )
        assertTrue(
            FortuneEvaluator.matches(
                count,
                context(checkInCount = checkIns.size, checkIns = checkIns)
            )
        )

        val latitude = logic(
            FortuneCategory.CHECK_IN,
            FortuneControl.LATITUDE,
            FortuneComparator.BETWEEN,
            value1 = 30.2,
            value2 = 30.4
        )
        assertTrue(FortuneEvaluator.matches(latitude, context(checkIns = checkIns)))

        val longitude = logic(
            FortuneCategory.CHECK_IN,
            FortuneControl.LONGITUDE,
            FortuneComparator.GREATER,
            value1 = 121.0
        )
        assertFalse(FortuneEvaluator.matches(longitude, context(checkIns = checkIns)))
    }

    @Test
    fun `route count`() {
        val hasRoute = logic(
            FortuneCategory.ROUTE,
            FortuneControl.RECORD_COUNT,
            FortuneComparator.GREATER,
            value1 = 0.0
        )
        assertTrue(FortuneEvaluator.matches(hasRoute, context(routeCount = 1)))
        assertFalse(FortuneEvaluator.matches(hasRoute, context(routeCount = 0)))
    }

    @Test
    fun `schedule count uses the events dated that day`() {
        val events = listOf(timed(9 * 60, 11 * 60), alarm(7 * 60), allDay())

        val greater = logic(
            FortuneCategory.SCHEDULE,
            FortuneControl.SCHEDULE_COUNT,
            FortuneComparator.GREATER,
            value1 = 2.0
        )
        assertTrue(FortuneEvaluator.matches(greater, context(events = events)))
        assertFalse(FortuneEvaluator.matches(greater, context(events = events.take(2))))

        val between = logic(
            FortuneCategory.SCHEDULE,
            FortuneControl.SCHEDULE_COUNT,
            FortuneComparator.BETWEEN,
            value1 = 1.0,
            value2 = 3.0
        )
        assertTrue(FortuneEvaluator.matches(between, context(events = events)))
        assertFalse(FortuneEvaluator.matches(between, context(events = emptyList())))
    }

    @Test
    fun `accounting count and amount`() {
        val count = logic(
            FortuneCategory.ACCOUNTING,
            FortuneControl.RECORD_COUNT,
            FortuneComparator.BETWEEN,
            value1 = 1.0,
            value2 = 2.0
        )
        assertTrue(
            FortuneEvaluator.matches(
                count,
                context(accountingCount = 2, accountingAmount = 120.5)
            )
        )

        val amount = logic(
            FortuneCategory.ACCOUNTING,
            FortuneControl.AMOUNT,
            FortuneComparator.GREATER,
            value1 = 100.0
        )
        assertTrue(
            FortuneEvaluator.matches(amount, context(accountingAmount = 120.5))
        )
        assertFalse(
            FortuneEvaluator.matches(amount, context(accountingAmount = 100.0))
        )
    }

    @Test
    fun `controls outside their category never match`() {
        assertFalse(
            FortuneEvaluator.matches(
                logic(
                    FortuneCategory.DIARY,
                    FortuneControl.AMOUNT,
                    FortuneComparator.GREATER,
                    value1 = 1.0
                ),
                context(accountingAmount = 100.0)
            )
        )
        assertFalse(
            FortuneEvaluator.matches(
                logic(
                    FortuneCategory.SCHEDULE,
                    FortuneControl.WORD_COUNT,
                    FortuneComparator.GREATER,
                    value1 = 1.0
                ),
                context(diaryWordCount = 100)
            )
        )
    }
}
