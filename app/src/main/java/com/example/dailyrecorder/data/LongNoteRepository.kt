package com.example.dailyrecorder.data

import android.content.Context
import com.example.dailyrecorder.security.Vault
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
    val lastModified: Long,
    val security: LongNoteLockState = LongNoteLockState.NORMAL,
    val category: NoteCategoryRef? = null
) {
    val hasTitle: Boolean
        get() = title.isNotBlank()
}

/** Title and body of a long note. */
data class LongNoteContent(
    val title: String,
    val body: String
)

/** One long note waiting in "最近删除". */
data class TrashLongNoteEntry(
    val id: String,
    val noteId: Int,
    val title: String,
    val deletedAt: Long,
    val protected: Boolean
)

/**
 * Stores long notes as UTF-8 text files in one flat folder, unlike diaries
 * which are grouped by month:
 *
 * ```
 * <root>/1.txt       body
 * <root>/1.title     optional title (may be empty)
 * <root>/1.security  lock/hidden state
 * <root>/1-001.jpg   images referenced by the Markdown body
 * ```
 */
class LongNoteRepository(private val rootDirectory: File) {

    companion object {
        private const val ROOT_FOLDER_NAME = "longnotes"

        @Volatile
        private var stateGeneration = 0

        fun invalidateStateCaches() {
            stateGeneration++
        }

        fun from(context: Context): LongNoteRepository {
            val baseDirectory = context.getExternalFilesDir(null) ?: context.filesDir
            return LongNoteRepository(File(baseDirectory, ROOT_FOLDER_NAME))
        }
    }

    private val stateCache = HashMap<Int, LongNoteLockState>()
    private var cachedStateGeneration = -1

    val storageDirectory: File
        get() = rootDirectory

    private val trashStore: TrashStore by lazy {
        TrashStore(rootDirectory, ROOT_FOLDER_NAME)
    }

    fun fileFor(id: Int): File = File(rootDirectory, "$id.txt")

    fun titleFile(id: Int): File = File(rootDirectory, "$id.title")

    fun securityFile(id: Int): File = File(rootDirectory, "$id.security")

    @Synchronized
    fun exists(id: Int): Boolean = id > 0 && (fileFor(id).isFile || titleFile(id).isFile)

    @Synchronized
    fun readState(id: Int): LongNoteLockState {
        if (cachedStateGeneration != stateGeneration) {
            stateCache.clear()
            cachedStateGeneration = stateGeneration
        }
        stateCache[id]?.let { return it }
        val state = runCatching {
            val file = securityFile(id)
            if (!file.isFile) {
                return@runCatching if (Vault.isEncryptedFile(fileFor(id))) {
                    LongNoteLockState.HIDDEN
                } else {
                    LongNoteLockState.NORMAL
                }
            }
            val stored = file.readText(Charsets.UTF_8)
            val plain = if (Vault.isEncryptedText(stored)) {
                Vault.decryptText(stored, securityAad(id))
                    ?: return@runCatching LongNoteLockState.LOCKED
            } else {
                stored
            }
            val parsed = LongNoteLockState.fromStored(plain)
            if (parsed == LongNoteLockState.NORMAL && Vault.isEncryptedFile(fileFor(id))) {
                LongNoteLockState.HIDDEN
            } else {
                parsed
            }
        }.getOrDefault(LongNoteLockState.LOCKED)
        stateCache[id] = state
        return state
    }

    @Synchronized
    fun writeState(id: Int, state: LongNoteLockState): Boolean {
        val written = runCatching {
            if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return false
            val file = securityFile(id)
            if (state == LongNoteLockState.NORMAL) {
                !file.exists() || file.delete()
            } else {
                val stored = Vault.encryptText(state.name, securityAad(id))
                    ?: throw IllegalStateException("vault unavailable")
                writeTextAtomically(file, stored)
                true
            }
        }.getOrDefault(false)
        if (written) {
            stateGeneration++
            cachedStateGeneration = stateGeneration
            if (state == LongNoteLockState.NORMAL) {
                stateCache.remove(id)
            } else {
                stateCache[id] = state
            }
        }
        return written
    }

    @Synchronized
    fun createEmpty(): Int? = runCatching {
        if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return null
        val id = nextId()
        stateGeneration++
        cachedStateGeneration = stateGeneration
        stateCache.remove(id)
        fileFor(id).createNewFile()
        titleFile(id).writeText("", Charsets.UTF_8)
        id
    }.getOrNull()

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
        val raw = readRaw(id) ?: return null
        val title = if (titleFile(id).isFile) {
            readTitleFile(id) ?: return null
        } else {
            ""
        }
        return LongNoteContent(title, raw)
    }

    @Synchronized
    fun read(id: Int): String = readContent(id)?.body.orEmpty()

    @Synchronized
    fun readTitle(id: Int): String =
        if (titleFile(id).isFile) readTitleFile(id).orEmpty() else ""

    @Synchronized
    fun save(id: Int, title: String, body: String): Boolean =
        saveWithState(id, title, body, readState(id))

    @Synchronized
    fun saveWithState(
        id: Int,
        title: String,
        body: String,
        state: LongNoteLockState
    ): Boolean {
        if (id <= 0) return false
        return runCatching {
            if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return false
            val storedTitle = if (state == LongNoteLockState.HIDDEN) {
                Vault.encryptText(normalizeTitle(title), titleAad(id))
                    ?: throw IllegalStateException("vault unavailable")
            } else {
                normalizeTitle(title)
            }
            val storedBody = if (state.isProtected) {
                Vault.encryptText(normalizeNewlines(body), bodyAad(id))
                    ?: throw IllegalStateException("vault unavailable")
            } else {
                normalizeNewlines(body)
            }
            writeTextAtomically(titleFile(id), storedTitle)
            writeTextAtomically(fileFor(id), storedBody)
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun setState(id: Int, state: LongNoteLockState): Boolean {
        val old = readState(id)
        if (old == state) return true
        val content = readContent(id) ?: return false
        // The category sidecar follows the same visibility as the title.
        val category = readCategory(id)
        if (!migrateImages(id, state.isProtected)) return false
        if (category != null &&
            !runCatching { writeCategoryContent(id, category, state) }.isSuccess
        ) {
            return false
        }
        if (!saveWithState(id, content.title, content.body, state)) return false
        return writeState(id, state)
    }

    @Synchronized
    fun delete(id: Int): Boolean {
        if (id <= 0) return false
        return runCatching {
            stateGeneration++
            cachedStateGeneration = stateGeneration
            stateCache.remove(id)
            val bodyDeleted = !fileFor(id).exists() || fileFor(id).delete()
            val titleDeleted = !titleFile(id).exists() || titleFile(id).delete()
            val stateDeleted = !securityFile(id).exists() || securityFile(id).delete()
            val categoryDeleted = deleteCategory(id)
            val imagesDeleted = deleteImages(id)
            bodyDeleted && titleDeleted && stateDeleted && categoryDeleted && imagesDeleted
        }.getOrDefault(false)
    }

    // ---------------------------------------------------------------------
    // Recently deleted
    // ---------------------------------------------------------------------

    @Synchronized
    fun moveToTrash(id: Int, encryptTrash: Boolean): Boolean {
        if (id <= 0 || !exists(id)) return false
        val state = readState(id)
        val files = rootDirectory.listFiles()
            ?.filter { file -> file.isFile && belongsToLongNoteFile(file.name, id) }
            .orEmpty()
        if (files.isEmpty()) return false
        val item = trashStore.createItem(id.toString(), state.isProtected) ?: return false
        val entries = files.map { file -> file to file.name }
        val copied = trashStore.copyFiles(item, entries, encryptTrash)
        if (copied == null) {
            item.directory.deleteRecursively()
            return false
        }
        if (!files.all { file -> file.delete() }) {
            trashStore.restore(item.id, rootDirectory)
            return false
        }
        stateGeneration++
        cachedStateGeneration = stateGeneration
        stateCache.remove(id)
        return true
    }

    /** Recently deleted long notes, newest deletion first. */
    fun recentlyDeleted(): List<TrashLongNoteEntry> {
        val now = System.currentTimeMillis()
        return trashStore.items(now).mapNotNull { item -> toTrashEntry(item) }
    }

    fun trashCount(): Int = trashStore.items().size

    fun hasProtectedTrash(): Boolean = trashStore.items().any { item ->
        item.protected || item.encryptedFiles.isNotEmpty()
    }

    fun migrateTrashEncryption(enabled: Boolean): Boolean = trashStore.setEncrypted(enabled)

    /** Permanently removes recently deleted items past the retention period. */
    fun purgeTrash(): Boolean = trashStore.purgeExpired()

    @Synchronized
    fun restoreFromTrash(trashId: String): Boolean {
        val item = trashStore.find(trashId) ?: return false
        val noteId = item.key.toIntOrNull() ?: return false
        if (noteId <= 0 || exists(noteId)) return false
        val restored = trashStore.restore(trashId, rootDirectory)
        if (restored) {
            stateGeneration++
            cachedStateGeneration = stateGeneration
            stateCache.remove(noteId)
        }
        return restored
    }

    private fun belongsToLongNoteFile(name: String, id: Int): Boolean =
        name == id.toString() ||
            name.startsWith("$id.") ||
            name.startsWith("$id-")

    private fun toTrashEntry(item: TrashItem): TrashLongNoteEntry? {
        val noteId = item.key.toIntOrNull()?.takeIf { value -> value > 0 } ?: return null
        val title = trashStore.readText(item, "$noteId.title")?.trim().orEmpty()
        return TrashLongNoteEntry(
            id = item.id,
            noteId = noteId,
            title = title,
            deletedAt = item.deletedAt,
            protected = item.protected
        )
    }

    // ---------------------------------------------------------------------
    // Category, stored next to the note as <id>.category
    //
    // The long-note categories are completely separate from the diary ones:
    // they live in longnotes/categories.txt and <id>.category.
    // ---------------------------------------------------------------------

    fun categoryFile(id: Int): File = File(rootDirectory, "$id.category")

    @Synchronized
    fun readCategory(id: Int): NoteCategoryRef? = runCatching {
        val file = categoryFile(id)
        if (!file.isFile) {
            null
        } else {
            val stored = file.readText(Charsets.UTF_8)
            val plain = if (Vault.isEncryptedText(stored)) {
                Vault.decryptText(stored, categoryAad(id))
            } else {
                stored
            }
            NoteCategoryRef.decode(plain)
        }
    }.getOrNull()

    /** Assigns [category], or removes the category file when it is null. */
    @Synchronized
    fun writeCategory(id: Int, category: NoteCategoryRef?): Boolean {
        if (id <= 0) return false
        return runCatching {
            val file = categoryFile(id)
            if (category == null) {
                !file.exists() || file.delete()
            } else {
                if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return false
                writeCategoryContent(id, category, readState(id))
                true
            }
        }.getOrDefault(false)
    }

    @Synchronized
    fun deleteCategory(id: Int): Boolean = runCatching {
        val file = categoryFile(id)
        !file.exists() || file.delete()
    }.getOrDefault(false)

    private fun writeCategoryContent(
        id: Int,
        category: NoteCategoryRef,
        state: LongNoteLockState
    ) {
        val stored = if (state == LongNoteLockState.HIDDEN) {
            Vault.encryptText(category.encode(), categoryAad(id))
                ?: throw IllegalStateException("vault unavailable")
        } else {
            category.encode()
        }
        writeTextAtomically(categoryFile(id), stored)
    }

    private fun categoryAad(id: Int): String = "longnotes/$id.category"

    /** All non-hidden notes, newest edit first. */
    @Synchronized
    fun listEntries(includeHidden: Boolean = false): List<LongNoteEntry> {
        if (!rootDirectory.isDirectory) return emptyList()
        return rootDirectory.listFiles()
            ?.asSequence()
            ?.filter { file -> file.isFile && file.extension.equals("txt", true) }
            ?.mapNotNull { file ->
                val id = file.nameWithoutExtension.toIntOrNull() ?: return@mapNotNull null
                val state = readState(id)
                if (!includeHidden && state == LongNoteLockState.HIDDEN) {
                    null
                } else {
                    toEntry(file, state)
                }
            }
            ?.sortedWith(
                compareByDescending<LongNoteEntry> { entry -> entry.lastModified }
                    .thenByDescending { entry -> entry.id }
            )
            ?.toList()
            ?: emptyList()
    }

    /** Only hidden notes, for the hidden page. */
    @Synchronized
    fun hiddenEntries(): List<LongNoteEntry> {
        if (!rootDirectory.isDirectory) return emptyList()
        return rootDirectory.listFiles()
            ?.asSequence()
            ?.filter { file -> file.isFile && file.extension.equals("txt", true) }
            ?.mapNotNull { file ->
                val id = file.nameWithoutExtension.toIntOrNull() ?: return@mapNotNull null
                if (readState(id) == LongNoteLockState.HIDDEN) {
                    toEntry(file, LongNoteLockState.HIDDEN)
                } else {
                    null
                }
            }
            ?.sortedWith(compareByDescending<LongNoteEntry> { entry -> entry.lastModified })
            ?.toList()
            ?: emptyList()
    }

    @Synchronized
    fun entryFor(id: Int, includeHidden: Boolean = false): LongNoteEntry? {
        if (id <= 0) return null
        val file = fileFor(id)
        if (!file.isFile) return null
        val state = readState(id)
        if (!includeHidden && state == LongNoteLockState.HIDDEN) return null
        return toEntry(file, state)
    }

    fun hasProtectedEntries(): Boolean =
        listEntries(includeHidden = true).any { entry -> entry.security.isProtected }

    fun hasHiddenEntries(): Boolean =
        hiddenEntries().isNotEmpty()

    private fun toEntry(file: File, state: LongNoteLockState): LongNoteEntry? {
        val id = file.nameWithoutExtension.toIntOrNull()?.takeIf { value -> value > 0 }
            ?: return null
        val title = readTitle(id)
        val category = readCategory(id)
        val content = if (state == LongNoteLockState.LOCKED) null else readContent(id)
        if (state == LongNoteLockState.NORMAL &&
            content != null &&
            content.title.isBlank() &&
            content.body.isBlank()
        ) {
            if (file.delete()) {
                titleFile(id).delete()
                securityFile(id).delete()
                deleteCategory(id)
            }
            return null
        }
        if (state != LongNoteLockState.NORMAL && title.isBlank() && content == null) {
            return LongNoteEntry(id, "", 0, file, file.lastModified(), state, category)
        }
        val words = if (content == null) {
            0
        } else {
            WordCount.count(content.title) + WordCount.countMarkdown(content.body)
        }
        return LongNoteEntry(
            id = id,
            title = title,
            wordCount = words,
            file = file,
            lastModified = file.lastModified(),
            security = state,
            category = category
        )
    }

    private fun readRaw(id: Int): String? {
        val file = fileFor(id)
        if (!file.isFile) return ""
        return runCatching {
            val stored = file.readText(Charsets.UTF_8)
            if (Vault.isEncryptedText(stored)) {
                Vault.decryptText(stored, bodyAad(id))
            } else {
                stored
            }
        }.getOrNull()
    }

    private fun readTitleFile(id: Int): String? = runCatching {
        val file = titleFile(id)
        if (!file.isFile) return null
        val stored = file.readText(Charsets.UTF_8)
        val plain = if (Vault.isEncryptedText(stored)) {
            Vault.decryptText(stored, titleAad(id)) ?: return null
        } else {
            stored
        }
        plain.trim()
    }.getOrNull()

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

    private fun bodyAad(id: Int): String = "longnotes/$id.txt"
    private fun titleAad(id: Int): String = "longnotes/$id.title"
    private fun securityAad(id: Int): String = "longnotes/$id.security"
    private fun imageAad(id: Int, name: String): String = "longnotes/$name"

    private fun normalizeNewlines(text: String): String =
        text.replace("\r\n", "\n").replace('\r', '\n')

    private fun normalizeTitle(title: String): String =
        normalizeNewlines(title).substringBefore('\n').trim()

    // ---------------------------------------------------------------------
    // Images, stored next to the txt as <id>-001.<ext>
    // ---------------------------------------------------------------------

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
            if (readState(id).isProtected) {
                val plain = input.readBytes()
                val encrypted = Vault.encryptBytes(plain, imageAad(id, file.name))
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

    private fun migrateImages(id: Int, encrypt: Boolean): Boolean {
        if (!rootDirectory.isDirectory) return true
        val prefix = "$id-"
        return rootDirectory.listFiles()
            ?.filter { file -> file.isFile && file.name.startsWith(prefix) }
            ?.all { file ->
                runCatching {
                    val bytes = file.readBytes()
                    val encrypted = Vault.isEncryptedBytes(bytes)
                    when {
                        encrypt && !encrypted -> {
                            val payload = Vault.encryptBytes(bytes, imageAad(id, file.name))
                                ?: return@runCatching false
                            writeBytesAtomically(file, payload)
                            true
                        }

                        !encrypt && encrypted -> {
                            val payload = Vault.decryptBytes(bytes, imageAad(id, file.name))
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

    private fun nextId(): Int {
        val active = rootDirectory.listFiles()
            ?.asSequence()
            ?.mapNotNull { file -> file.nameWithoutExtension.toIntOrNull() }
            ?.filter { value -> value > 0 }
            ?.maxOrNull()
            ?: 0
        // A note waiting in "最近删除" still owns its id. Reusing it would
        // collide with the images and sidecars that are restored later.
        val trashed = trashStore.readAll()
            .mapNotNull { item -> item.key.toIntOrNull() }
            .maxOrNull()
            ?: 0
        return maxOf(active, trashed) + 1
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
