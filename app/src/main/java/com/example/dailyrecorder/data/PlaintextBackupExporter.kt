package com.example.dailyrecorder.data

import android.content.Context
import com.example.dailyrecorder.security.SecurityModule
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.security.Vault
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exports a temporary decrypted copy of all user data.  The live files stay
 * encrypted; only the archive contains plain text.  State files are omitted so
 * the archive contains ordinary, unprotected diaries/long notes.
 */
object PlaintextBackupExporter {

    enum class Choice { ENCRYPTED, PLAINTEXT }

    fun hasProtectedFiles(context: Context): Boolean = runCatching {
        val diaries = DiaryRepository.from(context)
        val longNotes = LongNoteRepository.from(context)
        diaries.hasProtectedEntries() ||
            longNotes.hasProtectedEntries() ||
            diaries.hasProtectedTrash() ||
            longNotes.hasProtectedTrash() ||
            SecurityStore.isTrashEncrypted(context, SecurityModule.DIARY) ||
            SecurityStore.isTrashEncrypted(context, SecurityModule.LONG_NOTE)
    }.getOrDefault(false)

    private val ROOTS = listOf(
        "diaries",
        "longnotes",
        "accounting",
        "schedule",
        "checkins",
        "important_events",
        "remember",
        "documents/fortune"
    )

    fun export(context: Context, output: OutputStream): Boolean {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        val staging = File(context.cacheDir, "backup-plain-${System.currentTimeMillis()}")
        if (!staging.mkdirs()) return false
        try {
            ROOTS.forEach { rootName ->
                val root = File(base, rootName)
                if (!root.isDirectory) return@forEach
                root.walkTopDown()
                    .filter { it.isFile }
                    .forEach { file ->
                        val target = File(staging, file.relativeTo(base).invariantSeparatorsPath)
                        target.parentFile?.mkdirs()
                        file.copyTo(target, overwrite = true)
                    }
            }

            if (!decryptDiaries(File(staging, "diaries"))) return false
            if (!decryptLongNotes(File(staging, "longnotes"))) return false

            ZipOutputStream(output.buffered()).use { zip ->
                staging.walkTopDown()
                    .filter { it.isFile }
                    .forEach { file ->
                        val relative = file.relativeTo(staging).invariantSeparatorsPath
                        val entry = ZipEntry(relative)
                        entry.time = file.lastModified()
                        zip.putNextEntry(entry)
                        file.inputStream().use { input -> input.copyTo(zip) }
                        zip.closeEntry()
                    }
            }
            return true
        } catch (_: Exception) {
            return false
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun decryptDiaries(root: File): Boolean {
        if (!root.isDirectory) return true
        val repository = DiaryRepository(root)
        for (date in repository.listDates(includeHidden = true)) {
            if (!repository.readState(date).isProtected) continue
            val content = repository.readContent(date) ?: return false
            val month = File(root, DiaryDates.monthOf(date))
            if (!writeText(File(month, "$date.txt"), content.body)) return false
            if (!writeText(File(month, "$date.title"), content.title)) return false
        }
        return decryptRemainingFiles(root)
    }

    private fun decryptLongNotes(root: File): Boolean {
        if (!root.isDirectory) return true
        val repository = LongNoteRepository(root)
        repository.listEntries(includeHidden = true)
            .filter { it.security.isProtected }
            .forEach { entry ->
                val content = repository.readContent(entry.id) ?: return false
                if (!writeText(File(root, "${entry.id}.txt"), content.body)) return false
                if (!writeText(File(root, "${entry.id}.title"), content.title)) return false
            }
        return decryptRemainingFiles(root)
    }

    /** Deletes state files and decrypts images/other encrypted payloads in place. */
    private fun decryptRemainingFiles(root: File): Boolean {
        val files = root.walkTopDown().filter { it.isFile }.toList()
        for (file in files) {
            val relative = file.relativeTo(root.parentFile ?: root).invariantSeparatorsPath
            val aad = TrashStore.originalAadPath(relative)
            if (file.extension.equals("security", ignoreCase = true)) {
                if (!file.delete()) return false
                continue
            }
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
            // Text payloads and binary payloads share the same "DRV1" magic,
            // so recognize the text format first. Images that are not encrypted
            // text fall through to the binary branch.
            val text = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull()
            if (text != null && Vault.isEncryptedText(text)) {
                val plain = Vault.decryptText(text, aad)
                if (plain != null) {
                    if (!writeText(file, plain)) return false
                    continue
                }
            }
            if (Vault.isEncryptedBytes(bytes)) {
                val plain = Vault.decryptBytes(bytes, aad) ?: return false
                if (!writeBytes(file, plain)) return false
            }
        }
        // The plaintext archive deliberately forgets protection. Reflect that
        // in the recently-deleted metadata so a later restore does not try to
        // decrypt files that are already plain.
        val trashStore = TrashStore(root, root.name)
        if (!trashStore.readAll().all { item -> trashStore.clearProtection(item) }) {
            return false
        }
        return true
    }

    private fun writeText(file: File, text: String): Boolean = runCatching {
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

    private fun writeBytes(file: File, bytes: ByteArray): Boolean = runCatching {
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
