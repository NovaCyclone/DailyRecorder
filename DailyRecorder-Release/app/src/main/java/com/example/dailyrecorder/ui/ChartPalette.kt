package com.example.dailyrecorder.ui

import android.content.Context
import androidx.core.graphics.ColorUtils
import com.example.dailyrecorder.data.MonetPaletteStore
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Slice colors for the "不同类型支出" pie chart.
 *
 * Once 一键莫奈取色 has run, the colors are sampled from the extracted palettes
 * instead of a fixed list: these are tonal variations of the background picture's
 * dominant hues, so the chart matches the current look. Candidates are ordered by
 * contrast against the card (the strongest come first, which keeps every wedge
 * readable on light and dark cards) and then spread over different hues so
 * neighbouring wedges stay distinguishable. Newer backgrounds get a new palette,
 * and the chart reads it on every bind, so a new extraction repaints the pie.
 *
 * The picking logic is pure maths so it can be unit-tested without a Context.
 */
object ChartPalette {

    /** Neutral color for the "other" slice that groups the long tail. */
    const val OTHER: Int = 0xFF9C968C.toInt()

    /** Minimum contrast ratio against the card for a wedge to be readable. */
    private const val MIN_CARD_CONTRAST = 1.6

    /** Minimum CIE76 distance between two wedges; below this they look alike. */
    private const val MIN_COLOR_DISTANCE = 14.0

    /** Different hues are preferred while picking; 0..360 degrees. */
    private const val MIN_HUE_DISTANCE = 25f

    /** Below this saturation the hue of a color is meaningless (near gray). */
    private const val GRAY_SATURATION = 0.1f

    /** Used until the user runs 一键莫奈取色; the first entry is the theme color. */
    private val DEFAULT_SLICES: List<Int> = listOf(
        0xFF5555BB.toInt(), // 靛紫（默认主题色）
        0xFF4E8A71.toInt(), // 松绿
        0xFFC98A3C.toInt(), // 琥珀
        0xFF9E5B6B.toInt(), // 梅子
        0xFF3F7A9E.toInt(), // 湖蓝
        0xFF8A7B3F.toInt(), // 橄榄
        0xFFB06A4A.toInt(), // 赭红
        0xFF6B5B9E.toInt()  // 紫罗兰
    )

    /**
     * [count] slice colors for a pie drawn on [cardColor], sampled from the
     * Monet palettes currently stored for the background picture.
     */
    fun sliceColors(context: Context, cardColor: Int, count: Int): List<Int> {
        val sampled = MonetPaletteStore.Role.values().flatMap { role ->
            MonetPaletteStore.colors(context, role, emptyList())
        }
        return sliceColors(sampled, cardColor, count)
    }

    /**
     * Picks [count] slice colors out of [candidates]; when no candidates are
     * available (no extraction yet) the built-in palette is used.
     */
    internal fun sliceColors(candidates: List<Int>, cardColor: Int, count: Int): List<Int> {
        if (count <= 0) return emptyList()

        val usable = candidates
            .map { color -> color or 0xFF000000.toInt() }
            .distinct()
        if (usable.isEmpty()) return cycle(DEFAULT_SLICES, count)

        val ranked = usable
            .map { color -> color to contrastRatio(color, cardColor) }
            .filter { (_, ratio) -> ratio >= MIN_CARD_CONTRAST }
            .sortedByDescending { (_, ratio) -> ratio }
            .map { (color, _) -> color }
        // A card color that every candidate blends into must not leave the
        // chart empty: fall back to the raw order.
        val pool = ranked.ifEmpty { usable }
        return cycle(pick(pool, count), count)
    }

    /**
     * Greedy pick in three passes: the first pass takes one color per hue, the
     * second the remaining tones, the third anything left (so a palette with few
     * distinct colors still fills every wedge).
     */
    private fun pick(pool: List<Int>, count: Int): List<Int> {
        val picked = mutableListOf<Int>()

        fun add(color: Int, minHueDistance: Float, minColorDistance: Double) {
            if (picked.size >= count || color in picked) return
            if (picked.any { existing -> colorDistance(existing, color) < minColorDistance }) return
            if (picked.any { existing -> hueDistance(existing, color) < minHueDistance }) return
            picked += color
        }

        pool.forEach { color -> add(color, MIN_HUE_DISTANCE, MIN_COLOR_DISTANCE) }
        pool.forEach { color -> add(color, 0f, MIN_COLOR_DISTANCE) }
        pool.forEach { color -> add(color, 0f, 0.0) }
        return picked
    }

    /** One wedge per entry, repeating the pick when it is shorter than [count]. */
    private fun cycle(colors: List<Int>, count: Int): List<Int> {
        if (colors.isEmpty()) return emptyList()
        return List(count) { index -> colors[index % colors.size] }
    }

    /** WCAG contrast ratio of two opaque colors, implemented without android.graphics.Color. */
    internal fun contrastRatio(first: Int, second: Int): Double {
        val firstLuminance = relativeLuminance(first)
        val secondLuminance = relativeLuminance(second)
        val lighter = max(firstLuminance, secondLuminance)
        val darker = min(firstLuminance, secondLuminance)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Int): Double {
        fun channel(value: Int): Double {
            val normalized = value / 255.0
            return if (normalized <= 0.03928) {
                normalized / 12.92
            } else {
                ((normalized + 0.055) / 1.055).pow(2.4)
            }
        }

        return 0.2126 * channel((color shr 16) and 0xFF) +
            0.7152 * channel((color shr 8) and 0xFF) +
            0.0722 * channel(color and 0xFF)
    }

    /** CIE76 distance in Lab space, a simple "do these look different" measure. */
    private fun colorDistance(first: Int, second: Int): Double {
        val firstLab = DoubleArray(3)
        val secondLab = DoubleArray(3)
        ColorUtils.RGBToLAB(
            (first shr 16) and 0xFF,
            (first shr 8) and 0xFF,
            first and 0xFF,
            firstLab
        )
        ColorUtils.RGBToLAB(
            (second shr 16) and 0xFF,
            (second shr 8) and 0xFF,
            second and 0xFF,
            secondLab
        )
        return ColorUtils.distanceEuclidean(firstLab, secondLab)
    }

    private fun hueDistance(first: Int, second: Int): Float {
        val firstHue = hueOf(first) ?: return 360f
        val secondHue = hueOf(second) ?: return 360f
        val difference = abs(firstHue - secondHue) % 360f
        return min(difference, 360f - difference)
    }

    /** Hue in degrees, or null for colors too gray to have a meaningful one. */
    private fun hueOf(color: Int): Float? {
        val red = ((color shr 16) and 0xFF) / 255f
        val green = ((color shr 8) and 0xFF) / 255f
        val blue = (color and 0xFF) / 255f
        val maximum = max(red, max(green, blue))
        val minimum = min(red, min(green, blue))
        val delta = maximum - minimum
        if (delta <= 0f || delta / maximum < GRAY_SATURATION) return null

        val hue = when (maximum) {
            red -> 60f * (((green - blue) / delta) % 6f)
            green -> 60f * (((blue - red) / delta) + 2f)
            else -> 60f * (((red - green) / delta) + 4f)
        }
        return (hue % 360f + 360f) % 360f
    }
}
