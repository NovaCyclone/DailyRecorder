package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit
import java.util.Locale

/**
 * Persists the "one tap Monet color extraction" palettes. Each appearance role
 * keeps its own list of common colors, so the appearance screen and the event
 * editor can offer colors that were derived from the current background picture.
 */
object MonetPaletteStore {

    enum class Role(val key: String) {
        THEME("monet_theme_colors"),
        BORDER("monet_border_colors"),
        SUBTITLE("monet_subtitle_colors"),
        CARD("monet_card_colors"),
        EVENT("monet_event_colors"),
        LIGHT("monet_light_colors"),
        DARK("monet_dark_colors")
    }

    private const val PREFS_NAME = "appearance"

    fun colors(context: Context, role: Role, default: List<Int>): List<Int> {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(role.key, null)
            ?: return default
        val parsed = stored.split(',')
            .mapNotNull { value -> value.trim().toLongOrNull(16)?.toInt() }
            .map { color -> color or 0xFF000000.toInt() }
            .distinct()
        return parsed.ifEmpty { default }
    }

    fun save(context: Context, role: Role, colors: List<Int>) {
        val encoded = colors.joinToString(",") { color ->
            String.format(Locale.US, "%06X", color and 0xFFFFFF)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putString(role.key, encoded) }
    }

    fun save(context: Context, palette: MonetPalette) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putString(Role.THEME.key, encode(palette.theme))
                putString(Role.BORDER.key, encode(palette.border))
                putString(Role.SUBTITLE.key, encode(palette.subtitle))
                putString(Role.CARD.key, encode(palette.card))
                putString(Role.EVENT.key, encode(palette.event))
                putString(Role.LIGHT.key, encode(palette.light))
                putString(Role.DARK.key, encode(palette.dark))
            }
    }

    fun hasPalette(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return Role.values().any { role -> prefs.contains(role.key) }
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                Role.values().forEach { role -> remove(role.key) }
            }
    }

    private fun encode(colors: List<Int>): String = colors.joinToString(",") { color ->
        String.format(Locale.US, "%06X", color and 0xFFFFFF)
    }
}
