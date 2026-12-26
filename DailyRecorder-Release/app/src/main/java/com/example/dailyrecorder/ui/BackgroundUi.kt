package com.example.dailyrecorder.ui

import android.app.Activity
import android.content.Context
import android.graphics.Point
import android.os.Build
import android.util.DisplayMetrics
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import androidx.core.view.isVisible
import com.example.dailyrecorder.data.BackgroundStore

/** Applies the saved background picture to the home and calendar screens. */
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
