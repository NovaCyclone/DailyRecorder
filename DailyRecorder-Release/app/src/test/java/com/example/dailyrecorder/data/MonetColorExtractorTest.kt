package com.example.dailyrecorder.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow

class MonetColorExtractorTest {

    @Test
    fun `every role has ten opaque colors`() {
        val palette = MonetColorExtractor.extract(
            pixelsOf(0xFF2F5D8A.toInt(), 0xFFB97B4B.toInt())
        )
        val roles = listOf(
            palette.theme,
            palette.border,
            palette.subtitle,
            palette.card,
            palette.event,
            palette.light,
            palette.dark
        )
        roles.forEach { colors ->
            assertEquals(MonetColorExtractor.DEFAULT_COUNT, colors.size)
            colors.forEach { color -> assertEquals(0xFF, (color ushr 24) and 0xFF) }
        }
    }

    @Test
    fun `dominant image hues appear in the theme candidates`() {
        val palette = MonetColorExtractor.extract(
            pixelsOf(0xFF2F5D8A.toInt(), 0xFFA05A2C.toInt())
        )
        val hues = palette.theme.map(::hueOf)

        assertTrue(hues.any { hue -> hueDistance(hue, 210f) < 25f })
        assertTrue(hues.any { hue -> hueDistance(hue, 24f) < 25f })
    }

    @Test
    fun `gray pictures still produce a full palette`() {
        val palette = MonetColorExtractor.extract(IntArray(32) { 0xFF808080.toInt() })

        assertEquals(MonetColorExtractor.DEFAULT_COUNT, palette.theme.size)
        assertEquals(MonetColorExtractor.DEFAULT_COUNT, palette.border.size)
        assertEquals(MonetColorExtractor.DEFAULT_COUNT, palette.subtitle.size)
        assertEquals(MonetColorExtractor.DEFAULT_COUNT, palette.card.size)
        assertEquals(MonetColorExtractor.DEFAULT_COUNT, palette.event.size)
        assertEquals(MonetColorExtractor.DEFAULT_COUNT, palette.light.size)
        assertEquals(MonetColorExtractor.DEFAULT_COUNT, palette.dark.size)
    }

    @Test
    fun `light alternatives are lighter than dark alternatives`() {
        val palette = MonetColorExtractor.extract(
            pixelsOf(0xFF2F5D8A.toInt(), 0xFFA05A2C.toInt())
        )

        val lightAverage = palette.light.map(::luminance).average()
        val darkAverage = palette.dark.map(::luminance).average()
        assertTrue(lightAverage > darkAverage)
    }

    @Test
    fun `tiny requested counts are clamped`() {
        val palette = MonetColorExtractor.extract(pixelsOf(0xFF2F5D8A.toInt()), count = 1)

        assertEquals(2, palette.theme.size)
        assertEquals(2, palette.card.size)
    }

    private fun pixelsOf(vararg colors: Int): IntArray =
        IntArray(128) { index -> colors[index % colors.size] }

    private fun hueOf(color: Int): Float {
        val red = ((color shr 16) and 0xFF) / 255f
        val green = ((color shr 8) and 0xFF) / 255f
        val blue = (color and 0xFF) / 255f
        val maximum = maxOf(red, green, blue)
        val minimum = minOf(red, green, blue)
        val delta = maximum - minimum
        if (delta <= 0f) return 0f
        val hue = when (maximum) {
            red -> 60f * (((green - blue) / delta) % 6f)
            green -> 60f * (((blue - red) / delta) + 2f)
            else -> 60f * (((red - green) / delta) + 4f)
        }
        return ((hue % 360f) + 360f) % 360f
    }

    private fun hueDistance(first: Float, second: Float): Float {
        val difference = abs(first - second) % 360f
        return min(difference, 360f - difference)
    }

    private fun luminance(color: Int): Float {
        fun channel(value: Int): Float {
            val normalized = value / 255f
            return if (normalized <= 0.03928f) {
                normalized / 12.92f
            } else {
                ((normalized + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
            }
        }
        return 0.2126f * channel((color shr 16) and 0xFF) +
            0.7152f * channel((color shr 8) and 0xFF) +
            0.0722f * channel(color and 0xFF)
    }
}
