package com.example.dailyrecorder.data

import android.content.Context
import java.io.File

/**
 * Creates and reads `documents/guidance.txt`, the placeholder used by the
 * beginner tutorial entry in the settings screen.
 */
class GuidanceStore(private val documentsDirectory: File) {

    companion object {
        const val FILE_NAME = "guidance.txt"
        const val PLACEHOLDER = "占位符"

        fun from(context: Context): GuidanceStore =
            GuidanceStore(AppDocuments.directory(context))
    }

    /**
     * Creates the file with the placeholder content when it is missing or
     * empty. An existing non-empty tutorial text is left untouched.
     */
    fun ensure(): File? {
        return try {
            if (!documentsDirectory.exists() && !documentsDirectory.mkdirs()) {
                return null
            }
            val file = File(documentsDirectory, FILE_NAME)
            if (!file.exists() || file.length() == 0L) {
                file.writeText(PLACEHOLDER, Charsets.UTF_8)
            }
            file.takeIf { it.isFile }
        } catch (_: Exception) {
            null
        }
    }

    fun read(file: File): String? =
        runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
}
