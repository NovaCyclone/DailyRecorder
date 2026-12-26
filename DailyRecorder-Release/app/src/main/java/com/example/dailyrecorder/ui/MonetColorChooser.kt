package com.example.dailyrecorder.ui

import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ScrollView
import androidx.core.graphics.ColorUtils
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.MonetPaletteStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

/**
 * Color chooser of the diary and long-note categories.
 *
 * It offers the same candidates as the accounting categories: every color of
 * 一键莫奈取色 (including the alternative light/dark roles), ordered by
 * contrast against the card so the labels stay readable, plus the free color
 * wheel. Without an extraction the built-in event palette is offered.
 */
object MonetColorChooser {

    private const val SWATCH_COLUMNS = 5
    private const val MAX_SWATCHES = 25
    private const val MIN_COLOR_CONTRAST = 1.6

    fun show(activity: Activity, initial: Int, titleRes: Int, onPicked: (Int) -> Unit) {
        val grid = GridLayout(activity).apply {
            columnCount = SWATCH_COLUMNS
            useDefaultMargins = false
            setPadding(dp(activity, 16), dp(activity, 8), dp(activity, 16), 0)
        }
        // A wheel of up to 25 swatches can exceed a short screen, so it scrolls.
        val scroll = ScrollView(activity).apply {
            addView(
                grid,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(titleRes)
            .setView(scroll)
            .setNeutralButton(R.string.note_category_color_picker) { _, _ ->
                ColorPickerDialog.show(activity, initial, titleRes) { color ->
                    onPicked(color)
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .create()

        candidates(activity).forEach { color ->
            grid.addView(
                swatch(activity, color, color == initial) { picked ->
                    onPicked(picked)
                    dialog.dismiss()
                }
            )
        }
        dialog.show()
    }

    /** Monet colors first; the built-in palette covers "no extraction yet". */
    fun candidates(context: Context): List<Int> {
        val monet = MonetPaletteStore.Role.values().flatMap { role ->
            MonetPaletteStore.colors(context, role, emptyList())
        }
        val source = monet.ifEmpty { AppearancePalette.eventColors(context) }
        val cardColor = AppearanceColors.cardColor(context)
        val scored = source
            .map { color -> color or 0xFF000000.toInt() }
            .distinct()
            .sortedByDescending { color -> ColorUtils.calculateContrast(color, cardColor) }
        val readable = scored.filter { color ->
            ColorUtils.calculateContrast(color, cardColor) >= MIN_COLOR_CONTRAST
        }
        return (readable.ifEmpty { scored }).take(MAX_SWATCHES)
    }

    private fun swatch(
        activity: Activity,
        color: Int,
        selected: Boolean,
        onPick: (Int) -> Unit
    ): FrameLayout {
        val size = dp(activity, 44)
        val cell = FrameLayout(activity).apply {
            layoutParams = GridLayout.LayoutParams().apply {
                width = size
                height = size
                setMargins(
                    dp(activity, 4),
                    dp(activity, 4),
                    dp(activity, 4),
                    dp(activity, 4)
                )
            }
            isClickable = true
            isFocusable = true
            contentDescription = ThemePalette.hex(color)
            setOnClickListener { onPick(color) }
        }
        val circle = View(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(activity, 36),
                dp(activity, 36),
                Gravity.CENTER
            )
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                setStroke(
                    dp(activity, if (selected) 3 else 1),
                    if (selected) {
                        AppearanceColors.themeColor(activity)
                    } else {
                        AppearanceCards.borderColor(activity)
                    }
                )
            }
        }
        cell.addView(circle)
        return cell
    }

    private fun dp(activity: Activity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).roundToInt()
}
