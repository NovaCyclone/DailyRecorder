package com.example.dailyrecorder.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import androidx.core.graphics.ColorUtils
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.ScheduleEvent
import com.example.dailyrecorder.ui.ThemePalette
import kotlin.math.min

/**
 * Paints the 4x3 schedule widget: the current month on the same 6x7 Monday-first
 * grid as the schedule screen, with each day's events under its date.
 *
 * A home-screen widget cannot host forty-two tappable cells, so the whole grid
 * is drawn into the card bitmap and the card opens the schedule when tapped.
 * Each day stacks up to three small blocks; the last one counts the events that
 * did not fit as "+N".
 */
internal object MonthWidgetRenderer {

    /** Large enough to keep 7sp labels crisp on a phone launcher. */
    private const val MAX_CARD_PX = 1024f

    /** Event blocks stay small so several can stack inside one day cell. */
    private const val MIN_BLOCK_HEIGHT_DP = 6f
    private const val MAX_BLOCK_HEIGHT_DP = 9.5f
    private const val MAX_BLOCKS_PER_DAY = 3

    fun monthBitmap(
        context: Context,
        year: Int,
        month: Int,
        today: String,
        eventsByDate: Map<String, List<ScheduleEvent>>,
        cardColor: Int,
        contentColor: Int,
        widthDp: Int,
        heightDp: Int
    ): Bitmap = WidgetCardBitmap.create(
        context = context,
        widthDp = widthDp,
        heightDp = heightDp,
        cardColor = cardColor,
        contentColor = contentColor,
        maxPx = MAX_CARD_PX
    ) { canvas, density, widthPx, heightPx ->
        drawMonth(
            context = context,
            canvas = canvas,
            density = density,
            widthPx = widthPx,
            heightPx = heightPx,
            year = year,
            month = month,
            today = today,
            eventsByDate = eventsByDate,
            cardColor = cardColor,
            contentColor = contentColor
        )
    }

    fun lockedBitmap(
        context: Context,
        cardColor: Int,
        contentColor: Int,
        widthDp: Int,
        heightDp: Int
    ): Bitmap = WidgetCardBitmap.create(
        context = context,
        widthDp = widthDp,
        heightDp = heightDp,
        cardColor = cardColor,
        contentColor = contentColor,
        maxPx = MAX_CARD_PX
    ) { canvas, density, widthPx, heightPx ->
        val secondary = ColorUtils.setAlphaComponent(contentColor, 0xC0)
        val titlePaint = textPaint(
            context,
            12f,
            contentColor,
            Typeface.create("sans-serif-medium", Typeface.NORMAL)
        )
        val hintPaint = textPaint(context, 9f, secondary, Typeface.DEFAULT)
        val centerX = widthPx / 2f
        val centerY = heightPx / 2f
        drawCentered(
            canvas,
            context.getString(R.string.security_schedule_widget_locked),
            centerX,
            centerY - 8f * density,
            titlePaint,
            Paint.Align.CENTER
        )
        drawCentered(
            canvas,
            context.getString(R.string.security_schedule_widget_hint),
            centerX,
            centerY + 8f * density,
            hintPaint,
            Paint.Align.CENTER
        )
    }

    private fun drawMonth(
        context: Context,
        canvas: Canvas,
        density: Float,
        widthPx: Float,
        heightPx: Float,
        year: Int,
        month: Int,
        today: String,
        eventsByDate: Map<String, List<ScheduleEvent>>,
        cardColor: Int,
        contentColor: Int
    ) {
        val left = 8f * density
        val top = 8f * density
        val right = widthPx - left
        val bottom = heightPx - top
        val innerWidth = (right - left).coerceAtLeast(1f)

        val secondary = ColorUtils.setAlphaComponent(contentColor, 0xC0)
        val muted = ColorUtils.setAlphaComponent(contentColor, 0xA0)

        val headerHeight = 14f * density
        val weekdayHeight = 11f * density
        val gap = 1.5f * density
        val gridTop = top + headerHeight + gap + weekdayHeight + gap
        val gridHeight = (bottom - gridTop).coerceAtLeast(1f)
        val cells = ScheduleMonthCalendar.cells(year, month, today)
        val rows = (cells.size / ScheduleMonthCalendar.COLUMNS).coerceAtLeast(1)
        val rowHeight = gridHeight / rows
        val cellWidth = innerWidth / ScheduleMonthCalendar.COLUMNS

        // Month title, e.g. "2026年12月" or "2026 / 12".
        val titlePaint = textPaint(
            context,
            10.5f,
            secondary,
            Typeface.create("sans-serif-medium", Typeface.NORMAL)
        ).apply {
            textSize = min(textSize, headerHeight * 0.82f)
        }
        drawCentered(
            canvas,
            context.getString(R.string.calendar_year_month, year, month),
            left,
            top + headerHeight / 2f,
            titlePaint,
            Paint.Align.LEFT
        )

        // Weekday header, Monday first, exactly like the schedule screen.
        val weekdayPaint = textPaint(context, 8.5f, muted, Typeface.DEFAULT).apply {
            textSize = min(textSize, weekdayHeight * 0.85f)
        }
        val weekdays = context.resources.getStringArray(R.array.calendar_weekdays)
        val weekdayCenterY = top + headerHeight + gap + weekdayHeight / 2f
        for (column in 0 until ScheduleMonthCalendar.COLUMNS) {
            if (column >= weekdays.size) break
            drawCentered(
                canvas,
                weekdays[column],
                left + cellWidth * (column + 0.5f),
                weekdayCenterY,
                weekdayPaint,
                Paint.Align.CENTER
            )
        }

        // A date number never grows past its cell, whatever the font scale is.
        val numberHeight = min(rowHeight * 0.45f, 13f * density)
        val numberTextSize = min(
            spToPx(context, 11f),
            numberHeight * 0.9f
        )
        val numberPaint = textPaint(context, 9f, contentColor, Typeface.DEFAULT).apply {
            textSize = numberTextSize
        }
        val todayPaint = textPaint(
            context,
            9f,
            contentColor,
            Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        ).apply {
            textSize = numberTextSize
        }
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * density
            color = ColorUtils.setAlphaComponent(contentColor, 0x80)
        }
        val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val chipTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        val chipRect = RectF()

        cells.forEachIndexed { index, day ->
            if (day == null) return@forEachIndexed
            val column = index % ScheduleMonthCalendar.COLUMNS
            val row = index / ScheduleMonthCalendar.COLUMNS
            val cellLeft = left + column * cellWidth
            val cellTop = gridTop + row * rowHeight
            val centerX = cellLeft + cellWidth / 2f

            val numberCenterY = cellTop + numberHeight / 2f
            if (day.isToday) {
                canvas.drawCircle(
                    centerX,
                    numberCenterY,
                    numberHeight / 2f - 1f * density,
                    ringPaint
                )
            }
            drawCentered(
                canvas,
                day.dayOfMonth.toString(),
                centerX,
                numberCenterY,
                if (day.isToday) todayPaint else numberPaint,
                Paint.Align.CENTER
            )

            val events = eventsByDate[day.date].orEmpty()
            if (events.isEmpty()) return@forEachIndexed

            // Small stacked blocks: draw as many as fit and let the last
            // one count the events that did not fit as "+N".
            val blockTop = cellTop + numberHeight + 0.75f * density
            val blockBottom = cellTop + rowHeight - 0.5f * density
            val blockGap = 0.75f * density
            val available = blockBottom - blockTop
            if (available < MIN_BLOCK_HEIGHT_DP * density) return@forEachIndexed

            val slots = ((available + blockGap) /
                (MIN_BLOCK_HEIGHT_DP * density + blockGap))
                .toInt()
                .coerceIn(0, MAX_BLOCKS_PER_DAY)
            if (slots == 0) return@forEachIndexed
            val count = min(slots, events.size)
            val blockHeight = min(
                MAX_BLOCK_HEIGHT_DP * density,
                (available - (count - 1) * blockGap) / count
            )
            val blockLeft = cellLeft + 1.5f * density
            val blockRight = cellLeft + cellWidth - 1.5f * density
            if (blockRight - blockLeft < 4f * density) return@forEachIndexed

            val radius = min(2.5f * density, blockHeight / 2f)
            chipTextPaint.textSize = min(
                spToPx(context, 7f),
                blockHeight * 0.8f
            )
            repeat(count) { blockIndex ->
                val event = events[blockIndex]
                val top = blockTop + blockIndex * (blockHeight + blockGap)
                chipRect.set(blockLeft, top, blockRight, top + blockHeight)
                val fill = ColorUtils.blendARGB(event.color, cardColor, 0.25f)
                chipPaint.color = fill
                canvas.drawRoundRect(chipRect, radius, radius, chipPaint)

                val hidden = if (blockIndex == count - 1) events.size - count else 0
                chipTextPaint.color = ThemePalette.contrastOn(fill)
                drawCentered(
                    canvas,
                    chipLabel(
                        event.name,
                        hidden,
                        chipTextPaint,
                        chipRect.width() - 3f * density
                    ),
                    chipRect.centerX(),
                    chipRect.centerY(),
                    chipTextPaint,
                    Paint.Align.CENTER
                )
            }
        }
    }

    /** Event name, or "name +N" when the last block has to count the rest. */
    private fun chipLabel(
        name: String,
        hidden: Int,
        paint: TextPaint,
        maxWidth: Float
    ): String {
        if (maxWidth <= 0f) return ""
        if (hidden <= 0) {
            return TextUtils.ellipsize(name, paint, maxWidth, TextUtils.TruncateAt.END).toString()
        }
        val more = " +$hidden"
        val moreWidth = paint.measureText(more)
        if (moreWidth >= maxWidth) {
            return TextUtils.ellipsize(more.trim(), paint, maxWidth, TextUtils.TruncateAt.END)
                .toString()
        }
        val label = TextUtils.ellipsize(
            name,
            paint,
            maxWidth - moreWidth,
            TextUtils.TruncateAt.END
        ).toString()
        return label + more
    }

    private fun textPaint(
        context: Context,
        sizeSp: Float,
        textColor: Int,
        textTypeface: Typeface
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = textTypeface
        textSize = spToPx(context, sizeSp)
        color = textColor
    }

    /** sp respecting the user's font scale without reading the deprecated field. */
    private fun spToPx(context: Context, sizeSp: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        sizeSp,
        context.resources.displayMetrics
    )

    private fun drawCentered(
        canvas: Canvas,
        text: String,
        x: Float,
        centerY: Float,
        paint: Paint,
        align: Paint.Align
    ) {
        if (text.isEmpty()) return
        paint.textAlign = align
        val metrics = paint.fontMetrics
        val baseline = centerY - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(text, x, baseline, paint)
    }
}
