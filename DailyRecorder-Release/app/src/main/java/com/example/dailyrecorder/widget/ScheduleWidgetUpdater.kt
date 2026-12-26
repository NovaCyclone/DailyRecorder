package com.example.dailyrecorder.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import com.example.dailyrecorder.R
import com.example.dailyrecorder.ScheduleActivity
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.EventRepository
import com.example.dailyrecorder.data.ScheduleEvent
import com.example.dailyrecorder.data.ScheduleEventType
import com.example.dailyrecorder.data.WidgetColorStore
import com.example.dailyrecorder.security.SecurityModule
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.ui.ThemePalette
import java.util.Calendar

/**
 * Renders the four home-screen widgets from the schedule store.
 *
 * The card color is shared by every style and comes from 设置 → 小组件设置.
 */
object ScheduleWidgetUpdater {

    /** App-internal alarm that refreshes the widgets at an event boundary. */
    const val ACTION_REFRESH_WIDGETS =
        "com.example.dailyrecorder.action.REFRESH_WIDGETS"
    private const val REFRESH_REQUEST_CODE = 41

    enum class Style(
        val layout: Int,
        /** Rows used by the single-column 2x2 / 2x3 widgets. */
        val listRows: Int,
        /** Today rows used by the split 4x2 widget. */
        val todayRows: Int,
        /** Upcoming (non-today) rows used by the split 4x2 widget. */
        val upcomingRows: Int,
        val defaultWidthDp: Int,
        val defaultHeightDp: Int
    ) {
        COMPACT_2X2(
            R.layout.widget_schedule_2x2,
            listRows = 3,
            todayRows = 0,
            upcomingRows = 0,
            defaultWidthDp = 110,
            defaultHeightDp = 110
        ),
        TALL_2X3(
            R.layout.widget_schedule_2x3,
            listRows = 5,
            todayRows = 0,
            upcomingRows = 0,
            defaultWidthDp = 110,
            defaultHeightDp = 180
        ),
        WIDE_4X2(
            R.layout.widget_schedule_4x2,
            listRows = 0,
            todayRows = 4,
            upcomingRows = 3,
            defaultWidthDp = 250,
            defaultHeightDp = 110
        ),
        MONTH_4X3(
            R.layout.widget_schedule_4x3,
            listRows = 0,
            todayRows = 0,
            upcomingRows = 0,
            defaultWidthDp = 250,
            defaultHeightDp = 180
        )
    }

    private data class WidgetItem(
        val title: String,
        val time: String,
        val color: Int
    )

    private data class WidgetContent(
        val header: String,
        val items: List<WidgetItem>
    )

    private data class WideContent(
        val todayItems: List<WidgetItem>,
        val upcomingItems: List<WidgetItem>
    )

    private data class RowIds(
        val row: Int,
        val indicator: Int,
        val title: Int,
        val time: Int
    )

    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        update(
            context,
            manager,
            manager.getAppWidgetIds(
                ComponentName(context, ScheduleWidget2x2Provider::class.java)
            ),
            Style.COMPACT_2X2
        )
        update(
            context,
            manager,
            manager.getAppWidgetIds(
                ComponentName(context, ScheduleWidget2x3Provider::class.java)
            ),
            Style.TALL_2X3
        )
        update(
            context,
            manager,
            manager.getAppWidgetIds(
                ComponentName(context, ScheduleWidget4x2Provider::class.java)
            ),
            Style.WIDE_4X2
        )
        update(
            context,
            manager,
            manager.getAppWidgetIds(
                ComponentName(context, ScheduleWidget4x3Provider::class.java)
            ),
            Style.MONTH_4X3
        )
    }

    fun update(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        style: Style
    ) {
        if (appWidgetIds.isEmpty()) return

        if (SecurityStore.hasPin(context) &&
            SecurityStore.isModuleLocked(context, SecurityModule.SCHEDULE)
        ) {
            updateLocked(context, manager, appWidgetIds, style)
            return
        }

        val cardColor = WidgetColorStore.color(context)
        val contentColor = ThemePalette.contrastOn(cardColor)
        if (style == Style.MONTH_4X3) {
            updateMonth(context, manager, appWidgetIds, style, cardColor, contentColor)
        } else if (style == Style.WIDE_4X2) {
            val content = buildWideContent(context)
            appWidgetIds.forEach { appWidgetId ->
                val (widthDp, heightDp) = widgetSize(manager, appWidgetId, style)
                manager.updateAppWidget(
                    appWidgetId,
                    buildWideViews(
                        context,
                        content,
                        cardColor,
                        contentColor,
                        widthDp,
                        heightDp,
                        style
                    )
                )
            }
        } else {
            val content = buildListContent(context, style.listRows)
            appWidgetIds.forEach { appWidgetId ->
                val (widthDp, heightDp) = widgetSize(manager, appWidgetId, style)
                manager.updateAppWidget(
                    appWidgetId,
                    buildListView(
                        context,
                        style,
                        content,
                        cardColor,
                        contentColor,
                        widthDp,
                        heightDp
                    )
                )
            }
        }
        scheduleNextRefresh(context)
    }

    /**
     * A locked schedule must not leak event names or times to the home screen.
     * Every row is hidden and the card explains that the app password is
     * required.  The normal refresh is paused until the lock is removed.
     */
    private fun updateLocked(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        style: Style
    ) {
        if (style == Style.MONTH_4X3) {
            updateMonthLocked(context, manager, appWidgetIds, style)
            return
        }
        val cardColor = WidgetColorStore.color(context)
        val contentColor = ThemePalette.contrastOn(cardColor)
        val secondary = ColorUtils.setAlphaComponent(contentColor, 0xC0)
        val lockedTitle = context.getString(R.string.security_schedule_widget_locked)
        val lockedHint = context.getString(R.string.security_schedule_widget_hint)

        appWidgetIds.forEach { appWidgetId ->
            val (widthDp, heightDp) = widgetSize(manager, appWidgetId, style)
            val views = RemoteViews(context.packageName, style.layout)
            applyCardBackground(
                context,
                views,
                R.id.widgetBackground,
                cardColor,
                contentColor,
                widthDp,
                heightDp
            )

            if (style == Style.WIDE_4X2) {
                views.setTextViewText(R.id.widgetTodayHeader, lockedTitle)
                views.setTextViewText(R.id.widgetUpcomingHeader, lockedTitle)
                views.setTextColor(R.id.widgetTodayHeader, secondary)
                views.setTextColor(R.id.widgetUpcomingHeader, secondary)
                views.setTextViewText(R.id.widgetTodayEmpty, lockedHint)
                views.setTextColor(R.id.widgetTodayEmpty, secondary)
                views.setViewVisibility(R.id.widgetTodayEmpty, View.VISIBLE)
                todayRows().forEach { row -> views.setViewVisibility(row.row, View.GONE) }
                upcomingRows().forEach { row -> views.setViewVisibility(row.row, View.GONE) }
                listOf(
                    R.id.widgetTodayDivider1,
                    R.id.widgetTodayDivider2,
                    R.id.widgetTodayDivider3,
                    R.id.widgetUpcomingDivider1,
                    R.id.widgetUpcomingDivider2
                ).forEach { id -> views.setViewVisibility(id, View.GONE) }
            } else {
                views.setTextViewText(R.id.widgetHeader, lockedTitle)
                views.setTextViewText(R.id.widgetEmpty, lockedHint)
                views.setTextColor(R.id.widgetHeader, secondary)
                views.setTextColor(R.id.widgetEmpty, secondary)
                views.setViewVisibility(R.id.widgetEmpty, View.VISIBLE)
                listRows(style).forEach { row -> views.setViewVisibility(row.row, View.GONE) }
                dividerIds(style.listRows).forEach { id ->
                    views.setViewVisibility(id, View.GONE)
                }
            }

            applyOpenScheduleIntent(context, views, style)
            manager.updateAppWidget(appWidgetId, views)
        }
    }

    /**
     * 4x3: the current month with every day's events under its date, drawn from
     * the same 6x7 grid the schedule screen uses.
     */
    private fun updateMonth(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        style: Style,
        cardColor: Int,
        contentColor: Int
    ) {
        val today = DiaryDates.today()
        val year = DiaryDates.yearOf(today)
        val month = DiaryDates.monthNumber(today)
        val eventsByDate = EventRepository.from(context)
            .eventsInMonth(year, month)
            .groupBy { event -> event.date }
        val monthTitle = context.getString(R.string.calendar_year_month, year, month)

        appWidgetIds.forEach { appWidgetId ->
            val (widthDp, heightDp) = widgetSize(manager, appWidgetId, style)
            val views = RemoteViews(context.packageName, style.layout)
            views.setImageViewBitmap(
                R.id.widgetBackground,
                MonthWidgetRenderer.monthBitmap(
                    context = context,
                    year = year,
                    month = month,
                    today = today,
                    eventsByDate = eventsByDate,
                    cardColor = cardColor,
                    contentColor = contentColor,
                    widthDp = widthDp,
                    heightDp = heightDp
                )
            )
            views.setContentDescription(
                R.id.widgetRoot,
                context.getString(R.string.widget_month_content_description, monthTitle)
            )
            applyOpenScheduleIntent(context, views, style)
            manager.updateAppWidget(appWidgetId, views)
        }
    }

    /** Locked month widget: a card with the hint instead of the calendar. */
    private fun updateMonthLocked(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
        style: Style
    ) {
        val cardColor = WidgetColorStore.color(context)
        val contentColor = ThemePalette.contrastOn(cardColor)
        val description = context.getString(R.string.security_schedule_widget_locked) +
            "，" + context.getString(R.string.security_schedule_widget_hint)

        appWidgetIds.forEach { appWidgetId ->
            val (widthDp, heightDp) = widgetSize(manager, appWidgetId, style)
            val views = RemoteViews(context.packageName, style.layout)
            views.setImageViewBitmap(
                R.id.widgetBackground,
                MonthWidgetRenderer.lockedBitmap(
                    context = context,
                    cardColor = cardColor,
                    contentColor = contentColor,
                    widthDp = widthDp,
                    heightDp = heightDp
                )
            )
            views.setContentDescription(R.id.widgetRoot, description)
            applyOpenScheduleIntent(context, views, style)
            manager.updateAppWidget(appWidgetId, views)
        }
    }

    /** 2x2 and 2x3: today's remaining events followed by future events. */
    private fun buildListContent(context: Context, maxItems: Int): WidgetContent {
        val repository = EventRepository.from(context)
        val today = DiaryDates.today()
        val nowMinute = currentMinuteOfDay()
        val allEvents = repository.allEvents()
        val todayEvents = allEvents
            .filter { event -> event.date == today && isUpcomingToday(event, nowMinute) }
            .sortedWith(
                compareBy<ScheduleEvent>(
                    { event -> event.type != ScheduleEventType.ALL_DAY },
                    { event -> event.startMinute },
                    { event -> event.endMinute }
                )
            )
        val futureEvents = allEvents.filter { event -> event.date > today }
        val events = (todayEvents + futureEvents).take(maxItems)

        return WidgetContent(
            header = context.getString(R.string.schedule_title),
            items = events.map { event -> widgetItem(context, event, includeDate = true) }
        )
    }

    /**
     * 4x2: the left half lists every event of today (finished ones included),
     * the right half lists the next three events starting tomorrow.
     */
    private fun buildWideContent(context: Context): WideContent {
        val today = DiaryDates.today()
        val allEvents = EventRepository.from(context).allEvents()
        val todayEvents = allEvents
            .filter { event -> event.date == today }
            .sortedWith(
                compareBy<ScheduleEvent>(
                    { event -> event.type != ScheduleEventType.ALL_DAY },
                    { event -> event.startMinute },
                    { event -> event.endMinute }
                )
            )
            .take(Style.WIDE_4X2.todayRows)
        val upcomingEvents = allEvents
            .filter { event -> event.date > today }
            .take(Style.WIDE_4X2.upcomingRows)

        return WideContent(
            todayItems = todayEvents.map { event ->
                widgetItem(context, event, includeDate = false)
            },
            upcomingItems = upcomingEvents.map { event ->
                widgetItem(context, event, includeDate = true)
            }
        )
    }

    private fun widgetItem(
        context: Context,
        event: ScheduleEvent,
        includeDate: Boolean
    ): WidgetItem {
        return WidgetItem(
            title = event.name,
            time = timeLabel(context, event, includeDate),
            color = event.color
        )
    }

    /** A widget list only contains events that have not finished yet. */
    private fun isUpcomingToday(event: ScheduleEvent, nowMinute: Int): Boolean {
        return when (event.type) {
            ScheduleEventType.ALL_DAY -> true
            ScheduleEventType.ALARM -> event.startMinute > nowMinute
            ScheduleEventType.DEADLINE -> event.startMinute > nowMinute
            ScheduleEventType.TIMED -> event.endMinute > nowMinute
        }
    }

    private fun currentMinuteOfDay(): Int {
        val calendar = Calendar.getInstance()
        return calendar.get(Calendar.HOUR_OF_DAY) * 60 +
            calendar.get(Calendar.MINUTE)
    }

    private fun timeLabel(
        context: Context,
        event: ScheduleEvent,
        includeDate: Boolean
    ): String {
        val time = when (event.type) {
            ScheduleEventType.ALL_DAY -> context.getString(R.string.event_all_day)
            ScheduleEventType.ALARM -> event.startLabel
            ScheduleEventType.DEADLINE -> event.startLabel
            ScheduleEventType.TIMED -> event.timeRangeLabel
        }
        return if (includeDate) {
            "${DiaryDates.shortDate(event.date)} $time"
        } else {
            time
        }
    }

    private fun buildListView(
        context: Context,
        style: Style,
        content: WidgetContent,
        cardColor: Int,
        contentColor: Int,
        widthDp: Int,
        heightDp: Int
    ): RemoteViews {
        val views = RemoteViews(context.packageName, style.layout)
        applyCardBackground(
            context,
            views,
            R.id.widgetBackground,
            cardColor,
            contentColor,
            widthDp,
            heightDp
        )

        val secondary = ColorUtils.setAlphaComponent(contentColor, 0xC0)
        val divider = ColorUtils.setAlphaComponent(contentColor, 0x24)
        views.setTextViewText(R.id.widgetHeader, content.header)
        views.setTextColor(R.id.widgetHeader, secondary)
        views.setTextColor(R.id.widgetEmpty, secondary)

        val rowIds = listRows(style)
        rowIds.forEachIndexed { index, ids ->
            val item = content.items.getOrNull(index)
            if (item == null) {
                views.setViewVisibility(ids.row, View.GONE)
            } else {
                views.setViewVisibility(ids.row, View.VISIBLE)
                views.setTextViewText(ids.title, item.title)
                views.setTextViewText(ids.time, item.time)
                views.setTextColor(ids.title, contentColor)
                views.setTextColor(ids.time, secondary)
                views.setInt(
                    ids.indicator,
                    "setBackgroundColor",
                    indicatorColor(cardColor, contentColor, item.color)
                )
            }
        }

        val dividerIds = dividerIds(style.listRows)
        dividerIds.forEachIndexed { index, dividerId ->
            val visible = content.items.size > index + 1
            views.setViewVisibility(
                dividerId,
                if (visible) View.VISIBLE else View.GONE
            )
            views.setInt(dividerId, "setBackgroundColor", divider)
        }

        views.setViewVisibility(
            R.id.widgetEmpty,
            if (content.items.isEmpty()) View.VISIBLE else View.GONE
        )
        applyOpenScheduleIntent(context, views, style)
        return views
    }

    private fun buildWideViews(
        context: Context,
        content: WideContent,
        cardColor: Int,
        contentColor: Int,
        widthDp: Int,
        heightDp: Int,
        style: Style
    ): RemoteViews {
        val views = RemoteViews(context.packageName, style.layout)
        applyCardBackground(
            context,
            views,
            R.id.widgetBackground,
            cardColor,
            contentColor,
            widthDp,
            heightDp
        )

        val secondary = ColorUtils.setAlphaComponent(contentColor, 0xC0)
        val divider = ColorUtils.setAlphaComponent(contentColor, 0x24)
        views.setTextColor(R.id.widgetTodayHeader, secondary)
        views.setTextColor(R.id.widgetUpcomingHeader, secondary)
        views.setTextColor(R.id.widgetTodayEmpty, secondary)
        views.setInt(R.id.widgetColumnDivider, "setBackgroundColor", divider)

        bindRows(
            views = views,
            rows = todayRows(),
            items = content.todayItems,
            cardColor = cardColor,
            contentColor = contentColor,
            secondary = secondary
        )
        bindRows(
            views = views,
            rows = upcomingRows(),
            items = content.upcomingItems,
            cardColor = cardColor,
            contentColor = contentColor,
            secondary = secondary
        )

        val todayDividerIds = intArrayOf(
            R.id.widgetTodayDivider1,
            R.id.widgetTodayDivider2,
            R.id.widgetTodayDivider3
        )
        todayDividerIds.forEachIndexed { index, dividerId ->
            views.setViewVisibility(
                dividerId,
                if (content.todayItems.size > index + 1) View.VISIBLE else View.GONE
            )
            views.setInt(dividerId, "setBackgroundColor", divider)
        }
        val upcomingDividerIds = intArrayOf(
            R.id.widgetUpcomingDivider1,
            R.id.widgetUpcomingDivider2
        )
        upcomingDividerIds.forEachIndexed { index, dividerId ->
            views.setViewVisibility(
                dividerId,
                if (content.upcomingItems.size > index + 1) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
            )
            views.setInt(dividerId, "setBackgroundColor", divider)
        }

        // The upcoming half intentionally stays blank when there are fewer than
        // three future events.
        views.setViewVisibility(
            R.id.widgetTodayEmpty,
            if (content.todayItems.isEmpty()) View.VISIBLE else View.GONE
        )
        applyOpenScheduleIntent(context, views, style)
        return views
    }

    private fun bindRows(
        views: RemoteViews,
        rows: List<RowIds>,
        items: List<WidgetItem>,
        cardColor: Int,
        contentColor: Int,
        secondary: Int
    ) {
        rows.forEachIndexed { index, ids ->
            val item = items.getOrNull(index)
            if (item == null) {
                views.setViewVisibility(ids.row, View.GONE)
            } else {
                views.setViewVisibility(ids.row, View.VISIBLE)
                views.setTextViewText(ids.title, item.title)
                views.setTextViewText(ids.time, item.time)
                views.setTextColor(ids.title, contentColor)
                views.setTextColor(ids.time, secondary)
                views.setInt(
                    ids.indicator,
                    "setBackgroundColor",
                    indicatorColor(cardColor, contentColor, item.color)
                )
            }
        }
    }

    private fun applyCardBackground(
        context: Context,
        views: RemoteViews,
        backgroundId: Int,
        cardColor: Int,
        contentColor: Int,
        widthDp: Int,
        heightDp: Int
    ) {
        views.setImageViewBitmap(
            backgroundId,
            cardBitmap(context, widthDp, heightDp, cardColor, contentColor)
        )
    }

    /** Keeps event color bars visible on both light and dark card colors. */
    private fun indicatorColor(
        cardColor: Int,
        contentColor: Int,
        eventColor: Int
    ): Int {
        val contrast = runCatching {
            ColorUtils.calculateContrast(eventColor, cardColor)
        }.getOrDefault(1.0)
        return if (contrast < 1.6) {
            ColorUtils.blendARGB(eventColor, contentColor, 0.45f)
        } else {
            eventColor
        }
    }

    private fun applyOpenScheduleIntent(
        context: Context,
        views: RemoteViews,
        style: Style
    ) {
        val intent = Intent(context, ScheduleActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            style.ordinal,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widgetRoot, pendingIntent)
    }

    private fun listRows(style: Style): List<RowIds> {
        val rowIds = intArrayOf(
            R.id.widgetRow1,
            R.id.widgetRow2,
            R.id.widgetRow3,
            R.id.widgetRow4,
            R.id.widgetRow5
        )
        val titleIds = intArrayOf(
            R.id.widgetTitle1,
            R.id.widgetTitle2,
            R.id.widgetTitle3,
            R.id.widgetTitle4,
            R.id.widgetTitle5
        )
        val timeIds = intArrayOf(
            R.id.widgetDuration1,
            R.id.widgetDuration2,
            R.id.widgetDuration3,
            R.id.widgetDuration4,
            R.id.widgetDuration5
        )
        val indicatorIds = intArrayOf(
            R.id.widgetBar1,
            R.id.widgetBar2,
            R.id.widgetBar3,
            R.id.widgetBar4,
            R.id.widgetBar5
        )
        return (0 until style.listRows).map { index ->
            RowIds(
                row = rowIds[index],
                indicator = indicatorIds[index],
                title = titleIds[index],
                time = timeIds[index]
            )
        }
    }

    private fun todayRows(): List<RowIds> {
        val rows = intArrayOf(
            R.id.widgetTodayRow1,
            R.id.widgetTodayRow2,
            R.id.widgetTodayRow3,
            R.id.widgetTodayRow4
        )
        val titles = intArrayOf(
            R.id.widgetTodayTitle1,
            R.id.widgetTodayTitle2,
            R.id.widgetTodayTitle3,
            R.id.widgetTodayTitle4
        )
        val times = intArrayOf(
            R.id.widgetTodayDuration1,
            R.id.widgetTodayDuration2,
            R.id.widgetTodayDuration3,
            R.id.widgetTodayDuration4
        )
        val indicators = intArrayOf(
            R.id.widgetTodayBar1,
            R.id.widgetTodayBar2,
            R.id.widgetTodayBar3,
            R.id.widgetTodayBar4
        )
        return rows.indices.map { index ->
            RowIds(
                row = rows[index],
                indicator = indicators[index],
                title = titles[index],
                time = times[index]
            )
        }
    }

    private fun upcomingRows(): List<RowIds> {
        val rows = intArrayOf(
            R.id.widgetUpcomingRow1,
            R.id.widgetUpcomingRow2,
            R.id.widgetUpcomingRow3
        )
        val titles = intArrayOf(
            R.id.widgetUpcomingTitle1,
            R.id.widgetUpcomingTitle2,
            R.id.widgetUpcomingTitle3
        )
        val times = intArrayOf(
            R.id.widgetUpcomingDuration1,
            R.id.widgetUpcomingDuration2,
            R.id.widgetUpcomingDuration3
        )
        val indicators = intArrayOf(
            R.id.widgetUpcomingBar1,
            R.id.widgetUpcomingBar2,
            R.id.widgetUpcomingBar3
        )
        return rows.indices.map { index ->
            RowIds(
                row = rows[index],
                indicator = indicators[index],
                title = titles[index],
                time = times[index]
            )
        }
    }

    private fun dividerIds(count: Int): IntArray {
        val ids = intArrayOf(
            R.id.widgetDivider1,
            R.id.widgetDivider2,
            R.id.widgetDivider3,
            R.id.widgetDivider4
        )
        return ids.copyOf(count - 1)
    }

    private fun widgetSize(
        manager: AppWidgetManager,
        appWidgetId: Int,
        style: Style
    ): Pair<Int, Int> {
        val options = manager.getAppWidgetOptions(appWidgetId)
        val width = options
            .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, style.defaultWidthDp)
            .takeIf { it > 0 } ?: style.defaultWidthDp
        val height = options
            .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, style.defaultHeightDp)
            .takeIf { it > 0 } ?: style.defaultHeightDp
        return width to height
    }

    /**
     * Draws the rounded card once per widget. The bitmap is sized from the
     * launcher's reported widget bounds so the corners keep their radius.
     */
    private fun cardBitmap(
        context: Context,
        widthDp: Int,
        heightDp: Int,
        cardColor: Int,
        contentColor: Int
    ): Bitmap = WidgetCardBitmap.create(
        context = context,
        widthDp = widthDp,
        heightDp = heightDp,
        cardColor = cardColor,
        contentColor = contentColor
    )

    /**
     * Widgets only change when a today's event ends (or at midnight). Refresh
     * exactly at that boundary so the list of upcoming events stays current
     * without polling every minute.
     */
    private fun scheduleNextRefresh(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = nextRefreshAtMillis(context)
        val intent = Intent(context, ScheduleWidgetRefreshReceiver::class.java).apply {
            action = ACTION_REFRESH_WIDGETS
        }
        val operation = PendingIntent.getBroadcast(
            context,
            REFRESH_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                manager.canScheduleExactAlarms()
            ) {
                manager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAt,
                    operation
                )
            } else {
                manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAt,
                    operation
                )
            }
        }
    }

    private fun nextRefreshAtMillis(context: Context): Long {
        val now = Calendar.getInstance()
        val nowMinute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val today = DiaryDates.today()
        val nextMidnight = (now.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        var next = nextMidnight.timeInMillis
        val nowMillis = System.currentTimeMillis()

        EventRepository.from(context).allEvents()
            .filter { event -> event.date == today }
            .forEach { event ->
                val boundary = when {
                    event.type == ScheduleEventType.ALL_DAY -> 1440
                    event.type == ScheduleEventType.ALARM -> event.startMinute
                    event.type == ScheduleEventType.DEADLINE -> event.startMinute
                    else -> event.endMinute
                }
                if (boundary <= nowMinute || boundary >= 1440) return@forEach
                val candidate = (now.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, boundary / 60)
                    set(Calendar.MINUTE, boundary % 60)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                if (candidate > nowMillis && candidate < next) {
                    next = candidate
                }
            }
        return if (next > nowMillis) next else nowMillis + 60_000L
    }
}
