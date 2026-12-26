package com.example.dailyrecorder.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.example.dailyrecorder.R
import kotlin.math.abs

/** Small self-contained line chart for the mood history screen. */
class MoodChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    data class Point(
        val x: Float,
        val value: Float,
        val color: Int
    )

    private var points: List<Point> = emptyList()
    private var xLabels: List<Pair<Float, String>> = emptyList()
    private var xCount: Int = 30

    private val density = resources.displayMetrics.density

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.card_stroke)
        strokeWidth = dp(0.8f)
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.brand_secondary)
        strokeWidth = dp(2f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val pointStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.card_stroke)
        strokeWidth = dp(1f)
        style = Paint.Style.STROKE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MutedTextStyler.mutedColor(context)
        textSize = dp(9f)
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MutedTextStyler.mutedColor(context)
        textSize = dp(13f)
        textAlign = Paint.Align.CENTER
    }

    fun setData(
        points: List<Point>,
        xLabels: List<Pair<Float, String>>,
        xCount: Int
    ) {
        this.points = points
        this.xLabels = xLabels
        this.xCount = xCount.coerceAtLeast(2)
        contentDescription = context.resources.getQuantityString(
            R.plurals.mood_chart_summary,
            points.size,
            points.size
        )
        invalidate()
    }

    /** Keep chart chrome readable over the tinted preview-color card. */
    fun setContentColors(
        textColor: Int,
        gridColor: Int,
        lineColor: Int,
        pointStrokeColor: Int
    ) {
        textPaint.color = textColor
        emptyPaint.color = textColor
        gridPaint.color = gridColor
        linePaint.color = lineColor
        pointStrokePaint.color = pointStrokeColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val left = dp(28f)
        val right = width - dp(14f)
        val top = dp(12f)
        val bottom = height - dp(26f)
        if (right <= left || bottom <= top) return

        drawGrid(canvas, left, top, right, bottom)
        drawXLabels(canvas, left, right, bottom)

        if (points.isEmpty()) {
            canvas.drawText(
                context.getString(R.string.mood_chart_empty),
                (left + right) / 2f,
                (top + bottom) / 2f,
                emptyPaint
            )
            return
        }

        drawLine(canvas, left, top, right, bottom)
        drawPoints(canvas, left, top, right, bottom)
    }

    private fun drawGrid(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        textPaint.textAlign = Paint.Align.RIGHT
        for (value in 1..7) {
            val y = bottom - (value - 1) / 6f * (bottom - top)
            canvas.drawLine(left, y, right, y, gridPaint)
            canvas.drawText(
                value.toString(),
                left - dp(6f),
                y + dp(3f),
                textPaint
            )
        }

        xLabels.forEach { (index, _) ->
            val x = left + (index / (xCount - 1).toFloat()) * (right - left)
            canvas.drawLine(x, top, x, bottom, gridPaint)
        }
    }

    private fun drawXLabels(canvas: Canvas, left: Float, right: Float, bottom: Float) {
        textPaint.textAlign = Paint.Align.CENTER
        xLabels.forEach { (index, label) ->
            val x = left + (index / (xCount - 1).toFloat()) * (right - left)
            canvas.drawText(label, x, bottom + dp(16f), textPaint)
        }
    }

    private fun drawLine(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        for (index in 1 until points.size) {
            val previous = points[index - 1]
            val current = points[index]
            if (abs(current.x - previous.x) > 1.01f) continue
            canvas.drawLine(
                positionX(previous.x, left, right),
                positionY(previous.value, top, bottom),
                positionX(current.x, left, right),
                positionY(current.value, top, bottom),
                linePaint
            )
        }
    }

    private fun drawPoints(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        val radius = dp(4f)
        points.forEach { point ->
            val x = positionX(point.x, left, right)
            val y = positionY(point.value, top, bottom)
            pointPaint.color = point.color
            canvas.drawCircle(x, y, radius, pointPaint)
            canvas.drawCircle(x, y, radius, pointStrokePaint)
        }
    }

    private fun positionX(index: Float, left: Float, right: Float): Float =
        left + (index / (xCount - 1).toFloat()) * (right - left)

    private fun positionY(value: Float, top: Float, bottom: Float): Float {
        val clamped = value.coerceIn(1f, 7f)
        return bottom - (clamped - 1f) / 6f * (bottom - top)
    }

    private fun dp(value: Float): Float = value * density
}
