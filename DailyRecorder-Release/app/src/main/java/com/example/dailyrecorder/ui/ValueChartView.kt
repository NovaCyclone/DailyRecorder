package com.example.dailyrecorder.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.example.dailyrecorder.R
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Chart for non-negative values (word counts, expenses, ...). The default is a
 * line chart; [setBarMode] switches to one bar per x slot, used for category
 * breakdowns. The y-axis scales to the data and uses compact "nice" grid steps.
 */
class ValueChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    data class Point(
        val x: Float,
        val value: Float
    )

    private var points: List<Point> = emptyList()
    private var xLabels: List<Pair<Float, String>> = emptyList()
    private var xCount: Int = 12
    private var axisMax: Float = 1f
    private var axisStep: Float = 1f
    private var axisSteps: Int = 1
    private var emptyText: String = context.getString(R.string.chart_no_data)
    private var integerAxis = false
    private var barMode = false
    private var valueFormatter: (Float) -> String = { value -> formatValue(value) }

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
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.brand_secondary)
        style = Paint.Style.FILL
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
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
        this.xCount = if (barMode) {
            points.size.coerceAtLeast(1)
        } else {
            xCount.coerceAtLeast(2)
        }
        configureAxis(points.maxOfOrNull { point -> point.value } ?: 0f)
        invalidate()
    }

    /** Switches between the line chart and one bar per x slot. */
    fun setBarMode(enabled: Boolean) {
        barMode = enabled
        xCount = if (enabled) {
            points.size.coerceAtLeast(1)
        } else {
            xCount.coerceAtLeast(2)
        }
        configureAxis(points.maxOfOrNull { point -> point.value } ?: 0f)
        invalidate()
    }

    fun setIntegerAxis(enabled: Boolean) {
        integerAxis = enabled
        configureAxis(points.maxOfOrNull { point -> point.value } ?: 0f)
        invalidate()
    }

    fun setEmptyText(text: String) {
        emptyText = text
        invalidate()
    }

    fun setValueFormatter(formatter: (Float) -> String) {
        valueFormatter = formatter
        invalidate()
    }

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
        pointPaint.color = lineColor
        pointStrokePaint.color = pointStrokeColor
        barPaint.color = lineColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val left = dp(36f)
        val right = width - dp(14f)
        val top = if (barMode) dp(24f) else dp(12f)
        val bottom = height - dp(26f)
        if (right <= left || bottom <= top) return

        drawGrid(canvas, left, top, right, bottom)
        drawXLabels(canvas, left, right, bottom)

        if (points.isEmpty()) {
            canvas.drawText(
                emptyText,
                (left + right) / 2f,
                (top + bottom) / 2f,
                emptyPaint
            )
            return
        }

        if (barMode) {
            drawBars(canvas, left, top, right, bottom)
        } else {
            drawLine(canvas, left, top, right, bottom)
            drawPoints(canvas, left, top, right, bottom)
        }
    }

    private fun drawGrid(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        textPaint.textAlign = Paint.Align.RIGHT
        for (index in 0..axisSteps) {
            val value = axisStep * index
            val y = bottom - (value / axisMax) * (bottom - top)
            canvas.drawLine(left, y, right, y, gridPaint)
            canvas.drawText(
                valueFormatter(value),
                left - dp(6f),
                y + dp(3f),
                textPaint
            )
        }

        if (!barMode) {
            xLabels.forEach { (index, _) ->
                val x = positionX(index, left, right)
                canvas.drawLine(x, top, x, bottom, gridPaint)
            }
        }
    }

    private fun drawXLabels(canvas: Canvas, left: Float, right: Float, bottom: Float) {
        textPaint.textAlign = Paint.Align.CENTER
        val slot = if (xCount > 0) (right - left) / xCount else right - left
        xLabels.forEach { (index, label) ->
            val x = if (barMode) {
                positionBarX(index, left, right)
            } else {
                positionX(index, left, right)
            }
            val text = if (barMode) {
                TextUtils.ellipsize(
                    label,
                    textPaint,
                    (slot - dp(4f)).coerceAtLeast(dp(1f)),
                    TextUtils.TruncateAt.END
                ).toString()
            } else {
                label
            }
            canvas.drawText(text, x, bottom + dp(16f), textPaint)
        }
    }

    private fun drawBars(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        val slot = (right - left) / xCount.toFloat()
        val barWidth = (slot * 0.55f).coerceAtLeast(dp(3f))
        points.forEach { point ->
            val center = positionBarX(point.x, left, right)
            val y = positionY(point.value, top, bottom)
            if (point.value > 0f) {
                canvas.drawRoundRect(
                    center - barWidth / 2f,
                    y,
                    center + barWidth / 2f,
                    bottom,
                    dp(3f),
                    dp(3f),
                    barPaint
                )
            }
            if (point.value > 0f && slot >= dp(30f)) {
                textPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(
                    valueFormatter(point.value),
                    center,
                    y - dp(6f),
                    textPaint
                )
            }
        }
    }

    private fun drawLine(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        for (index in 1 until points.size) {
            val previous = points[index - 1]
            val current = points[index]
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
            pointPaint.color = linePaint.color
            canvas.drawCircle(x, y, radius, pointPaint)
            canvas.drawCircle(x, y, radius, pointStrokePaint)
        }
    }

    private fun positionX(index: Float, left: Float, right: Float): Float =
        left + (index / (xCount - 1).toFloat()) * (right - left)

    private fun positionBarX(index: Float, left: Float, right: Float): Float =
        left + ((index + 0.5f) / xCount.toFloat()) * (right - left)

    private fun positionY(value: Float, top: Float, bottom: Float): Float {
        val clamped = value.coerceIn(0f, axisMax)
        return bottom - (clamped / axisMax) * (bottom - top)
    }

    private fun configureAxis(maxValue: Float) {
        if (maxValue <= 0f) {
            axisStep = 1f
            axisSteps = 1
            axisMax = 1f
            return
        }
        if (integerAxis) {
            val maximum = ceil(maxValue).toInt().coerceAtLeast(1)
            val step = ceil(maximum / 4.0).toInt().coerceAtLeast(1)
            axisStep = step.toFloat()
            axisSteps = ceil(maximum / step.toDouble()).toInt().coerceAtLeast(1)
            axisMax = step * axisSteps.toFloat()
            return
        }
        val step = niceStep(maxValue / 4f)
        val steps = ceil(maxValue / step).toInt().coerceAtLeast(1)
        axisStep = step
        axisSteps = steps
        axisMax = step * steps
    }

    private fun niceStep(raw: Float): Float {
        if (raw <= 0f) return 1f
        val magnitude = 10f.pow(floor(log10(raw.toDouble())).toFloat())
        val normalized = raw / magnitude
        val nice = when {
            normalized <= 1f -> 1f
            normalized <= 2f -> 2f
            normalized <= 5f -> 5f
            else -> 10f
        }
        return nice * magnitude
    }

    private fun formatValue(value: Float): String {
        if (abs(value - value.roundToInt()) < 0.005f) {
            return value.roundToInt().toString()
        }
        return String.format(Locale.US, "%.1f", value)
    }

    private fun dp(value: Float): Float = value * density
}
