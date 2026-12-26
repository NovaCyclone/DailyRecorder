package com.example.dailyrecorder.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FortuneTextTest {

    @Test
    fun expandsLineBreakEscape() {
        assertEquals("上上签\n今天宜早睡", FortuneText.withLineBreaks("上上签\\n今天宜早睡"))
    }

    @Test
    fun leavesPlainTextUntouched() {
        assertEquals("上上签", FortuneText.withLineBreaks("上上签"))
    }

    @Test
    fun keepsRealLineBreaks() {
        assertEquals("a\nb\nc", FortuneText.withLineBreaks("a\nb\\nc"))
    }

    @Test
    fun expandsEveryEscape() {
        assertEquals("\n\n", FortuneText.withLineBreaks("\\n\\n"))
    }

    @Test
    fun keepsOtherBackslashSequences() {
        assertEquals("\\t", FortuneText.withLineBreaks("\\t"))
    }
}
