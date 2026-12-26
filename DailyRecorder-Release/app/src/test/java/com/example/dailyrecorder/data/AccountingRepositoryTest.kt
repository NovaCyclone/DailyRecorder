package com.example.dailyrecorder.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class AccountingRepositoryTest {

    private lateinit var root: File
    private lateinit var repository: AccountingRepository

    @Before
    fun setUp() {
        root = File.createTempFile("daily-recorder-accounting-test", "").apply {
            delete()
            mkdirs()
        }
        repository = AccountingRepository(root)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `entries are read newest first`() {
        repository.save(
            "2026-10",
            listOf(
                entry("old", "1.00", "2026-10-01"),
                entry("new", "2.00", "2026-10-31"),
                entry("middle", "3.00", "2026-10-15")
            )
        )

        val names = repository.listEntries("2026-10").map { it.name }

        assertEquals(listOf("new", "middle", "old"), names)
    }

    @Test
    fun `saving writes the table newest first and renumbers rows`() {
        repository.save(
            "2026-10",
            listOf(
                entry("old", "1.00", "2026-10-01"),
                entry("new", "2.00", "2026-10-31")
            )
        )

        val lines = repository.monthFile("2026-10").readLines(Charsets.UTF_8)

        assertTrue(lines[2].startsWith("| 1 | new |"))
        assertTrue(lines[3].startsWith("| 2 | old |"))
    }

    @Test
    fun `rows with the same date keep their relative order`() {
        repository.save(
            "2026-10",
            listOf(
                entry("first", "1.00", "2026-10-23"),
                entry("second", "2.00", "2026-10-23")
            )
        )

        val names = repository.listEntries("2026-10").map { it.name }

        assertEquals(listOf("first", "second"), names)
    }

    @Test
    fun `renaming a category rewrites the list and every month`() {
        repository.addCategory("餐饮")
        repository.save("2026-10", listOf(entry("早餐", "12.5", "2026-10-01", "餐饮")))
        repository.save("2026-11", listOf(entry("晚饭", "20", "2026-11-01", "餐饮")))

        assertTrue(repository.renameCategory("餐饮", "正餐"))

        assertEquals(listOf("正餐"), repository.readCategories())
        assertEquals(listOf("正餐"), repository.listEntries("2026-10").map { it.category })
        assertEquals(listOf("正餐"), repository.listEntries("2026-11").map { it.category })
    }

    @Test
    fun `renaming to an existing category fails`() {
        repository.addCategory("餐饮")
        repository.addCategory("交通")
        repository.save("2026-10", listOf(entry("地铁", "3", "2026-10-01", "交通")))

        assertFalse(repository.renameCategory("餐饮", "交通"))

        assertEquals("交通", repository.listEntries("2026-10").first().category)
        assertTrue(repository.readCategories().containsAll(listOf("餐饮", "交通")))
    }

    @Test
    fun `renaming to the default category fails`() {
        repository.addCategory("餐饮")

        assertFalse(repository.renameCategory("餐饮", AccountingRepository.DEFAULT_CATEGORY))

        assertTrue(repository.readCategories().contains("餐饮"))
    }

    private fun entry(name: String, amount: String, date: String) = AccountingEntry(
        name = name,
        amount = amount,
        category = AccountingRepository.DEFAULT_CATEGORY,
        date = date
    )

    private fun entry(name: String, amount: String, date: String, category: String) = AccountingEntry(
        name = name,
        amount = amount,
        category = category,
        date = date
    )
}
