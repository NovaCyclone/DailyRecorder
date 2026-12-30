package com.example.dailyrecorder.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TrashRepositoryTest {

    private lateinit var root: File

    @Before
    fun setUp() {
        root = File.createTempFile("daily-recorder-trash-test", "").apply {
            delete()
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `a diary moves to recently deleted and restores with its content`() {
        val repository = DiaryRepository(root)
        val date = "2026-10-23"
        assertTrue(repository.save(date, "标题", "正文"))

        assertTrue(repository.moveToTrash(date, encryptTrash = false))

        assertFalse(repository.exists(date))
        assertTrue(repository.listEntries().isEmpty())
        val trashed = repository.recentlyDeleted().single()
        assertEquals(date, trashed.date)
        assertEquals("标题", trashed.title)

        assertTrue(repository.restoreFromTrash(trashed.id))

        assertTrue(repository.exists(date))
        val content = repository.readContent(date)
        assertNotNull(content)
        assertEquals("标题", content!!.title)
        assertEquals("正文", content.body)
        assertTrue(repository.recentlyDeleted().isEmpty())
    }

    @Test
    fun `a long note keeps its id in recently deleted`() {
        val repository = LongNoteRepository(root)
        val id = repository.createEmpty()!!
        assertTrue(repository.save(id, "长笔记", "内容"))

        assertTrue(repository.moveToTrash(id, encryptTrash = false))

        assertFalse(repository.exists(id))
        val trashed = repository.recentlyDeleted().single()
        assertEquals(id, trashed.noteId)
        assertEquals("长笔记", trashed.title)

        // The id must not be recycled while the note is waiting in the trash.
        val next = repository.createEmpty()!!
        assertTrue(next > id)

        assertTrue(repository.restoreFromTrash(trashed.id))
        val content = repository.readContent(id)
        assertNotNull(content)
        assertEquals("内容", content!!.body)
    }

    @Test
    fun `expired trash items are purged`() {
        val store = TrashStore(root, "diaries")
        val old = System.currentTimeMillis() - TrashStore.RETENTION_MILLIS - 1_000L
        val item = store.createItem("2026-10-23", protected = false, now = old)!!
        assertTrue(item.directory.isDirectory)

        assertTrue(store.purgeExpired())

        assertFalse(item.directory.exists())
    }

    @Test
    fun `backup inspection detects recently deleted entries`() {
        val withTrash = ByteArrayOutputStream().use { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("diaries/.recently_deleted/item/trash-meta.txt"))
                zip.write("key=2026-10-23".toByteArray())
                zip.closeEntry()
            }
            output.toByteArray()
        }
        assertTrue(BackupManager.containsRecentlyDeleted(ByteArrayInputStream(withTrash)))

        val withoutTrash = ByteArrayOutputStream().use { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("diaries/2026-10/2026-10-23.txt"))
                zip.write("body".toByteArray())
                zip.closeEntry()
            }
            output.toByteArray()
        }
        assertFalse(BackupManager.containsRecentlyDeleted(ByteArrayInputStream(withoutTrash)))
    }

    @Test
    fun `a hidden category survives saving and parsing`() {
        val store = NoteCategoryStore(root)
        val category = store.add("工作", null)!!
        assertTrue(store.setHidden(category.id, true))

        val reloaded = NoteCategoryStore(root).find(category.id)
        assertNotNull(reloaded)
        assertTrue(reloaded!!.hidden)
        assertTrue(reloaded.color == null)

        assertTrue(store.update(category.id, "工作2", 0xFF112233.toInt(), true))
        val updated = NoteCategoryStore(root).find(category.id)!!
        assertEquals("工作2", updated.name)
        assertEquals(0xFF112233.toInt(), updated.color)
        assertTrue(updated.hidden)
    }
}
