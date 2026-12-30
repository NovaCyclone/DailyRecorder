package com.example.dailyrecorder.data

import com.example.dailyrecorder.security.Vault
import java.io.File
import java.util.UUID

/**
 * One deleted diary or long note waiting to be restored or purged.
 *
 * The original files are mirrored under [directory], keeping the relative
 * paths they had inside the module folder. This makes a restore exact: the
 * encrypted payloads still use the same AAD, images keep their names and the
 * security/category/tag sidecar files travel with the entry.
 */
data class TrashItem(
    val id: String,
    val directory: File,
    val key: String,
    val deletedAt: Long,
    val protected: Boolean,
    val encryptedFiles: Set<String>
)

/**
 * Shared "recently deleted" storage below `diaries/` and `longnotes/`.
 *
 * ```
 * <moduleRoot>/.recently_deleted/<item>/<original relative path>
 * <moduleRoot>/.recently_deleted/<item>/trash-meta.txt
 * ```
 *
 * A plaintext item that is moved into an encrypted trash is encrypted as a
 * whole with the AAD of its original path. The metadata records those files
 * so a restore can decrypt them before putting them back. A file that was
 * already encrypted (a locked/hidden entry) is left untouched.
 */
class TrashStore(
    private val moduleRoot: File,
    private val moduleName: String
) {

    companion object {
        /** How long a deleted item can be restored. */
        const val RETENTION_DAYS = 30
        const val RETENTION_MILLIS = RETENTION_DAYS * 24L * 60L * 60L * 1000L
        const val FOLDER_NAME = ".recently_deleted"

        private const val META_FILE = "trash-meta.txt"
        private const val META_VERSION = 1
        private val MODULE_ROOTS = setOf("diaries", "longnotes")

        /**
         * AAD of a file after it is moved back to its original location.
         * [relative] is relative to the app data directory (for example
         * `diaries/.recently_deleted/<id>/2026-10/2026-10-23.txt`).
         */
        fun originalAadPath(relative: String): String {
            val parts = relative.replace('\\', '/').trim('/').split('/')
            if (parts.size >= 4 &&
                parts[0] in MODULE_ROOTS &&
                parts[1] == FOLDER_NAME
            ) {
                return (listOf(parts[0]) + parts.drop(3)).joinToString("/")
            }
            return relative.replace('\\', '/')
        }
    }

    val rootDirectory: File = File(moduleRoot, FOLDER_NAME)

    fun createItem(
        key: String,
        protected: Boolean,
        now: Long = System.currentTimeMillis()
    ): TrashItem? {
        if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return null
        val safeKey = key.filter { character ->
            character.isLetterOrDigit() || character == '-' || character == '_'
        }.ifEmpty { "item" }
        val id = "${safeKey}_${now}_${UUID.randomUUID().toString().take(6)}"
        val directory = File(rootDirectory, id)
        if (!directory.mkdirs()) return null
        val item = TrashItem(
            id = id,
            directory = directory,
            key = key,
            deletedAt = now,
            protected = protected,
            encryptedFiles = emptySet()
        )
        if (!writeMeta(item)) {
            directory.deleteRecursively()
            return null
        }
        return item
    }

    /** All items, newest deletion first, after dropping entries past retention. */
    fun items(now: Long = System.currentTimeMillis()): List<TrashItem> {
        purgeExpired(now)
        return readAll().sortedByDescending { item -> item.deletedAt }
    }

    fun find(id: String): TrashItem? {
        if (id.isBlank() || id == "." || id == ".." ||
            id.contains('/') || id.contains('\\')
        ) return null
        val directory = File(rootDirectory, id)
        if (!directory.isDirectory) return null
        return readItem(directory)
    }

    fun readAll(): List<TrashItem> {
        if (!rootDirectory.isDirectory) return emptyList()
        return rootDirectory.listFiles()
            ?.filter { file -> file.isDirectory }
            ?.mapNotNull { directory -> readItem(directory) }
            ?: emptyList()
    }

    /**
     * Copies [entries] into the trash item. [entries] are pairs of source file
     * and the path relative to the module root. Returns the refreshed item.
     */
    fun copyFiles(
        item: TrashItem,
        entries: List<Pair<File, String>>,
        encrypt: Boolean
    ): TrashItem? {
        val encrypted = item.encryptedFiles.toMutableSet()
        for ((source, path) in entries) {
            if (!source.isFile) return null
            val relative = normalizeRelative(path) ?: return null
            val target = File(item.directory, relative)
            val bytes = runCatching { source.readBytes() }.getOrNull() ?: return null
            val alreadyEncrypted = Vault.isEncryptedFile(source)
            val stored = when {
                alreadyEncrypted -> bytes
                encrypt -> Vault.encryptBytes(bytes, aad(relative)) ?: return null
                else -> bytes
            }
            if (!writeBytesAtomically(target, stored)) return null
            if (encrypt && !alreadyEncrypted) {
                encrypted += relative
            }
        }
        val updated = item.copy(encryptedFiles = encrypted)
        return if (writeMeta(updated)) updated else null
    }

    /**
     * Puts every file of [id] back below [targetRoot], decrypting the files
     * that only the trash encryption layer had protected. Returns false
     * without touching the target when a payload cannot be read.
     */
    fun restore(id: String, targetRoot: File): Boolean {
        val item = find(id) ?: return false
        val files = payloadFiles(item.directory)
        val restored = ArrayList<Pair<String, ByteArray>>(files.size + 1)
        for (file in files) {
            val relative = file.relativeTo(item.directory).invariantSeparatorsPath
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
            val plain = if (relative in item.encryptedFiles) {
                Vault.decryptBytes(bytes, aad(relative)) ?: return false
            } else {
                bytes
            }
            restored += relative to plain
        }
        for ((relative, bytes) in restored) {
            val target = File(targetRoot, relative)
            if (!writeBytesAtomically(target, bytes)) return false
        }
        return item.directory.deleteRecursively()
    }

    /** Encrypts or decrypts all trash payloads that are not already protected. */
    fun setEncrypted(enabled: Boolean): Boolean {
        val items = readAll()
        for (item in items) {
            val encrypted = item.encryptedFiles.toMutableSet()
            for (file in payloadFiles(item.directory)) {
                val relative = file.relativeTo(item.directory).invariantSeparatorsPath
                if (enabled) {
                    if (Vault.isEncryptedFile(file)) continue
                    val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
                    val payload = Vault.encryptBytes(bytes, aad(relative)) ?: return false
                    if (!writeBytesAtomically(file, payload)) return false
                    encrypted += relative
                } else {
                    if (relative !in encrypted) continue
                    val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
                    val plain = Vault.decryptBytes(bytes, aad(relative)) ?: return false
                    if (!writeBytesAtomically(file, plain)) return false
                    encrypted -= relative
                }
            }
            if (!writeMeta(item.copy(encryptedFiles = encrypted))) return false
        }
        return true
    }

    /** Removes items whose retention period has elapsed. */
    fun purgeExpired(now: Long = System.currentTimeMillis()): Boolean {
        if (!rootDirectory.isDirectory) return true
        val cutoff = now - RETENTION_MILLIS
        var success = true
        rootDirectory.listFiles()
            ?.filter { file -> file.isDirectory }
            ?.forEach { directory ->
                val item = readItem(directory) ?: return@forEach
                if (item.deletedAt <= cutoff) {
                    if (!directory.deleteRecursively()) success = false
                }
            }
        return success
    }

    /**
     * Reads a text payload, decrypting both the entry's own protection and the
     * extra trash layer. Used to show the title in the recently-deleted list.
     */
    fun readText(item: TrashItem, relative: String): String? {
        val path = normalizeRelative(relative) ?: return null
        val file = File(item.directory, path)
        if (!file.isFile) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (path in item.encryptedFiles) {
            val plain = Vault.decryptBytes(bytes, aad(path)) ?: return null
            return runCatching { String(plain, Charsets.UTF_8) }.getOrNull()
        }
        val asText = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull()
        if (asText != null && Vault.isEncryptedText(asText)) {
            val plain = Vault.decryptText(asText, aad(path))
            if (plain != null) return plain
        }
        if (Vault.isEncryptedBytes(bytes)) {
            val plain = Vault.decryptBytes(bytes, aad(path)) ?: return null
            return runCatching { String(plain, Charsets.UTF_8) }.getOrNull()
        }
        return asText
    }

    private fun readItem(directory: File): TrashItem? = runCatching {
        val metaFile = File(directory, META_FILE)
        if (!metaFile.isFile) return null
        var key = ""
        var deletedAt = 0L
        var protected = false
        val encrypted = mutableSetOf<String>()
        metaFile.readLines(Charsets.UTF_8).forEach { line ->
            when {
                line.startsWith("key=") -> key = line.substringAfter("key=")
                line.startsWith("deletedAt=") -> deletedAt = line.substringAfter("deletedAt=").toLongOrNull() ?: 0L
                line.startsWith("protected=") -> protected = line.substringAfter("protected=") == "1"
                line.startsWith("encrypted=") -> {
                    val path = line.substringAfter("encrypted=")
                    if (path.isNotBlank()) encrypted += path
                }
            }
        }
        if (key.isBlank()) return null
        TrashItem(
            id = directory.name,
            directory = directory,
            key = key,
            deletedAt = deletedAt,
            protected = protected,
            encryptedFiles = encrypted
        )
    }.getOrNull()

    private fun writeMeta(item: TrashItem): Boolean = runCatching {
        val text = buildString {
            appendLine("version=$META_VERSION")
            appendLine("key=${item.key}")
            appendLine("deletedAt=${item.deletedAt}")
            appendLine("protected=${if (item.protected) 1 else 0}")
            item.encryptedFiles.sorted().forEach { path -> appendLine("encrypted=$path") }
        }
        writeTextAtomically(File(item.directory, META_FILE), text)
    }.getOrDefault(false)

    /** Forgets protection after a plaintext backup has decrypted the payloads. */
    fun clearProtection(item: TrashItem): Boolean =
        writeMeta(item.copy(protected = false, encryptedFiles = emptySet()))

    private fun payloadFiles(directory: File): List<File> =
        directory.walkTopDown()
            .filter { file -> file.isFile && file.name != META_FILE }
            .toList()

    private fun normalizeRelative(path: String): String? {
        val normalized = path.replace('\\', '/').trim('/')
        if (normalized.isEmpty()) return null
        val segments = normalized.split('/')
        if (segments.any { segment -> segment.isEmpty() || segment == "." || segment == ".." }) {
            return null
        }
        return normalized
    }

    private fun aad(relative: String): String = "$moduleName/$relative"

    private fun writeTextAtomically(file: File, text: String): Boolean = runCatching {
        val parent = file.parentFile ?: return false
        parent.mkdirs()
        val temp = File(parent, "${file.name}.tmp")
        temp.writeText(text, Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
        true
    }.getOrDefault(false)

    private fun writeBytesAtomically(file: File, bytes: ByteArray): Boolean = runCatching {
        val parent = file.parentFile ?: return false
        parent.mkdirs()
        val temp = File(parent, "${file.name}.tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
        true
    }.getOrDefault(false)
}
