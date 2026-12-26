package com.example.dailyrecorder.data

import java.util.Locale

/** Maps a picked image's MIME type / file name to a safe file extension. */
object ImageFileTypes {

    private val allowedExtensions = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif"
    )

    fun extensionFor(mimeType: String?, displayName: String?): String {
        val normalizedMime = mimeType
            ?.lowercase(Locale.US)
            ?.substringBefore(';')
            ?.trim()

        val fromMime = when (normalizedMime) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/bmp", "image/x-ms-bmp" -> "bmp"
            "image/heic", "image/heif", "image/heic-sequence", "image/heif-sequence" -> "heic"
            "image/avif" -> "avif"
            else -> null
        }
        if (fromMime != null) return fromMime

        val fromName = displayName
            ?.substringAfterLast('.', "")
            ?.lowercase(Locale.US)
            ?.trim()
        if (fromName != null && fromName in allowedExtensions) {
            return if (fromName == "jpeg") "jpg" else fromName
        }
        return "jpg"
    }
}
