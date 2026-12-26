package com.example.dailyrecorder.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.os.Build
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.CheckedTextView
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.get
import androidx.core.view.size
import androidx.core.widget.ImageViewCompat

/**
 * Applies the selected theme color to an app bar. The title, menu actions and
 * navigation icon switch between black and white based on the color luminance.
 */
object ThemeUi {

    fun apply(
        activity: Activity,
        appBar: View,
        toolbar: Toolbar,
        vararg iconViews: ImageView
    ): Int {
        val color = AppearanceColors.themeColor(activity)
        val contrast = ThemePalette.contrastOn(color)

        appBar.setBackgroundColor(color)
        toolbar.setTitleTextColor(contrast)
        toolbar.setSubtitleTextColor(contrast)
        toolbar.navigationIcon?.let { DrawableCompat.setTint(it, contrast) }
        toolbar.overflowIcon?.let { DrawableCompat.setTint(it, contrast) }
        iconViews.forEach { imageView ->
            imageView.imageTintList = ColorStateList.valueOf(contrast)
        }
        styleMenu(activity, toolbar)

        WindowInsetsControllerCompat(activity.window, activity.window.decorView)
            .isAppearanceLightStatusBars = ThemePalette.isLight(color)
        return contrast
    }

    /**
     * Applies the theme color to a custom app bar (for example the
     * 不保存 / 保存 bar of the event editor). Text labels use the contrast
     * color, and image buttons are tinted the same way.
     */
    fun applyTextAppBar(activity: Activity, appBar: View, vararg views: View) {
        val color = AppearanceColors.themeColor(activity)
        val contrast = ThemePalette.contrastOn(color)

        appBar.setBackgroundColor(color)
        views.forEach { view ->
            when (view) {
                is TextView -> view.setTextColor(contrast)
                is ImageView -> ImageViewCompat.setImageTintList(
                    view,
                    ColorStateList.valueOf(contrast)
                )
            }
        }

        WindowInsetsControllerCompat(activity.window, activity.window.decorView)
            .isAppearanceLightStatusBars = ThemePalette.isLight(color)
    }

    /** Re-colors menu titles after code changes a title (for example 查看/编辑). */
    fun styleMenu(activity: Activity, toolbar: Toolbar) {
        val contrast = ThemePalette.contrastOn(AppearanceColors.themeColor(activity))
        for (index in 0 until toolbar.menu.size) {
            val item = toolbar.menu[index]
            item.title?.let { title ->
                item.title = colored(title, contrast)
            }
            item.icon?.let { icon ->
                DrawableCompat.setTint(icon, contrast)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    item.iconTintList = ColorStateList.valueOf(contrast)
                }
            }
        }
    }

    /**
     * Tints the radio indicator of a single-choice dialog with the selected
     * theme color instead of the static `colorSecondary` accent.
     */
    fun styleSingleChoiceCheckMarks(dialog: AlertDialog, activity: Activity) {
        val listView = dialog.listView ?: return
        val tint = ColorStateList.valueOf(AppearanceColors.themeColor(activity))
        for (index in 0 until listView.childCount) {
            val child = listView.getChildAt(index)
            if (child is CheckedTextView) {
                child.checkMarkTintList = tint
            }
        }
    }

    private fun colored(text: CharSequence, color: Int): CharSequence {
        return SpannableString(text.toString()).apply {
            setSpan(
                ForegroundColorSpan(color),
                0,
                length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }
}
