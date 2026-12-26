package com.example.dailyrecorder.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class CheckInRepositoryTest {

    private lateinit var root: File
    private lateinit var repository: CheckInRepository

    private val location = CheckInLocation(31.274321, 120.138049)

    @Before
    fun setUp() {
        root = File.createTempFile("daily-recorder-checkin-test", "").apply {
            delete()
            mkdirs()
        }
        repository = CheckInRepository(root)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `a point with a place name but no note is saved and readable`() {
        val id = "2026-11-10-1794285032350"

        assertTrue(repository.saveEntry(id, "太湖1", "", location))

        val entry = repository.readEntry(id)
        assertNotNull(entry)
        assertEquals("太湖1", entry!!.placeName)
        assertEquals("", entry.body)
        assertEquals(location.latitude, entry.location.latitude, 0.000001)
        assertEquals(location.longitude, entry.location.longitude, 0.000001)
        assertEquals(listOf(entry), repository.listEntries())
    }

    @Test
    fun `a blank entry is deleted instead of leaving empty files behind`() {
        val id = "2026-11-10-1794285032350"
        repository.saveEntry(id, "太湖1", "", location)

        assertTrue(repository.saveEntry(id, "", "", location))

        assertNull(repository.readEntry(id))
        assertTrue(!repository.fileFor(id).exists())
        assertTrue(!repository.placeFile(id).exists())
        assertTrue(!repository.locationFile(id).exists())
    }

    @Test
    fun `saving one point does not touch the other points of that day`() {
        val first = "2026-11-10-1794285032350"
        val second = "2026-11-10-1794285069297"
        repository.saveEntry(first, "太湖1", "", location)
        val before = repository.readEntry(first)

        repository.saveEntry(second, "太湖2", "", location)

        assertEquals(before, repository.readEntry(first))
        assertEquals("太湖1", repository.readEntry(first)?.placeName)
        assertEquals("太湖2", repository.readEntry(second)?.placeName)
    }

    @Test
    fun `moving a point rewrites only its location`() {
        val id = "2026-11-10-1794285032350"
        repository.saveEntry(id, "太湖1", "备注", location)
        val placeBefore = repository.placeFile(id).readText(Charsets.UTF_8)
        val bodyBefore = repository.fileFor(id).readText(Charsets.UTF_8)
        val moved = CheckInLocation(31.280000, 120.140000)

        assertTrue(repository.updateLocation(id, moved))

        val entry = repository.readEntry(id)
        assertNotNull(entry)
        assertEquals(moved.latitude, entry!!.location.latitude, 0.000001)
        assertEquals(moved.longitude, entry.location.longitude, 0.000001)
        assertEquals("太湖1", entry.placeName)
        assertEquals("备注", entry.body)
        assertEquals(placeBefore, repository.placeFile(id).readText(Charsets.UTF_8))
        assertEquals(bodyBefore, repository.fileFor(id).readText(Charsets.UTF_8))
    }

    @Test
    fun `moving a point that was never saved reports failure`() {
        assertFalse(repository.updateLocation("2026-11-10-1794285032350", location))
    }

    @Test
    fun `moving a point rejects an invalid coordinate`() {
        val id = "2026-11-10-1794285032350"
        repository.saveEntry(id, "太湖1", "", location)

        assertFalse(repository.updateLocation(id, CheckInLocation(Double.NaN, 120.1)))
        assertEquals(location.latitude, repository.readEntry(id)!!.location.latitude, 0.000001)
    }
}
