package com.example.dailyrecorder.data

import android.content.Context
import java.io.File

/**
 * The prompt files under `documents/fortune/`:
 *
 * ```
 * main.txt         base prompts, always weight 1 in the draw
 * wordcount1.txt   prompts owned by a custom logic
 * ...
 * logics.json      custom logic definitions (managed by FortuneLogicStore)
 * ```
 *
 * Every non-blank line is one prompt. The draw picks one prompt file by weight
 * and then a random line from it.
 */
class FortuneStore(private val directory: File) {

    companion object {
        const val FOLDER_NAME = "fortune"
        const val MAIN_FILE_NAME = "main.txt"

        /** The base file always competes with this weight. */
        const val MAIN_WEIGHT = 1

        private const val DEFAULT_MAIN_PROMPTS = "测试1\n测试2\n测试3"

        fun from(context: Context): FortuneStore =
            FortuneStore(File(AppDocuments.directory(context), FOLDER_NAME))
    }

    fun fileFor(fileName: String): File = File(directory, fileName)

    /** Only plain file names inside the fortune folder are accepted. */
    fun isSafeFileName(fileName: String): Boolean =
        fileName.isNotBlank() &&
            fileName == File(fileName).name &&
            !fileName.contains('\\') &&
            !fileName.startsWith(".")

    /** Creates `main.txt` with the sample prompts when missing or empty. */
    fun ensureMain() {
        ensureFile(MAIN_FILE_NAME, DEFAULT_MAIN_PROMPTS)
    }

    /**
     * Creates [fileName] with [defaults] when it is missing or empty. An
     * existing non-empty file is left untouched.
     */
    fun ensureFile(fileName: String, defaults: String = ""): File? {
        if (!isSafeFileName(fileName)) return null
        return try {
            if (!directory.exists() && !directory.mkdirs()) {
                return null
            }
            val file = fileFor(fileName)
            if (!file.exists() || file.length() == 0L) {
                file.writeText(defaults, Charsets.UTF_8)
            }
            file.takeIf { it.isFile }
        } catch (_: Exception) {
            null
        }
    }

    /** Non-blank prompt lines of [fileName], in file order. */
    fun readPrompts(fileName: String): List<String> {
        if (!isSafeFileName(fileName)) return emptyList()
        val file = fileFor(fileName)
        if (!file.isFile) return emptyList()
        return runCatching {
            file.readLines(Charsets.UTF_8)
                .map { line -> line.trim() }
                .filter { line -> line.isNotEmpty() }
        }.getOrDefault(emptyList())
    }

    /** Writes all prompt lines, creating the file when needed. */
    fun writePrompts(fileName: String, prompts: List<String>): Boolean {
        if (!isSafeFileName(fileName)) return false
        val lines = prompts.map { line -> line.trim() }.filter { line -> line.isNotEmpty() }
        return runCatching {
            if (!directory.exists() && !directory.mkdirs()) return false
            fileFor(fileName).writeText(lines.joinToString("\n"), Charsets.UTF_8)
            true
        }.getOrDefault(false)
    }

    /** Deletes a prompt file. Missing files count as success. */
    fun deleteFile(fileName: String): Boolean {
        if (!isSafeFileName(fileName)) return false
        return runCatching {
            val file = fileFor(fileName)
            !file.exists() || file.delete()
        }.getOrDefault(false)
    }

    /** File names currently present in the fortune folder. */
    fun existingFileNames(): List<String> =
        directory.listFiles()
            ?.asSequence()
            ?.filter { file -> file.isFile }
            ?.map { file -> file.name }
            ?.toList()
            ?: emptyList()
}
