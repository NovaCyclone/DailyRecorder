package com.example.dailyrecorder.data

import android.content.Context
import java.io.File

/**
 * The app's `documents` folder, next to `diaries` in the app-specific external
 * storage. It holds the background image and the tutorial text file.
 */
object AppDocuments {


    fun directory(context: Context): File {
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        return File(root, "documents")
    }
}
