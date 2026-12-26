package com.example.dailyrecorder

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.dailyrecorder.data.AccountingChartStats
import com.example.dailyrecorder.data.AccountingEntry
import com.example.dailyrecorder.data.AccountingRepository
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.databinding.ActivityAccountingBinding
import com.example.dailyrecorder.ui.AccountingAdapter
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.CategoryColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ThemeUi
import java.util.Locale

/**
 * Monthly accounting table. Bills are stored as one Markdown table per month
 * in `accounting/yyyy-MM.txt`; the screen renders the selected month as a
 * five-column table.
 */
class AccountingActivity : BaseActivity() {

    private companion object {
        private const val STATE_YEAR = "state_year"
        private const val STATE_MONTH = "state_month"
    }

    private lateinit var binding: ActivityAccountingBinding
    private lateinit var repository: AccountingRepository
    private lateinit var adapter: AccountingAdapter

    private var displayYear = DiaryDates.MIN_YEAR
    private var displayMonth = 1
    private var entries: List<AccountingEntry> = emptyList()
    private var appliedCardSignature: String? = null

    private val editLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val month = result.data?.getStringExtra(AccountingEditActivity.EXTRA_RESULT_MONTH)
            ?: return@registerForActivityResult
        showMonth(month)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAccountingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        repository = AccountingRepository.from(this)

        val today = DiaryDates.today()
        displayYear = savedInstanceState?.getInt(STATE_YEAR)
            ?.takeIf { year -> year in DiaryDates.MIN_YEAR..DiaryDates.MAX_YEAR }
            ?: DiaryDates.yearOf(today).coerceIn(DiaryDates.MIN_YEAR, DiaryDates.MAX_YEAR)
        displayMonth = savedInstanceState?.getInt(STATE_MONTH)
            ?.takeIf { month -> month in 1..12 }
            ?: DiaryDates.monthNumber(today).coerceIn(1, 12)

        setupToolbar()
        setupMonthNavigation()

        adapter = AccountingAdapter { _, position ->
            editLauncher.launch(
                AccountingEditActivity.editIntent(this, currentMonth(), position)
            )
        }
        binding.accountingList.layoutManager = LinearLayoutManager(this)
        binding.accountingList.adapter = adapter

        applyAppearance()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        val cardSignature = AppearanceCards.signature(this)
        val cardStyleChanged = cardSignature != appliedCardSignature
        appliedCardSignature = cardSignature
        applyAppearance()
        refresh()
        if (cardStyleChanged && adapter.itemCount > 0) {
            adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
        BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(STATE_YEAR, displayYear)
        outState.putInt(STATE_MONTH, displayMonth)
        super.onSaveInstanceState(outState)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_new -> {
                    editLauncher.launch(AccountingEditActivity.createNewIntent(this))
                    true
                }

                R.id.action_chart -> {
                    startActivity(Intent(this, AccountingChartActivity::class.java))
                    true
                }

                R.id.action_calendar -> {
                    startActivity(Intent(this, AccountingCalendarActivity::class.java))
                    true
                }

                R.id.action_categories -> {
                    startActivity(
                        AccountingCategoryActivity.intent(this, currentMonth())
                    )
                    true
                }

                else -> false
            }
        }
    }

    private fun setupMonthNavigation() {
        binding.prevMonthButton.setOnClickListener { shiftMonth(-1) }
        binding.nextMonthButton.setOnClickListener { shiftMonth(1) }
    }

    private fun shiftMonth(months: Int) {
        val minIndex = DiaryDates.MIN_YEAR * 12
        val maxIndex = DiaryDates.MAX_YEAR * 12 + 11
        val currentIndex = displayYear * 12 + (displayMonth - 1)
        val targetIndex = (currentIndex + months).coerceIn(minIndex, maxIndex)
        displayYear = targetIndex / 12
        displayMonth = targetIndex % 12 + 1
        refresh()
    }

    private fun showMonth(month: String) {
        displayYear = DiaryDates.yearOf(month)
            .coerceIn(DiaryDates.MIN_YEAR, DiaryDates.MAX_YEAR)
        displayMonth = DiaryDates.monthNumber(month).coerceIn(1, 12)
        refresh()
    }

    private fun currentMonth(): String = String.format(
        Locale.US,
        "%04d-%02d",
        displayYear,
        displayMonth
    )

    private fun refresh() {
        entries = repository.listEntries(currentMonth())
        val categoryColors = categoryColors(entries)
        // The 序号 column is derived from the row order, so the number is part
        // of the list item: inserting or deleting a bill renumbers every row
        // below it, and those rows have to be rebound. The category color is
        // part of the item for the same reason.
        adapter.submitList(
            entries.mapIndexed { index, entry ->
                AccountingAdapter.Row(
                    number = index + 1,
                    entry = entry,
                    categoryColor = categoryColors[AccountingChartStats.categoryOf(entry)]
                        ?: AppearanceCards.mutedContentColor(this)
                )
            }
        )
        binding.emptyState.isVisible = entries.isEmpty()
        binding.accountingList.isVisible = entries.isNotEmpty()
        binding.monthLabel.text = getString(
            R.string.calendar_year_month,
            displayYear,
            displayMonth
        )
        updateMonthButtons()
    }

    /**
     * Color per category of the shown month, in the same order the 类别 screen
     * uses (total descending), so a category has one color everywhere.
     */
    private fun categoryColors(entries: List<AccountingEntry>): Map<String, Int> {
        val order = entries
            .groupBy { entry -> AccountingChartStats.categoryOf(entry) }
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<String, List<AccountingEntry>>> { group ->
                    group.value.sumOf { entry -> entry.amount.toDoubleOrNull() ?: 0.0 }
                }.thenBy { group -> group.key }
            )
            .map { group -> group.key }
        return CategoryColors.resolve(this, order, AppearanceColors.cardColor(this))
    }

    private fun updateMonthButtons() {
        val canGoBack = displayYear > DiaryDates.MIN_YEAR || displayMonth > 1
        val canGoForward = displayYear < DiaryDates.MAX_YEAR || displayMonth < 12
        setEnabled(binding.prevMonthButton, canGoBack)
        setEnabled(binding.nextMonthButton, canGoForward)
    }

    private fun setEnabled(button: View, enabled: Boolean) {
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.35f
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)

        val subtitle = AppearanceCards.subtitleColor(this)
        listOf(
            binding.headerNumber,
            binding.headerName,
            binding.headerAmount,
            binding.headerCategory,
            binding.headerTime
        ).forEach { header -> header.setTextColor(subtitle) }

        val content = ColorStateList.valueOf(AppearanceCards.contentColor(this))
        binding.monthLabel.setTextColor(AppearanceCards.contentColor(this))
        ImageViewCompat.setImageTintList(binding.prevMonthButton, content)
        ImageViewCompat.setImageTintList(binding.nextMonthButton, content)
        binding.emptyState.setTextColor(AppearanceCards.mutedContentColor(this))
    }
}
