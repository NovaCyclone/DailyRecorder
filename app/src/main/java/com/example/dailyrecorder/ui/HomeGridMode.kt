package com.example.dailyrecorder.ui

import android.content.Context
import com.example.dailyrecorder.data.HomeLayoutStore
import kotlin.math.max
import kotlin.math.min

/**
 * Chooses between the user-designed 3x6 desktop and the automatic 4x2
 * desktop when the 3x6 cells become extremely elongated.
 *
 * The decision is made from the current screen size, so rotating the device
 * (or resizing the window) immediately selects the matching arrangement.
 */
object HomeGridMode {

    /** A 3x6 cell is considered usable while its longest/shorter side ratio is <= 2. */
    private const val MAX_CELL_ASPECT = 2f

    data class Mode(
        val adaptive: Boolean,
        val columns: Int,
        val rows: Int
    )

    fun forScreen(context: Context): Mode {
        val metrics = context.resources.displayMetrics
        return resolve(metrics.widthPixels, metrics.heightPixels)
    }

    fun isAdaptive(context: Context): Boolean = forScreen(context).adaptive

    fun resolve(width: Int, height: Int): Mode {
        if (width <= 0 || height <= 0) return normalMode()

        val cellWidth = width / HomeLayoutStore.COLUMNS.toFloat()
        val cellHeight = height / HomeLayoutStore.ROWS.toFloat()
        val longSide = max(cellWidth, cellHeight)
        val shortSide = min(cellWidth, cellHeight)
        if (shortSide <= 0f || longSide / shortSide <= MAX_CELL_ASPECT) {
            return normalMode()
        }

        // Non-standard screens always use the automatic 4 columns x 2 rows
        // desktop: four entries on top and the remaining three below.
        return Mode(adaptive = true, columns = 4, rows = 2)
    }

    private fun normalMode(): Mode = Mode(
        adaptive = false,
        columns = HomeLayoutStore.COLUMNS,
        rows = HomeLayoutStore.ROWS
    )
}
