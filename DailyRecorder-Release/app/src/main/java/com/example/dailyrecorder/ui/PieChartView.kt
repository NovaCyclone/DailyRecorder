package com.example.dailyrecorder.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.View
import com.example.dailyrecorder.R
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pie chart with a right-hand legend, used for the "spending by type" card on
 * the accounting chart screen.
 *
 * Each legend row shows the slice color, the category, the amount and its share
 * of the total, which keeps the chart readable without tapping a slice.
 */
class PieChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    data class Slice(
        val label: String,
        val value: Float,
        val color: Int
    )

    private var slices: List<Slice> = emptyList()
    private var total: Float = 0f
    private var emptyText: String = context.getString(R.string.chart_no_data)
    private var valueFormatter: (Float) -> String = { value -> formatValue(value) }

    private val density = resources.displayMetrics.density

    /** Reused by [onDraw] so drawing the chart does not allocate a rect. */
    private val pieBounds = RectF()

    private val slicePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val swatchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MutedTextStyler.mutedColor(context)
        textSize = dp(11f)
        textAlign = Paint.Align.LEFT
    }
    private val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MutedTextStyler.mutedColor(context)
        textSize = dp(10f)
        textAlign = Paint.Align.RIGHT
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MutedTextStyler.mutedColor(context)
        textSize = dp(13f)
        textAlign = Paint.Align.CENTER
    }

    /** Shows [slices] clockwise starting at twelve o'clock; zero values are dropped. */
    fun setData(slices: List<Slice>) {
        this.slices = slices.filter { slice -> slice.value > 0f }
        total = this.slices.sumOf { slice -> slice.value.toDouble() }.toFloat()
        contentDescription = if (this.slices.isEmpty()) {
            null
        } else {
            context.getString(
                R.string.accounting_pie_content_description,
                this.slices.joinToString(context.getString(R.string.list_separator)) { slice ->
                    context.getString(
                        R.string.accounting_pie_entry_description,
                        slice.label,
                        percentLabel(slice.value)
                    )
                }
            )
        }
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

    /** Legend text colors: [labelColor] for categories, [valueColor] for amounts. */
    fun setContentColors(labelColor: Int, valueColor: Int) {
        labelPaint.color = labelColor
        valuePaint.color = valueColor
        emptyPaint.color = labelColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val padding = dp(4f)
        if (slices.isEmpty()) {
            canvas.drawText(
                emptyText,
                width / 2f,
                height / 2f,
                emptyPaint
            )
            return
        }

        val diameter = min(height - padding * 2f, width * 0.44f)
            .coerceAtLeast(dp(32f))
        val pieLeft = padding
        val pieTop = (height - diameter) / 2f
        pieBounds.set(pieLeft, pieTop, pieLeft + diameter, pieTop + diameter)
        drawSlices(canvas, pieBounds)
        drawLegend(
            canvas = canvas,
            left = pieBounds.right + dp(14f),
            right = width - padding
        )
    }

    private fun drawSlices(canvas: Canvas, bounds: RectF) {
        var startAngle = -90f
        slices.forEach { slice ->
            val sweep = if (total > 0f) slice.value / total * 360f else 0f
            // A hairline gap keeps neighbouring slices apart without a stroke.
            val gap = min(1f, sweep * 0.15f)
            slicePaint.color = slice.color
            canvas.drawArc(bounds, startAngle + gap / 2f, sweep - gap, true, slicePaint)
            startAngle += sweep
        }
    }

    private fun drawLegend(canvas: Canvas, left: Float, right: Float) {
        val available = right - left
        if (available <= dp(24f)) return

        val rowHeight = min(dp(21f), height.toFloat() / slices.size).coerceAtLeast(dp(13f))
        val blockHeight = rowHeight * slices.size
        val startY = (height - blockHeight) / 2f
        val swatchSize = dp(8f)
        val labelX = left + swatchSize + dp(7f)
        val labelRight = right - dp(52f)

        slices.forEachIndexed { index, slice ->
            val centerY = startY + index * rowHeight + rowHeight / 2f
            val baseline = centerY - (labelPaint.fontMetrics.ascent + labelPaint.fontMetrics.descent) / 2f

            swatchPaint.color = slice.color
            canvas.drawRoundRect(
                left,
                centerY - swatchSize / 2f,
                left + swatchSize,
                centerY + swatchSize / 2f,
                dp(2f),
                dp(2f),
                swatchPaint
            )

            val valueText = String.format(
                Locale.US,
                "%s (%s)",
                valueFormatter(slice.value),
                percentLabel(slice.value)
            )
            val labelWidth = (labelRight - labelX).coerceAtLeast(dp(16f))
            val label = TextUtils.ellipsize(
                slice.label,
                labelPaint,
                labelWidth,
                TextUtils.TruncateAt.END
            ).toString()
            canvas.drawText(label, labelX, baseline, labelPaint)
            canvas.drawText(valueText, right, baseline, valuePaint)
        }
    }

    private fun percentLabel(value: Float): String {
        if (total <= 0f) return "0%"
        val percent = value / total * 100f
        return when {
            percent >= 99.5f -> "100%"
            percent < 0.5f -> "<1%"
            else -> "${percent.roundToInt()}%"
        }
    }

    private fun formatValue(value: Float): String {
        val rounded = value.roundToInt()
        return if (kotlin.math.abs(value - rounded) < 0.005f) {
            rounded.toString()
        } else {
            String.format(Locale.US, "%.2f", value)
        }
    }

    private fun dp(value: Float): Float = value * density
}
