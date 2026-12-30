package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.GridLayoutManager
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.DiaryLockState
import com.example.dailyrecorder.data.DiaryRepository
import com.example.dailyrecorder.data.FortuneText
import com.example.dailyrecorder.data.ImportantEvent
import com.example.dailyrecorder.data.ImportantEventOccurrences
import com.example.dailyrecorder.data.ImportantEventRepository
import com.example.dailyrecorder.data.NoteCategoryStore
import com.example.dailyrecorder.databinding.ActivityCalendarBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.CalendarDay
import com.example.dailyrecorder.ui.CalendarDayAdapter
import com.example.dailyrecorder.ui.MutedTextStyler
import com.example.dailyrecorder.ui.ThemeUi
import kotlin.math.roundToInt

/**
 * Month calendar. Tapping a date shows that day's diary preview below the grid;
 * tapping the preview opens the diary in read-only or edit mode.
 *
 * The same screen also serves as the important-event calendar: when it is
 * opened with an event id, that class's days are highlighted and are the only
 * selectable days. Selecting one jumps straight to the day's diary.
 */
class CalendarActivity : BaseActivity() {

    companion object {
        private const val STATE_YEAR = "state_year"
        private const val STATE_MONTH = "state_month"
        private const val STATE_SELECTED_DATE = "state_selected_date"
        private const val EXTRA_EVENT_ID = "extra_event_id"
        private const val EXTRA_CATEGORY_ID = "extra_category_id"
        private const val EXTRA_CATEGORY_NAME = "extra_category_name"
        private const val EXTRA_CATEGORY_UNCATEGORIZED = "extra_category_uncategorized"

        private const val DAYS_PER_WEEK = 7
        private const val CELL_COUNT = 42

        /** Opens the calendar with one important event's dates highlighted. */
        fun openForEvent(context: Context, eventId: String) {
            val intent = Intent(context, CalendarActivity::class.java).apply {
                putExtra(EXTRA_EVENT_ID, eventId)
            }
            context.startActivity(intent)
        }

        /** Opens the calendar with one diary category's dates highlighted. */
        fun openForCategory(context: Context, categoryId: String, categoryName: String) {
            val intent = Intent(context, CalendarActivity::class.java).apply {
                putExtra(EXTRA_CATEGORY_ID, categoryId)
                putExtra(EXTRA_CATEGORY_NAME, categoryName)
            }
            context.startActivity(intent)
        }

        /** Opens the calendar with the uncategorized diaries highlighted. */
        fun openForUncategorized(context: Context) {
            val intent = Intent(context, CalendarActivity::class.java).apply {
                putExtra(EXTRA_CATEGORY_UNCATEGORIZED, true)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityCalendarBinding
    private lateinit var repository: DiaryRepository
    private lateinit var importantEventRepository: ImportantEventRepository
    private lateinit var categoryStore: NoteCategoryStore
    private lateinit var adapter: CalendarDayAdapter

    private var displayYear = DiaryDates.MIN_YEAR
    private var displayMonth = 1
    private var selectedDate: String = DiaryDates.today()
    private var diaryDates: Set<String> = emptySet()

    private var eventId: String? = null
    private var event: ImportantEvent? = null
    private var eventMode = false
    private var eventDates: Set<String> = emptySet()

    private var categoryId: String? = null
    private var categoryName: String = ""
    private var categoryUncategorized = false
    private var categoryMode = false
    private var categoryDates: Set<String> = emptySet()

    /** A filtered calendar shows only the highlighted days (event or category). */
    private val filterMode: Boolean
        get() = eventMode || categoryMode

    private val filterDates: Set<String>
        get() = if (eventMode) eventDates else categoryDates

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCalendarBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        repository = DiaryRepository.from(this)
        importantEventRepository = ImportantEventRepository.from(this)
        categoryStore = NoteCategoryStore.from(this, NoteCategoryStore.DIARY_ROOT)

        eventId = intent.getStringExtra(EXTRA_EVENT_ID)?.takeIf { id -> id.isNotBlank() }
        event = eventId?.let { id -> importantEventRepository.eventById(id) }
        if (eventId != null && event == null) {
            Toast.makeText(this, R.string.important_event_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        eventMode = event != null

        categoryId = intent.getStringExtra(EXTRA_CATEGORY_ID)?.takeIf { id -> id.isNotBlank() }
        categoryName = intent.getStringExtra(EXTRA_CATEGORY_NAME).orEmpty()
        categoryUncategorized = intent.getBooleanExtra(EXTRA_CATEGORY_UNCATEGORIZED, false)
        categoryMode = !eventMode && (categoryId != null || categoryUncategorized)
        if (categoryMode && categoryId != null && categoryStore.find(categoryId!!) == null) {
            Toast.makeText(this, R.string.note_category_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        selectedDate = savedInstanceState?.getString(STATE_SELECTED_DATE)
            ?.takeIf(DiaryDates::isValid)
            ?: DiaryDates.today()

        restoreDisplayMonth(savedInstanceState)
        if (eventMode) {
            refreshEventDates()
            if (savedInstanceState == null) {
                // Open on the latest month that actually contains the event.
                val latest = eventDates.maxOrNull()
                if (latest != null) {
                    displayYear = DiaryDates.yearOf(latest)
                    displayMonth = DiaryDates.monthNumber(latest)
                }
            }
        }
        if (categoryMode) {
            refreshCategoryDates()
            if (savedInstanceState == null) {
                // Open on the latest month that actually contains the category.
                val latest = categoryDates.maxOrNull()
                if (latest != null) {
                    displayYear = DiaryDates.yearOf(latest)
                    displayMonth = DiaryDates.monthNumber(latest)
                }
            }
        }

        setupToolbar()
        applyAppearance()
        setupWeekdayHeader()
        setupNavigation()

        adapter = CalendarDayAdapter { date -> selectDate(date) }
        binding.calendarGrid.layoutManager = GridLayoutManager(this, DAYS_PER_WEEK)
        binding.calendarGrid.adapter = adapter

        binding.selectedDiaryCard.setOnClickListener {
            val date = selectedDate
            if (repository.exists(date)) {
                DiaryActivity.open(
                    context = this,
                    date = date,
                    editMode = date == DiaryDates.today()
                )
            }
        }
        binding.selectedDiaryAddCard.setOnClickListener {
            val date = selectedDate
            if (!repository.exists(date)) {
                DiaryActivity.createNew(this, date)
            }
        }

        binding.calendarPreviewScroll.isVisible = !filterMode
        binding.eventCalendarHint.isVisible = filterMode
        updateCalendarHint()

        diaryDates = visibleDiaryDates()
        renderMonth()
        refreshSelectedDiaryCard()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(STATE_YEAR, displayYear)
        outState.putInt(STATE_MONTH, displayMonth)
        outState.putString(STATE_SELECTED_DATE, selectedDate)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || isDestroyed) return
        if (eventMode) {
            val id = eventId
            val loaded = id?.let { value -> importantEventRepository.eventById(value) }
            if (id != null && loaded == null) {
                // The class was deleted from the event editor.
                Toast.makeText(this, R.string.important_event_open_failed, Toast.LENGTH_SHORT)
                    .show()
                finish()
                return
            }
            event = loaded
            refreshEventDates()
            updateToolbarTitle()
            updateCalendarHint()
        }
        if (categoryMode) {
            val id = categoryId
            if (id != null && categoryStore.find(id) == null) {
                Toast.makeText(this, R.string.note_category_open_failed, Toast.LENGTH_SHORT)
                    .show()
                finish()
                return
            }
            refreshCategoryDates()
            updateToolbarTitle()
            updateCalendarHint()
        }
        applyAppearance()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
        diaryDates = visibleDiaryDates()
        renderMonth()
        refreshSelectedDiaryCard()
    }

    /** Main calendar dates, excluding entries of a hidden category. */
    private fun visibleDiaryDates(): Set<String> =
        repository.listDates().filterTo(mutableSetOf()) { date ->
            categoryStore.resolve(repository.readCategory(date))?.hidden != true
        }

    private fun refreshEventDates() {
        val id = eventId ?: run {
            eventDates = emptySet()
            return
        }
        val hiddenCategories = categoryStore.categories()
            .filter { category -> category.hidden }
            .mapTo(mutableSetOf()) { category -> category.id }
        eventDates = ImportantEventOccurrences.diaryDates(
            eventId = id,
            diaryRepository = repository,
            importantEventRepository = importantEventRepository,
            hiddenCategoryIds = hiddenCategories
        )
    }

    private fun refreshCategoryDates() {
        if (!categoryMode) return
        val id = categoryId
        val hiddenCategory = id?.let { categoryIdValue -> categoryStore.find(categoryIdValue)?.hidden }
        categoryDates = repository.datesInCategory(includeHidden = hiddenCategory == true) { reference ->
            val resolved = categoryStore.resolve(reference)
            if (categoryUncategorized) {
                resolved == null
            } else {
                resolved != null && resolved.id == id
            }
        }
    }

    private fun updateCalendarHint() {
        when {
            eventMode -> binding.eventCalendarHint.setText(
                if (eventDates.isEmpty()) {
                    R.string.important_event_calendar_empty_hint
                } else {
                    R.string.important_event_calendar_hint
                }
            )

            categoryMode -> binding.eventCalendarHint.setText(
                if (categoryDates.isEmpty()) {
                    R.string.note_category_calendar_empty_hint
                } else {
                    R.string.note_category_calendar_hint
                }
            )
        }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        styleMonthControls()
        AppearanceCards.styleCard(binding.selectedDiaryCard, this)
        AppearanceCards.styleCard(binding.selectedDiaryAddCard, this)
        AppearanceCards.styleCard(binding.selectedFortuneCard, this)
        ImageViewCompat.setImageTintList(
            binding.selectedDiaryAdd,
            ColorStateList.valueOf(AppearanceCards.contentColor(this))
        )
        ImageViewCompat.setImageTintList(
            binding.selectedFortuneIcon,
            ColorStateList.valueOf(AppearanceCards.subtitleColor(this))
        )
    }

    /** Month buttons use the card color as fill and the border color as stroke. */
    private fun styleMonthControls() {
        val content = AppearanceCards.contentColor(this)
        calendarNavButtons().forEach { button ->
            button.background = AppearanceCards.roundedRippleButton(this, radiusDp = 20f)
            ImageViewCompat.setImageTintList(
                button,
                ColorStateList.valueOf(content)
            )
        }
        binding.monthLabel.background = AppearanceCards.roundedButton(this, radiusDp = 20f)
        binding.monthLabel.setTextColor(content)
        binding.monthLabel.setPadding(dp(12), dp(6), dp(12), dp(6))
    }

    private fun calendarNavButtons(): List<ImageView> = listOf(
        binding.prevYearButton,
        binding.prevMonthButton,
        binding.nextMonthButton,
        binding.nextYearButton
    )

    private fun restoreDisplayMonth(savedInstanceState: Bundle?) {
        val restoredYear = savedInstanceState?.getInt(STATE_YEAR) ?: 0
        val restoredMonth = savedInstanceState?.getInt(STATE_MONTH) ?: 0
        if (restoredYear in DiaryDates.MIN_YEAR..DiaryDates.MAX_YEAR && restoredMonth in 1..12) {
            displayYear = restoredYear
            displayMonth = restoredMonth
            return
        }

        displayYear = DiaryDates.yearOf(selectedDate)
            .coerceIn(DiaryDates.MIN_YEAR, DiaryDates.MAX_YEAR)
        displayMonth = DiaryDates.monthNumber(selectedDate).coerceIn(1, 12)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        updateToolbarTitle()
    }

    private fun updateToolbarTitle() {
        when {
            eventMode -> {
                binding.toolbar.title = event?.name?.takeIf { name -> name.isNotBlank() }
                    ?: getString(R.string.important_event_untitled)
                binding.toolbar.subtitle = getString(R.string.important_event_calendar_title)
            }

            categoryMode -> {
                binding.toolbar.title = if (categoryUncategorized) {
                    getString(R.string.note_category_uncategorized)
                } else {
                    categoryStore.find(categoryId.orEmpty())?.name
                        ?.takeIf { name -> name.isNotBlank() }
                        ?: categoryName
                }
                binding.toolbar.subtitle = getString(R.string.note_category_calendar_title)
            }
        }
    }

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

    private fun selectDate(date: String) {
        if (!DiaryDates.isValid(date)) return
        if (filterMode) {
            if (date !in filterDates) return
            DiaryActivity.open(
                context = this,
                date = date,
                editMode = date == DiaryDates.today()
            )
            return
        }
        selectedDate = date
        displayYear = DiaryDates.yearOf(date)
        displayMonth = DiaryDates.monthNumber(date)
        renderMonth()
        refreshSelectedDiaryCard()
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
        val moods = repository.moodsInMonth(displayYear, displayMonth)

        val cells = (0 until CELL_COUNT).map { index ->
            val dayOfMonth = index - offset + 1
            if (dayOfMonth in 1..daysInMonth) {
                val date = DiaryDates.dateOf(displayYear, displayMonth, dayOfMonth)
                val isFilterDay = filterMode && date in filterDates
                CalendarDay(
                    date = date,
                    dayOfMonth = dayOfMonth,
                    // The filtered calendar shows the no-diary style on every
                    // day without a highlight, even if that day has a diary.
                    hasDiary = if (filterMode) isFilterDay else date in diaryDates,
                    isToday = date == today,
                    isSelected = !filterMode && date == selectedDate,
                    mood = if (filterMode) {
                        if (isFilterDay) moods[date] else null
                    } else {
                        moods[date]
                    },
                    isHighlighted = isFilterDay,
                    isSelectable = !filterMode || isFilterDay
                )
            } else {
                CalendarDay(
                    date = null,
                    dayOfMonth = 0,
                    hasDiary = false,
                    isToday = false,
                    isSelected = false,
                    mood = null,
                    isSelectable = false
                )
            }
        }

        adapter.submitList(cells)
        updateNavigationState()
    }

    private fun refreshSelectedDiaryCard() {
        if (filterMode) {
            // A filtered calendar only highlights dates; the diary preview,
            // fortune and "new diary" cards belong to the normal calendar.
            binding.selectedDiaryCard.isVisible = false
            binding.selectedFortuneCard.isVisible = false
            binding.selectedDiaryAddCard.isVisible = false
            return
        }

        val entry = repository.entryFor(selectedDate)
        val hasEntry = entry != null
        val isHidden = repository.readState(selectedDate) == DiaryLockState.HIDDEN
        // Future days cannot get a new diary entry yet, and a hidden day must
        // not expose a "new diary" shortcut that would reveal its existence.
        val isFuture = selectedDate > DiaryDates.today()
        binding.selectedDiaryCard.isVisible = hasEntry
        binding.selectedDiaryAddCard.isVisible = !hasEntry && !isFuture && !isHidden

        // The drawn fortune belongs below the diary card, so it is only shown
        // for days that actually have a diary.
        val fortune = if (hasEntry) repository.readFortune(selectedDate) else null
        binding.selectedFortuneCard.isVisible = fortune != null
        if (entry == null) return

        if (fortune != null) {
            binding.selectedFortuneLabel.setTextColor(AppearanceCards.subtitleColor(this))
            binding.selectedFortuneText.setTextColor(AppearanceCards.contentColor(this))
            binding.selectedFortuneText.text = FortuneText.withLineBreaks(fortune)
        }

        val isToday = entry.date == DiaryDates.today()
        binding.selectedDiaryDate.text = if (isToday) {
            getString(R.string.list_date_today, entry.displayDate)
        } else {
            entry.displayDate
        }
        binding.selectedDiaryTitle.text = entry.title.ifBlank {
            getString(R.string.calendar_untitled_diary)
        }
        binding.selectedDiaryWordCount.text = if (entry.security == DiaryLockState.LOCKED) {
            getString(R.string.diary_locked_word_count)
        } else {
            resources.getQuantityString(
                R.plurals.word_count,
                entry.wordCount,
                entry.wordCount
            )
        }
        binding.selectedDiaryDate.setTextColor(AppearanceCards.subtitleColor(this))
        binding.selectedDiaryTitle.setTextColor(AppearanceCards.contentColor(this))
        binding.selectedDiaryWordCount.setTextColor(AppearanceCards.mutedContentColor(this))
        binding.selectedDiaryCard.contentDescription = resources.getQuantityString(
            R.plurals.diary_item_content_description,
            entry.wordCount,
            entry.displayDate,
            binding.selectedDiaryTitle.text,
            entry.wordCount
        )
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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
