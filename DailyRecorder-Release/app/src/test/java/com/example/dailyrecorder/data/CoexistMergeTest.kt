package com.example.dailyrecorder.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class CoexistMergeTest {

    private lateinit var root: File

    @Before
    fun setUp() {
        root = File.createTempFile("daily-recorder-merge-test", "").apply {
            delete()
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `accounting keeps both months and categories without duplicating rows`() {
        val targetRoot = File(root, "target-accounting")
        val sourceRoot = File(root, "source-accounting")
        val target = AccountingRepository(targetRoot)
        val source = AccountingRepository(sourceRoot)
        val shared = AccountingEntry("早餐", "12.00", "餐饮", "2026-10-23")
        val localOnly = AccountingEntry("午饭", "20.00", "餐饮", "2026-10-23")
        val backupOnly = AccountingEntry("地铁", "4.00", "交通", "2026-10-24")

        assertTrue(target.save("2026-10", listOf(shared, localOnly)))
        assertTrue(source.save("2026-10", listOf(shared, backupOnly)))
        assertTrue(target.addCategory("餐饮"))
        assertTrue(source.addCategory("交通"))

        assertTrue(target.mergeFromFolder(sourceRoot))

        val merged = target.listEntries("2026-10")
        assertEquals(3, merged.size)
        assertTrue(merged.contains(localOnly))
        assertTrue(merged.contains(backupOnly))
        assertEquals(setOf("餐饮", "交通"), target.readCategories().toSet())
    }

    @Test
    fun `remember entries merge by name and skip duplicate rows`() {
        val target = RememberRepository.fromDirectory(File(root, "target-remember"))
        val source = RememberRepository.fromDirectory(File(root, "source-remember"))
        val targetEntry = RememberEntry(
            id = "app-entry",
            name = "单词",
            contents = listOf(
                RememberContent("app-english", "英文"),
                RememberContent("app-chinese", "中文")
            ),
            createdAt = 1L,
            updatedAt = 1L
        )
        assertTrue(target.saveEntry(targetEntry))
        assertTrue(
            target.addData(
                targetEntry.id,
                listOf(
                    RememberDataValue("app-english", "apple"),
                    RememberDataValue("app-chinese", "苹果")
                )
            ) != null
        )

        val sourceEntry = RememberEntry(
            id = "backup-entry",
            name = "单词",
            contents = listOf(
                RememberContent("backup-english", "英文"),
                RememberContent("backup-chinese", "中文"),
                RememberContent("backup-phonetic", "音标")
            ),
            createdAt = 2L,
            updatedAt = 2L
        )
        assertTrue(source.saveEntry(sourceEntry))
        val backupEnglish = RememberDataValue("backup-english", "apple")
        val backupChinese = RememberDataValue("backup-chinese", "苹果")
        assertTrue(
            source.addData(sourceEntry.id, listOf(backupEnglish, backupChinese)) != null
        )
        assertTrue(
            source.addData(
                sourceEntry.id,
                listOf(
                    RememberDataValue("backup-english", "banana"),
                    RememberDataValue("backup-chinese", "香蕉"),
                    RememberDataValue("backup-phonetic", "/bəˈnɑːnə/")
                )
            ) != null
        )

        assertTrue(target.mergeFromFolder(source.storageDirectory))

        val mergedEntry = target.entries().single()
        assertEquals(targetEntry.id, mergedEntry.id)
        assertEquals(setOf("英文", "中文", "音标"), mergedEntry.contents.map { it.name }.toSet())
        assertEquals(2, target.datasForEntry(targetEntry.id).size)
    }
}
