package com.example.dailyrecorder.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
    fun `check-ins keep a conflicting id and merge route points`() {
        val targetRoot = File(root, "target-checkins")
        val sourceRoot = File(root, "source-checkins")
        val target = CheckInRepository(targetRoot)
        val source = CheckInRepository(sourceRoot)
        val sameId = "2026-10-24-1000"
        val localId = "2026-10-24-2000"
        val backupId = "2026-10-24-3000"

        assertTrue(
            target.saveEntry(
                sameId,
                "应用A",
                "应用正文",
                CheckInLocation(1.0, 2.0)
            )
        )
        assertTrue(
            target.saveEntry(
                localId,
                "应用B",
                "应用正文2",
                CheckInLocation(3.0, 4.0)
            )
        )
        assertTrue(
            source.saveEntry(
                sameId,
                "备份A",
                "备份正文",
                CheckInLocation(5.0, 6.0)
            )
        )
        assertTrue(
            source.saveEntry(
                backupId,
                "备份B",
                "备份正文2",
                CheckInLocation(7.0, 8.0)
            )
        )
        assertTrue(target.saveRoute("2026-10-24", listOf(sameId, localId)))
        assertTrue(source.saveRoute("2026-10-24", listOf(sameId, backupId)))

        assertTrue(target.mergeFromFolder(sourceRoot))

        val entries = target.listEntries()
        assertEquals(4, entries.size)
        assertEquals("应用A", target.readEntry(sameId)?.placeName)
        val importedConflict = entries.first { entry -> entry.placeName == "备份A" }
        assertNotEquals(sameId, importedConflict.id)
        assertEquals("备份正文", importedConflict.body)
        assertEquals(
            setOf(sameId, localId, backupId, importedConflict.id),
            target.readRoute("2026-10-24").toSet()
        )
    }

    @Test
    fun `fortune prompts are unioned by file name`() {
        val targetFolder = File(root, "target-fortune")
        val sourceFolder = File(root, "source-fortune")
        val target = FortuneStore(targetFolder)
        val source = FortuneStore(sourceFolder)
        assertTrue(target.writePrompts("main.txt", listOf("共同", "应用")))
        assertTrue(source.writePrompts("main.txt", listOf("共同", "备份")))
        assertTrue(source.writePrompts("extra.txt", listOf("备份提示")))

        assertTrue(FortuneLogicStore(target).mergeFromFolder(sourceFolder))

        assertEquals(listOf("共同", "应用", "备份"), target.readPrompts("main.txt"))
        assertEquals(listOf("备份提示"), target.readPrompts("extra.txt"))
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
