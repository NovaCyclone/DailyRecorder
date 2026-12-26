package com.example.dailyrecorder.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.example.dailyrecorder.data.HomeEntry
import com.example.dailyrecorder.data.HomeRegion
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Connection editor below the grid: tap a numbered region on the left, then an
 * entry on the right to connect them. Each entry can only be used once.
 */
class HomeMappingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onMappingChanged: ((List<HomeRegion>) -> Unit)? = null

    private val regions = mutableListOf<HomeRegion>()
    private var entries: List<HomeEntry> = emptyList()
    private var selectedRegion = -1

    private val padding = dp(10f)
    private val rowHeight = dp(58f)
    private val nodeHeight = dp(40f)
    private val circleRadius = dp(17f)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    /** Reused by [onDraw] to avoid allocating a rect per row. */
    private val leftRect = RectF()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(14f)
    }
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = sp(14f)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    fun submit(
        newRegions: List<HomeRegion>,
        newEntries: List<HomeEntry>
    ) {
        regions.clear()
        regions.addAll(newRegions)
        entries = newEntries.toList()
        if (selectedRegion !in regions.indices) selectedRegion = -1
        requestLayout()
        invalidate()
    }

    private val targetCount: Int
        get() = entries.size

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val rows = max(regions.size, targetCount).coerceAtLeast(1)
        val height = (padding * 2 + rowHeight * rows).roundToInt()
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val theme = AppearanceColors.themeColor(context)
        val card = AppearanceCards.cardColor(context)
        val border = AppearanceCards.borderColor(context)
        val content = AppearanceCards.contentColor(context)
        val contrast = ThemePalette.contrastOn(theme)

        val leftCenterX = padding + circleRadius

        regions.forEachIndexed { index, region ->
            val centerY = rowCenterY(index)
            leftRect.set(
                leftCenterX - circleRadius,
                centerY - circleRadius,
                leftCenterX + circleRadius,
                centerY + circleRadius
            )

            fillPaint.style = Paint.Style.FILL
            fillPaint.color = if (index == selectedRegion) {
                AppearanceCards.subtitleColor(context)
            } else {
                theme
            }
            canvas.drawOval(leftRect, fillPaint)

            numberPaint.color = if (index == selectedRegion) {
                ThemePalette.contrastOn(AppearanceCards.subtitleColor(context))
            } else {
                contrast
            }
            val numberY = centerY - (numberPaint.ascent() + numberPaint.descent()) / 2f
            canvas.drawText((index + 1).toString(), leftCenterX, numberY, numberPaint)

            val targetIndex = region.entry?.let { entry -> entries.indexOf(entry) } ?: -1
            if (targetIndex >= 0) {
                val rightRect = rightRect(targetIndex)
                linePaint.style = Paint.Style.STROKE
                linePaint.strokeWidth = dp(2f)
                linePaint.color = theme
                canvas.drawLine(
                    leftRect.right,
                    centerY,
                    rightRect.left,
                    rightRect.centerY(),
                    linePaint
                )
                fillPaint.style = Paint.Style.FILL
                fillPaint.color = theme
                canvas.drawCircle(rightRect.left, rightRect.centerY(), dp(3f), fillPaint)
            }
        }

        entries.forEachIndexed { index, entry ->
            val rect = rightRect(index)
            val connectedRegion = regions.firstOrNull { region ->
                region.entry == entry
            }
            fillPaint.style = Paint.Style.FILL
            fillPaint.color = card
            canvas.drawRoundRect(rect, dp(10f), dp(10f), fillPaint)

            linePaint.style = Paint.Style.STROKE
            linePaint.strokeWidth = dp(1.5f)
            linePaint.color = if (connectedRegion != null) theme else border
            canvas.drawRoundRect(rect, dp(10f), dp(10f), linePaint)

            val label = context.getString(entry.titleRes)
            textPaint.color = content
            textPaint.textSize = sp(14f)
            val textY = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(label, rect.left + dp(14f), textY, textPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return false
        performClick()
        val leftIndex = regions.indices.firstOrNull { index ->
            leftCircleRect(index).contains(event.x, event.y)
        }
        if (leftIndex != null) {
            selectedRegion = leftIndex
            invalidate()
            return true
        }

        val rightIndex = (0 until targetCount).firstOrNull { index ->
            rightRect(index).contains(event.x, event.y)
        } ?: return true

        val regionIndex = selectedRegion
        if (regionIndex !in regions.indices) return true
        val entry = entries.getOrNull(rightIndex) ?: return true
        val updated = regions.mapIndexed { index, region ->
            when {
                index == regionIndex -> region.copy(entry = entry)

                region.entry == entry -> region.copy(entry = null)

                else -> region
            }
        }
        regions.clear()
        regions.addAll(updated)
        selectedRegion = -1
        onMappingChanged?.invoke(regions.toList())
        invalidate()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun leftCircleRect(index: Int): RectF {
        val centerX = padding + circleRadius
        val centerY = rowCenterY(index)
        return RectF(
            centerX - circleRadius,
            centerY - circleRadius,
            centerX + circleRadius,
            centerY + circleRadius
        )
    }

    private fun rightRect(index: Int): RectF {
        val top = rowTop(index) + (rowHeight - nodeHeight) / 2f
        return RectF(
            padding + circleRadius * 3.4f,
            top,
            width - padding,
            top + nodeHeight
        )
    }

    private fun rowTop(index: Int): Float = padding + index * rowHeight

    private fun rowCenterY(index: Int): Float = rowTop(index) + rowHeight / 2f

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun sp(value: Float): Float = value * resources.displayMetrics.scaledDensity
}
