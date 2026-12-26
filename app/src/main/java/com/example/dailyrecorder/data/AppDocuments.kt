package com.example.dailyrecorder.data

import android.content.Context
import java.io.File

/**
 * The app's `documents` folder, next to `diaries` in the app-specific external
 * storage. It holds the background image, the tutorial text file and the
 * `fortune/main.txt` prompt pool used by the daily draw.
 */
object AppDocuments {


    fun directory(context: Context): File {
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        return File(root, "documents")
    }
}
