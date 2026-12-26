package com.example.dailyrecorder.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FortuneStreakTest {

    private fun logic(
        comparator: FortuneDurationComparator,
        days: Int = 0,
        days2: Int = 0
    ) = FortuneLogic(
        id = "logic",
        category = FortuneCategory.DIARY,
        control = FortuneControl.WORD_COUNT,
        comparator = FortuneComparator.GREATER,
        weight = 1,
        fileName = "wordcount1.txt",
        value1 = 500.0,
        durationComparator = comparator,
        durationValue1 = days,
        durationValue2 = days2
    )

    @Test
    fun `no duration condition always matches`() {
        assertTrue(FortuneStreak.matches(logic(FortuneDurationComparator.NONE), 1))
        assertEquals(0, FortuneStreak.daysToInspect(logic(FortuneDurationComparator.NONE)))
    }

    @Test
    fun `greater compares the streak strictly`() {
        val rule = logic(FortuneDurationComparator.GREATER, days = 5)
        assertFalse(FortuneStreak.matches(rule, 5))
        assertTrue(FortuneStreak.matches(rule, 6))
        assertEquals(6, FortuneStreak.daysToInspect(rule))
    }

    @Test
    fun `less compares the streak strictly`() {
        val rule = logic(FortuneDurationComparator.LESS, days = 3)
        assertTrue(FortuneStreak.matches(rule, 2))
        assertFalse(FortuneStreak.matches(rule, 3))
        assertEquals(3, FortuneStreak.daysToInspect(rule))
    }

    @Test
    fun `between accepts its bounds and works with swapped values`() {
        val rule = logic(FortuneDurationComparator.BETWEEN, days = 3, days2 = 7)
        assertFalse(FortuneStreak.matches(rule, 2))
        assertTrue(FortuneStreak.matches(rule, 3))
        assertTrue(FortuneStreak.matches(rule, 7))
        assertFalse(FortuneStreak.matches(rule, 8))
        assertEquals(8, FortuneStreak.daysToInspect(rule))

        val swapped = logic(FortuneDurationComparator.BETWEEN, days = 7, days2 = 3)
        assertTrue(FortuneStreak.matches(swapped, 5))
        assertEquals(8, FortuneStreak.daysToInspect(swapped))
    }

    @Test
    fun `days to inspect never exceeds the supported streak`() {
        val huge = logic(FortuneDurationComparator.GREATER, days = 100000)
        assertEquals(FortuneStreak.MAX_STREAK, FortuneStreak.daysToInspect(huge))
    }
}
