package com.example.dailyrecorder.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.dailyrecorder.R

/**
 * Re-colors the secondary gray text with the "备选深色" selected in 外观设置.
 *
 * Views are tagged when they are first recognized as muted so later color
 * changes (for example returning from the appearance screen) can update them
 * without touching text that has its own explicit color.
 */
object MutedTextStyler {

    fun mutedColor(context: Context): Int = AppearanceColors.mutedColor(context)

    /** Colors the default-secondary text of a freshly inflated layout. */
    fun install(root: View, context: Context) {
        val original = ContextCompat.getColor(context, R.color.text_secondary)
        val target = mutedColor(context)
        visit(root) { view ->
            if (view is TextView) {
                if (view.currentTextColor == original) {
                    view.setTag(R.id.tag_muted_text, target)
                    view.setTextColor(target)
                }
                if (view.hint != null && view.hintTextColors.defaultColor == original) {
                    view.setTag(R.id.tag_muted_hint, target)
                    view.setHintTextColor(target)
                }
            }
        }
    }

    /** Applies a new alternative dark color to all previously muted views. */
    fun refresh(root: View, context: Context) {
        val target = mutedColor(context)
        visit(root) { view ->
            if (view is TextView) {
                if (view.getTag(R.id.tag_muted_text) != null) {
                    if (view.currentTextColor != target) {
                        view.setTextColor(target)
                    }
                    view.setTag(R.id.tag_muted_text, target)
                }
                if (view.getTag(R.id.tag_muted_hint) != null) {
                    if (view.hintTextColors.defaultColor != target) {
                        view.setHintTextColor(target)
                    }
                    view.setTag(R.id.tag_muted_hint, target)
                }
            }
        }
    }

    /** Marks a programmatically created TextView as muted secondary text. */
    fun applyMuted(textView: TextView, context: Context) {
        val target = mutedColor(context)
        textView.setTag(R.id.tag_muted_text, target)
        textView.setTextColor(target)
    }

    /** Marks a programmatically configured input hint as muted secondary text. */
    fun applyMutedHint(textView: TextView, context: Context) {
        val target = mutedColor(context)
        textView.setTag(R.id.tag_muted_hint, target)
        textView.setHintTextColor(target)
    }

    private fun visit(view: View, action: (View) -> Unit) {
        action(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                visit(view.getChildAt(index), action)
            }
        }
    }
}
