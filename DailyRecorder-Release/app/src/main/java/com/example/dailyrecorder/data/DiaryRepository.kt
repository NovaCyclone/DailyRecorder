package com.example.dailyrecorder.data

import android.content.Context
import com.example.dailyrecorder.markdown.MarkdownParser
import java.io.File
import java.io.InputStream
import java.util.Locale

/**
 * One diary entry shown on the home screen.
 *
 * [title] may be empty, in which case the home screen shows only the date.
 * [wordCount] counts the title and body characters that are actual content:
 * whitespace, punctuation and Markdown markup are ignored.
 */
data class DiaryEntry(
    val date: String,
    val title: String,
    val wordCount: Int,
    val file: File,
    val mood: Int? = null
) {
    val displayDate: String
        get() = DiaryDates.display(date)

    val hasTitle: Boolean
        get() = title.isNotBlank()
}

/** Title and body of a diary, with legacy first-line titles already resolved. */
data class DiaryContent(
    val title: String,
    val body: String
)

/**
 * Stores diaries as UTF-8 text files:
 *
 * ```
 * <root>/2026-10/2026-10-23.txt    body
 * <root>/2026-10/2026-10-23.title  optional title (may be empty)
 * ```
 *
 * Older versions used the first line of the `.txt` as the title. When the
 * `.title` file is missing that layout is still read correctly, so existing
 * diaries keep their title until they are saved again.
 */
class DiaryRepository(private val rootDirectory: File) {

    companion object {
        private const val ROOT_FOLDER_NAME = "diaries"

        /**
         * App-specific external storage keeps the txt files easy to inspect with
         * adb / a file manager, while requiring no storage permission. Internal
         * storage is used when external storage is unavailable.
         */
        fun from(context: Context): DiaryRepository {
            val baseDirectory = context.getExternalFilesDir(null) ?: context.filesDir
            return DiaryRepository(File(baseDirectory, ROOT_FOLDER_NAME))
        }
    }

    val storageDirectory: File
        get() = rootDirectory

    fun monthDirectory(date: String): File = File(rootDirectory, DiaryDates.monthOf(date))

    fun fileFor(date: String): File = File(monthDirectory(date), "$date.txt")

    fun titleFile(date: String): File = File(monthDirectory(date), "$date.title")

    fun exists(date: String): Boolean =
        fileFor(date).isFile || titleFile(date).isFile

    /**
     * Creates the month folder when it is missing. Called when the user taps
     * "新建", even before any content is written.
     */
    @Synchronized
    fun ensureMonthDirectory(date: String): File {
        val directory = monthDirectory(date)
        if (!directory.exists()) {
            directory.mkdirs()
        }
        return directory
    }

    /**
     * Creates the empty txt for a brand-new diary. If a diary for [date] already
     * exists its content is left untouched; callers should check [exists] first
     * if they need to distinguish the two cases.
     *
     * The empty title file marks the entry as using the separate-title layout,
     * so a first body line can never be mistaken for a legacy title.
     */
    @Synchronized
    fun createEmpty(date: String): File {
        ensureMonthDirectory(date)
        val file = fileFor(date)
        if (!file.exists()) {
            file.createNewFile()
            runCatching { titleFile(date).writeText("", Charsets.UTF_8) }
        }
        return file
    }

    /**
     * Reads the title and body of [date], resolving the legacy layout where the
     * first line of the txt file was the title. Returns null when the body file
     * exists but cannot be read, so callers do not mistake an I/O error for an
     * empty diary.
     */
    @Synchronized
    fun readContent(date: String): DiaryContent? {
        val raw = readRaw(date) ?: return null
        val titleFile = titleFile(date)
        if (titleFile.isFile) {
            val title = runCatching { titleFile.readText(Charsets.UTF_8) }
                .getOrDefault("")
                .trim()
            return DiaryContent(title, raw)
        }

        val normalized = normalizeNewlines(raw)
        if (normalized.isEmpty()) return DiaryContent("", "")

        val firstNewline = normalized.indexOf('\n')
        val firstLine = if (firstNewline >= 0) {
            normalized.substring(0, firstNewline)
        } else {
            normalized
        }
        // A blank or image-only first line was never a title in the old layout.
        if (firstLine.isBlank() || MarkdownParser.isImageLine(firstLine)) {
            return DiaryContent("", normalized)
        }

        val title = MarkdownParser.plainTextLine(firstLine).trim()
        val body = if (firstNewline >= 0) normalized.substring(firstNewline + 1) else ""
        return DiaryContent(title, body)
    }

    @Synchronized
    fun readTitle(date: String): String = readContent(date)?.title.orEmpty()

    /** Body of [date] without the separate title file. */
    @Synchronized
    fun read(date: String): String = readContent(date)?.body.orEmpty()

    /** Writes the body, leaving the title file untouched. */
    @Synchronized
    fun write(date: String, content: String): Boolean = runCatching {
        ensureMonthDirectory(date)
        fileFor(date).writeText(normalizeNewlines(content), Charsets.UTF_8)
        true
    }.getOrDefault(false)

    /**
     * Writes only the title. An empty title is stored as an empty file so the
     * entry keeps the separate-title layout.
     */
    @Synchronized
    fun writeTitle(date: String, title: String): Boolean = runCatching {
        ensureMonthDirectory(date)
        titleFile(date).writeText(normalizeTitle(title), Charsets.UTF_8)
        true
    }.getOrDefault(false)

    /**
     * Writes both parts of a diary. The title file is always written, even when
     * the title is empty, which prevents the first body line from being read as
     * a legacy title.
     */
    @Synchronized
    fun save(date: String, title: String, body: String): Boolean = runCatching {
        ensureMonthDirectory(date)
        // The title file is the marker for the separate-title layout, so write
        // it first: if the body write fails, the old first line is never
        // mistaken for a legacy title.
        titleFile(date).writeText(normalizeTitle(title), Charsets.UTF_8)
        fileFor(date).writeText(normalizeNewlines(body), Charsets.UTF_8)
        true
    }.getOrDefault(false)

    /**
     * Removes the txt, title, tags, mood and images for [date]. Missing files
     * are treated as success so that deleting an untouched new diary is
     * idempotent. A month folder that becomes empty is removed as well.
     */
    @Synchronized
    fun delete(date: String): Boolean = runCatching {
        val directory = monthDirectory(date)
        val file = fileFor(date)
        val titleFile = titleFile(date)
        val bodyDeleted = !file.exists() || file.delete()
        val titleDeleted = !titleFile.exists() || titleFile.delete()
        val tagsDeleted = deleteTags(date)
        val moodDeleted = deleteMood(date)
        val imagesDeleted = deleteImages(date)
        val deleted = bodyDeleted && titleDeleted && tagsDeleted && moodDeleted && imagesDeleted
        if (deleted && directory.isDirectory && directory.listFiles()?.isEmpty() == true) {
            directory.delete()
        }
        deleted
    }.getOrDefault(false)

    private fun readRaw(date: String): String? = runCatching {
        val file = fileFor(date)
        if (file.isFile) file.readText(Charsets.UTF_8) else ""
    }.getOrNull()

    private fun normalizeNewlines(text: String): String =
        text.replace("\r\n", "\n").replace('\r', '\n')

    private fun normalizeTitle(title: String): String =
        normalizeNewlines(title).substringBefore('\n').trim()

    // ---------------------------------------------------------------------
    // Mood (1..7), stored next to the diary as <date>.mood
    // ---------------------------------------------------------------------

    fun moodFile(date: String): File = File(monthDirectory(date), "$date.mood")

    @Synchronized
    fun readMood(date: String): Int? = runCatching {
        val file = moodFile(date)
        if (!file.isFile) return null
        file.readText(Charsets.UTF_8).trim().toIntOrNull()?.takeIf { it in 1..7 }
    }.getOrNull()

    @Synchronized
    fun writeMood(date: String, mood: Int): Boolean {
        if (!DiaryDates.isValid(date) || mood !in 1..7) return false
        return runCatching {
            ensureMonthDirectory(date)
            moodFile(date).writeText(mood.toString(), Charsets.UTF_8)
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun deleteMood(date: String): Boolean = runCatching {
        val file = moodFile(date)
        !file.exists() || file.delete()
    }.getOrDefault(false)

    // ---------------------------------------------------------------------
    // Tags / links, stored next to the diary as <date>.tags
    // ---------------------------------------------------------------------

    fun tagsFile(date: String): File = File(monthDirectory(date), "$date.tags")

    @Synchronized
    fun readTags(date: String): List<DiaryTag> = runCatching {
        val file = tagsFile(date)
        if (!file.isFile) return emptyList()
        file.readLines(Charsets.UTF_8)
            .mapNotNull(DiaryTag::decode)
            .distinct()
    }.getOrDefault(emptyList())

    @Synchronized
    fun saveTags(date: String, tags: List<DiaryTag>): Boolean {
        val cleaned = tags.distinct()
        if (cleaned.isEmpty()) return deleteTags(date)
        return runCatching {
            ensureMonthDirectory(date)
            tagsFile(date).writeText(
                cleaned.joinToString("\n") { tag -> tag.encode() },
                Charsets.UTF_8
            )
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun deleteTags(date: String): Boolean = runCatching {
        val file = tagsFile(date)
        !file.exists() || file.delete()
    }.getOrDefault(false)

    @Synchronized
    fun hasTags(date: String): Boolean = readTags(date).isNotEmpty()

    /** Moods of all days that have one in the given month. */
    fun moodsInMonth(year: Int, month: Int): Map<String, Int> {
        if (month !in 1..12) return emptyMap()
        val directory = monthDirectory(DiaryDates.dateOf(year, month, 1))
        if (!directory.isDirectory) return emptyMap()
        return directory.listFiles()
            ?.asSequence()
            ?.filter { file -> file.isFile && file.extension.equals("mood", true) }
            ?.mapNotNull { file ->
                val date = file.nameWithoutExtension
                if (!DiaryDates.isValid(date) ||
                    DiaryDates.yearOf(date) != year ||
                    DiaryDates.monthNumber(date) != month
                ) {
                    return@mapNotNull null
                }
                val mood = runCatching {
                    file.readText(Charsets.UTF_8).trim().toIntOrNull()
                }.getOrNull()
                if (mood == null || mood !in 1..7) null else date to mood
            }
            ?.toMap()
            ?: emptyMap()
    }

    /** All recorded moods, keyed by yyyy-MM-dd. */
    @Synchronized
    fun allMoods(): Map<String, Int> {
        if (!rootDirectory.isDirectory) return emptyMap()
        val result = mutableMapOf<String, Int>()
        rootDirectory.listFiles()
            ?.asSequence()
            ?.filter { file -> file.isDirectory }
            ?.flatMap { directory ->
                directory.listFiles()?.asSequence() ?: emptySequence()
            }
            ?.filter { file -> file.isFile && file.extension.equals("mood", true) }
            ?.forEach { file ->
                val date = file.nameWithoutExtension
                if (!DiaryDates.isValid(date)) return@forEach
                val mood = runCatching {
                    file.readText(Charsets.UTF_8).trim().toIntOrNull()
                }.getOrNull()
                if (mood != null && mood in 1..7) {
                    result[date] = mood
                }
            }
        return result
    }

    /**
     * Resolves an image referenced by an entry, relative to the entry's month
     * folder. Only plain file names inside that folder are accepted.
     */
    fun imageFile(date: String, name: String): File? {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            return null
        }
        val directory = runCatching { monthDirectory(date).canonicalFile }.getOrNull()
            ?: return null
        val file = runCatching { File(directory, trimmed).canonicalFile }.getOrNull()
            ?: return null
        if (file.parentFile != directory || !file.isFile) return null
        return file
    }

    /**
     * Copies [input] into the month folder next to the diary, using the name
     * `<date>-001.<ext>`, `<date>-002.<ext>`, and so on. The first unused
     * number is reused.
     */
    @Synchronized
    fun saveImage(
        date: String,
        extension: String,
        input: InputStream
    ): File? {
        if (!DiaryDates.isValid(date)) return null
        var target: File? = null
        return try {
            val directory = ensureMonthDirectory(date)
            val file = nextImageFile(directory, date, safeExtension(extension))
            target = file
            file.outputStream().use { output -> input.copyTo(output) }
            if (file.length() <= 0L) {
                file.delete()
                null
            } else {
                file
            }
        } catch (_: Exception) {
            target?.delete()
            null
        }
    }

    /**
     * Deletes an image that belongs to the entry's month folder. Missing files
     * count as success; a name that would escape the folder is rejected.
     */
    @Synchronized
    fun deleteImage(date: String, name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            return false
        }
        val directory = runCatching { monthDirectory(date).canonicalFile }.getOrNull()
            ?: return false
        val file = runCatching { File(directory, trimmed).canonicalFile }.getOrNull()
            ?: return false
        if (file.parentFile != directory) return false
        return !file.exists() || file.delete()
    }

    /** Deletes every image saved for [date] (`<date>-001.jpg`, ...). */
    private fun deleteImages(date: String): Boolean {
        val directory = monthDirectory(date)
        if (!directory.isDirectory) return true
        val prefix = "$date-"
        return directory.listFiles()
            ?.filter { file -> file.isFile && file.name.startsWith(prefix) }
            ?.all { file -> file.delete() }
            ?: true
    }

    private fun nextImageFile(directory: File, date: String, extension: String): File {
        val prefix = "$date-"
        val usedNumbers = directory.listFiles()
            ?.asSequence()
            ?.filter { file -> file.isFile && file.name.startsWith(prefix) }
            ?.mapNotNull { file ->
                file.name.removePrefix(prefix).substringBefore('.').toIntOrNull()
            }
            ?.toSet()
            ?: emptySet()

        var index = 1
        while (index in usedNumbers) {
            index++
        }
        val name = String.format(Locale.US, "%s-%03d.%s", date, index, extension)
        return File(directory, name)
    }

    private fun safeExtension(extension: String): String {
        val cleaned = extension
            .lowercase(Locale.US)
            .filter { it.isLetterOrDigit() }
            .take(5)
        return cleaned.ifEmpty { "jpg" }
    }

    /** Dates that already have a txt, used to mark the calendar. */
    fun listDates(): Set<String> {
        if (!rootDirectory.isDirectory) return emptySet()
        return rootDirectory.listFiles()?.asSequence()
            ?.filter { directory -> directory.isDirectory }
            ?.flatMap { directory -> directory.listFiles()?.asSequence() ?: emptySequence() }
            ?.filter { file -> file.isFile && file.extension.equals("txt", ignoreCase = true) }
            ?.map { file -> file.nameWithoutExtension }
            ?.filter(DiaryDates::isValid)
            ?.toSet()
            ?: emptySet()
    }

    /**
     * Number of diaries whose txt file was last saved on [date], including
     * diaries for other days that were edited on that day.
     */
    fun countModifiedOn(date: String): Int {
        if (!rootDirectory.isDirectory) return 0
        return rootDirectory.listFiles()
            ?.asSequence()
            ?.filter { directory -> directory.isDirectory }
            ?.flatMap { directory -> directory.listFiles()?.asSequence() ?: emptySequence() }
            ?.filter { file ->
                file.isFile &&
                    file.extension.equals("txt", ignoreCase = true) &&
                    DiaryDates.isValid(file.nameWithoutExtension)
            }
            ?.count { file -> DiaryDates.dateOfMillis(file.lastModified()) == date }
            ?: 0
    }

    /**
     * For every date, how many diary txt files were last saved on it. One scan
     * of the storage, used when a draw rule looks at a run of past days.
     */
    fun countsModifiedByDate(): Map<String, Int> {
        if (!rootDirectory.isDirectory) return emptyMap()
        val counts = HashMap<String, Int>()
        val months = rootDirectory.listFiles() ?: return counts
        for (month in months) {
            if (!month.isDirectory) continue
            val files = month.listFiles() ?: continue
            for (file in files) {
                if (!file.isFile ||
                    !file.extension.equals("txt", ignoreCase = true) ||
                    !DiaryDates.isValid(file.nameWithoutExtension)
                ) {
                    continue
                }
                val date = DiaryDates.dateOfMillis(file.lastModified())
                counts[date] = (counts[date] ?: 0) + 1
            }
        }
        return counts
    }

    fun listEntries(): List<DiaryEntry> {
        if (!rootDirectory.isDirectory) return emptyList()
        val monthDirectories = rootDirectory.listFiles()?.filter { it.isDirectory }
            ?: return emptyList()

        return monthDirectories.asSequence()
            .flatMap { directory -> directory.listFiles()?.asSequence() ?: emptySequence() }
            .filter { file -> file.isFile && file.extension.equals("txt", ignoreCase = true) }
            .mapNotNull(::toEntry)
            .sortedByDescending { entry -> entry.date }
            .toList()
    }

    /** One entry for the calendar preview, or null when the day has no diary. */
    fun entryFor(date: String): DiaryEntry? {
        if (!DiaryDates.isValid(date)) return null
        val file = fileFor(date)
        return if (file.isFile) toEntry(file) else null
    }

    private fun toEntry(file: File): DiaryEntry? {
        val date = file.nameWithoutExtension
        if (!DiaryDates.isValid(date)) return null

        val content = readContent(date) ?: return null
        if (content.title.isBlank() && content.body.isBlank() && !hasTags(date)) {
            // Empty diaries must not keep a label on the home screen.
            if (file.delete()) {
                titleFile(date).delete()
                deleteMood(date)
            }
            return null
        }

        return DiaryEntry(
            date = date,
            title = content.title,
            wordCount = WordCount.count(content.title) + WordCount.countMarkdown(content.body),
            file = file,
            mood = readMood(date)
        )
    }
}
