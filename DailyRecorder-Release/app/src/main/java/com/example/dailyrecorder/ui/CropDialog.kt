package com.example.dailyrecorder.ui

import android.app.Activity
import android.graphics.Bitmap
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.example.dailyrecorder.R
import com.example.dailyrecorder.databinding.DialogCropImageBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

/** Dialog that lets the user position and resize a crop box over a picture. */
object CropDialog {

    fun show(
        activity: Activity,
        source: Bitmap,
        onCropped: (Bitmap) -> Unit
    ) {
        val screen = BackgroundUi.screenSize(activity)
        show(activity, source, screen.x, screen.y, R.string.crop_title, onCropped)
    }

    fun show(
        activity: Activity,
        source: Bitmap,
        targetWidth: Int,
        targetHeight: Int,
        titleRes: Int,
        onCropped: (Bitmap) -> Unit
    ) {
        val binding = DialogCropImageBinding.inflate(activity.layoutInflater)
        MutedTextStyler.install(binding.root, activity)
        val screen = BackgroundUi.screenSize(activity)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(titleRes)
            .setView(binding.root)
            .setPositiveButton(R.string.dialog_confirm, null)
            .setNegativeButton(R.string.dialog_cancel, null)
            .create()

        dialog.setOnShowListener {
            binding.cropView.setBitmap(source, targetWidth, targetHeight)

            val width = (screen.x * 0.94f).roundToInt().coerceAtLeast(1)
            val height = (screen.y * 0.84f).roundToInt().coerceAtLeast(1)
            dialog.window?.setLayout(width, height)

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                val cropped = binding.cropView.cropToTarget(targetWidth, targetHeight)
                if (cropped == null) {
                    Toast.makeText(activity, R.string.crop_failed, Toast.LENGTH_SHORT).show()
                } else {
                    dialog.dismiss()
                    onCropped(cropped)
                }
            }
        }

        dialog.setOnDismissListener {
            if (!source.isRecycled) {
                source.recycle()
            }
        }
        dialog.show()
    }
}
