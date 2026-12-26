package com.example.dailyrecorder.data

import android.content.Context
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Exports and restores the five user-data folders:
 *
 * ```
 * diaries/...
 * longnotes/... (flat, numbered long-note txt files and their images)
 * accounting/... (one Markdown table txt per month)
 * schedule/events.json and schedule/ringtones/... (custom alarm sounds)
 * checkins/... (txt, place, location, images and .route files)
 * ```
 *
 * Paths inside the zip are relative to the app-specific files directory, so a
 * backup can be imported on another install without changing the layout. The
 * `documents` folder and app preferences are intentionally not included.
 *
 * Every file is copied as opaque bytes. In particular, check-in and route files
 * (`.route`) are never parsed by this edition: an imported archive is exported
 * again with exactly the same route content.
 */
object BackupManager {

    private val ROOTS = listOf("diaries", "longnotes", "accounting", "schedule", "checkins")

    enum class ImportResult {
        SUCCESS,
        EMPTY,
        FAILED
    }

    fun defaultFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return "daily-recorder-backup-$stamp.zip"
    }

    fun export(context: Context, output: OutputStream): Boolean =
        export(baseDirectory(context), output)

    /** File-only entry point, used by unit tests and by [export]. */
    internal fun export(base: File, output: OutputStream): Boolean = runCatching {
        ZipOutputStream(output.buffered()).use { zip ->
            ROOTS.forEach { rootName ->
                val root = File(base, rootName)
                if (!root.isDirectory) return@forEach

                root.walkTopDown()
                    .filter { file -> file.isFile }
                    .forEach { file ->
                        val relative = file.relativeTo(base).invariantSeparatorsPath
                        val entry = ZipEntry(relative)
                        entry.time = file.lastModified()
                        zip.putNextEntry(entry)
                        file.inputStream().use { input -> input.copyTo(zip) }
                        zip.closeEntry()
                    }
            }
        }
        true
    }.getOrDefault(false)

    /**
     * Extracts into a staging folder first. Existing data is replaced only
     * after the whole archive has been validated successfully, and only for
     * the roots that actually contain files in the archive.
     */
    fun importBackup(context: Context, input: InputStream): ImportResult =
        importBackup(baseDirectory(context), context.cacheDir, input)

    /** File-only entry point, used by unit tests and by [importBackup]. */
    internal fun importBackup(
        base: File,
        cacheDirectory: File,
        input: InputStream
    ): ImportResult {
        val staging = File(
            cacheDirectory,
            "backup-import-${System.currentTimeMillis()}"
        )
        if (!staging.mkdirs()) return ImportResult.FAILED

        var extractedFiles = 0

        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val normalized = entry.name
                        .replace('\\', '/')
                        .removePrefix("./")
                    val path = normalized.trimEnd('/')
                    if (path.isBlank()) {
                        zip.closeEntry()
                        continue
                    }

                    val rootName = path.substringBefore('/')
                    if (rootName !in ROOTS) {
                        zip.closeEntry()
                        continue
                    }

                    val target = safeStagingFile(staging, path)
                    if (target == null) {
                        zip.closeEntry()
                        return ImportResult.FAILED
                    }

                    if (entry.isDirectory || normalized.endsWith('/')) {
                        target.mkdirs()
                        zip.closeEntry()
                        continue
                    }

                    // A bare root name must not be a file (for example a
                    // malformed or malicious "diaries" entry).
                    if (!path.contains('/')) {
                        zip.closeEntry()
                        return ImportResult.FAILED
                    }

                    target.parentFile?.mkdirs()
                    target.outputStream().use { output -> zip.copyTo(output) }
                    if (entry.time > 0L) {
                        target.setLastModified(entry.time)
                    }
                    extractedFiles++
                    zip.closeEntry()
                }
            }

            if (extractedFiles == 0) return ImportResult.EMPTY

            // A backup is a full snapshot of the five user-data folders.
            // Replace all of them so files deleted before the backup are not
            // left behind on the current install.
            ROOTS.forEach { rootName ->
                val targetRoot = File(base, rootName)
                val stagedRoot = File(staging, rootName)

                if (!stagedRoot.exists()) {
                    // The category was empty in the backup; clear the old one.
                    targetRoot.deleteRecursively()
                    return@forEach
                }

                // Prepare the replacement next to the target first, so a
                // failed copy does not destroy the current files.
                val incoming = File(
                    base,
                    ".${rootName}.importing-${System.currentTimeMillis()}"
                )
                if (incoming.exists()) incoming.deleteRecursively()
                if (!stagedRoot.copyRecursively(incoming, overwrite = true)) {
                    incoming.deleteRecursively()
                    return ImportResult.FAILED
                }

                if (targetRoot.exists()) {
                    targetRoot.deleteRecursively()
                }
                if (!incoming.renameTo(targetRoot)) {
                    if (!incoming.copyRecursively(targetRoot, overwrite = true)) {
                        incoming.deleteRecursively()
                        return ImportResult.FAILED
                    }
                    incoming.deleteRecursively()
                }
            }
            return ImportResult.SUCCESS
        } catch (_: Exception) {
            return ImportResult.FAILED
        } finally {
            staging.deleteRecursively()
            base.listFiles()
                ?.filter { file ->
                    file.name.startsWith(".") && file.name.contains(".importing-")
                }
                ?.forEach { file -> file.deleteRecursively() }
        }
    }

    /** Deletes the five user-data folders; preferences and documents remain. */
    fun clearData(context: Context): Boolean = runCatching {
        val base = baseDirectory(context)
        var cleared = true
        ROOTS.forEach { rootName ->
            val root = File(base, rootName)
            if (root.exists() && !root.deleteRecursively()) {
                cleared = false
            }
        }
        base.listFiles()
            ?.filter { file ->
                file.name.startsWith(".") && file.name.contains(".importing-")
            }
            ?.forEach { file -> file.deleteRecursively() }
        cleared
    }.getOrDefault(false)

    private fun safeStagingFile(staging: File, name: String): File? {
        if (name.startsWith('/')) return null
        val segments = name.split('/')
        if (segments.any { segment -> segment.isEmpty() || segment == ".." }) {
            return null
        }

        val stagingRoot = runCatching { staging.canonicalFile }.getOrNull() ?: return null
        val target = runCatching { File(stagingRoot, name).canonicalFile }.getOrNull()
            ?: return null
        if (!target.path.startsWith(stagingRoot.path + File.separator)) {
            return null
        }
        return target
    }

    private fun baseDirectory(context: Context): File =
        context.getExternalFilesDir(null) ?: context.filesDir
}
