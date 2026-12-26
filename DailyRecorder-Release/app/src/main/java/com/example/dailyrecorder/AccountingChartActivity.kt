package com.example.dailyrecorder

import android.os.Bundle
import com.example.dailyrecorder.data.AccountingChartStats
import com.example.dailyrecorder.data.AccountingRepository
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.databinding.ActivityAccountingChartBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.CategoryColors
import com.example.dailyrecorder.ui.ChartPalette
import com.example.dailyrecorder.ui.PieChartView
import com.example.dailyrecorder.ui.ThemeUi
import com.example.dailyrecorder.ui.ValueChartView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Category breakdown plus daily and monthly total spending charts. */
class AccountingChartActivity : BaseActivity() {

    private companion object {
        private const val STATE_CATEGORY = "state_category"

        /**
         * All-time categories shown as pie slices; the long tail is merged into
         * a single "other" slice so both the pie and its legend stay readable.
         */
        private const val MAX_PIE_SLICES = 8
    }

    private lateinit var binding: ActivityAccountingChartBinding
    private lateinit var repository: AccountingRepository

    private var selectedCategory: String? = null
    private var categoryOrder: List<String> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAccountingChartBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        repository = AccountingRepository.from(this)
        selectedCategory = savedInstanceState?.getString(STATE_CATEGORY)

        setupToolbar()
        applyAppearance()
        buildCharts()
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
        buildCharts()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_CATEGORY, selectedCategory)
        super.onSaveInstanceState(outState)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_filter) {
                showFilterDialog()
                true
            } else {
                false
            }
        }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)

        val cardColor = AppearanceCards.cardColor(this)
        val borderColor = AppearanceCards.borderColor(this)
        val content = AppearanceCards.contentColor(this)
        val secondary = AppearanceCards.mutedContentColor(this)
        // Chart ink follows the card transparency setting; the grid keeps its
        // own weaker alpha and is scaled along with it.
        val chartContent = AppearanceCards.chartColor(this, content)
        val chartSecondary = AppearanceCards.chartColor(this, secondary)
        val chartGrid = AppearanceCards.chartColor(this, content, 0x33)

        listOf(binding.categoryCard, binding.dailyCard, binding.monthlyCard).forEach { card ->
            card.setCardBackgroundColor(cardColor)
            card.setStrokeColor(borderColor)
        }
        listOf(binding.categoryTitle, binding.dailyTitle, binding.monthlyTitle)
            .forEach { title -> title.setTextColor(content) }
        listOf(binding.categorySubtitle, binding.dailySubtitle, binding.monthlySubtitle)
            .forEach { subtitle -> subtitle.setTextColor(secondary) }

        binding.categoryChart.setContentColors(chartSecondary, chartContent)
        binding.dailyChart.setContentColors(chartSecondary, chartGrid, chartContent, chartContent)
        binding.monthlyChart.setContentColors(chartSecondary, chartGrid, chartContent, chartContent)
    }

    private fun buildCharts() {
        val entries = repository.allEntries()
        val emptyText = getString(R.string.accounting_chart_empty)
        binding.categoryChart.setEmptyText(emptyText)
        binding.dailyChart.setEmptyText(emptyText)
        binding.monthlyChart.setEmptyText(emptyText)
        binding.categoryChart.setValueFormatter(::formatAmount)
        binding.dailyChart.setValueFormatter(::formatAmount)
        binding.monthlyChart.setValueFormatter(::formatAmount)

        val categoryTotals = AccountingChartStats.categoryTotals(entries)
        val sortedTotals = categoryTotals.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Double>> { entry -> entry.value }
                    .thenBy { entry -> entry.key }
            )
            .map { entry -> entry.key to entry.value }
        categoryOrder = sortedTotals.map { entry -> entry.first }
        if (selectedCategory != null && selectedCategory !in categoryOrder) {
            selectedCategory = null
        }
        updateFilterLabels()

        if (entries.isEmpty()) {
            binding.categoryChart.setData(emptyList())
            binding.dailyChart.setData(emptyList(), emptyList(), 30)
            binding.monthlyChart.setData(emptyList(), emptyList(), 12)
            return
        }

        buildCategoryChart(sortedTotals)
        buildDailyChart(AccountingChartStats.dailyTotals(entries, selectedCategory))
        buildMonthlyChart(AccountingChartStats.monthlyTotals(entries, selectedCategory))
    }

    /**
     * All-time spending by type. Categories beyond [MAX_PIE_SLICES] are summed
     * into a last "other" slice so the pie keeps a readable number of wedges.
     */
    private fun buildCategoryChart(totals: List<Pair<String, Double>>) {
        val grouped = totals.size > MAX_PIE_SLICES
        val visible = if (grouped) totals.take(MAX_PIE_SLICES - 1) else totals
        // A color picked in 类别 wins; otherwise the category keeps the palette
        // sampled from the Monet colors of the current background picture.
        val categoryColors = CategoryColors.resolve(
            this,
            totals.map { entry -> entry.first },
            AppearanceColors.cardColor(this)
        )

        val slices = visible.map { (category, total) ->
            PieChartView.Slice(
                label = category,
                value = total.toFloat(),
                color = AppearanceCards.chartColor(
                    this,
                    categoryColors[category] ?: ChartPalette.OTHER
                )
            )
        }.toMutableList()

        if (grouped) {
            val other = totals.drop(MAX_PIE_SLICES - 1).sumOf { entry -> entry.second }
            slices += PieChartView.Slice(
                label = getString(R.string.accounting_chart_other),
                value = other.toFloat(),
                color = AppearanceCards.chartColor(this, ChartPalette.OTHER)
            )
        }
        binding.categoryChart.setData(slices)
    }

    private fun buildDailyChart(totals: Map<String, Double>) {
        val today = DiaryDates.today()
        val start = DiaryDates.plusDays(today, -29) ?: today
        val points = mutableListOf<ValueChartView.Point>()
        val labels = mutableListOf<Pair<Float, String>>()

        for (index in 0..29) {
            val date = DiaryDates.plusDays(start, index) ?: continue
            points += ValueChartView.Point(
                x = index.toFloat(),
                value = (totals[date] ?: 0.0).toFloat()
            )
            if (index in listOf(0, 7, 14, 21, 29)) {
                labels += index.toFloat() to DiaryDates.shortDate(date)
            }
        }
        binding.dailyChart.setData(points, labels, 30)
    }

    private fun buildMonthlyChart(totals: Map<String, Double>) {
        val today = DiaryDates.today()
        val months = (0..11).map { index ->
            DiaryDates.plusMonths(today, -(11 - index)) ?: today
        }
        val points = mutableListOf<ValueChartView.Point>()
        val labels = mutableListOf<Pair<Float, String>>()

        months.forEachIndexed { index, date ->
            val month = date.take(7)
            points += ValueChartView.Point(
                x = index.toFloat(),
                value = (totals[month] ?: 0.0).toFloat()
            )
            if (index in listOf(0, 3, 6, 9, 11)) {
                labels += index.toFloat() to getString(
                    R.string.chart_month_label,
                    DiaryDates.monthNumber(month)
                )
            }
        }
        binding.monthlyChart.setData(points, labels, 12)
    }

    private fun updateFilterLabels() {
        val category = selectedCategory
        binding.dailySubtitle.text = if (category == null) {
            getString(R.string.accounting_daily_subtitle)
        } else {
            getString(R.string.accounting_daily_subtitle_filtered, category)
        }
        binding.monthlySubtitle.text = if (category == null) {
            getString(R.string.accounting_monthly_subtitle)
        } else {
            getString(R.string.accounting_monthly_subtitle_filtered, category)
        }
        binding.toolbar.subtitle = category?.let {
            getString(R.string.accounting_filter_active, it)
        }
    }

    private fun showFilterDialog() {
        val categories = categoryOrder
        val labels = ArrayList<String>(categories.size + 1)
        labels += getString(R.string.accounting_filter_all)
        labels += categories
        val selectedIndex = if (selectedCategory == null) {
            0
        } else {
            1 + categories.indexOf(selectedCategory)
        }
        val checked = selectedIndex.takeIf { index -> index in labels.indices } ?: 0

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.accounting_filter_title)
            .setSingleChoiceItems(labels.toTypedArray(), checked) { dialog, which ->
                selectedCategory = if (which == 0) null else categories[which - 1]
                dialog.dismiss()
                buildCharts()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun formatAmount(value: Float): String {
        val rounded = value.roundToInt()
        return if (abs(value - rounded) < 0.005f) {
            rounded.toString()
        } else {
            String.format(Locale.US, "%.2f", value)
        }
    }
}
