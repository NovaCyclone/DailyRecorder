package com.example.dailyrecorder.ui

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import androidx.core.content.ContextCompat
import com.example.dailyrecorder.R
import com.example.dailyrecorder.databinding.DialogColorPickerBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

/** Dialog wrapper around [ColorPickerView] with a live preview and hex value. */
object ColorPickerDialog {

    fun show(
        activity: Activity,
        initialColor: Int,
        titleRes: Int = R.string.color_picker_title,
        onPicked: (Int) -> Unit
    ) {
        val binding = DialogColorPickerBinding.inflate(activity.layoutInflater)
        MutedTextStyler.install(binding.root, activity)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(titleRes)
            .setView(binding.root)
            .setPositiveButton(R.string.dialog_confirm) { _, _ ->
                onPicked(binding.colorPickerView.color)
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .create()

        binding.colorPickerView.color = initialColor
        updatePreview(activity, binding, initialColor)
        binding.colorPickerView.onColorChanged = { color ->
            updatePreview(activity, binding, color)
        }

        dialog.setOnShowListener {
            val screen = BackgroundUi.screenSize(activity)
            dialog.window?.setLayout(
                (screen.x * 0.9f).roundToInt().coerceAtLeast(1),
                (screen.y * 0.8f).roundToInt().coerceAtLeast(1)
            )
        }
        dialog.show()
    }

    private fun updatePreview(
        activity: Activity,
        binding: DialogColorPickerBinding,
        color: Int
    ) {
        binding.colorPreview.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(
                (2 * activity.resources.displayMetrics.density).roundToInt(),
                ContextCompat.getColor(activity, R.color.card_stroke)
            )
        }
        binding.colorHex.text = ThemePalette.hex(color)
    }
}
