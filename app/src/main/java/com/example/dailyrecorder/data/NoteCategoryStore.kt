package com.example.dailyrecorder.data

import android.content.Context
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * One user-defined category of either the diary or the long-note module.
 *
 * [color] is null when the category follows the automatic palette (the
 * alternative dark color in light mode and the alternative light color in
 * dark mode, see the category UI).
 */
data class NoteCategory(
    val id: String,
    val name: String,
    val color: Int? = null,
    val hidden: Boolean = false
)

/**
 * The category saved next to one entry: the stable [id] plus the [name] that
 * was used when the entry was filed. The name is only a fallback for entries
 * whose category registry cannot resolve the id; a rename therefore never has
 * to rewrite the entry files.
 */
data class NoteCategoryRef(
    val id: String,
    val name: String
) {
    fun encode(): String = "$id|$name"

    companion object {
        /** Decodes `id|name`; entries without a valid payload are uncategorized. */
        fun decode(text: String?): NoteCategoryRef? {
            val value = text?.trim().orEmpty()
            val separator = value.indexOf('|')
            if (separator <= 0 || separator == value.lastIndex) return null
            val id = value.substring(0, separator).trim()
            val name = value.substring(separator + 1).trim()
            if (id.isEmpty() || name.isEmpty()) return null
            return NoteCategoryRef(id, name)
        }
    }
}

/**
 * Categories of one module, kept apart on purpose: diaries use
 * `diaries/categories.txt` and long notes use `longnotes/categories.txt`, so
 * the two modules never share a category.
 *
 * ```
 * <root>/categories.txt
 * <id>|<name>
 * <id>|<name>|#FF415D4F
 * <id>|<name>||1
 * ```
 *
 * The line order is the display order. A missing color means "automatic".
 * The optional fourth field marks the category as hidden; hidden categories
 * keep their row on the category page but are only opened with the PIN, and
 * their entries are listed on the hidden page.
 * The registry is a plain text file next to the entries, so it travels with
 * the folder in a backup.
 */
class NoteCategoryStore(private val rootDirectory: File) {

    /** Why a category name cannot be used; null means the name is fine. */
    enum class NameProblem {
        EMPTY,
        TOO_LONG,
        INVALID_CHARACTER,
        DUPLICATE
    }

    companion object {
        const val DIARY_ROOT = "diaries"
        const val LONG_NOTE_ROOT = "longnotes"

        private const val FILE_NAME = "categories.txt"
        private const val MAX_NAME_LENGTH = 24
        private const val ID_LENGTH = 10

        /** Bumped after every write so every store instance re-reads the file. */
        @Volatile
        private var cacheGeneration = 0

        /** Drops every store instance's cache, for example after a backup import. */
        fun invalidateCaches() {
            cacheGeneration++
        }

        fun from(context: Context, rootName: String): NoteCategoryStore {
            val baseDirectory = context.getExternalFilesDir(null) ?: context.filesDir
            return NoteCategoryStore(File(baseDirectory, rootName))
        }
    }

    private var cachedCategories: List<NoteCategory>? = null
    private var cachedGeneration = -1

    val storageDirectory: File
        get() = rootDirectory

    fun categoriesFile(): File = File(rootDirectory, FILE_NAME)

    /** Every valid category in display order. */
    @Synchronized
    fun categories(): List<NoteCategory> {
        if (cachedGeneration != cacheGeneration) {
            cachedCategories = null
            cachedGeneration = cacheGeneration
        }
        cachedCategories?.let { cached -> return cached }

        val file = categoriesFile()
        if (!file.isFile) {
            cachedCategories = emptyList()
            return emptyList()
        }
        val result = mutableListOf<NoteCategory>()
        runCatching {
            file.readLines(Charsets.UTF_8)
        }.getOrDefault(emptyList()).forEach { line ->
            val parsed = parse(line) ?: return@forEach
            if (result.none { it.id == parsed.id }) {
                result += parsed
            }
        }
        cachedCategories = result
        return result
    }

    fun find(id: String): NoteCategory? = categories().firstOrNull { it.id == id }

    fun findByName(name: String): NoteCategory? =
        categories().firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    /**
     * Resolves an entry's category reference: the registry id wins, the name
     * snapshot is the fallback (a category imported from another device or a
     * registry that was edited by hand). Null means uncategorized.
     */
    fun resolve(reference: NoteCategoryRef?): NoteCategory? {
        if (reference == null) return null
        return find(reference.id) ?: findByName(reference.name)
    }

    fun checkName(name: String, exceptId: String? = null): NameProblem? {
        val cleaned = name.trim()
        if (cleaned.isEmpty()) return NameProblem.EMPTY
        if (cleaned.length > MAX_NAME_LENGTH) return NameProblem.TOO_LONG
        if (cleaned.contains('|') || cleaned.contains('\n') || cleaned.contains('\r')) {
            return NameProblem.INVALID_CHARACTER
        }
        val duplicate = categories().any { category ->
            category.id != exceptId && category.name.equals(cleaned, ignoreCase = true)
        }
        return if (duplicate) NameProblem.DUPLICATE else null
    }

    /** Adds [name]; returns null when the name is unusable or already taken. */
    @Synchronized
    fun add(name: String, color: Int?): NoteCategory? {
        if (checkName(name) != null) return null
        val category = NoteCategory(
            id = newId(),
            name = name.trim(),
            color = normalizeColor(color)
        )
        return if (save(categories() + category)) category else null
    }

    @Synchronized
    fun rename(id: String, name: String): Boolean {
        val categories = categories()
        val index = categories.indexOfFirst { category -> category.id == id }
        if (index < 0) return false
        if (checkName(name, exceptId = id) != null) return false
        val updated = categories.toMutableList()
        updated[index] = updated[index].copy(name = name.trim())
        return save(updated)
    }

    /** [color] null restores the automatic palette color. */
    @Synchronized
    fun setColor(id: String, color: Int?): Boolean {
        val categories = categories()
        val index = categories.indexOfFirst { category -> category.id == id }
        if (index < 0) return false
        val updated = categories.toMutableList()
        updated[index] = updated[index].copy(color = normalizeColor(color))
        return save(updated)
    }

    /** Marks a category as hidden (only visible after the PIN on its entries). */
    @Synchronized
    fun setHidden(id: String, hidden: Boolean): Boolean {
        val categories = categories()
        val index = categories.indexOfFirst { category -> category.id == id }
        if (index < 0) return false
        if (categories[index].hidden == hidden) return true
        val updated = categories.toMutableList()
        updated[index] = updated[index].copy(hidden = hidden)
        return save(updated)
    }

    /** Updates the name, color and hidden flag of one category in one write. */
    @Synchronized
    fun update(id: String, name: String, color: Int?, hidden: Boolean): Boolean {
        val categories = categories()
        val index = categories.indexOfFirst { category -> category.id == id }
        if (index < 0) return false
        if (checkName(name, exceptId = id) != null) return false
        val updated = categories.toMutableList()
        updated[index] = updated[index].copy(
            name = name.trim(),
            color = normalizeColor(color),
            hidden = hidden
        )
        return save(updated)
    }

    @Synchronized
    fun remove(id: String): Boolean {
        val categories = categories()
        if (categories.none { category -> category.id == id }) return false
        return save(categories.filterNot { category -> category.id == id })
    }

    /**
     * Adds the categories of another registry (a backup being imported in
     * "共存" mode) without touching this module's own categories. An id or a
     * name that already exists locally is kept as it is.
     */
    @Synchronized
    fun mergeFrom(stagingRoot: File): Boolean {
        if (!stagingRoot.isDirectory) return true
        val incoming = NoteCategoryStore(stagingRoot).categories()
        if (incoming.isEmpty()) return true
        val current = categories().toMutableList()
        incoming.forEach { category ->
            val known = current.any { existing ->
                existing.id == category.id ||
                    existing.name.equals(category.name, ignoreCase = true)
            }
            if (!known) current += category
        }
        if (current.size == categories().size) return true
        return save(current)
    }

    private fun parse(line: String): NoteCategory? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return null
        val fields = trimmed.split('|')
        if (fields.size < 2) return null
        val id = fields[0].trim()
        val name = fields[1].trim()
        if (id.isEmpty() || name.isEmpty()) return null
        val color = fields.getOrNull(2)
            ?.trim()
            ?.removePrefix("#")
            ?.toLongOrNull(16)
            ?.toInt()
        val hidden = fields.getOrNull(3)?.trim()?.let { value ->
            value == "1" || value.equals("true", ignoreCase = true)
        } ?: false
        return NoteCategory(id = id, name = name, color = color, hidden = hidden)
    }

    private fun save(categories: List<NoteCategory>): Boolean = runCatching {
        if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return false
        val text = categories.joinToString("\n") { category ->
            buildString {
                append(category.id)
                append('|')
                append(category.name)
                category.color?.let { color ->
                    append('|')
                    append(String.format(Locale.US, "#%08X", color))
                }
                if (category.hidden) {
                    if (category.color == null) append('|')
                    append("|1")
                }
            }
        }
        writeTextAtomically(categoriesFile(), text)
        cacheGeneration++
        true
    }.getOrDefault(false)

    private fun writeTextAtomically(file: File, text: String) {
        val parent = file.parentFile ?: return
        parent.mkdirs()
        val temp = File(parent, "${file.name}.tmp")
        temp.writeText(text, Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
    }

    private fun normalizeColor(color: Int?): Int? = color?.let { value ->
        value or 0xFF000000.toInt()
    }

    private fun newId(): String {
        val used = categories().map { category -> category.id }.toSet()
        while (true) {
            val candidate = UUID.randomUUID()
                .toString()
                .replace("-", "")
                .take(ID_LENGTH)
            if (candidate !in used) return candidate
        }
    }
}
