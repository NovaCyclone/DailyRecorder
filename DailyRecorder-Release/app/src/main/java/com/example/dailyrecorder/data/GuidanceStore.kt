package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit
import java.io.File
import java.security.MessageDigest

/**
 * Creates and reads `documents/guidance.txt`, the beginner tutorial shown by the
 * guidance entry in the settings screen.
 *
 * The tutorial is shipped as the `guidance.txt` asset and copied into the
 * documents folder the first time the entry is opened, so the same text can be
 * read (and replaced by the user) like any other document of the app.
 *
 * The app remembers the text it wrote itself. A newer bundled tutorial then
 * replaces an older one on upgrade, while a file the user edited is never
 * overwritten.
 */
class GuidanceStore(
    private val documentsDirectory: File,
    private val bundledText: () -> String = { PLACEHOLDER },
    private val lastWrittenHash: () -> String? = { null },
    private val rememberWrittenHash: (String) -> Unit = {}
) {

    companion object {
        const val FILE_NAME = "guidance.txt"
        const val PLACEHOLDER = "占位符"

        private const val ASSET_NAME = "guidance.txt"
        private const val PREFS_NAME = "guidance"
        private const val KEY_WRITTEN_HASH = "written_hash"

        fun from(context: Context): GuidanceStore {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return GuidanceStore(
                documentsDirectory = AppDocuments.directory(context),
                bundledText = { readBundledText(context) },
                lastWrittenHash = { prefs.getString(KEY_WRITTEN_HASH, null) },
                rememberWrittenHash = { hash ->
                    prefs.edit { putString(KEY_WRITTEN_HASH, hash) }
                }
            )
        }

        /** The tutorial bundled in the APK, or [PLACEHOLDER] when it is missing. */
        private fun readBundledText(context: Context): String =
            runCatching {
                context.assets.open(ASSET_NAME).use { stream ->
                    stream.reader(Charsets.UTF_8).readText()
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: PLACEHOLDER

        private fun hashOf(text: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte ->
                    (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
                }
    }

    /**
     * Creates the file with the bundled tutorial when it is missing, empty, still
     * holds only the [PLACEHOLDER] shipped by earlier versions, or still holds the
     * text this app wrote before (an upgraded tutorial). A file the user edited
     * is left untouched.
     */
    fun ensure(): File? {
        return try {
            if (!documentsDirectory.exists() && !documentsDirectory.mkdirs()) {
                return null
            }
            val file = File(documentsDirectory, FILE_NAME)
            if (needsWrite(file)) {
                val text = bundledText()
                file.writeText(text, Charsets.UTF_8)
                runCatching { rememberWrittenHash(hashOf(text)) }
            }
            file.takeIf { it.isFile }
        } catch (_: Exception) {
            null
        }
    }

    fun read(file: File): String? =
        runCatching { file.readText(Charsets.UTF_8) }.getOrNull()

    private fun needsWrite(file: File): Boolean {
        if (!file.exists() || file.length() == 0L) return true
        val content = read(file) ?: return false
        if (content.trim() == PLACEHOLDER) return true
        val written = lastWrittenHash() ?: return false
        return written == hashOf(content)
    }
}
