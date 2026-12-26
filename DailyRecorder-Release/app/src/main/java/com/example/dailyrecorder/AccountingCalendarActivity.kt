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
import com.example.dailyrecorder.data.AccountingChartStats
import com.example.dailyrecorder.data.AccountingEntry
import com.example.dailyrecorder.data.AccountingRepository
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.databinding.ActivityAccountingCalendarBinding
import com.example.dailyrecorder.databinding.ItemAccountingCalendarEntryBinding
import com.example.dailyrecorder.ui.AccountingCalendarDay
import com.example.dailyrecorder.ui.AccountingCalendarDayAdapter
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.MutedTextStyler
import com.example.dailyrecorder.ui.ThemeUi
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Month calendar of the accounting screen. Every day shows its total spending
 * under the date; tapping a day lists that day's bills below the grid.
 *
 * The layout and styling mirror the diary calendar.
 */
class AccountingCalendarActivity : BaseActivity() {

    companion object {
        private const val STATE_YEAR = "state_year"
        private const val STATE_MONTH = "state_month"
        private const val STATE_SELECTED_DATE = "state_selected_date"

        private const val DAYS_PER_WEEK = 7
        private const val CELL_COUNT = 42
    }

    private lateinit var binding: ActivityAccountingCalendarBinding
    private lateinit var repository: AccountingRepository
    private lateinit var adapter: AccountingCalendarDayAdapter

    private var displayYear = DiaryDates.MIN_YEAR
    private var displayMonth = 1
    private var selectedDate: String = DiaryDates.today()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAccountingCalendarBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        repository = AccountingRepository.from(this)

        selectedDate = savedInstanceState?.getString(STATE_SELECTED_DATE)
            ?.takeIf(DiaryDates::isValid)
            ?: DiaryDates.today()

        restoreDisplayMonth(savedInstanceState)
        setupToolbar()
        setupWeekdayHeader()
        setupNavigation()
        applyAppearance()

        adapter = AccountingCalendarDayAdapter { date -> selectDate(date) }
        binding.calendarGrid.layoutManager = GridLayoutManager(this, DAYS_PER_WEEK)
        binding.calendarGrid.adapter = adapter

        binding.newEntryCard.setOnClickListener { openNewEntry() }

        renderMonth()
        refreshSelectedDay()
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
        renderMonth()
        refreshSelectedDay()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(STATE_YEAR, displayYear)
        outState.putInt(STATE_MONTH, displayMonth)
        outState.putString(STATE_SELECTED_DATE, selectedDate)
        super.onSaveInstanceState(outState)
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

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        styleMonthControls()
        AppearanceCards.styleCard(binding.selectedDayCard, this)
        AppearanceCards.styleCard(binding.newEntryCard, this)
        ImageViewCompat.setImageTintList(
            binding.newEntryIcon,
            ColorStateList.valueOf(AppearanceCards.subtitleColor(this))
        )
        binding.newEntryLabel.setTextColor(AppearanceCards.contentColor(this))
        binding.selectedDayDate.setTextColor(AppearanceCards.subtitleColor(this))
        binding.selectedDayTotal.setTextColor(AppearanceCards.contentColor(this))
        binding.selectedDayEmpty.setTextColor(AppearanceCards.mutedContentColor(this))
        binding.selectedDayDivider.setBackgroundColor(AppearanceCards.borderColor(this))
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
        refreshSelectedDay()
    }

    private fun currentMonth(): String = String.format(
        Locale.US,
        "%04d-%02d",
        displayYear,
        displayMonth
    )

    private fun renderMonth() {
        binding.monthLabel.text = getString(
            R.string.calendar_year_month,
            displayYear,
            displayMonth
        )

        val offset = DiaryDates.firstWeekdayOffsetMonday(displayYear, displayMonth)
        val daysInMonth = DiaryDates.daysInMonth(displayYear, displayMonth)
        val today = DiaryDates.today()
        val dailyTotals = AccountingChartStats.dailyTotals(
            repository.listEntries(currentMonth())
        )

        val cells = (0 until CELL_COUNT).map { index ->
            val dayOfMonth = index - offset + 1
            if (dayOfMonth in 1..daysInMonth) {
                val date = DiaryDates.dateOf(displayYear, displayMonth, dayOfMonth)
                val total = dailyTotals[date] ?: 0.0
                AccountingCalendarDay(
                    date = date,
                    dayOfMonth = dayOfMonth,
                    amountLabel = if (total > 0.0) formatAmount(total) else "",
                    isToday = date == today,
                    isSelected = date == selectedDate
                )
            } else {
                AccountingCalendarDay(date = null, dayOfMonth = 0)
            }
        }

        adapter.submitList(cells)
        updateNavigationState()
    }

    private fun refreshSelectedDay() {
        val entries = repository.listEntries(DiaryDates.monthOf(selectedDate))
            .filter { entry -> entry.date == selectedDate }
        val total = entries.sumOf { entry -> entry.amount.toDoubleOrNull() ?: 0.0 }

        binding.newEntryCard.isVisible = !DiaryDates.isFuture(selectedDate)
        binding.selectedDayDate.text = DiaryDates.displayWithWeekday(selectedDate)
        binding.selectedDayTotal.text = getString(
            R.string.accounting_calendar_total,
            formatAmount(total)
        )
        binding.selectedDayTotal.isVisible = entries.isNotEmpty()
        binding.selectedDayEmpty.isVisible = entries.isEmpty()
        binding.selectedDayDivider.isVisible = entries.isNotEmpty()

        val container = binding.selectedDayEntries
        container.removeAllViews()
        entries.forEachIndexed { index, entry ->
            if (index > 0) {
                container.addView(divider())
            }
            container.addView(entryRow(entry))
        }
    }

    private fun entryRow(entry: AccountingEntry): View {
        val row = ItemAccountingCalendarEntryBinding.inflate(layoutInflater, binding.selectedDayEntries, false)
        row.nameText.text = entry.name
        row.categoryText.text = entry.category
        row.amountText.text = entry.amount
        row.nameText.setTextColor(AppearanceCards.contentColor(this))
        row.amountText.setTextColor(AppearanceCards.contentColor(this))
        row.categoryText.setTextColor(AppearanceCards.mutedContentColor(this))
        row.root.contentDescription = getString(
            R.string.accounting_calendar_entry_description,
            entry.name,
            entry.category,
            entry.amount
        )
        row.root.setOnClickListener { openEntry(entry) }
        row.root.isClickable = true
        row.root.isFocusable = true
        return row.root
    }

    /** Opens the bill editor; the calendar refreshes again in [onResume]. */
    private fun openEntry(entry: AccountingEntry) {
        val month = DiaryDates.monthOf(entry.date)
        val index = repository.listEntries(month).indexOf(entry)
        if (index < 0) return
        startActivity(AccountingEditActivity.editIntent(this, month, index))
    }

    /** New bill for the selected day, which the editor opens pre-filled. */
    private fun openNewEntry() {
        if (DiaryDates.isFuture(selectedDate)) return
        startActivity(AccountingEditActivity.createNewIntent(this, selectedDate))
    }

    private fun divider(): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(1)
        )
        setBackgroundColor(AppearanceCards.borderColor(this@AccountingCalendarActivity))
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

    private fun formatAmount(value: Double): String {
        val rounded = value.roundToInt()
        return if (abs(value - rounded) < 0.005) {
            rounded.toString()
        } else {
            String.format(Locale.US, "%.2f", value)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
