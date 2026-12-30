package com.example.dailyrecorder.data

import android.content.Context
import com.example.dailyrecorder.markdown.MarkdownParser
import com.example.dailyrecorder.security.Vault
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
    val mood: Int? = null,
    val security: DiaryLockState = DiaryLockState.NORMAL,
    val category: NoteCategoryRef? = null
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

/** One diary waiting in "最近删除". */
data class TrashDiaryEntry(
    val id: String,
    val date: String,
    val title: String,
    val deletedAt: Long,
    val protected: Boolean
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

    /** One read per date per repository instance; list/calendar scans hit it repeatedly. */
    private val stateCache = HashMap<String, DiaryLockState>()
    private var cachedStateGeneration = -1

    companion object {
        private const val ROOT_FOLDER_NAME = "diaries"

        @Volatile
        private var stateGeneration = 0

        /** Drops every repository instance's state cache after a bulk import. */
        fun invalidateStateCaches() {
            stateGeneration++
        }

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

    private val trashStore: TrashStore by lazy {
        TrashStore(rootDirectory, ROOT_FOLDER_NAME)
    }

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
        stateGeneration++
        cachedStateGeneration = stateGeneration
        stateCache.remove(date)
        ensureMonthDirectory(date)
        val file = fileFor(date)
        if (!file.exists()) {
            file.createNewFile()
            runCatching { titleFile(date).writeText("", Charsets.UTF_8) }
        }
        return file
    }

    fun securityFile(date: String): File = File(monthDirectory(date), "$date.security")

    @Synchronized
    fun readState(date: String): DiaryLockState {
        if (cachedStateGeneration != stateGeneration) {
            stateCache.clear()
            cachedStateGeneration = stateGeneration
        }
        stateCache[date]?.let { return it }
        val state = runCatching {
            val file = securityFile(date)
            if (!file.isFile) {
                // A missing state file next to an encrypted body means the
                // metadata was lost or removed.  Treat it as hidden (fail
                // closed) instead of letting a deleted sidecar reveal it.
                return@runCatching if (Vault.isEncryptedFile(fileFor(date))) {
                    DiaryLockState.HIDDEN
                } else {
                    DiaryLockState.NORMAL
                }
            }
            val stored = file.readText(Charsets.UTF_8)
            val plain = if (Vault.isEncryptedText(stored)) {
                // A missing key or a tampered state must fail closed.
                Vault.decryptText(stored, stateAad(date)) ?: return@runCatching DiaryLockState.LOCKED
            } else {
                stored
            }
            val parsed = DiaryLockState.fromStored(plain)
            if (parsed == DiaryLockState.NORMAL && Vault.isEncryptedFile(fileFor(date))) {
                DiaryLockState.HIDDEN
            } else {
                parsed
            }
        }.getOrDefault(DiaryLockState.LOCKED)
        stateCache[date] = state
        return state
    }

    @Synchronized
    fun writeState(date: String, state: DiaryLockState): Boolean {
        val written = runCatching {
            ensureMonthDirectory(date)
            val file = securityFile(date)
            if (state == DiaryLockState.NORMAL) {
                !file.exists() || file.delete()
            } else {
                val stored = Vault.encryptText(state.name, stateAad(date))
                    ?: throw IllegalStateException("vault unavailable")
                writeTextAtomically(file, stored)
                true
            }
        }.getOrDefault(false)
        if (written) {
            stateGeneration++
            cachedStateGeneration = stateGeneration
            if (state == DiaryLockState.NORMAL) {
                stateCache.remove(date)
            } else {
                stateCache[date] = state
            }
        }
        return written
    }

    /**
     * Reads the title and body of [date], resolving the legacy layout where the
     * first line of the txt file was the title. Returns null when the body file
     * exists but cannot be read (including when an encrypted payload cannot be
     * authenticated), so callers do not mistake a failure for an empty diary.
     */
    @Synchronized
    fun readContent(date: String): DiaryContent? {
        val raw = readRaw(date) ?: return null
        val titleFile = titleFile(date)
        if (titleFile.isFile) {
            val title = readTitleFile(date) ?: return null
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

    /**
     * Title without decrypting the body.  Locked entries keep a plaintext title;
     * hidden entries decrypt it only when the vault is available.
     */
    @Synchronized
    fun readTitle(date: String): String {
        if (titleFile(date).isFile) {
            return readTitleFile(date).orEmpty()
        }
        // Legacy entries only have a first-line title inside the body.
        return readContent(date)?.title.orEmpty()
    }

    /** Body of [date] without the separate title file. */
    @Synchronized
    fun read(date: String): String = readContent(date)?.body.orEmpty()

    /** Writes the body, leaving the title file untouched. */
    @Synchronized
    fun write(date: String, content: String): Boolean = runCatching {
        ensureMonthDirectory(date)
        val state = readState(date)
        writeBody(date, normalizeNewlines(content), state)
        true
    }.getOrDefault(false)

    /**
     * Writes only the title. An empty title is stored as an empty file so the
     * entry keeps the separate-title layout.
     */
    @Synchronized
    fun writeTitle(date: String, title: String): Boolean = runCatching {
        ensureMonthDirectory(date)
        writeTitleContent(date, normalizeTitle(title), readState(date))
        true
    }.getOrDefault(false)

    /**
     * Writes both parts of a diary. The title file is always written, even when
     * the title is empty, which prevents the first body line from being read as
     * a legacy title.
     */
    @Synchronized
    fun save(date: String, title: String, body: String): Boolean =
        saveWithState(date, title, body, readState(date))

    @Synchronized
    fun saveWithState(
        date: String,
        title: String,
        body: String,
        state: DiaryLockState
    ): Boolean = runCatching {
        ensureMonthDirectory(date)
        // The title file is the marker for the separate-title layout, so write
        // it first: if the body write fails, the old first line is never
        // mistaken for a legacy title.
        writeTitleContent(date, normalizeTitle(title), state)
        writeBody(date, normalizeNewlines(body), state)
        true
    }.getOrDefault(false)

    /**
     * Changes the visibility of a diary in one operation: re-encrypts or
     * decrypts the body, title and images, then records the state.
     */
    @Synchronized
    fun setState(date: String, state: DiaryLockState): Boolean {
        val oldState = readState(date)
        if (oldState == state) return true
        val content = readContent(date) ?: return false
        // The category is a sidecar like the title: it is only encrypted for a
        // hidden entry, so it has to follow the new state as well.
        val category = readCategory(date)
        if (!migrateImages(date, state.isProtected)) return false
        if (category != null &&
            !runCatching { writeCategoryContent(date, category, state) }.isSuccess
        ) {
            return false
        }
        if (!saveWithState(date, content.title, content.body, state)) return false
        return writeState(date, state)
    }

    /** True when at least one diary is locked or hidden. */
    fun hasProtectedEntries(): Boolean =
        listDates(includeHidden = true).any { date -> readState(date).isProtected }

    fun hasHiddenEntries(): Boolean =
        listDates(includeHidden = true).any { date -> readState(date) == DiaryLockState.HIDDEN }

    private fun readTitleFile(date: String): String? = runCatching {
        val file = titleFile(date)
        if (!file.isFile) return null
        val stored = file.readText(Charsets.UTF_8)
        val plain = if (Vault.isEncryptedText(stored)) {
            Vault.decryptText(stored, titleAad(date)) ?: return null
        } else {
            stored
        }
        plain.trim()
    }.getOrNull()

    private fun writeTitleContent(date: String, title: String, state: DiaryLockState) {
        val stored = if (state == DiaryLockState.HIDDEN) {
            Vault.encryptText(title, titleAad(date))
                ?: throw IllegalStateException("vault unavailable")
        } else {
            title
        }
        writeTextAtomically(titleFile(date), stored)
    }

    private fun writeBody(date: String, body: String, state: DiaryLockState) {
        val stored = if (state.isProtected) {
            Vault.encryptText(body, bodyAad(date))
                ?: throw IllegalStateException("vault unavailable")
        } else {
            body
        }
        writeTextAtomically(fileFor(date), stored)
    }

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

    private fun writeBytesAtomically(file: File, bytes: ByteArray) {
        val parent = file.parentFile ?: return
        parent.mkdirs()
        val temp = File(parent, "${file.name}.tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
    }

    private fun bodyAad(date: String): String =
        "diaries/${DiaryDates.monthOf(date)}/$date.txt"

    private fun titleAad(date: String): String =
        "diaries/${DiaryDates.monthOf(date)}/$date.title"

    private fun stateAad(date: String): String =
        "diaries/${DiaryDates.monthOf(date)}/$date.security"

    private fun imageAad(date: String, name: String): String =
        "diaries/${DiaryDates.monthOf(date)}/$name"


    /**
     * Removes the txt, title, tags, mood and images for [date]. Missing files
     * are treated as success so that deleting an untouched new diary is
     * idempotent. A month folder that becomes empty is removed as well.
     */
    @Synchronized
    fun delete(date: String): Boolean = runCatching {
        stateGeneration++
        cachedStateGeneration = stateGeneration
        stateCache.remove(date)
        val directory = monthDirectory(date)
        val file = fileFor(date)
        val titleFile = titleFile(date)
        val bodyDeleted = !file.exists() || file.delete()
        val titleDeleted = !titleFile.exists() || titleFile.delete()
        val tagsDeleted = deleteTags(date)
        val moodDeleted = deleteMood(date)
        val categoryDeleted = deleteCategory(date)
        val imagesDeleted = deleteImages(date)
        val securityDeleted = !securityFile(date).exists() || securityFile(date).delete()
        val deleted = bodyDeleted && titleDeleted && tagsDeleted &&
            moodDeleted && categoryDeleted && imagesDeleted && securityDeleted
        if (deleted && directory.isDirectory && directory.listFiles()?.isEmpty() == true) {
            directory.delete()
        }
        deleted
    }.getOrDefault(false)

    // ---------------------------------------------------------------------
    // Recently deleted
    //
    // A delete moves the entry's files below .recently_deleted while keeping
    // their original relative layout. Nothing is removed from the active
    // month folder until the copy succeeded, and an encrypted trash adds a
    // layer that is removed again before the files go back.
    // ---------------------------------------------------------------------

    @Synchronized
    fun moveToTrash(date: String, encryptTrash: Boolean): Boolean {
        if (!DiaryDates.isValid(date) || !exists(date)) return false
        val state = readState(date)
        val month = monthDirectory(date)
        val files = month.listFiles()
            ?.filter { file -> file.isFile && belongsToDiaryFile(file.name, date) }
            .orEmpty()
        if (files.isEmpty()) return false
        val item = trashStore.createItem(date, state.isProtected) ?: return false
        val entries = files.map { file -> file to "${month.name}/${file.name}" }
        val copied = trashStore.copyFiles(item, entries, encryptTrash)
        if (copied == null) {
            item.directory.deleteRecursively()
            return false
        }
        if (!files.all { file -> file.delete() }) {
            // Put everything back if a file could not be removed from the
            // active folder; the user must not end up with half an entry.
            trashStore.restore(item.id, rootDirectory)
            return false
        }
        stateGeneration++
        cachedStateGeneration = stateGeneration
        stateCache.remove(date)
        if (month.isDirectory && month.listFiles()?.isEmpty() == true) {
            month.delete()
        }
        return true
    }

    /** Recently deleted diaries, newest deletion first. */
    fun recentlyDeleted(): List<TrashDiaryEntry> {
        val now = System.currentTimeMillis()
        return trashStore.items(now).mapNotNull { item -> toTrashEntry(item) }
    }

    fun trashCount(): Int = trashStore.items().size

    fun hasProtectedTrash(): Boolean = trashStore.items().any { item ->
        item.protected || item.encryptedFiles.isNotEmpty()
    }

    /** Encrypts or decrypts the plaintext part of the recently deleted items. */
    fun migrateTrashEncryption(enabled: Boolean): Boolean = trashStore.setEncrypted(enabled)

    /** Permanently removes recently deleted items past the retention period. */
    fun purgeTrash(): Boolean = trashStore.purgeExpired()

    @Synchronized
    fun restoreFromTrash(id: String): Boolean {
        val item = trashStore.find(id) ?: return false
        val date = item.key
        if (!DiaryDates.isValid(date) || exists(date)) return false
        val restored = trashStore.restore(id, rootDirectory)
        if (restored) {
            stateGeneration++
            cachedStateGeneration = stateGeneration
            stateCache.remove(date)
        }
        return restored
    }

    private fun belongsToDiaryFile(name: String, date: String): Boolean {
        // The daily fortune deliberately survives deletion, just like the old
        // hard-delete did, so a day can only be drawn once.
        if (name.endsWith(".fortune")) return false
        return name == date ||
            name.startsWith("$date.") ||
            name.startsWith("$date-")
    }

    private fun toTrashEntry(item: TrashItem): TrashDiaryEntry? {
        val date = item.key
        if (!DiaryDates.isValid(date)) return null
        val month = DiaryDates.monthOf(date)
        val storedTitle = trashStore.readText(item, "$month/$date.title")
        val title = if (storedTitle != null) {
            storedTitle.trim()
        } else {
            titleFromLegacyBody(trashStore.readText(item, "$month/$date.txt"))
        }
        return TrashDiaryEntry(
            id = item.id,
            date = date,
            title = title,
            deletedAt = item.deletedAt,
            protected = item.protected
        )
    }

    private fun titleFromLegacyBody(raw: String?): String {
        val normalized = normalizeNewlines(raw.orEmpty())
        if (normalized.isEmpty()) return ""
        val firstNewline = normalized.indexOf('\n')
        val firstLine = if (firstNewline >= 0) {
            normalized.substring(0, firstNewline)
        } else {
            normalized
        }
        if (firstLine.isBlank() || MarkdownParser.isImageLine(firstLine)) return ""
        return MarkdownParser.plainTextLine(firstLine).trim()
    }

    private fun readRaw(date: String): String? {
        val file = fileFor(date)
        if (!file.isFile) {
            // A missing body is an empty diary only in the normal state.  For a
            // locked/hidden entry it means the backup is incomplete or its key
            // is unavailable: treat it as unreadable instead of blank content,
            // otherwise changing visibility would delete the entry.
            return if (readState(date).isProtected) null else ""
        }
        return runCatching {
            val stored = file.readText(Charsets.UTF_8)
            if (Vault.isEncryptedText(stored)) {
                Vault.decryptText(stored, bodyAad(date))
            } else {
                stored
            }
        }.getOrNull()
    }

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
    // Category, stored next to the diary as <date>.category
    //
    // The file holds `id|name`.  The registry (categories.txt) owns the name
    // and the color, so renaming a category never rewrites the diaries; a
    // deleted category simply stops resolving and the diary becomes
    // uncategorized.  Hidden diaries encrypt the sidecar like their title.
    // ---------------------------------------------------------------------

    fun categoryFile(date: String): File = File(monthDirectory(date), "$date.category")

    @Synchronized
    fun readCategory(date: String): NoteCategoryRef? = runCatching {
        val file = categoryFile(date)
        if (!file.isFile) {
            null
        } else {
            val stored = file.readText(Charsets.UTF_8)
            val plain = if (Vault.isEncryptedText(stored)) {
                Vault.decryptText(stored, categoryAad(date))
            } else {
                stored
            }
            NoteCategoryRef.decode(plain)
        }
    }.getOrNull()

    /** Assigns [category], or removes the category file when it is null. */
    @Synchronized
    fun writeCategory(date: String, category: NoteCategoryRef?): Boolean {
        if (!DiaryDates.isValid(date)) return false
        return runCatching {
            val file = categoryFile(date)
            if (category == null) {
                !file.exists() || file.delete()
            } else {
                ensureMonthDirectory(date)
                writeCategoryContent(date, category, readState(date))
                true
            }
        }.getOrDefault(false)
    }

    @Synchronized
    fun deleteCategory(date: String): Boolean = runCatching {
        val file = categoryFile(date)
        !file.exists() || file.delete()
    }.getOrDefault(false)

    private fun writeCategoryContent(
        date: String,
        category: NoteCategoryRef,
        state: DiaryLockState
    ) {
        val stored = if (state == DiaryLockState.HIDDEN) {
            Vault.encryptText(category.encode(), categoryAad(date))
                ?: throw IllegalStateException("vault unavailable")
        } else {
            category.encode()
        }
        writeTextAtomically(categoryFile(date), stored)
    }

    private fun categoryAad(date: String): String =
        "diaries/${DiaryDates.monthOf(date)}/$date.category"

    /**
     * Dates of diaries whose category matches [predicate], used by the
     * category page list and its calendar.  Hidden diaries are omitted, just
     * like everywhere else outside the hidden page.
     */
    fun datesInCategory(
        includeHidden: Boolean = false,
        predicate: (NoteCategoryRef?) -> Boolean
    ): Set<String> {
        if (!rootDirectory.isDirectory) return emptySet()
        val result = mutableSetOf<String>()
        rootDirectory.listFiles()?.forEach { directory ->
            if (!directory.isDirectory) return@forEach
            directory.listFiles()?.forEach { file ->
                if (!file.isFile || !file.extension.equals("txt", ignoreCase = true)) {
                    return@forEach
                }
                val date = file.nameWithoutExtension
                if (!DiaryDates.isValid(date)) return@forEach
                if (!includeHidden && readState(date) == DiaryLockState.HIDDEN) return@forEach
                if (predicate(readCategory(date))) result += date
            }
        }
        return result
    }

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

    // ---------------------------------------------------------------------
    // Daily fortune, stored next to the diary as <date>.fortune. It survives
    // diary deletion on purpose, so a day can only be drawn once.
    // ---------------------------------------------------------------------

    fun fortuneFile(date: String): File = File(monthDirectory(date), "$date.fortune")

    /** The fortune drawn for [date], or null when it has not been drawn yet. */
    @Synchronized
    fun readFortune(date: String): String? = runCatching {
        val file = fortuneFile(date)
        if (!file.isFile) return null
        file.readText(Charsets.UTF_8).trim().ifEmpty { null }
    }.getOrNull()

    /**
     * Stores the drawn fortune for [date]. Callers read the existing fortune
     * first so a day can only be drawn once.
     */
    @Synchronized
    fun writeFortune(date: String, fortune: String): Boolean {
        val text = normalizeNewlines(fortune).trim()
        if (!DiaryDates.isValid(date) || text.isEmpty()) return false
        return runCatching {
            ensureMonthDirectory(date)
            fortuneFile(date).writeText(text, Charsets.UTF_8)
            true
        }.getOrDefault(false)
    }

    /** Removes the drawn fortune of [date], used when a developer date is gone. */
    @Synchronized
    fun deleteFortune(date: String): Boolean = runCatching {
        val file = fortuneFile(date)
        file.isFile && file.delete()
    }.getOrDefault(false)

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
                    DiaryDates.monthNumber(date) != month ||
                    readState(date) == DiaryLockState.HIDDEN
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
                if (readState(date) == DiaryLockState.HIDDEN) return@forEach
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
            if (readState(date).isProtected) {
                val plain = input.readBytes()
                val encrypted = Vault.encryptBytes(plain, imageAad(date, file.name))
                    ?: throw IllegalStateException("vault unavailable")
                writeBytesAtomically(file, encrypted)
            } else {
                file.outputStream().use { output -> input.copyTo(output) }
            }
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
     * Encrypts or decrypts the images of one diary after its visibility changed.
     * Images that are already in the target form are left untouched.
     */
    private fun migrateImages(date: String, encrypt: Boolean): Boolean {
        val directory = monthDirectory(date)
        if (!directory.isDirectory) return true
        val prefix = "$date-"
        return directory.listFiles()
            ?.filter { file -> file.isFile && file.name.startsWith(prefix) }
            ?.all { file ->
                runCatching {
                    val bytes = file.readBytes()
                    val encrypted = Vault.isEncryptedBytes(bytes)
                    when {
                        encrypt && !encrypted -> {
                            val payload = Vault.encryptBytes(bytes, imageAad(date, file.name))
                                ?: return@runCatching false
                            writeBytesAtomically(file, payload)
                            true
                        }

                        !encrypt && encrypted -> {
                            val payload = Vault.decryptBytes(bytes, imageAad(date, file.name))
                                ?: return@runCatching false
                            writeBytesAtomically(file, payload)
                            true
                        }

                        else -> true
                    }
                }.getOrDefault(false)
            }
            ?: true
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
    fun listDates(includeHidden: Boolean = false): Set<String> {
        if (!rootDirectory.isDirectory) return emptySet()
        return rootDirectory.listFiles()?.asSequence()
            ?.filter { directory -> directory.isDirectory }
            ?.flatMap { directory -> directory.listFiles()?.asSequence() ?: emptySequence() }
            ?.filter { file -> file.isFile && file.extension.equals("txt", ignoreCase = true) }
            ?.map { file -> file.nameWithoutExtension }
            ?.filter(DiaryDates::isValid)
            ?.filter { date ->
                includeHidden || readState(date) != DiaryLockState.HIDDEN
            }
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

    fun listEntries(includeHidden: Boolean = false): List<DiaryEntry> {
        if (!rootDirectory.isDirectory) return emptyList()
        val monthDirectories = rootDirectory.listFiles()?.filter { it.isDirectory }
            ?: return emptyList()

        return monthDirectories.asSequence()
            .flatMap { directory -> directory.listFiles()?.asSequence() ?: emptySequence() }
            .filter { file -> file.isFile && file.extension.equals("txt", ignoreCase = true) }
            .mapNotNull { file ->
                val date = file.nameWithoutExtension
                val state = readState(date)
                if (!includeHidden && state == DiaryLockState.HIDDEN) {
                    null
                } else {
                    toEntry(file, state)
                }
            }
            .sortedByDescending { entry -> entry.date }
            .toList()
    }

    /** Only hidden entries, for the hidden diary page. */
    fun hiddenEntries(): List<DiaryEntry> {
        if (!rootDirectory.isDirectory) return emptyList()
        return rootDirectory.listFiles()?.asSequence()
            ?.filter { directory -> directory.isDirectory }
            ?.flatMap { directory -> directory.listFiles()?.asSequence() ?: emptySequence() }
            ?.filter { file -> file.isFile && file.extension.equals("txt", ignoreCase = true) }
            ?.mapNotNull { file ->
                val date = file.nameWithoutExtension
                if (readState(date) == DiaryLockState.HIDDEN) {
                    toEntry(file, DiaryLockState.HIDDEN)
                } else {
                    null
                }
            }
            ?.sortedByDescending { entry -> entry.date }
            ?.toList()
            ?: emptyList()
    }

    /** One entry for the calendar preview, or null when the day has no diary. */
    fun entryFor(date: String, includeHidden: Boolean = false): DiaryEntry? {
        if (!DiaryDates.isValid(date)) return null
        val file = fileFor(date)
        if (!file.isFile) return null
        val state = readState(date)
        if (!includeHidden && state == DiaryLockState.HIDDEN) return null
        return toEntry(file, state)
    }

    private fun toEntry(file: File, state: DiaryLockState): DiaryEntry? {
        val date = file.nameWithoutExtension
        if (!DiaryDates.isValid(date)) return null

        val title = readTitle(date)
        val category = readCategory(date)
        // Locked entries keep the title visible but do not decrypt the body
        // until the user enters the PIN.
        val content = if (state == DiaryLockState.LOCKED) null else readContent(date)
        if (state == DiaryLockState.NORMAL &&
            content != null &&
            content.title.isBlank() &&
            content.body.isBlank() &&
            !hasTags(date)
        ) {
            // Empty diaries must not keep a label on the home screen.
            if (file.delete()) {
                titleFile(date).delete()
                securityFile(date).delete()
                deleteMood(date)
                deleteCategory(date)
            }
            return null
        }
        if (state != DiaryLockState.NORMAL && title.isBlank() && content == null) {
            // Never drop an encrypted entry just because the vault is locked.
            return DiaryEntry(
                date = date,
                title = "",
                wordCount = 0,
                file = file,
                mood = readMood(date),
                security = state,
                category = category
            )
        }

        val wordCount = if (content == null) {
            0
        } else {
            WordCount.count(content.title) + WordCount.countMarkdown(content.body)
        }
        return DiaryEntry(
            date = date,
            title = title,
            wordCount = wordCount,
            file = file,
            mood = readMood(date),
            security = state,
            category = category
        )
    }
}
