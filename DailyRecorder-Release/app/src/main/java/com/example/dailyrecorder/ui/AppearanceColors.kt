package com.example.dailyrecorder.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import com.example.dailyrecorder.data.AlternativeDarkColorStore
import com.example.dailyrecorder.data.AlternativeLightColorStore
import com.example.dailyrecorder.data.PreviewColorStore
import com.example.dailyrecorder.data.SubtitleColorStore
import com.example.dailyrecorder.data.ThemeColorStore

/**
 * Effective appearance colors. In dark mode the card color is toned down and
 * muted text switches to the alternative light color; the theme, subtitle and
 * alternative light/dark settings themselves keep their configured values.
 * Stored settings are never modified.
 */
object AppearanceColors {

    private const val CARD_DARKEN_RATIO = 0.25f

    fun themeColor(context: Context): Int = ThemeColorStore.color(context)

    fun subtitleColor(context: Context): Int = SubtitleColorStore.color(context)

    fun alternativeDark(context: Context): Int = AlternativeDarkColorStore.color(context)

    fun alternativeLight(context: Context): Int = AlternativeLightColorStore.color(context)

    /**
     * Muted text uses the alternative dark color in light mode. Dark mode
     * switches to the alternative light color so secondary text stays readable.
     */
    fun mutedColor(context: Context): Int =
        if (isNightMode(context)) alternativeLight(context) else alternativeDark(context)

    fun cardColor(context: Context): Int {
        val color = PreviewColorStore.color(context)
        if (!isNightMode(context)) return color
        return ColorUtils.blendARGB(color, Color.BLACK, CARD_DARKEN_RATIO)
    }

    fun isNightMode(context: Context): Boolean {
        val uiMode = context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK
        return uiMode == Configuration.UI_MODE_NIGHT_YES
    }
}
