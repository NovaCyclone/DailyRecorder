package com.example.dailyrecorder.security

import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * A single background worker for PIN hashing, Keystore operations and diary
 * key migration.  These operations are deliberately kept off the main thread:
 * PBKDF2 with a few hundred thousand iterations is easily hundreds of
 * milliseconds on a low-end device.
 */
object SecurityWork {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "daily-recorder-security").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    fun <T> run(task: () -> T, onResult: (Result<T>) -> Unit) {
        executor.execute {
            val result = runCatching(task)
            mainHandler.post { onResult(result) }
        }
    }
}
