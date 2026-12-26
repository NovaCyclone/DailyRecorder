package com.example.dailyrecorder.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.example.dailyrecorder.data.HomeLayoutStore
import com.example.dailyrecorder.data.HomeRegion
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draws the editable 3x6 grid. Dragging across empty cells creates a numbered
 * rectangle; tapping an existing rectangle removes it.
 */
class HomeGridEditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onRegionsChanged: ((List<HomeRegion>) -> Unit)? = null
    var onLimitReached: (() -> Unit)? = null

    var maxRegions: Int = HomeLayoutStore.COLUMNS
        set(value) {
            field = value.coerceAtLeast(0)
            invalidate()
        }

    var rows: Int = HomeLayoutStore.ROWS
        set(value) {
            field = value.coerceAtLeast(1)
            requestLayout()
            invalidate()
        }

    private val regions = mutableListOf<HomeRegion>()
    private val innerPadding = dp(4f)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    /** Reused by [onDraw] so dragging does not allocate a rect on every frame. */
    private val dragRect = RectF()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = sp(18f)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private var dragging = false
    private var startCol = 0
    private var startRow = 0
    private var currentCol = 0
    private var currentRow = 0

    fun submitRegions(newRegions: List<HomeRegion>) {
        regions.clear()
        regions.addAll(newRegions)
        dragging = false
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val availableWidth = MeasureSpec.getSize(widthMeasureSpec)
        val width = (availableWidth / 2).coerceAtLeast(1)
        val cellWidth = gridWidth(width) / HomeLayoutStore.COLUMNS.toFloat()
        val height = (cellWidth * rows + innerPadding * 2).roundToInt()
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val theme = AppearanceColors.themeColor(context)
        val card = AppearanceCards.cardColor(context)
        val border = AppearanceCards.borderColor(context)
        val content = AppearanceCards.contentColor(context)
        val grid = gridRect()

        fillPaint.style = Paint.Style.FILL
        fillPaint.color = card
        canvas.drawRoundRect(grid, dp(10f), dp(10f), fillPaint)

        linePaint.style = Paint.Style.STROKE
        linePaint.strokeWidth = dp(1f)
        linePaint.color = border
        for (column in 0..HomeLayoutStore.COLUMNS) {
            val x = grid.left + cellWidth * column
            canvas.drawLine(x, grid.top, x, grid.bottom, linePaint)
        }
        for (row in 0..rows) {
            val y = grid.top + cellHeight * row
            canvas.drawLine(grid.left, y, grid.right, y, linePaint)
        }

        regions.forEachIndexed { index, region ->
            fillPaint.style = Paint.Style.FILL
            fillPaint.color = alpha(theme, 0x40)
            val rect = regionRect(region, inset = dp(3f))
            canvas.drawRoundRect(rect, dp(8f), dp(8f), fillPaint)

            linePaint.style = Paint.Style.STROKE
            linePaint.strokeWidth = dp(2f)
            linePaint.color = theme
            canvas.drawRoundRect(rect, dp(8f), dp(8f), linePaint)

            textPaint.color = content
            val centerX = rect.centerX()
            val centerY = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText((index + 1).toString(), centerX, centerY, textPaint)
        }

        if (dragging) {
            val left = min(startCol, currentCol)
            val top = min(startRow, currentRow)
            val colSpan = kotlin.math.abs(startCol - currentCol) + 1
            val rowSpan = kotlin.math.abs(startRow - currentRow) + 1
            val inset = dp(3f)
            dragRect.set(
                innerPadding + left * cellWidth + inset,
                innerPadding + top * cellHeight + inset,
                innerPadding + (left + colSpan) * cellWidth - inset,
                innerPadding + (top + rowSpan) * cellHeight - inset
            )
            fillPaint.style = Paint.Style.FILL
            fillPaint.color = alpha(theme, 0x26)
            canvas.drawRoundRect(dragRect, dp(8f), dp(8f), fillPaint)
            linePaint.style = Paint.Style.STROKE
            linePaint.strokeWidth = dp(2f)
            linePaint.color = theme
            canvas.drawRoundRect(dragRect, dp(8f), dp(8f), linePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val cell = cellAt(event.x, event.y) ?: return false
                performClick()
                val existing = regions.indexOfFirst { region ->
                    region.col <= cell.first &&
                        cell.first < region.col + region.colSpan &&
                        region.row <= cell.second &&
                        cell.second < region.row + region.rowSpan
                }
                if (existing >= 0) {
                    regions.removeAt(existing)
                    onRegionsChanged?.invoke(regions.toList())
                    invalidate()
                    return true
                }
                if (regions.size >= maxRegions) {
                    onLimitReached?.invoke()
                    return true
                }
                dragging = true
                startCol = cell.first
                startRow = cell.second
                currentCol = startCol
                currentRow = startRow
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                val cell = cellAt(event.x, event.y) ?: return true
                currentCol = cell.first
                currentRow = cell.second
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                addSelection()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun addSelection() {
        if (regions.size >= maxRegions) {
            onLimitReached?.invoke()
            return
        }
        val region = HomeRegion(
            col = min(startCol, currentCol),
            row = min(startRow, currentRow),
            colSpan = kotlin.math.abs(startCol - currentCol) + 1,
            rowSpan = kotlin.math.abs(startRow - currentRow) + 1
        )
        if (regions.any { existing -> existing.overlaps(region) }) return
        regions += region
        onRegionsChanged?.invoke(regions.toList())
    }

    private fun cellAt(x: Float, y: Float): Pair<Int, Int>? {
        val grid = gridRect()
        if (x < grid.left || x >= grid.right || y < grid.top || y >= grid.bottom) return null
        val column = ((x - grid.left) / cellWidth).toInt()
            .coerceIn(0, HomeLayoutStore.COLUMNS - 1)
        val row = ((y - grid.top) / cellHeight).toInt()
            .coerceIn(0, rows - 1)
        return column to row
    }

    private fun regionRect(region: HomeRegion, inset: Float): RectF {
        val grid = gridRect()
        return RectF(
            grid.left + region.col * cellWidth + inset,
            grid.top + region.row * cellHeight + inset,
            grid.left + (region.col + region.colSpan) * cellWidth - inset,
            grid.top + (region.row + region.rowSpan) * cellHeight - inset
        )
    }

    private fun gridRect(): RectF = RectF(
        innerPadding,
        innerPadding,
        width - innerPadding,
        height - innerPadding
    )

    private fun gridWidth(totalWidth: Int): Float =
        (totalWidth - innerPadding * 2).coerceAtLeast(1f)

    private val cellWidth: Float
        get() = gridWidth(width) / HomeLayoutStore.COLUMNS.toFloat()

    private val cellHeight: Float
        get() = (height - innerPadding * 2).coerceAtLeast(1f) /
            rows.toFloat()

    private fun alpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha shl 24)

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun sp(value: Float): Float = value * resources.displayMetrics.scaledDensity
}
