package com.example.dailyrecorder.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import com.example.dailyrecorder.data.HomeLayoutStore
import com.example.dailyrecorder.data.HomeRegion
import kotlin.math.roundToInt

/**
 * Invisible 3x6 grid used by the home screen. Children are positioned and
 * measured from their [HomeRegion], so a card can span several cells.
 */
class HomeGridLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ViewGroup(context, attrs) {

    companion object {
        const val CARD_SPACING_DP = 16
    }

    private val spacing = dp(CARD_SPACING_DP)
    private val regions = mutableMapOf<View, HomeRegion>()

    var columns: Int = HomeLayoutStore.COLUMNS
        set(value) {
            field = value.coerceAtLeast(1)
            requestLayout()
            invalidate()
        }

    var rows: Int = HomeLayoutStore.ROWS
        set(value) {
            field = value.coerceAtLeast(1)
            requestLayout()
            invalidate()
        }

    fun setCards(cards: List<Pair<View, HomeRegion>>) {
        removeAllViews()
        regions.clear()
        cards.forEach { (view, region) ->
            regions[view] = region
            addView(view)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)

        val cellWidth = cellWidth(width)
        val cellHeight = cellHeight(height)
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val region = regions[child] ?: continue
            val childWidth = (
                cellWidth * region.colSpan + spacing * (region.colSpan - 1)
                ).roundToInt().coerceAtLeast(0)
            val childHeight = (
                cellHeight * region.rowSpan + spacing * (region.rowSpan - 1)
                ).roundToInt().coerceAtLeast(0)
            child.measure(
                MeasureSpec.makeMeasureSpec(childWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(childHeight, MeasureSpec.EXACTLY)
            )
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        val cellWidth = cellWidth(width)
        val cellHeight = cellHeight(height)
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            val region = regions[child] ?: continue
            val childLeft = (paddingLeft + region.col * (cellWidth + spacing)).roundToInt()
            val childTop = (paddingTop + region.row * (cellHeight + spacing)).roundToInt()
            child.layout(
                childLeft,
                childTop,
                childLeft + child.measuredWidth,
                childTop + child.measuredHeight
            )
        }
    }

    private fun cellWidth(totalWidth: Int): Float {
        val available = (totalWidth - paddingLeft - paddingRight - spacing * (columns - 1))
            .coerceAtLeast(0)
        return available / columns.toFloat()
    }

    private fun cellHeight(totalHeight: Int): Float {
        val available = (totalHeight - paddingTop - paddingBottom - spacing * (rows - 1))
            .coerceAtLeast(0)
        return available / rows.toFloat()
    }

    override fun generateDefaultLayoutParams(): LayoutParams =
        LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
