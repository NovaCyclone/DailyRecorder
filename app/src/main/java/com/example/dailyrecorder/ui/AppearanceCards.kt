package com.example.dailyrecorder.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.example.dailyrecorder.data.BorderColorStore
import com.example.dailyrecorder.data.CardStyleStore
import com.google.android.material.card.MaterialCardView
import kotlin.math.roundToInt

/**
 * Shared card styling for the five customizable card surfaces: diary cards,
 * home cards, footprint list cards, schedule event cards and settings cards.
 */
object AppearanceCards {

    /** 0xB3 keeps 70% of the color, i.e. the cards are 30% transparent. */
    const val TRANSPARENT_ALPHA = 0xB3

    /** Background of every customizable card, honoring the opacity setting. */
    fun cardColor(context: Context): Int {
        val base = AppearanceColors.cardColor(context)
        return if (CardStyleStore.isTransparent(context)) {
            ColorUtils.setAlphaComponent(base, TRANSPARENT_ALPHA)
        } else {
            base or 0xFF000000.toInt()
        }
    }

    /** Main text color that stays readable on [cardColor]. */
    fun contentColor(context: Context): Int =
        ThemePalette.contrastOn(AppearanceColors.cardColor(context))

    /** Muted content color (word counts, coordinates, event times). */
    fun mutedContentColor(context: Context): Int = AppearanceColors.mutedColor(context)

    fun borderColor(context: Context): Int = BorderColorStore.color(context)

    fun subtitleColor(context: Context): Int = AppearanceColors.subtitleColor(context)

    /** Applies an alpha unless the user selected fully opaque cards. */
    fun alphaOrOpaque(context: Context, color: Int, alpha: Int): Int =
        if (CardStyleStore.isOpaque(context)) {
            color or 0xFF000000.toInt()
        } else {
            ColorUtils.setAlphaComponent(color, alpha)
        }

    /**
     * Alpha of the chart ink (lines, dots, slices, legend text). Charts follow
     * the card transparency setting: 30% transparent unless "卡片不透明" is on.
     */
    fun chartAlpha(context: Context): Int =
        if (CardStyleStore.isOpaque(context)) 0xFF else TRANSPARENT_ALPHA

    /**
     * [color] for chart drawing, with [alpha] scaled by [chartAlpha]; the default
     * makes the whole chart as transparent as the card behind it, while hairlines
     * keep their own weaker alpha.
     */
    fun chartColor(context: Context, color: Int, alpha: Int = 0xFF): Int =
        ColorUtils.setAlphaComponent(color, (alpha * chartAlpha(context)) / 0xFF)

    /** White chip used behind the diary / check-in time label. */
    fun timeChipDrawable(
        context: Context,
        strokeWidthDp: Float,
        strokeColor: Int
    ): GradientDrawable {
        val fill = if (CardStyleStore.isOpaque(context)) {
            Color.WHITE
        } else {
            ColorUtils.setAlphaComponent(Color.WHITE, TRANSPARENT_ALPHA)
        }
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 20f * density(context)
            setColor(fill)
            setStroke(
                (strokeWidthDp * density(context)).roundToInt().coerceAtLeast(1),
                strokeColor
            )
        }
    }

    fun styleCard(cardView: MaterialCardView, context: Context) {
        cardView.setCardBackgroundColor(ColorStateList.valueOf(cardColor(context)))
        cardView.setStrokeColor(borderColor(context))
    }

    /** Rounded button / label: card-color fill with the selected border color. */
    fun roundedButton(
        context: Context,
        radiusDp: Float,
        strokeWidthDp: Float = 1f
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusDp * density(context)
        setColor(cardColor(context))
        setStroke(
            (strokeWidthDp * density(context)).roundToInt().coerceAtLeast(1),
            borderColor(context)
        )
    }

    /** Circular calendar date chip: configurable fill and border color. */
    fun calendarCircle(
        context: Context,
        strokeWidthDp: Float = 1f,
        fillColor: Int = cardColor(context),
        strokeColor: Int = borderColor(context)
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fillColor)
        setStroke(
            (strokeWidthDp * density(context)).roundToInt().coerceAtLeast(1),
            strokeColor
        )
    }

    /** Same as [roundedButton] but with a touch ripple for clickable controls. */
    fun roundedRippleButton(context: Context, radiusDp: Float): RippleDrawable {
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density(context)
            setColor(Color.WHITE)
        }
        return RippleDrawable(
            ColorStateList.valueOf(
                ColorUtils.setAlphaComponent(contentColor(context), 0x33)
            ),
            roundedButton(context, radiusDp),
            mask
        )
    }

    private fun density(context: Context): Float =
        context.resources.displayMetrics.density

    fun styleDate(textView: TextView, context: Context) {
        textView.setTextColor(subtitleColor(context))
    }

    fun styleSubtitle(textView: TextView, context: Context) {
        textView.setTextColor(subtitleColor(context))
    }

    /** Identifies the current card styling so lists know when to rebind. */
    fun signature(context: Context): String = buildString {
        append(AppearanceColors.cardColor(context))
        append(':')
        append(borderColor(context))
        append(':')
        append(subtitleColor(context))
        append(':')
        append(AppearanceColors.mutedColor(context))
        append(':')
        append(CardStyleStore.isOpaque(context))
    }
}
