package com.example.dailyrecorder.data

import android.content.Context
import java.io.File
import java.io.InputStream
import java.util.Locale

/**
 * One long note shown on the long-note list.
 *
 * Long notes have no date. They are ordered by the time they were last edited,
 * so [lastModified] is the txt file's modification time.
 */
data class LongNoteEntry(
    val id: Int,
    val title: String,
    val wordCount: Int,
    val file: File,
    val lastModified: Long
) {
    val hasTitle: Boolean
        get() = title.isNotBlank()
}

/** Title and body of a long note. */
data class LongNoteContent(
    val title: String,
    val body: String
)

/**
 * Stores long notes as UTF-8 text files in one flat folder, unlike diaries
 * which are grouped by month:
 *
 * ```
 * <root>/1.txt       body
 * <root>/1.title     optional title (may be empty)
 * <root>/1-001.jpg   images referenced by the Markdown body
 * ```
 *
 * The txt files are numbered from 1 upwards. A new note always receives a
 * fresh, higher number, so an id is never reused after a note is deleted.
 */
class LongNoteRepository(private val rootDirectory: File) {

    companion object {
        private const val ROOT_FOLDER_NAME = "longnotes"

        fun from(context: Context): LongNoteRepository {
            val baseDirectory = context.getExternalFilesDir(null) ?: context.filesDir
            return LongNoteRepository(File(baseDirectory, ROOT_FOLDER_NAME))
        }
    }

    val storageDirectory: File
        get() = rootDirectory

    fun fileFor(id: Int): File = File(rootDirectory, "$id.txt")

    fun titleFile(id: Int): File = File(rootDirectory, "$id.title")

    @Synchronized
    fun exists(id: Int): Boolean = id > 0 && (fileFor(id).isFile || titleFile(id).isFile)

    /**
     * Creates a brand-new note and returns its number. The empty title file
     * marks the note as using the separate-title layout.
     */
    @Synchronized
    fun createEmpty(): Int? = runCatching {
        if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return null
        val id = nextId()
        fileFor(id).createNewFile()
        titleFile(id).writeText("", Charsets.UTF_8)
        id
    }.getOrNull()

    /** Recreates the empty files of [id] if they were removed, keeping content. */
    @Synchronized
    fun ensureEmpty(id: Int): Boolean {
        if (id <= 0) return false
        if (exists(id)) return true
        return runCatching {
            if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return false
            fileFor(id).createNewFile()
            titleFile(id).writeText("", Charsets.UTF_8)
            true
        }.getOrDefault(false)
    }

    /** Reads [id], or null when the body file cannot be read at all. */
    @Synchronized
    fun readContent(id: Int): LongNoteContent? {
        val raw = runCatching {
            val file = fileFor(id)
            if (file.isFile) file.readText(Charsets.UTF_8) else ""
        }.getOrNull() ?: return null

        val titleFile = titleFile(id)
        val title = if (titleFile.isFile) {
            runCatching { titleFile.readText(Charsets.UTF_8) }
                .getOrDefault("")
                .trim()
        } else {
            ""
        }
        return LongNoteContent(title, raw)
    }

    @Synchronized
    fun read(id: Int): String = readContent(id)?.body.orEmpty()

    @Synchronized
    fun save(id: Int, title: String, body: String): Boolean {
        if (id <= 0) return false
        return runCatching {
            if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return false
            titleFile(id).writeText(normalizeTitle(title), Charsets.UTF_8)
            fileFor(id).writeText(normalizeNewlines(body), Charsets.UTF_8)
            true
        }.getOrDefault(false)
    }

    /**
     * Removes the txt, title and images of [id]. Missing files count as
     * success, so deleting an untouched new note is idempotent.
     */
    @Synchronized
    fun delete(id: Int): Boolean {
        if (id <= 0) return false
        return runCatching {
            val bodyDeleted = !fileFor(id).exists() || fileFor(id).delete()
            val titleDeleted = !titleFile(id).exists() || titleFile(id).delete()
            val imagesDeleted = deleteImages(id)
            bodyDeleted && titleDeleted && imagesDeleted
        }.getOrDefault(false)
    }

    /** All notes, newest edit first. */
    @Synchronized
    fun listEntries(): List<LongNoteEntry> {
        if (!rootDirectory.isDirectory) return emptyList()
        return rootDirectory.listFiles()
            ?.asSequence()
            ?.filter { file -> file.isFile && file.extension.equals("txt", true) }
            ?.mapNotNull(::toEntry)
            ?.sortedWith(
                compareByDescending<LongNoteEntry> { entry -> entry.lastModified }
                    .thenByDescending { entry -> entry.id }
            )
            ?.toList()
            ?: emptyList()
    }

    @Synchronized
    fun entryFor(id: Int): LongNoteEntry? {
        if (id <= 0) return null
        val file = fileFor(id)
        return if (file.isFile) toEntry(file) else null
    }

    private fun toEntry(file: File): LongNoteEntry? {
        val id = file.nameWithoutExtension.toIntOrNull()?.takeIf { value -> value > 0 }
            ?: return null
        val content = readContent(id) ?: return null
        if (content.title.isBlank() && content.body.isBlank()) {
            // Empty notes must not keep a card on the list.
            if (file.delete()) {
                titleFile(id).delete()
            }
            return null
        }

        return LongNoteEntry(
            id = id,
            title = content.title,
            wordCount = WordCount.count(content.title) +
                WordCount.countMarkdown(content.body),
            file = file,
            lastModified = file.lastModified()
        )
    }

    /**
     * The next number is one above the highest number already used, so numbers
     * stay ascending and a deleted id is never handed out again.
     */
    private fun nextId(): Int {
        val used = rootDirectory.listFiles()
            ?.asSequence()
            ?.mapNotNull { file -> file.nameWithoutExtension.toIntOrNull() }
            ?.filter { value -> value > 0 }
            ?.maxOrNull()
            ?: 0
        return used + 1
    }

    private fun normalizeNewlines(text: String): String =
        text.replace("\r\n", "\n").replace('\r', '\n')

    private fun normalizeTitle(title: String): String =
        normalizeNewlines(title).substringBefore('\n').trim()

    // ---------------------------------------------------------------------
    // Images, stored next to the txt as <id>-001.<ext>
    // ---------------------------------------------------------------------

    /** Resolves an image name inside the long-note folder only. */
    fun imageFile(id: Int, name: String): File? {
        if (id <= 0) return null
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            return null
        }
        val directory = runCatching { rootDirectory.canonicalFile }.getOrNull() ?: return null
        val file = runCatching { File(directory, trimmed).canonicalFile }.getOrNull()
            ?: return null
        if (file.parentFile != directory || !file.isFile) return null
        return file
    }

    @Synchronized
    fun saveImage(id: Int, extension: String, input: InputStream): File? {
        if (id <= 0) return null
        var target: File? = null
        return try {
            if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return null
            val file = nextImageFile(id, safeExtension(extension))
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

    @Synchronized
    fun deleteImage(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            return false
        }
        val file = runCatching { File(rootDirectory, trimmed).canonicalFile }.getOrNull()
            ?: return false
        val directory = runCatching { rootDirectory.canonicalFile }.getOrNull() ?: return false
        if (file.parentFile != directory) return false
        return !file.exists() || file.delete()
    }

    private fun deleteImages(id: Int): Boolean {
        if (!rootDirectory.isDirectory) return true
        val prefix = "$id-"
        return rootDirectory.listFiles()
            ?.filter { file -> file.isFile && file.name.startsWith(prefix) }
            ?.all { file -> file.delete() }
            ?: true
    }

    private fun nextImageFile(id: Int, extension: String): File {
        val prefix = "$id-"
        val usedNumbers = rootDirectory.listFiles()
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
        val name = String.format(Locale.US, "%d-%03d.%s", id, index, extension)
        return File(rootDirectory, name)
    }

    private fun safeExtension(extension: String): String {
        val cleaned = extension
            .lowercase(Locale.US)
            .filter { it.isLetterOrDigit() }
            .take(5)
        return cleaned.ifEmpty { "jpg" }
    }
}
