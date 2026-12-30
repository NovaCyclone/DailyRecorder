package com.example.dailyrecorder.data

import android.content.Context
import java.io.File

/** One row of a monthly accounting Markdown table. */
data class AccountingEntry(
    val name: String,
    val amount: String,
    val category: String,
    val date: String
)

/**
 * Stores one Markdown table per month:
 *
 * ```
 * <root>/2026-10.txt
 * | 序号 | 名称 | 金额 | 类别 | 时间 |
 * | --- | --- | --- | --- | --- |
 * | 1 | 早餐 | 12.50 | 餐饮 | 2026-10-23 |
 * ```
 *
 * The row number is derived from the row order, so saving always renumbers
 * the table from 1. Rows whose amount is not a plain number are ignored, as
 * are rows with an invalid date.
 *
 * Entries are always ordered newest first (by date, descending), both when
 * read and when written, so the table and the screen agree on row numbers.
 */
class AccountingRepository(private val rootDirectory: File) {

    companion object {
        private const val ROOT_FOLDER_NAME = "accounting"
        private const val CATEGORIES_FILE_NAME = "categories.txt"
        private const val HEADER = "| 序号 | 名称 | 金额 | 类别 | 时间 |"
        private const val SEPARATOR = "| --- | --- | --- | --- | --- |"

        /** Category used when a record has no category yet. */
        const val DEFAULT_CATEGORY = "未分类"

        private val AMOUNT_REGEX = Regex("""\d+(\.\d{1,2})?""")

        fun from(context: Context): AccountingRepository {
            val baseDirectory = context.getExternalFilesDir(null) ?: context.filesDir
            return AccountingRepository(File(baseDirectory, ROOT_FOLDER_NAME))
        }

        fun isValidAmount(amount: String): Boolean = AMOUNT_REGEX.matches(amount)
    }

    val storageDirectory: File
        get() = rootDirectory

    fun monthFile(month: String): File = File(rootDirectory, "$month.txt")

    private fun categoriesFile(): File = File(rootDirectory, CATEGORIES_FILE_NAME)

    fun monthExists(month: String): Boolean = monthFile(month).isFile

    // ---------------------------------------------------------------------
    // Categories, stored as one name per line in categories.txt
    // ---------------------------------------------------------------------

    /** User-defined categories, without the default category. */
    @Synchronized
    fun readCategories(): List<String> = runCatching {
        val file = categoriesFile()
        if (!file.isFile) return emptyList()
        file.readLines(Charsets.UTF_8)
            .map { line -> escapeCell(line) }
            .filter { name ->
                name.isNotEmpty() && !name.equals(DEFAULT_CATEGORY, ignoreCase = true)
            }
            .distinctBy { name -> name.lowercase() }
    }.getOrDefault(emptyList())

    /** Default category followed by the user-defined ones. */
    @Synchronized
    fun categoryOptions(): List<String> = buildList {
        add(DEFAULT_CATEGORY)
        addAll(readCategories())
    }

    /** Adds a non-empty, unique category. */
    @Synchronized
    fun addCategory(name: String): Boolean {
        val cleaned = escapeCell(name)
        if (cleaned.isEmpty() || cleaned.equals(DEFAULT_CATEGORY, ignoreCase = true)) {
            return false
        }
        val categories = readCategories()
        if (categories.any { category -> category.equals(cleaned, ignoreCase = true) }) {
            return false
        }
        return saveCategories(categories + cleaned)
    }

    /**
     * Renames [from] to [to] in the category list and in every month's entries.
     * Renaming to the default category or to an existing other category fails.
     */
    @Synchronized
    fun renameCategory(from: String, to: String): Boolean {
        val source = escapeCell(from)
        val target = escapeCell(to)
        if (source.isEmpty() || target.isEmpty()) return false
        if (target.equals(DEFAULT_CATEGORY, ignoreCase = true)) return false
        if (source.equals(target, ignoreCase = true)) return true

        val categories = readCategories()
        if (categories.any { category ->
                category.equals(target, ignoreCase = true) &&
                    !category.equals(source, ignoreCase = true)
            }
        ) {
            return false
        }

        val updatedCategories = (categories.filterNot { category ->
            category.equals(source, ignoreCase = true)
        } + target).distinctBy { category -> category.lowercase() }
        if (!saveCategories(updatedCategories)) return false

        var success = true
        monthFiles().forEach { file ->
            val month = file.nameWithoutExtension
            val entries = listEntries(month)
            if (entries.any { entry -> entry.category.equals(source, ignoreCase = true) }) {
                val updated = entries.map { entry ->
                    if (entry.category.equals(source, ignoreCase = true)) {
                        entry.copy(category = target)
                    } else {
                        entry
                    }
                }
                if (!save(month, updated)) success = false
            }
        }
        return success
    }

    /**
     * Removes [name] and moves every entry in that category to the default
     * category. The default category itself cannot be removed.
     */
    @Synchronized
    fun deleteCategory(name: String): Boolean {
        val cleaned = escapeCell(name)
        if (cleaned.isEmpty() || cleaned.equals(DEFAULT_CATEGORY, ignoreCase = true)) {
            return false
        }
        val remaining = readCategories().filterNot { category ->
            category.equals(cleaned, ignoreCase = true)
        }
        if (!saveCategories(remaining)) return false

        var success = true
        monthFiles().forEach { file ->
            val month = file.nameWithoutExtension
            val entries = listEntries(month)
            if (entries.any { entry -> entry.category.equals(cleaned, ignoreCase = true) }) {
                val updated = entries.map { entry ->
                    if (entry.category.equals(cleaned, ignoreCase = true)) {
                        entry.copy(category = DEFAULT_CATEGORY)
                    } else {
                        entry
                    }
                }
                if (!save(month, updated)) success = false
            }
        }
        return success
    }

    @Synchronized
    private fun saveCategories(categories: List<String>): Boolean = runCatching {
        val file = categoriesFile()
        if (categories.isEmpty()) {
            return !file.exists() || file.delete()
        }
        if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return false
        file.writeText(categories.joinToString("\n"), Charsets.UTF_8)
        true
    }.getOrDefault(false)

    private fun monthFiles(): List<File> = rootDirectory.listFiles()
        ?.filter { file ->
            file.isFile &&
                file.extension.equals("txt", true) &&
                DiaryDates.isValidMonth(file.nameWithoutExtension)
        }
        ?: emptyList()

    /** Reads the table of [month]; malformed rows are skipped. */
    @Synchronized
    fun listEntries(month: String): List<AccountingEntry> {
        if (!DiaryDates.isValidMonth(month)) return emptyList()
        val file = monthFile(month)
        if (!file.isFile) return emptyList()

        val lines = runCatching { file.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
        return newestFirst(lines.mapNotNull(::parseRow))
    }

    /**
     * Newest first, preserving the existing relative order for rows that share
     * the same date.
     */
    private fun newestFirst(entries: List<AccountingEntry>): List<AccountingEntry> =
        entries.sortedByDescending { entry -> entry.date }

    /**
     * Writes [entries] as a Markdown table ordered newest first and
     * renumbering rows from 1. An empty list removes the month's txt file.
     */
    @Synchronized
    fun save(month: String, entries: List<AccountingEntry>): Boolean {
        if (!DiaryDates.isValidMonth(month)) return false
        return runCatching {
            val file = monthFile(month)
            if (entries.isEmpty()) {
                return !file.exists() || file.delete()
            }
            if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return false
            if (entries.any { entry -> !isValidEntry(entry) }) return false

            val ordered = newestFirst(entries)
            val content = buildString {
                appendLine(HEADER)
                appendLine(SEPARATOR)
                ordered.forEachIndexed { index, entry ->
                    append("| ")
                    append(index + 1)
                    append(" | ")
                    append(escapeCell(entry.name))
                    append(" | ")
                    append(entry.amount)
                    append(" | ")
                    append(escapeCell(entry.category))
                    append(" | ")
                    append(entry.date)
                    appendLine(" |")
                }
            }
            file.writeText(content, Charsets.UTF_8)
            true
        }.getOrDefault(false)
    }

    /** Reads every month's table, used by the statistics screen. */
    @Synchronized
    fun allEntries(): List<AccountingEntry> {
        if (!rootDirectory.isDirectory) return emptyList()
        return rootDirectory.listFiles()
            ?.asSequence()
            ?.filter { file ->
                file.isFile &&
                    file.extension.equals("txt", true) &&
                    DiaryDates.isValidMonth(file.nameWithoutExtension)
            }
            ?.flatMap { file ->
                runCatching { file.readLines(Charsets.UTF_8) }
                    .getOrDefault(emptyList())
                    .asSequence()
                    .mapNotNull(::parseRow)
            }
            ?.toList()
            ?: emptyList()
    }

    /**
     * Adds every row and category of another accounting folder without
     * overwriting the local ones. Identical rows (same date, name, amount and
     * category) are not duplicated; all other rows are kept side by side.
     */
    @Synchronized
    fun mergeFromFolder(folder: File): Boolean {
        if (!folder.isDirectory) return true
        val source = AccountingRepository(folder)
        val incomingByMonth = linkedMapOf<String, List<AccountingEntry>>()
        source.monthFiles().forEach { file ->
            val month = file.nameWithoutExtension
            val entries = source.listEntries(month)
            if (entries.isNotEmpty()) incomingByMonth[month] = entries
        }

        val currentCategories = readCategories()
        val incomingCategories = source.readCategories() +
            incomingByMonth.values.flatten().map { entry -> entry.category }
        val addedCategories = incomingCategories.filterNot { name ->
            name.isBlank() ||
                name.equals(DEFAULT_CATEGORY, ignoreCase = true) ||
                currentCategories.any { existing -> existing.equals(name, ignoreCase = true) }
        }.distinctBy { name -> name.lowercase() }
        if (addedCategories.isNotEmpty() &&
            !saveCategories(currentCategories + addedCategories)
        ) {
            return false
        }

        for ((month, incoming) in incomingByMonth) {
            val existing = listEntries(month)
            val additions = incoming.filterNot { candidate ->
                existing.any { current -> sameEntry(current, candidate) }
            }
            if (additions.isEmpty()) continue
            if (!save(month, existing + additions)) return false
        }
        return true
    }

    private fun sameEntry(a: AccountingEntry, b: AccountingEntry): Boolean =
        a.name == b.name &&
            a.amount == b.amount &&
            a.category == b.category &&
            a.date == b.date

    /** Deletes the whole month's table. */
    @Synchronized
    fun deleteMonth(month: String): Boolean = runCatching {
        val file = monthFile(month)
        !file.exists() || file.delete()
    }.getOrDefault(false)

    private fun parseRow(line: String): AccountingEntry? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("|")) return null

        val cells = trimmed.trim('|').split('|').map { cell -> cell.trim() }
        if (cells.size < 5) return null
        // Header row and separator row do not start with a row number.
        if (cells[0].toIntOrNull() == null) return null

        val amount = cells[2]
        if (!isValidAmount(amount)) return null
        val date = cells[4]
        if (!DiaryDates.isValid(date)) return null

        return AccountingEntry(
            name = cells[1],
            amount = amount,
            category = cells[3],
            date = date
        )
    }

    private fun isValidEntry(entry: AccountingEntry): Boolean =
        isValidAmount(entry.amount) && DiaryDates.isValid(entry.date)

    /** Keeps one row per line and avoids breaking the Markdown table. */
    private fun escapeCell(value: String): String = value
        .replace("\r\n", " ")
        .replace('\r', ' ')
        .replace('\n', ' ')
        .replace('|', '｜')
        .trim()
}
