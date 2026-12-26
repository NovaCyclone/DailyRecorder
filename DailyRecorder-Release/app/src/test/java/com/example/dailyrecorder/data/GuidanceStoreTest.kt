package com.example.dailyrecorder.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class GuidanceStoreTest {

    private lateinit var root: File
    private lateinit var store: GuidanceStore

    @Before
    fun setUp() {
        root = File.createTempFile("guidance-test", "").apply {
            delete()
            mkdirs()
        }
        store = GuidanceStore(root)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `ensure creates guidance txt with the placeholder`() {
        val file = store.ensure()!!

        assertTrue(file.isFile)
        assertEquals(GuidanceStore.FILE_NAME, file.name)
        assertEquals(GuidanceStore.PLACEHOLDER, file.readText(Charsets.UTF_8))
    }

    @Test
    fun `an existing tutorial text is not overwritten`() {
        val file = File(root, GuidanceStore.FILE_NAME)
        file.writeText("我自己写的内容", Charsets.UTF_8)

        store.ensure()

        assertEquals("我自己写的内容", file.readText(Charsets.UTF_8))
    }

    @Test
    fun `an empty existing file is filled with the placeholder`() {
        val file = File(root, GuidanceStore.FILE_NAME)
        file.writeText("", Charsets.UTF_8)

        store.ensure()

        assertEquals(GuidanceStore.PLACEHOLDER, file.readText(Charsets.UTF_8))
    }
}
