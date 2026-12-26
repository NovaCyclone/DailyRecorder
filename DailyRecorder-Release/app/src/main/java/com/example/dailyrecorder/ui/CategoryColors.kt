package com.example.dailyrecorder.ui

import android.content.Context
import com.example.dailyrecorder.data.CategoryColorStore

/**
 * Resolves the color of every accounting category: the color chosen for the
 * category in 类别 wins, otherwise the automatic chart palette is used.
 *
 * Both the pie chart and the category screen call this with the same ordered
 * list so a category always has the same color in both places.
 */
object CategoryColors {

    fun resolve(
        context: Context,
        categories: List<String>,
        cardColor: Int
    ): Map<String, Int> {
        if (categories.isEmpty()) return emptyMap()
        val sampled = ChartPalette.sliceColors(context, cardColor, categories.size)
        return categories.mapIndexed { index, category ->
            category to (
                CategoryColorStore.color(context, category)
                    ?: sampled.getOrElse(index) { ChartPalette.OTHER }
                )
        }.toMap()
    }
}
