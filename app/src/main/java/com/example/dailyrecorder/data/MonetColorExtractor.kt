package com.example.dailyrecorder.data

import android.graphics.Bitmap
import androidx.core.graphics.get
import androidx.core.graphics.scale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The color lists produced by [MonetColorExtractor]. */
data class MonetPalette(
    val theme: List<Int>,
    val border: List<Int>,
    val subtitle: List<Int>,
    val card: List<Int>,
    val event: List<Int>,
    val light: List<Int>,
    val dark: List<Int>
)

/**
 * Builds a soft "Monet" palette from a picture.
 *
 * The dominant hues of the image are collected first, then each appearance role
 * receives ten tonal variations of those hues (light pastel cards, soft borders,
 * muted subtitles, deep theme colors and vivid event colors). Colors are fully
 * opaque so they can be stored and previewed without extra alpha handling.
 */
object MonetColorExtractor {

    const val DEFAULT_COUNT = 10

    private const val SAMPLE_EDGE = 96
    private const val HUE_BINS = 36
    private const val MIN_HUE_DISTANCE = 30f
    private const val MAX_HUES = 4
    private const val FALLBACK_HUE = 205f
    private const val FALLBACK_SECONDARY_SHIFT = 36f

    fun extract(bitmap: Bitmap, count: Int = DEFAULT_COUNT): MonetPalette {
        return extract(samplePixels(bitmap), count)
    }

    fun extract(pixels: IntArray, count: Int = DEFAULT_COUNT): MonetPalette {
        val safeCount = count.coerceAtLeast(2)
        return buildPalette(dominantHues(pixels), safeCount)
    }

    private fun samplePixels(bitmap: Bitmap): IntArray {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return IntArray(0)

        val scale = min(1f, SAMPLE_EDGE.toFloat() / max(width, height))
        val targetWidth = max(1, (width * scale).roundToInt())
        val targetHeight = max(1, (height * scale).roundToInt())
        val scaled = if (targetWidth == width && targetHeight == height) {
            bitmap
        } else {
            runCatching {
                bitmap.scale(targetWidth, targetHeight)
            }.getOrNull()
        }
        if (scaled == null) return sparsePixels(bitmap)

        val pixels = IntArray(scaled.width * scaled.height)
        scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        if (scaled !== bitmap) scaled.recycle()
        return pixels
    }

    private fun sparsePixels(bitmap: Bitmap): IntArray {
        val width = bitmap.width
        val height = bitmap.height
        val step = max(1, sqrt(width.toDouble() * height / 4096.0).toInt())
        val result = ArrayList<Int>()
        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                result.add(bitmap[x, y])
                x += step
            }
            y += step
        }
        return result.toIntArray()
    }

    private fun dominantHues(pixels: IntArray): List<Float> {
        if (pixels.isEmpty()) return listOf(FALLBACK_HUE)

        val weights = FloatArray(HUE_BINS)
        val hueSums = FloatArray(HUE_BINS)
        var saturationSum = 0f
        var counted = 0

        pixels.forEach { pixel ->
            if (((pixel ushr 24) and 0xFF) < 128) return@forEach
            val hsv = toHsv(pixel)
            saturationSum += hsv[1]
            counted++
            // Pixels close to a mid brightness carry more weight, and even nearly
            // gray pixels contribute a little so a seed always survives.
            val weight = hsv[1] * (1f - abs(hsv[2] - 0.55f)) + 0.01f
            val index = ((hsv[0] / 360f) * HUE_BINS).toInt().coerceIn(0, HUE_BINS - 1)
            weights[index] += weight
            hueSums[index] += hsv[0] * weight
        }

        if (counted == 0) return listOf(FALLBACK_HUE)
        if (saturationSum / counted < 0.06f) return listOf(FALLBACK_HUE)

        val chosen = mutableListOf<Float>()
        weights.indices
            .sortedByDescending { index -> weights[index] }
            .forEach { index ->
                if (weights[index] <= 0f) return@forEach
                val hue = hueSums[index] / weights[index]
                if (chosen.none { existing -> hueDistance(existing, hue) < MIN_HUE_DISTANCE }) {
                    chosen += hue
                }
            }

        val hues = chosen.ifEmpty { mutableListOf(FALLBACK_HUE) }.take(MAX_HUES)
        return if (hues.size == 1) {
            listOf(hues[0], normalize(hues[0] + FALLBACK_SECONDARY_SHIFT))
        } else {
            hues
        }
    }

    private fun buildPalette(hues: List<Float>, count: Int): MonetPalette {
        val safeHues = hues.ifEmpty { listOf(FALLBACK_HUE) }
        val maxStep = ((count - 1) / safeHues.size).coerceAtLeast(1)

        val theme = ArrayList<Int>(count)
        val border = ArrayList<Int>(count)
        val subtitle = ArrayList<Int>(count)
        val card = ArrayList<Int>(count)
        val event = ArrayList<Int>(count)

        for (index in 0 until count) {
            val step = index / safeHues.size
            val hue = normalize(safeHues[index % safeHues.size] + step * 14f)
            val t = step.toFloat() / maxStep

            theme += tone(hue, saturation = 0.30f, start = 0.44f, end = 0.29f, t = t)
            border += tone(hue, saturation = 0.18f, start = 0.88f, end = 0.66f, t = t)
            subtitle += tone(hue, saturation = 0.38f, start = 0.62f, end = 0.45f, t = t)
            event += tone(hue, saturation = 0.46f, start = 0.68f, end = 0.50f, t = t)
            card += if (index == count - 1) {
                // Keep one deep card color so dark backgrounds remain an option.
                hsv(hue, 0.18f, 0.20f)
            } else {
                tone(hue, saturation = 0.20f, start = 0.97f, end = 0.86f, t = t)
            }
        }

        return MonetPalette(
            theme = theme,
            border = border,
            subtitle = subtitle,
            card = card,
            event = event,
            light = splitByLightness(theme, border, subtitle, card, event, count, lightest = true),
            dark = splitByLightness(theme, border, subtitle, card, event, count, lightest = false)
        )
    }

    /**
     * Pools every extracted color and keeps the lightest (or darkest) [count]
     * colors, which fills the 备选浅色 / 备选深色 candidate grids.
     */
    private fun splitByLightness(
        theme: List<Int>,
        border: List<Int>,
        subtitle: List<Int>,
        card: List<Int>,
        event: List<Int>,
        count: Int,
        lightest: Boolean
    ): List<Int> {
        val sorted = (theme + border + subtitle + card + event)
            .distinct()
            .sortedBy { color -> relativeLuminance(color) }
        return if (lightest) {
            sorted.takeLast(count).reversed()
        } else {
            sorted.take(count)
        }
    }

    /** WCAG relative luminance, implemented without android.graphics.Color. */
    private fun relativeLuminance(color: Int): Float {
        fun channel(value: Int): Float {
            val normalized = value / 255f
            return if (normalized <= 0.03928f) {
                normalized / 12.92f
            } else {
                ((normalized + 0.055f) / 1.055f).pow(2.4f)
            }
        }

        val red = channel((color shr 16) and 0xFF)
        val green = channel((color shr 8) and 0xFF)
        val blue = channel(color and 0xFF)
        return 0.2126f * red + 0.7152f * green + 0.0722f * blue
    }

    private fun tone(hue: Float, saturation: Float, start: Float, end: Float, t: Float): Int {
        val value = start + (end - start) * t
        return hsv(hue, saturation, value)
    }

    /** RGB -> HSV without android.graphics.Color so the maths stays unit-testable. */
    private fun toHsv(color: Int): FloatArray {
        val red = ((color shr 16) and 0xFF) / 255f
        val green = ((color shr 8) and 0xFF) / 255f
        val blue = (color and 0xFF) / 255f

        val maximum = max(red, max(green, blue))
        val minimum = min(red, min(green, blue))
        val delta = maximum - minimum

        val hue = when {
            delta <= 0f -> 0f
            maximum == red -> 60f * (((green - blue) / delta) % 6f)
            maximum == green -> 60f * (((blue - red) / delta) + 2f)
            else -> 60f * (((red - green) / delta) + 4f)
        }
        val saturation = if (maximum <= 0f) 0f else delta / maximum
        return floatArrayOf(normalize(hue), saturation, maximum)
    }

    /** HSV -> opaque ARGB, also implemented without android.graphics.Color. */
    private fun hsv(hue: Float, saturation: Float, value: Float): Int {
        val h = normalize(hue) / 60f
        val s = saturation.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val chroma = v * s
        val x = chroma * (1f - abs(h % 2f - 1f))
        val m = v - chroma

        val sector = floor(h).toInt().coerceIn(0, 5)
        val (red, green, blue) = when (sector) {
            0 -> Triple(chroma, x, 0f)
            1 -> Triple(x, chroma, 0f)
            2 -> Triple(0f, chroma, x)
            3 -> Triple(0f, x, chroma)
            4 -> Triple(x, 0f, chroma)
            else -> Triple(chroma, 0f, x)
        }

        return (0xFF shl 24) or
            (channel(red + m) shl 16) or
            (channel(green + m) shl 8) or
            channel(blue + m)
    }

    private fun channel(value: Float): Int =
        (value * 255f).roundToInt().coerceIn(0, 255)

    private fun normalize(hue: Float): Float = ((hue % 360f) + 360f) % 360f

    private fun hueDistance(first: Float, second: Float): Float {
        val difference = abs(first - second) % 360f
        return min(difference, 360f - difference)
    }
}
