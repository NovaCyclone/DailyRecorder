package com.example.dailyrecorder

import android.content.res.ColorStateList
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.GridLayoutManager
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.DiaryRepository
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
 */
class CalendarActivity : BaseActivity() {

    companion object {
        private const val STATE_YEAR = "state_year"
        private const val STATE_MONTH = "state_month"
        private const val STATE_SELECTED_DATE = "state_selected_date"

        private const val DAYS_PER_WEEK = 7
        private const val CELL_COUNT = 42
    }

    private lateinit var binding: ActivityCalendarBinding
    private lateinit var repository: DiaryRepository
    private lateinit var adapter: CalendarDayAdapter

    private var displayYear = DiaryDates.MIN_YEAR
    private var displayMonth = 1
    private var selectedDate: String = DiaryDates.today()
    private var diaryDates: Set<String> = emptySet()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCalendarBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        repository = DiaryRepository.from(this)

        selectedDate = savedInstanceState?.getString(STATE_SELECTED_DATE)
            ?.takeIf(DiaryDates::isValid)
            ?: DiaryDates.today()

        restoreDisplayMonth(savedInstanceState)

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

        diaryDates = repository.listDates()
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
        applyAppearance()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
        diaryDates = repository.listDates()
        renderMonth()
        refreshSelectedDiaryCard()
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        styleMonthControls()
        AppearanceCards.styleCard(binding.selectedDiaryCard, this)
        AppearanceCards.styleCard(binding.selectedDiaryAddCard, this)
        ImageViewCompat.setImageTintList(
            binding.selectedDiaryAdd,
            ColorStateList.valueOf(AppearanceCards.contentColor(this))
        )
    }

    /** Month buttons use the card color as fill and the border color as stroke. */
    private fun styleMonthControls() {
        val content = AppearanceCards.contentColor(this)
        calendarNavButtons().forEach { button ->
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
                CalendarDay(
                    date = date,
                    dayOfMonth = dayOfMonth,
                    hasDiary = date in diaryDates,
                    isToday = date == today,
                    isSelected = date == selectedDate,
                    mood = moods[date]
                )
            } else {
                CalendarDay(
                    date = null,
                    dayOfMonth = 0,
                    hasDiary = false,
                    isToday = false,
                    isSelected = false,
                    mood = null
                )
            }
        }

        adapter.submitList(cells)
        updateNavigationState()
    }

    private fun refreshSelectedDiaryCard() {
        val entry = repository.entryFor(selectedDate)
        val hasEntry = entry != null
        // Future days cannot get a new diary entry yet.
        val isFuture = selectedDate > DiaryDates.today()
        binding.selectedDiaryCard.isVisible = hasEntry
        binding.selectedDiaryAddCard.isVisible = !hasEntry && !isFuture

        if (entry == null) return

        val isToday = entry.date == DiaryDates.today()
        binding.selectedDiaryDate.text = if (isToday) {
            getString(R.string.list_date_today, entry.displayDate)
        } else {
            entry.displayDate
        }
        binding.selectedDiaryTitle.text = entry.title.ifBlank {
            getString(R.string.calendar_untitled_diary)
        }
        binding.selectedDiaryWordCount.text = resources.getQuantityString(
            R.plurals.word_count,
            entry.wordCount,
            entry.wordCount
        )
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
