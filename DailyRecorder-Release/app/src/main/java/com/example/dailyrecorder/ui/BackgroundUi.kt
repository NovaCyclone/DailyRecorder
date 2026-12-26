package com.example.dailyrecorder.ui

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Point
import android.os.Build
import android.util.DisplayMetrics
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.BackgroundStore
import com.example.dailyrecorder.data.EditorBackgroundStore

/** Applies the saved background picture to the app screens. */
object BackgroundUi {

    fun apply(activity: Activity, imageView: ImageView, scrim: View): Boolean {
        val screen = screenSize(activity)
        val bitmap = runCatching {
            BackgroundStore.from(activity).loadBitmap(screen.x, screen.y)
        }.getOrNull()

        if (bitmap != null) {
            imageView.setImageBitmap(bitmap)
            imageView.isVisible = true
            scrim.isVisible = true
            return true
        }

        imageView.setImageDrawable(null)
        imageView.isVisible = false
        scrim.isVisible = false
        return false
    }

    /**
     * Applies the background to a page that uses the tutorial-style scrim. With
     * "背景图应用至编辑页" on it shows the picture behind that scrim; with the
     * setting off the picture is dropped and the scrim becomes an opaque white
     * (light mode) or black (dark mode) surface.
     */
    fun applyEditorBackground(activity: Activity, imageView: ImageView, scrim: View): Boolean {
        if (!EditorBackgroundStore.isEnabled(activity)) {
            imageView.setImageDrawable(null)
            imageView.isVisible = false
            scrim.isVisible = true
            scrim.setBackgroundColor(
                if (AppearanceColors.isNightMode(activity)) Color.BLACK else Color.WHITE
            )
            return false
        }

        scrim.setBackgroundColor(
            ContextCompat.getColor(activity, R.color.diary_background_scrim)
        )
        return apply(activity, imageView, scrim)
    }

    /** Real screen size, including the system bars, used for the crop ratio. */
    fun screenSize(context: Context): Point {
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            Point(bounds.width(), bounds.height())
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            Point(metrics.widthPixels, metrics.heightPixels)
        }
    }
}
