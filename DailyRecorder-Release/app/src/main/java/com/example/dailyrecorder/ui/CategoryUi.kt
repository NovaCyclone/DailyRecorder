package com.example.dailyrecorder.ui

import android.content.Context
import com.example.dailyrecorder.data.NoteCategory

/** Name and color of the category label shown on an entry card. */
data class CategoryBadge(
    val name: String,
    val color: Int
)

/**
 * Category colors.
 *
 * A color chosen by the user wins. Untouched categories follow the same Monet
 * + spectrum scheme as the accounting categories ([ChartPalette]): the colors
 * are sampled from the palettes produced by 一键莫奈取色 (including the
 * alternative light/dark roles), ordered by contrast and spread over different
 * hues, and fall back to the built-in spectrum before the first extraction.
 */
object CategoryUi {

    /** Neutral color of the virtual "uncategorized" category. */
    val uncategorizedColor: Int
        get() = ChartPalette.OTHER

    /** [count] automatic category colors, in registry order. */
    fun palette(context: Context, count: Int): List<Int> =
        ChartPalette.sliceColors(context, AppearanceColors.cardColor(context), count)

    /** One display color per category, keyed by category id. */
    fun colors(context: Context, categories: List<NoteCategory>): Map<String, Int> {
        val palette = palette(context, categories.size)
        return categories.mapIndexed { index, category ->
            category.id to (category.color ?: palette.getOrElse(index) { ChartPalette.OTHER })
        }.toMap()
    }

    /**
     * Identifies the registry (ids, names and custom colors) so lists can
     * rebind the category labels after a rename without reloading entries.
     */
    fun signature(categories: List<NoteCategory>): String =
        categories.joinToString("|") { category ->
            "${category.id}:${category.name}:${category.color ?: 0}:${if (category.hidden) 1 else 0}"
        }

    /** Display color of one category (or of the uncategorized row). */
    fun colorOf(
        context: Context,
        category: NoteCategory?,
        categories: List<NoteCategory>
    ): Int {
        if (category == null) return uncategorizedColor
        return colors(context, categories)[category.id] ?: category.color
            ?: uncategorizedColor
    }

    /** Resolves the label of an entry, or null when the entry is uncategorized. */
    fun badge(category: NoteCategory?, colors: Map<String, Int>): CategoryBadge? {
        if (category == null) return null
        return CategoryBadge(
            name = category.name,
            color = colors[category.id] ?: category.color ?: uncategorizedColor
        )
    }
}
