package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit
import java.io.File

/**
 * Fortunes baked into an exported "preset" APK.
 *
 * The export (see [ApkPresetExporter]) adds the editor's prompt files and draw
 * rules as assets under `preset/`. On the first launch of such an install the
 * files are copied into the normal fortune folder, so the regular draw reads
 * them, and the settings entry that opens the editor is hidden (see
 * SettingsActivity).
 */
object PresetFortunes {

    private const val MARKER_ASSET = "preset/mode"
    private const val FORTUNES_ASSET = "preset/fortunes"
    private const val PREFS_NAME = "preset_fortune"
    private const val KEY_SIGNATURE = "signature"

    /** True when this install was exported with baked-in fortunes. */
    fun isPreset(context: Context): Boolean = runCatching {
        context.assets.open(MARKER_ASSET).use { }
        true
    }.getOrDefault(false)

    /** Copies the baked-in fortunes into `documents/fortune` once per export. */
    fun materializeIfNeeded(context: Context) {
        val signature = runCatching {
            context.assets.open(MARKER_ASSET).use { input ->
                String(input.readBytes(), Charsets.UTF_8).trim()
            }
        }.getOrNull() ?: return
        if (signature.isEmpty()) return

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_SIGNATURE, null) == signature) return

        val store = FortuneStore.from(context)
        val names = runCatching { context.assets.list(FORTUNES_ASSET) }
            .getOrNull()
            ?.filter { name -> store.isSafeFileName(name) }
            ?: return
        if (names.isEmpty()) return

        val directory = File(AppDocuments.directory(context), FortuneStore.FOLDER_NAME)
        if (!directory.exists() && !directory.mkdirs()) return

        names.forEach { name ->
            runCatching {
                context.assets.open("$FORTUNES_ASSET/$name").use { input ->
                    File(directory, name).outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
        prefs.edit { putString(KEY_SIGNATURE, signature) }
    }
}
