package com.example.dailyrecorder.data

import android.content.Context
import android.graphics.Bitmap
import java.io.File

/**
 * Stores the single background picture used by the home and calendar screens.
 *
 * The file lives in `<app external files>/documents/bgpic.jpg`, next to the
 * `diaries` folder. A fixed name means a new picture replaces the previous one;
 * any other `bgpic.*` file (for example from an older extension) is removed
 * after the new image has been written successfully.
 */
class BackgroundStore(private val documentsDirectory: File) {

    companion object {
        private const val FILE_BASE_NAME = "bgpic"
        private const val FILE_EXTENSION = "jpg"
        private const val TEMP_FILE_NAME = "bgpic.tmp"
        private const val COMPRESS_QUALITY = 92

        fun from(context: Context): BackgroundStore =
            BackgroundStore(AppDocuments.directory(context))
    }

    fun currentFile(): File? {
        val preferred = File(documentsDirectory, "$FILE_BASE_NAME.$FILE_EXTENSION")
        if (preferred.isFile) return preferred
        return documentsDirectory.listFiles()
            ?.asSequence()
            ?.filter { file ->
                file.isFile &&
                    file.name.startsWith("$FILE_BASE_NAME.") &&
                    !file.name.endsWith(".tmp")
            }
            ?.minByOrNull { it.name }
    }

    fun exists(): Boolean = currentFile() != null

    fun loadBitmap(maxWidth: Int, maxHeight: Int): Bitmap? =
        currentFile()?.let { file -> BitmapDecoder.decodeFile(file, maxWidth, maxHeight) }

    @Synchronized
    fun save(bitmap: Bitmap): Boolean {
        return try {
            if (!documentsDirectory.exists() && !documentsDirectory.mkdirs()) {
                return false
            }
            val temporary = File(documentsDirectory, TEMP_FILE_NAME)
            if (temporary.exists()) temporary.delete()

            val compressed = temporary.outputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, COMPRESS_QUALITY, output)
            }
            if (!compressed || temporary.length() <= 0L) {
                temporary.delete()
                return false
            }

            val target = File(documentsDirectory, "$FILE_BASE_NAME.$FILE_EXTENSION")
            var saved = temporary.renameTo(target)
            if (!saved) {
                saved = runCatching {
                    temporary.copyTo(target, overwrite = true)
                    temporary.delete()
                    true
                }.getOrDefault(false)
            }
            if (!saved) {
                temporary.delete()
                return false
            }

            deleteOtherBackgroundFiles(keep = target)
            target.isFile
        } catch (_: Exception) {
            false
        } catch (_: OutOfMemoryError) {
            false
        }
    }

    @Synchronized
    fun clear(): Boolean {
        var success = true
        documentsDirectory.listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith("$FILE_BASE_NAME.")) {
                if (!file.delete() && file.exists()) {
                    success = false
                }
            }
        }
        return success
    }

    private fun deleteOtherBackgroundFiles(keep: File) {
        documentsDirectory.listFiles()?.forEach { file ->
            if (file != keep && file.isFile && file.name.startsWith("$FILE_BASE_NAME.")) {
                file.delete()
            }
        }
    }
}
