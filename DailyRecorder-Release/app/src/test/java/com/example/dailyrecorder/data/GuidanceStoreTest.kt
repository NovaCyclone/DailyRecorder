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

    @Test
    fun `the bundled tutorial is written when the file is missing`() {
        val bundled = "# 新手教程\n\n## 日记"
        val file = GuidanceStore(root, bundledText = { bundled }).ensure()!!

        assertEquals(bundled, file.readText(Charsets.UTF_8))
    }

    @Test
    fun `the bundled tutorial replaces the old placeholder`() {
        val file = File(root, GuidanceStore.FILE_NAME)
        file.writeText(GuidanceStore.PLACEHOLDER, Charsets.UTF_8)

        GuidanceStore(root, bundledText = { "# 新手教程" }).ensure()

        assertEquals("# 新手教程", file.readText(Charsets.UTF_8))
    }

    @Test
    fun `the bundled tutorial keeps a user written guide`() {
        val file = File(root, GuidanceStore.FILE_NAME)
        file.writeText("我自己写的内容", Charsets.UTF_8)

        GuidanceStore(root, bundledText = { "# 新手教程" }).ensure()

        assertEquals("我自己写的内容", file.readText(Charsets.UTF_8))
    }

    @Test
    fun `an upgraded tutorial replaces the text the app wrote itself`() {
        var writtenHash: String? = null

        fun store(text: String) = GuidanceStore(
            documentsDirectory = root,
            bundledText = { text },
            lastWrittenHash = { writtenHash },
            rememberWrittenHash = { hash -> writtenHash = hash }
        )

        store("旧教程").ensure()
        store("新教程").ensure()

        assertEquals(
            "新教程",
            File(root, GuidanceStore.FILE_NAME).readText(Charsets.UTF_8)
        )
    }

    @Test
    fun `an upgraded tutorial keeps the text the user edited`() {
        var writtenHash: String? = null

        fun store(text: String) = GuidanceStore(
            documentsDirectory = root,
            bundledText = { text },
            lastWrittenHash = { writtenHash },
            rememberWrittenHash = { hash -> writtenHash = hash }
        )

        store("旧教程").ensure()
        val file = File(root, GuidanceStore.FILE_NAME)
        file.writeText("我改过的内容", Charsets.UTF_8)

        store("新教程").ensure()

        assertEquals("我改过的内容", file.readText(Charsets.UTF_8))
    }
}
