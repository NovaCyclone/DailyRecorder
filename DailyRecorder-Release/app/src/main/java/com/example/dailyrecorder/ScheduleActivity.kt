package com.example.dailyrecorder

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.dailyrecorder.alarm.ScheduleAlarmScheduler
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.EventRepository
import com.example.dailyrecorder.data.LastViewStore
import com.example.dailyrecorder.data.ScheduleEvent
import com.example.dailyrecorder.data.ScheduleEventType
import com.example.dailyrecorder.databinding.ActivityScheduleBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.EventLaneLayout
import com.example.dailyrecorder.ui.EventPlacement
import com.example.dailyrecorder.ui.EventListAdapter
import com.example.dailyrecorder.ui.MutedTextStyler
import com.example.dailyrecorder.ui.ScheduleDay
import com.example.dailyrecorder.ui.ScheduleDayAdapter
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.example.dailyrecorder.widget.ScheduleWidgetUpdater
import java.util.Calendar
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Schedule screen with an iOS-style month picker and a 24-hour day timeline.
 *
 * The month view shows event names under each date. Tapping a date opens the
 * day view, where events are painted as colored blocks between their start and
 * end times.
 */
class ScheduleActivity : BaseActivity() {

    private enum class Mode { MONTH, DAY, EVENT }

    private companion object {
        private const val STATE_YEAR = "state_year"
        private const val STATE_MONTH = "state_month"
        private const val STATE_SELECTED_DATE = "state_selected_date"
        private const val STATE_MODE = "state_mode"

        private const val DAYS_PER_WEEK = 7
        private const val CELL_COUNT = 42

        private const val HOUR_HEIGHT_DP = 64
        private const val TIME_COLUMN_DP = 56

        /** Past events pulled into the list per tap on the chevron. */
        private const val PAST_PAGE_SIZE = 5
    }

    private lateinit var binding: ActivityScheduleBinding
    private lateinit var repository: EventRepository
    private lateinit var adapter: ScheduleDayAdapter
    private lateinit var eventListAdapter: EventListAdapter

    private var displayYear = DiaryDates.MIN_YEAR
    private var displayMonth = 1
    private var selectedDate: String? = null
    private var mode = Mode.MONTH
    private var eventsByDate: Map<String, List<ScheduleEvent>> = emptyMap()
    private var dayRenderToken = 0
    private var pastVisibleCount = 0
    private var pastEventCount = 0

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            handleBack()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityScheduleBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        repository = EventRepository.from(this)

        restoreState(savedInstanceState)

        setupToolbar()
        applyAppearance()
        setupWeekdayHeader()
        setupNavigation()

        adapter = ScheduleDayAdapter { date -> showDay(date) }
        binding.scheduleGrid.layoutManager = GridLayoutManager(this, DAYS_PER_WEEK)
        binding.scheduleGrid.adapter = adapter

        eventListAdapter = EventListAdapter { event -> openEventEditor(event) }
        binding.eventList.layoutManager = LinearLayoutManager(this)
        binding.eventList.adapter = eventListAdapter

        binding.earlierBar.setOnClickListener { showEarlierEvents() }

        loadEvents()
        applyMode()
        onBackPressedDispatcher.addCallback(this, backCallback)
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        val hasBackground = BackgroundUi.apply(
            this,
            binding.backgroundImage,
            binding.backgroundScrim
        )
        loadEvents()
        applyMode()
        styleSelectedDateForBackground(hasBackground)
        ScheduleAlarmScheduler.sync(this)
        ScheduleWidgetUpdater.updateAll(this)
    }

    override fun onPause() {
        LastViewStore.saveScheduleView(this, mode.name, selectedDate)
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(STATE_YEAR, displayYear)
        outState.putInt(STATE_MONTH, displayMonth)
        outState.putString(STATE_SELECTED_DATE, selectedDate)
        outState.putString(STATE_MODE, mode.name)
        super.onSaveInstanceState(outState)
    }

    private fun restoreState(savedInstanceState: Bundle?) {
        val today = DiaryDates.today()
        val todayYear = DiaryDates.yearOf(today)
            .coerceIn(DiaryDates.MIN_YEAR, DiaryDates.MAX_YEAR)
        val todayMonth = DiaryDates.monthNumber(today).coerceIn(1, 12)
        val restoredYear = savedInstanceState?.getInt(STATE_YEAR) ?: 0
        val restoredMonth = savedInstanceState?.getInt(STATE_MONTH) ?: 0
        if (savedInstanceState != null &&
            restoredYear in DiaryDates.MIN_YEAR..DiaryDates.MAX_YEAR &&
            restoredMonth in 1..12
        ) {
            displayYear = restoredYear
            displayMonth = restoredMonth
        } else {
            displayYear = todayYear
            displayMonth = todayMonth
        }

        val storedView = if (savedInstanceState == null) {
            LastViewStore.scheduleView(this)
        } else {
            null
        }

        // Entering the schedule always selects today; a restored instance keeps
        // the date the user was looking at before the configuration change.
        selectedDate = savedInstanceState?.getString(STATE_SELECTED_DATE)
            ?.takeIf(DiaryDates::isValid)
            ?: today
        mode = savedInstanceState?.getString(STATE_MODE)
            ?.let { stored -> runCatching { Mode.valueOf(stored) }.getOrNull() }
            ?: storedView?.let { stored -> runCatching { Mode.valueOf(stored) }.getOrNull() }
            ?: Mode.MONTH

        if (savedInstanceState == null) {
            // A remembered day view still opens on today's date.
            displayYear = todayYear
            displayMonth = todayMonth
        }
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { handleBack() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_view -> {
                    toggleViewMode()
                    true
                }

                R.id.action_new -> {
                    openEventEditor()
                    true
                }

                else -> false
            }
        }
    }

    private fun applyAppearance() {
        val earlierText = AppearanceCards.mutedContentColor(this)
        binding.earlierLabel.setTextColor(earlierText)
        ImageViewCompat.setImageTintList(
            binding.earlierIcon,
            ColorStateList.valueOf(earlierText)
        )
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        styleMonthControls()
    }

    private fun handleBack() {
        if (mode == Mode.DAY) {
            // The day view is nested under the month view.
            mode = Mode.MONTH
            applyMode()
        } else {
            // Month view and event view are siblings: back leaves the schedule.
            finish()
        }
    }

    private fun showDay(date: String) {
        if (!DiaryDates.isValid(date)) return
        selectedDate = date
        displayYear = DiaryDates.yearOf(date)
        displayMonth = DiaryDates.monthNumber(date)
        mode = Mode.DAY
        applyMode()
    }

    private fun applyMode() {
        binding.monthContainer.isVisible = mode == Mode.MONTH
        binding.dayContainer.isVisible = mode == Mode.DAY
        binding.eventContainer.isVisible = mode == Mode.EVENT
        updateViewAction()
        when (mode) {
            Mode.MONTH -> {
                // Cancel any pending day-timeline work before hiding it.
                dayRenderToken++
                renderMonth()
            }

            Mode.DAY -> renderDay()
            Mode.EVENT -> renderEventList()
        }
        LastViewStore.saveScheduleView(this, mode.name, selectedDate)
    }

    private fun showMonthView() {
        mode = Mode.MONTH
        applyMode()
    }

    private fun showEventView() {
        mode = Mode.EVENT
        applyMode()
    }

    /** The toolbar view button shows the view it will switch to. */
    private fun updateViewAction() {
        val item = binding.toolbar.menu.findItem(R.id.action_view) ?: return
        if (mode == Mode.EVENT) {
            item.setTitle(R.string.schedule_view_month)
            item.icon = ContextCompat.getDrawable(this, R.drawable.ic_calendar)
        } else {
            item.setTitle(R.string.schedule_view_events)
            item.icon = ContextCompat.getDrawable(this, R.drawable.ic_list)
        }
        ThemeUi.styleMenu(this, binding.toolbar)
    }

    /** The toolbar view button toggles directly between month and event view. */
    private fun toggleViewMode() {
        if (mode == Mode.EVENT) {
            showMonthView()
        } else {
            showEventView()
        }
    }

    private fun renderEventList() {
        val today = DiaryDates.today()
        val currentMinute = currentMinuteOfDay()
        val allEvents = eventsByDate.values.flatten()

        // Past events are kept newest first so each tap extends the list by the
        // five events right before the ones already shown.
        val past = allEvents
            .filter { event -> event.isPast(today, currentMinute) }
            .sortedWith(
                compareByDescending<ScheduleEvent> { event -> event.date }
                    .thenByDescending { event -> event.startMinute }
                    .thenByDescending { event -> event.endMinute }
            )
        val upcoming = allEvents
            .filter { event -> !event.isPast(today, currentMinute) }
            .sortedWith(
                compareBy<ScheduleEvent> { event -> event.date }
                    .thenBy { event -> event.startMinute }
                    .thenBy { event -> event.endMinute }
            )

        pastEventCount = past.size
        val shownPast = past
            .take(pastVisibleCount.coerceAtMost(past.size))
            .sortedWith(
                compareBy<ScheduleEvent> { event -> event.date }
                    .thenBy { event -> event.startMinute }
                    .thenBy { event -> event.endMinute }
            )

        val events = shownPast + upcoming
        eventListAdapter.submitList(events)
        if (eventListAdapter.itemCount > 0) {
            eventListAdapter.notifyItemRangeChanged(0, eventListAdapter.itemCount)
        }
        binding.eventEmpty.isVisible = events.isEmpty() && pastEventCount == 0
        updateEarlierBar()
    }

    /** One more page of past events, until there are none left. */
    private fun showEarlierEvents() {
        if (pastVisibleCount >= pastEventCount) return
        pastVisibleCount = (pastVisibleCount + PAST_PAGE_SIZE).coerceAtMost(pastEventCount)
        renderEventList()
    }

    private fun updateEarlierBar() {
        // Nothing to pull in: the bar stays out of the way entirely.
        binding.earlierBar.isVisible = pastEventCount > 0
        val hasMore = pastVisibleCount < pastEventCount
        binding.earlierIcon.isVisible = hasMore
        binding.earlierLabel.isVisible = !hasMore
        binding.earlierBar.isClickable = hasMore
        binding.earlierBar.isFocusable = hasMore
        binding.earlierBar.contentDescription = if (hasMore) {
            getString(R.string.schedule_show_earlier)
        } else {
            null
        }
    }

    private fun currentMinuteOfDay(): Int {
        val calendar = Calendar.getInstance()
        return calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
    }

    /** All-day events stay relevant for the whole day; timed events end first. */
    private fun ScheduleEvent.isPast(today: String, currentMinute: Int): Boolean {
        if (date < today) return true
        if (date > today) return false
        return when (type) {
            ScheduleEventType.ALL_DAY -> false
            ScheduleEventType.TIMED -> endMinute <= currentMinute
            ScheduleEventType.ALARM -> startMinute < currentMinute
            ScheduleEventType.DEADLINE -> startMinute < currentMinute
        }
    }

    private fun openEventEditor(event: ScheduleEvent? = null) {
        if (event != null) {
            EventEditActivity.edit(this, event.id)
            return
        }
        val date = selectedDate ?: DiaryDates.today()
        selectedDate = date
        displayYear = DiaryDates.yearOf(date)
        displayMonth = DiaryDates.monthNumber(date)
        EventEditActivity.createNew(this, date)
    }

    private fun loadEvents() {
        eventsByDate = repository.events().groupBy { event -> event.date }
    }

    // ---------------------------------------------------------------------
    // Month view
    // ---------------------------------------------------------------------

    private fun setupWeekdayHeader() {
        val labels = resources.getStringArray(R.array.calendar_weekdays)
        val verticalPadding = dp(8)
        labels.forEach { label ->
            val cell = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, verticalPadding, 0, verticalPadding)
            }
            MutedTextStyler.applyMuted(cell, this)
            binding.weekdayHeader.addView(
                cell,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
    }

    private fun setupNavigation() {
        binding.prevYearButton.setOnClickListener { shiftMonth(-12) }
        binding.prevMonthButton.setOnClickListener { shiftMonth(-1) }
        binding.nextMonthButton.setOnClickListener { shiftMonth(1) }
        binding.nextYearButton.setOnClickListener { shiftMonth(12) }
    }

    private fun shiftMonth(months: Int) {
        val minIndex = DiaryDates.MIN_YEAR * 12
        val maxIndex = DiaryDates.MAX_YEAR * 12 + 11
        val currentIndex = displayYear * 12 + (displayMonth - 1)
        val targetIndex = (currentIndex + months).coerceIn(minIndex, maxIndex)

        displayYear = targetIndex / 12
        displayMonth = targetIndex % 12 + 1
        renderMonth()
    }

    private fun renderMonth() {
        binding.monthLabel.text = getString(
            R.string.calendar_year_month,
            displayYear,
            displayMonth
        )

        val offset = DiaryDates.firstWeekdayOffsetMonday(displayYear, displayMonth)
        val daysInMonth = DiaryDates.daysInMonth(displayYear, displayMonth)
        val today = DiaryDates.today()

        val cells = (0 until CELL_COUNT).map { index ->
            val dayOfMonth = index - offset + 1
            if (dayOfMonth in 1..daysInMonth) {
                val date = DiaryDates.dateOf(displayYear, displayMonth, dayOfMonth)
                ScheduleDay(
                    date = date,
                    dayOfMonth = dayOfMonth,
                    isToday = date == today,
                    isSelected = date == selectedDate,
                    events = eventsByDate[date].orEmpty()
                )
            } else {
                ScheduleDay(
                    date = null,
                    dayOfMonth = 0,
                    isToday = false
                )
            }
        }

        adapter.submitList(cells)
        // Rebind so card / border color changes also reach existing cells.
        if (adapter.itemCount > 0) {
            adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
        updateNavigationState()
    }

    private fun updateNavigationState() {
        setNavigationEnabled(
            binding.prevMonthButton,
            displayYear > DiaryDates.MIN_YEAR || displayMonth > 1
        )
        setNavigationEnabled(binding.prevYearButton, displayYear > DiaryDates.MIN_YEAR)
        setNavigationEnabled(
            binding.nextMonthButton,
            displayYear < DiaryDates.MAX_YEAR || displayMonth < 12
        )
        setNavigationEnabled(binding.nextYearButton, displayYear < DiaryDates.MAX_YEAR)
    }

    private fun setNavigationEnabled(button: View, enabled: Boolean) {
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.35f
    }

    // ---------------------------------------------------------------------
    // Day view
    // ---------------------------------------------------------------------

    private fun renderDay() {
        val date = selectedDate ?: return
        val displayDate = DiaryDates.displayWithWeekday(date)
        binding.selectedDateText.text = if (date == DiaryDates.today()) {
            getString(R.string.list_date_today, displayDate)
        } else {
            displayDate
        }

        val events = eventsByDate[date].orEmpty()
        val allDayEvents = events.filter { event -> event.isAllDay }
        val timedEvents = events.filter { event -> event.type == ScheduleEventType.TIMED }
        val pointEvents = events.filter { event -> event.isPointEvent }
        updateAllDayRow(allDayEvents)
        buildTimeline(allDayEvents, timedEvents, pointEvents)
    }

    private fun updateAllDayRow(events: List<ScheduleEvent>) {
        binding.allDayRow.isVisible = events.isNotEmpty()
        binding.allDayChips.removeAllViews()
        if (events.isEmpty()) return

        val density = resources.displayMetrics.density
        events.forEach { event ->
            val chip = TextView(this).apply {
                text = event.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(ThemePalette.contrastOn(event.color))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(8), dp(4), dp(8), dp(4))
                background = GradientDrawable().apply {
                    cornerRadius = 8 * density
                    setColor(AppearanceCards.alphaOrOpaque(this@ScheduleActivity, event.color, 0xB3))
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(6)
                }
                contentDescription = getString(
                    R.string.event_all_day_content_description,
                    event.name
                )
                setOnClickListener { openEventEditor(event) }
            }
            binding.allDayChips.addView(chip)
        }
    }

    private fun buildTimeline(
        allDayEvents: List<ScheduleEvent>,
        timedEvents: List<ScheduleEvent>,
        pointEvents: List<ScheduleEvent>
    ) {
        val token = ++dayRenderToken
        val hourHeight = dp(HOUR_HEIGHT_DP)
        val timeColumn = dp(TIME_COLUMN_DP)
        val contentHeight = hourHeight * 24
        val lineColor = ContextCompat.getColor(this, R.color.card_stroke)
        val secondaryColor = MutedTextStyler.mutedColor(this)

        binding.dayTimeline.removeAllViews()
        binding.dayTimeline.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            contentHeight
        )

        // All-day events tint the whole day behind the hour grid.
        allDayEvents.forEach { event ->
            val band = View(this).apply {
                setBackgroundColor(ColorUtils.setAlphaComponent(event.color, 0x33))
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    contentHeight
                ).apply {
                    leftMargin = timeColumn + dp(8)
                    rightMargin = dp(8)
                }
            }
            binding.dayTimeline.addView(band)
        }

        val divider = View(this).apply {
            setBackgroundColor(lineColor)
            layoutParams = FrameLayout.LayoutParams(dp(1), contentHeight).apply {
                leftMargin = timeColumn
            }
        }
        binding.dayTimeline.addView(divider)

        for (hour in 0..23) {
            val row = FrameLayout(this)
            row.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                hourHeight
            ).apply {
                topMargin = hour * hourHeight
            }

            val line = View(this).apply {
                setBackgroundColor(lineColor)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(1)
                ).apply {
                    leftMargin = timeColumn
                }
            }
            row.addView(line)

            val label = TextView(this).apply {
                text = String.format(Locale.US, "%02d:00", hour)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(secondaryColor)
                gravity = Gravity.TOP or Gravity.END
                layoutParams = FrameLayout.LayoutParams(
                    timeColumn,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    rightMargin = dp(8)
                }
            }
            row.addView(label)
            binding.dayTimeline.addView(row)
        }

        binding.dayTimeline.post {
            renderDayEventMarks(
                token = token,
                timedEvents = timedEvents,
                pointEvents = pointEvents,
                timeColumn = timeColumn,
                hourHeight = hourHeight,
                attempt = 0
            )
        }

        val firstStart = (timedEvents + pointEvents)
            .minOfOrNull { event -> event.startMinute }
        val scrollTarget = if (firstStart != null) {
            max(0, (firstStart / 60f * hourHeight).roundToInt() - hourHeight)
        } else {
            8 * hourHeight
        }
        binding.dayScroll.post {
            if (token == dayRenderToken) {
                binding.dayScroll.scrollTo(0, scrollTarget)
            }
        }
    }

    private fun renderDayEventMarks(
        token: Int,
        timedEvents: List<ScheduleEvent>,
        pointEvents: List<ScheduleEvent>,
        timeColumn: Int,
        hourHeight: Int,
        attempt: Int
    ) {
        if (token != dayRenderToken) return
        val timelineWidth = binding.dayTimeline.width
        if (timelineWidth <= 0) {
            if (attempt < 3) {
                binding.dayTimeline.post {
                    renderDayEventMarks(
                        token,
                        timedEvents,
                        pointEvents,
                        timeColumn,
                        hourHeight,
                        attempt + 1
                    )
                }
            }
            return
        }

        // Timed blocks and point markers (alarm / deadline) share the same lane
        // layout, so a marker that falls during another event also moves to the
        // side. Very short events still render at least 28dp high. Treat that
        // visual height as an overlap so back-to-back short labels do not
        // draw on top of each other.
        val minimumVisualMinutes = ceil(dp(28) * 60.0 / hourHeight)
            .toInt()
            .coerceAtLeast(1)
        val placements = EventLaneLayout.place(
            timedEvents + pointEvents,
            minimumVisualMinutes
        )
        addEventBlocks(
            placements.filter { placement -> placement.event.type == ScheduleEventType.TIMED },
            timeColumn,
            hourHeight,
            timelineWidth
        )
        addPointMarkers(
            placements.filter { placement -> placement.event.isPointEvent },
            timeColumn,
            hourHeight,
            timelineWidth
        )
    }

    private fun addEventBlocks(
        placements: List<EventPlacement>,
        timeColumn: Int,
        hourHeight: Int,
        timelineWidth: Int
    ) {
        val availableWidth = (timelineWidth - timeColumn - dp(16))
            .coerceAtLeast(dp(80))

        placements.forEach { placement ->
            val event = placement.event
            val color = event.color
            val top = (event.startMinute / 60f * hourHeight).roundToInt()
            val exactHeight =
                ((event.endMinute - event.startMinute) / 60f * hourHeight).roundToInt()
            val blockHeight = max(dp(28), exactHeight)
            val laneWidth = availableWidth / placement.laneCount
            // Never let the minimum width push a block into the next lane.
            val blockWidth = (laneWidth - dp(4))
                .coerceAtLeast(dp(16))
                .coerceAtMost(laneWidth)
            val left = timeColumn + dp(8) + placement.lane * laneWidth

            val showTime = blockHeight >= dp(48)
            val block = TextView(this).apply {
                text = if (showTime) {
                    event.name + "\n" + event.timeRangeLabel
                } else {
                    event.name
                }
                setTextSize(
                    TypedValue.COMPLEX_UNIT_SP,
                    if (showTime) 12f else 11f
                )
                maxLines = if (showTime) 2 else 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.TOP or Gravity.START
                setTextColor(ThemePalette.contrastOn(color))
                setLineSpacing(0f, 1.05f)
                setPadding(dp(8), dp(6), dp(8), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(8).toFloat()
                    setColor(AppearanceCards.alphaOrOpaque(this@ScheduleActivity, color, 0xB3))
                }
                contentDescription = getString(
                    R.string.event_block_content_description,
                    event.name,
                    event.startLabel,
                    event.endLabel
                )
                setOnClickListener { openEventEditor(event) }
            }

            binding.dayTimeline.addView(
                block,
                FrameLayout.LayoutParams(blockWidth, blockHeight).apply {
                    leftMargin = left
                    topMargin = top
                }
            )
        }
    }

    private fun addPointMarkers(
        placements: List<EventPlacement>,
        timeColumn: Int,
        hourHeight: Int,
        timelineWidth: Int
    ) {
        if (placements.isEmpty()) return
        val availableWidth = (timelineWidth - timeColumn - dp(16))
            .coerceAtLeast(dp(80))
        val maxLabelTop = (hourHeight * 24 - dp(28)).coerceAtLeast(0)

        placements.forEach { placement ->
            val event = placement.event
            val color = event.color
            val top = (event.startMinute / 60f * hourHeight).roundToInt()
            val laneWidth = availableWidth / placement.laneCount
            val markerWidth = (laneWidth - dp(4))
                .coerceAtLeast(dp(12))
                .coerceAtMost(laneWidth)
            val left = timeColumn + dp(8) + placement.lane * laneWidth

            val line = View(this).apply {
                setBackgroundColor(AppearanceCards.alphaOrOpaque(this@ScheduleActivity, color, 0xB3))
                layoutParams = FrameLayout.LayoutParams(
                    markerWidth,
                    dp(2)
                ).apply {
                    leftMargin = left
                    topMargin = top
                }
                setOnClickListener { openEventEditor(event) }
            }
            binding.dayTimeline.addView(line)

            val label = TextView(this).apply {
                text = event.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(ThemePalette.contrastOn(color))
                setPadding(dp(6), dp(2), dp(6), dp(2))
                background = GradientDrawable().apply {
                    cornerRadius = dp(6).toFloat()
                    setColor(AppearanceCards.alphaOrOpaque(this@ScheduleActivity, color, 0xB3))
                }
                contentDescription = getString(
                    if (event.type == ScheduleEventType.ALARM) {
                        R.string.event_alarm_content_description
                    } else {
                        R.string.event_deadline_content_description
                    },
                    event.name,
                    event.startLabel
                )
                setOnClickListener { openEventEditor(event) }
            }
            binding.dayTimeline.addView(
                label,
                FrameLayout.LayoutParams(
                    markerWidth,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    leftMargin = left
                    topMargin = (top + dp(2)).coerceIn(0, maxLabelTop)
                }
            )
        }
    }

    // ---------------------------------------------------------------------
    // Background / theme styling
    // ---------------------------------------------------------------------

    private fun monthNavButtons(): List<ImageView> = listOf(
        binding.prevYearButton,
        binding.prevMonthButton,
        binding.nextMonthButton,
        binding.nextYearButton
    )

    /** Month title and arrows: card-color fill with the selected border color. */
    private fun styleMonthControls() {
        val content = AppearanceCards.contentColor(this)
        monthNavButtons().forEach { button ->
            button.background = AppearanceCards.roundedRippleButton(this, radiusDp = 24f)
            ImageViewCompat.setImageTintList(
                button,
                ColorStateList.valueOf(content)
            )
        }
        binding.monthLabel.background = AppearanceCards.roundedButton(this, radiusDp = 20f)
        binding.monthLabel.setTextColor(content)
        binding.monthLabel.setPadding(dp(12), dp(6), dp(12), dp(6))
    }

    /** The selected-date label in the day view keeps the overlay chip. */
    private fun styleSelectedDateForBackground(hasBackground: Boolean) {
        if (hasBackground) {
            binding.selectedDateText.setBackgroundResource(R.drawable.bg_overlay_chip)
            binding.selectedDateText.setTextColor(Color.BLACK)
            binding.selectedDateText.setPadding(dp(10), dp(6), dp(10), dp(6))
        } else {
            binding.selectedDateText.background = null
            binding.selectedDateText.setTextColor(
                ContextCompat.getColor(this, R.color.ink)
            )
            binding.selectedDateText.setPadding(0, 0, 0, 0)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
