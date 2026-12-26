package com.example.dailyrecorder.ui

import com.example.dailyrecorder.data.HomeLayoutStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeGridModeTest {

    @Test
    fun portraitPhoneUsesTheNormal3x6Desktop() {
        val mode = HomeGridMode.resolve(1080, 2400)

        assertFalse(mode.adaptive)
        assertEquals(HomeLayoutStore.COLUMNS, mode.columns)
        assertEquals(HomeLayoutStore.ROWS, mode.rows)
    }

    @Test
    fun landscapeUsesFourColumnsAndTwoRows() {
        val mode = HomeGridMode.resolve(2400, 1080)

        assertTrue(mode.adaptive)
        assertEquals(4, mode.columns)
        assertEquals(2, mode.rows)
    }

    @Test
    fun veryTallScreenUsesFourColumnsAndTwoRows() {
        val mode = HomeGridMode.resolve(1080, 6000)

        assertTrue(mode.adaptive)
        assertEquals(4, mode.columns)
        assertEquals(2, mode.rows)
    }

    @Test
    fun squareScreenKeepsTheNormalDesktop() {
        val mode = HomeGridMode.resolve(1200, 1200)

        assertFalse(mode.adaptive)
        assertEquals(HomeLayoutStore.COLUMNS, mode.columns)
        assertEquals(HomeLayoutStore.ROWS, mode.rows)
    }
}
