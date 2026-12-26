package com.example.dailyrecorder.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import com.example.dailyrecorder.data.WidgetColorStore
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draws the rounded card every schedule widget sits on.
 *
 * The bitmap is sized from the launcher's reported widget bounds so the corners
 * keep their radius. When [maxPx] forces a smaller bitmap the drawing is scaled
 * uniformly, and [content] still receives the full-size dp coordinates so it can
 * lay itself out as if the bitmap were not scaled.
 */
internal object WidgetCardBitmap {

    /** Kept well below the Binder limit for the plain card. */
    const val DEFAULT_MAX_PX = 400f

    fun create(
        context: Context,
        widthDp: Int,
        heightDp: Int,
        cardColor: Int,
        contentColor: Int,
        maxPx: Float = DEFAULT_MAX_PX,
        content: ((Canvas, Float, Float, Float) -> Unit)? = null
    ): Bitmap {
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        val rawWidth = (widthDp * density).coerceAtLeast(1f)
        val rawHeight = (heightDp * density).coerceAtLeast(1f)
        val scale = min(1f, maxPx / maxOf(rawWidth, rawHeight))
        val width = (rawWidth * scale).roundToInt().coerceAtLeast(1)
        val height = (rawHeight * scale).roundToInt().coerceAtLeast(1)
        val radius = min(18f * density * scale, min(width, height) / 2f)
        val strokeWidth = (1f * density * scale).coerceAtLeast(1f)

        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.density = metrics.densityDpi
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val bounds = RectF(
            strokeWidth / 2f,
            strokeWidth / 2f,
            width - strokeWidth / 2f,
            height - strokeWidth / 2f
        )

        // The fill follows 设置 → 小组件设置 → 透明度; the content stays solid.
        paint.color = WidgetColorStore.displayColor(context, cardColor)
        canvas.drawRoundRect(bounds, radius, radius, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = strokeWidth
        paint.color = ColorUtils.setAlphaComponent(contentColor, 0x1F)
        canvas.drawRoundRect(bounds, radius, radius, paint)

        if (content != null) {
            canvas.save()
            canvas.scale(scale, scale)
            content(canvas, density, rawWidth, rawHeight)
            canvas.restore()
        }
        return bitmap
    }
}
