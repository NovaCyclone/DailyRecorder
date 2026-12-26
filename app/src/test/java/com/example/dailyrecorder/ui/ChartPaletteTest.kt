package com.example.dailyrecorder.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pie colors are sampled from the Monet palettes; these tests pin the
 * sampling rules: readable on the card, distinct wedges, and a built-in
 * fallback before 一键莫奈取色 has run.
 */
class ChartPaletteTest {

    private val lightCard = 0xFFC6ECF7.toInt()
    private val darkCard = 0xFF2C2A33.toInt()

    /** Shaped like a real extraction: vivid mid tones plus pale and deep variants. */
    private val monetPalette = listOf(
        0xFF5E9BAD.toInt(), 0xFF5E72AD.toInt(), 0xFF8B5EAD.toInt(), 0xFFAD5E5E.toInt(),
        0xFF517796.toInt(), 0xFF515396.toInt(), 0xFF895196.toInt(), 0xFF966151.toInt(),
        0xFFC6ECF7.toInt(), 0xFFC6D3F7.toInt(), 0xFFE2C6F7.toInt(), 0xFFF7C6C6.toInt(),
        0xFF38344A.toInt(), 0xFF343B4A.toInt(), 0xFF41425D.toInt(), 0xFF58415D.toInt()
    )

    @Test
    fun `without monet colors the built-in palette is used`() {
        val colors = ChartPalette.sliceColors(emptyList(), lightCard, 5)

        assertEquals(5, colors.size)
        assertEquals(0xFF5555BB.toInt(), colors.first())
        assertEquals(colors.size, colors.distinct().size)
    }

    @Test
    fun `sampled colors stay readable on the card`() {
        val colors = ChartPalette.sliceColors(monetPalette, lightCard, 6)

        assertEquals(6, colors.size)
        colors.forEach { color ->
            assertTrue(
                "contrast of $color on the light card",
                ChartPalette.contrastRatio(color, lightCard) >= 1.6
            )
            assertTrue("$color must come from the extraction", color in monetPalette)
        }
        // The pale pastel of the extraction cannot be read on a pale card.
        assertFalse(0xFFC6ECF7.toInt() in colors)
    }

    @Test
    fun `a dark card gets different colors than a light card`() {
        val light = ChartPalette.sliceColors(monetPalette, lightCard, 4)
        val dark = ChartPalette.sliceColors(monetPalette, darkCard, 4)

        assertNotEquals(light, dark)
        dark.forEach { color ->
            assertTrue(
                "contrast of $color on the dark card",
                ChartPalette.contrastRatio(color, darkCard) >= 1.6
            )
        }
    }

    @Test
    fun `the strongest contrast is preferred`() {
        val colors = ChartPalette.sliceColors(monetPalette, darkCard, 1)

        val expected = monetPalette
            .distinct()
            .maxByOrNull { color -> ChartPalette.contrastRatio(color, darkCard) }

        assertEquals(expected, colors.single())
    }

    @Test
    fun `wedges are distinct even when the extraction is repetitive`() {
        val singleHue = listOf(0xFF5E9BAD.toInt(), 0xFF5FA0B2.toInt(), 0xFF5F9EAF.toInt())

        val colors = ChartPalette.sliceColors(singleHue, lightCard, 3)

        assertEquals(3, colors.size)
        assertEquals(3, colors.distinct().size)
    }

    @Test
    fun `more wedges than colors repeats the pick instead of failing`() {
        val colors = ChartPalette.sliceColors(listOf(0xFF5E9BAD.toInt()), lightCard, 4)

        assertEquals(4, colors.size)
        assertEquals(listOf(0xFF5E9BAD.toInt()), colors.distinct())
    }

    @Test
    fun `contrast ratio follows the wcag scale`() {
        assertEquals(21.0, ChartPalette.contrastRatio(0xFFFFFFFF.toInt(), 0xFF000000.toInt()), 0.01)
        assertEquals(1.0, ChartPalette.contrastRatio(0xFF336699.toInt(), 0xFF336699.toInt()), 0.01)
    }
}
