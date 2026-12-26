package com.example.dailyrecorder.data

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import java.util.Locale
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class DiaryRepositoryTest {

    private lateinit var root: File
    private lateinit var repository: DiaryRepository

    @Before
    fun setUp() {
        root = File.createTempFile("daily-recorder-test", "").apply {
            delete()
            mkdirs()
        }
        repository = DiaryRepository(root)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `new diary creates its month folder, an empty txt and an empty title`() {
        val date = "2026-10-23"

        val file = repository.createEmpty(date)

        assertTrue(File(root, "2026-10").isDirectory)
        assertTrue(file.isFile)
        assertEquals(0L, file.length())
        assertTrue(repository.titleFile(date).isFile)
        assertEquals("", repository.titleFile(date).readText(Charsets.UTF_8))
    }

    @Test
    fun `save stores title and body separately`() {
        val date = "2026-10-23"
        assertTrue(
            repository.save(
                date,
                "秋日散步",
                "今天风很轻。\n\n沿着河边走了很久。"
            )
        )

        val entry = repository.listEntries().single()
        val content = repository.readContent(date)

        assertEquals(date, entry.date)
        assertEquals("秋日散步", entry.title)
        assertEquals(17, entry.wordCount)
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.CHINA)
            assertEquals("2026年10月23日", entry.displayDate)
        } finally {
            Locale.setDefault(previousLocale)
        }
        assertEquals("秋日散步", content?.title)
        assertEquals("今天风很轻。\n\n沿着河边走了很久。", content?.body)
    }

    @Test
    fun `a blank title is allowed and the body still counts`() {
        val date = "2026-10-23"
        repository.save(date, "   ", "只有正文")

        val entry = repository.listEntries().single()

        assertEquals("", entry.title)
        assertFalse(entry.hasTitle)
        assertEquals(4, entry.wordCount)
    }

    @Test
    fun `a title-only diary is kept and counts its title characters`() {
        val date = "2026-10-23"
        repository.save(date, "只有标题", "")

        val entry = repository.listEntries().single()

        assertEquals("只有标题", entry.title)
        assertEquals(4, entry.wordCount)
        assertTrue(repository.fileFor(date).isFile)
    }

    @Test
    fun `the first body line is not a title in the new format`() {
        val date = "2026-10-23"
        repository.save(date, "", "第一行正文\n第二行正文")

        val entry = repository.listEntries().single()

        assertEquals("", entry.title)
        assertEquals(10, entry.wordCount)
    }

    @Test
    fun `legacy first line is still read as the title`() {
        val date = "2026-10-23"
        repository.write(date, "旧标题\n旧正文")

        val entry = repository.listEntries().single()
        val content = repository.readContent(date)

        assertEquals("旧标题", entry.title)
        assertEquals(6, entry.wordCount)
        assertEquals("旧标题", content?.title)
        assertEquals("旧正文", content?.body)
    }

    @Test
    fun `a blank legacy first line leaves the title empty`() {
        val date = "2026-10-23"
        repository.write(date, "\n只有正文")

        val entry = repository.listEntries().single()

        assertEquals("", entry.title)
        assertEquals(4, entry.wordCount)
    }

    @Test
    fun `entries are listed newest first and invalid file names are ignored`() {
        repository.write("2026-09-30", "九月")
        repository.write("2026-10-01", "十月")
        File(root, "2026-10/not-a-date.txt").writeText("忽略我", Charsets.UTF_8)

        val dates = repository.listEntries().map { it.date }

        assertEquals(listOf("2026-10-01", "2026-09-30"), dates)
    }

    @Test
    fun `crlf line endings are understood`() {
        val date = "2026-10-23"
        repository.write(date, "标题\r\n正文\r\n第二行")

        val entry = repository.listEntries().single()

        assertEquals("标题", entry.title)
        assertEquals(7, entry.wordCount)
    }

    @Test
    fun `delete removes the txt and the title file`() {
        val date = "2026-10-23"
        val file = repository.createEmpty(date)
        repository.writeTitle(date, "标题")

        assertTrue(repository.delete(date))
        assertFalse(file.exists())
        assertFalse(repository.titleFile(date).exists())
        assertTrue(repository.delete(date))
    }

    @Test
    fun `markdown markers are stripped from the legacy title`() {
        val date = "2026-10-23"
        repository.write(date, "# 秋日 **散步**\n- 第一行\n- 第二行\n\n![图](2026-10-23-001.jpg)")

        val entry = repository.listEntries().single()

        assertEquals("秋日 散步", entry.title)
        assertEquals(10, entry.wordCount)
    }

    @Test
    fun `an image on the legacy first line leaves the title empty`() {
        val date = "2026-10-23"
        repository.write(date, "![图](2026-10-23-001.jpg)\n今天拍了照片")

        val entry = repository.listEntries().single()

        assertEquals("", entry.title)
        assertEquals(6, entry.wordCount)
    }

    @Test
    fun `images are stored next to the diary and numbered from 001`() {
        val date = "2026-10-23"

        val first = repository.saveImage(
            date,
            "jpg",
            ByteArrayInputStream(byteArrayOf(1, 2, 3))
        )!!
        val second = repository.saveImage(
            date,
            "png",
            ByteArrayInputStream(byteArrayOf(4, 5, 6))
        )!!

        assertEquals("2026-10-23-001.jpg", first.name)
        assertEquals("2026-10-23-002.png", second.name)
        assertEquals(File(root, "2026-10").canonicalFile, first.parentFile?.canonicalFile)
        assertArrayEquals(byteArrayOf(1, 2, 3), first.readBytes())
    }

    @Test
    fun `deleting an image frees its number for reuse`() {
        val date = "2026-10-23"
        val first = repository.saveImage(
            date,
            "jpg",
            ByteArrayInputStream(byteArrayOf(1))
        )!!
        repository.saveImage(date, "jpg", ByteArrayInputStream(byteArrayOf(2)))

        assertTrue(repository.deleteImage(date, first.name))
        assertFalse(first.exists())

        val reused = repository.saveImage(
            date,
            "jpg",
            ByteArrayInputStream(byteArrayOf(3))
        )!!

        assertEquals("2026-10-23-001.jpg", reused.name)
    }

    @Test
    fun `empty diary files are removed when the home list loads`() {
        val date = "2026-10-23"
        val file = repository.createEmpty(date)
        file.writeText("  \n\n", Charsets.UTF_8)

        assertTrue(repository.listEntries().isEmpty())
        assertFalse(file.exists())
        assertFalse(repository.titleFile(date).exists())
    }

    @Test
    fun `moods are stored per date and listed by month`() {
        val date = "2026-10-23"
        assertTrue(repository.writeMood(date, 4))

        assertEquals(4, repository.readMood(date))
        assertEquals(mapOf(date to 4), repository.moodsInMonth(2026, 10))
        assertTrue(repository.moodsInMonth(2026, 11).isEmpty())

        assertFalse(repository.writeMood(date, 0))
        assertEquals(4, repository.readMood(date))

        assertTrue(repository.deleteMood(date))
        assertEquals(null, repository.readMood(date))
    }

    @Test
    fun `mood seven is supported and invalid moods are rejected`() {
        val date = "2026-10-23"
        assertTrue(repository.writeMood(date, 7))

        assertEquals(7, repository.readMood(date))
        assertEquals(mapOf(date to 7), repository.allMoods())
        assertFalse(repository.writeMood(date, 8))
        assertEquals(7, repository.readMood(date))
    }

    @Test
    fun `empty diary cleanup also removes its mood`() {
        val date = "2026-10-23"
        repository.createEmpty(date)
        repository.fileFor(date).writeText(" \n", Charsets.UTF_8)
        assertTrue(repository.writeMood(date, 5))

        assertTrue(repository.listEntries().isEmpty())
        assertFalse(repository.moodFile(date).exists())
    }

    @Test
    fun `image names that escape the month folder are rejected`() {
        val date = "2026-10-23"
        val outside = File(root, "outside.jpg").apply { writeText("x") }

        assertEquals(null, repository.imageFile(date, "../outside.jpg"))
        assertFalse(repository.deleteImage(date, "../outside.jpg"))
        assertTrue(outside.exists())
    }
}
