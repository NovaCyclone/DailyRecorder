package com.example.dailyrecorder.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.Locale
import java.util.UUID

/** A custom audio file copied into app storage. */
data class StoredRingtone(
    val fileName: String,
    val displayName: String
)

/**
 * Stores user-provided alarm sounds next to the schedule data:
 *
 * ```
 * <external-files>/schedule/ringtones/<uuid>.<ext>
 * ```
 *
 * Keeping the audio in app storage instead of holding a content-URI permission
 * means the sound keeps working after a reboot, after the original picker
 * document is moved, and after a backup is restored on another install (the
 * `schedule` folder is part of [BackupManager]).
 */
class RingtoneStore(private val rootDirectory: File) {

    companion object {
        private const val FOLDER_NAME = "ringtones"
        private const val FALLBACK_EXTENSION = "audio"
        private const val DEFAULT_DISPLAY_NAME = "audio"
        private val SUPPORTED_EXTENSIONS = setOf(
            "mp3",
            "m4a",
            "aac",
            "wav",
            "ogg",
            "opus",
            "flac",
            "3gp",
            "webm",
            "mid",
            "midi"
        )

        fun from(context: Context): RingtoneStore {
            val baseDirectory = context.getExternalFilesDir(null) ?: context.filesDir
            return RingtoneStore(File(File(baseDirectory, "schedule"), FOLDER_NAME))
        }
    }

    val storageDirectory: File
        get() = rootDirectory

    fun fileFor(fileName: String): File = File(rootDirectory, fileName)

    fun exists(fileName: String): Boolean = fileFor(fileName).isFile

    /**
     * Copies the document behind [uri] into the ringtone folder. Returns null
     * when the document cannot be read or is empty.
     */
    @Synchronized
    fun importFrom(context: Context, uri: Uri): StoredRingtone? {
        return runCatching {
            val displayName = queryDisplayName(context, uri) ?: DEFAULT_DISPLAY_NAME
            val extension = extensionFor(context.contentResolver.getType(uri), displayName)

            if (!rootDirectory.mkdirs() && !rootDirectory.isDirectory) {
                return@runCatching null
            }

            val fileName = "ringtone-${UUID.randomUUID()}.$extension"
            val target = File(rootDirectory, fileName)
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
                true
            } ?: false
            if (!copied || target.length() <= 0L) {
                target.delete()
                return@runCatching null
            }
            StoredRingtone(fileName = fileName, displayName = displayName)
        }.getOrNull()
    }

    @Synchronized
    fun delete(fileName: String): Boolean = runCatching {
        val target = fileFor(fileName)
        !target.exists() || target.delete()
    }.getOrDefault(false)

    /** Deletes copied sounds that are no longer referenced by any event. */
    @Synchronized
    fun pruneUnused(usedFileNames: Set<String>) {
        val files = rootDirectory.listFiles() ?: return
        files.forEach { file ->
            if (file.isFile && file.name !in usedFileNames) {
                file.delete()
            }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index)?.trim()?.takeIf { it.isNotEmpty() } else null
            } else {
                null
            }
        }
    }.getOrNull()

    private fun extensionFor(mimeType: String?, displayName: String): String {
        val fromMime = when (mimeType?.lowercase(Locale.US)) {
            "audio/mpeg", "audio/mp3", "audio/x-mpeg" -> "mp3"
            "audio/mp4", "audio/aac", "audio/x-m4a", "audio/m4a" -> "m4a"
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/ogg", "application/ogg", "audio/opus" -> "ogg"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/3gpp" -> "3gp"
            "audio/webm" -> "webm"
            else -> null
        }
        if (fromMime != null) return fromMime

        val fromName = displayName
            .substringAfterLast('.', missingDelimiterValue = "")
            .lowercase(Locale.US)
        return if (fromName in SUPPORTED_EXTENSIONS) fromName else FALLBACK_EXTENSION
    }
}
