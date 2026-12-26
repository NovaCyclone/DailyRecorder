package com.example.dailyrecorder.ui

import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class MoodPaletteTest {

    @Test
    fun `mood scale has seven levels with calm white in the middle`() {
        assertEquals((1..7).toList(), MoodPalette.LEVELS)
        assertEquals(0xFFFFFFFF.toInt(), MoodPalette.color(4))
        assertEquals(Color.BLACK, MoodPalette.textColor(4))
        assertEquals(0xFFB3261E.toInt(), MoodPalette.color(1))
        assertEquals(0xFF1B6B3A.toInt(), MoodPalette.color(7))
    }
}
