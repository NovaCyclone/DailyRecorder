package com.example.dailyrecorder.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the built-in look the app ships with: the default home layout
 * arrangement and how it is validated.
 */
class HomeDefaultsTest {

    private fun box(region: HomeRegion): List<Int> =
        listOf(region.col, region.row, region.colSpan, region.rowSpan)

    @Test
    fun `default home layout arranges every entry`() {
        val entries = HomeEntry.values().toList()
        val regions = HomeLayoutStore.defaultRegions(entries)

        assertEquals(entries.size, regions.size)
        assertEquals(listOf(0, 0, 2, 2), box(regions.single { it.entry == HomeEntry.DIARY }))
        assertEquals(listOf(0, 3, 1, 2), box(regions.single { it.entry == HomeEntry.ACCOUNTING }))
        assertEquals(
            listOf(0, 2, 1, 1),
            box(regions.single { it.entry == HomeEntry.IMPORTANT_EVENT })
        )
        assertEquals(listOf(1, 2, 2, 2), box(regions.single { it.entry == HomeEntry.SCHEDULE }))
        assertEquals(listOf(2, 0, 1, 1), box(regions.single { it.entry == HomeEntry.MAP }))
        assertEquals(listOf(1, 4, 2, 1), box(regions.single { it.entry == HomeEntry.LONG_NOTE }))
        assertEquals(listOf(2, 1, 1, 1), box(regions.single { it.entry == HomeEntry.REMEMBER }))

        // The shipped desktop leaves the bottom row free.
        assertEquals(
            HomeLayoutStore.ROWS - 1,
            regions.maxOf { region -> region.row + region.rowSpan }
        )
        assertNotNull(HomeLayoutStore.validateRegions(entries, regions))
    }

    @Test
    fun `default home layout fills the grid for fewer entries`() {
        val entries = listOf(HomeEntry.DIARY, HomeEntry.SCHEDULE)
        val regions = HomeLayoutStore.defaultRegions(entries)

        assertEquals(entries.size, regions.size)
        assertEquals(HomeLayoutStore.ROWS, regions.sumOf { region -> region.rowSpan })
        assertTrue(regions.all { region -> region.colSpan == HomeLayoutStore.COLUMNS })
        assertNotNull(HomeLayoutStore.validateRegions(entries, regions))
    }

    @Test
    fun `areas without an entry are rejected`() {
        val entries = listOf(HomeEntry.DIARY)
        val regions = listOf(HomeRegion(0, 0, 3, HomeLayoutStore.ROWS))

        assertNull(HomeLayoutStore.validateRegions(entries, regions))
    }
}
