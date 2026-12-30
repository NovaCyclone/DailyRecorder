package com.example.dailyrecorder

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.widget.TextView
import androidx.core.view.isVisible
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.DiaryRepository
import com.example.dailyrecorder.data.NoteCategoryStore
import com.example.dailyrecorder.databinding.ActivityMoodChartBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.MoodChartView
import com.example.dailyrecorder.ui.MoodPalette
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.example.dailyrecorder.ui.ValueChartView
import kotlin.math.roundToInt

/**
 * Diary statistics: the mood charts and the word-count charts share one page
 * with a two-option switch below the toolbar.
 */
class MoodChartActivity : BaseActivity() {

    private enum class Tab { MOOD, WORD_COUNT }

    private companion object {
        private const val STATE_TAB = "state_tab"
    }

    private lateinit var binding: ActivityMoodChartBinding
    private lateinit var repository: DiaryRepository
    private lateinit var categoryStore: NoteCategoryStore
    private var tab = Tab.MOOD

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMoodChartBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        repository = DiaryRepository.from(this)
        categoryStore = NoteCategoryStore.from(this, NoteCategoryStore.DIARY_ROOT)

        tab = savedInstanceState?.getString(STATE_TAB)
            ?.let { stored -> runCatching { Tab.valueOf(stored) }.getOrNull() }
            ?: Tab.MOOD
        binding.wordDailyChart.setIntegerAxis(true)
        binding.wordWeeklyChart.setIntegerAxis(true)

        setupToolbar()
        setupTabs()
        applyAppearance()
        applyTab()
        buildCharts()
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
        buildCharts()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_TAB, tab.name)
        super.onSaveInstanceState(outState)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun setupTabs() {
        binding.moodTab.setOnClickListener { selectTab(Tab.MOOD) }
        binding.wordCountTab.setOnClickListener { selectTab(Tab.WORD_COUNT) }
    }

    private fun selectTab(value: Tab) {
        if (tab == value) return
        tab = value
        applyTab()
    }

    private fun applyTab() {
        binding.moodScroll.isVisible = tab == Tab.MOOD
        binding.wordCountScroll.isVisible = tab == Tab.WORD_COUNT
        styleTab(binding.moodTab, tab == Tab.MOOD)
        styleTab(binding.wordCountTab, tab == Tab.WORD_COUNT)
    }

    private fun styleTab(view: TextView, selected: Boolean) {
        // The chips paint their own label color, so they must not be treated as
        // muted secondary text: that pass would repaint them with 备选深色, which
        // can be the very same color as the selected chip's background.
        view.setTag(R.id.tag_muted_text, null)
        view.setTag(R.id.tag_muted_hint, null)
        if (selected) {
            val color = AppearanceColors.themeColor(this)
            view.background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(color)
            }
            view.setTextColor(ThemePalette.contrastOn(color))
        } else {
            view.background = AppearanceCards.roundedButton(this, radiusDp = 16f)
            view.setTextColor(AppearanceCards.contentColor(this))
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

        listOf(binding.dailyCard, binding.weeklyCard, binding.wordDailyCard, binding.wordWeeklyCard)
            .forEach { card ->
                card.setCardBackgroundColor(cardColor)
                card.setStrokeColor(borderColor)
            }

        listOf(
            binding.dailyTitle,
            binding.weeklyTitle,
            binding.wordDailyTitle,
            binding.wordWeeklyTitle
        ).forEach { title -> title.setTextColor(content) }

        listOf(
            binding.dailySubtitle,
            binding.weeklySubtitle,
            binding.wordDailySubtitle,
            binding.wordWeeklySubtitle
        ).forEach { subtitle -> subtitle.setTextColor(secondary) }

        binding.dailyChart.setContentColors(chartSecondary, chartGrid, chartContent, chartContent)
        binding.weeklyChart.setContentColors(chartSecondary, chartGrid, chartContent, chartContent)
        binding.wordDailyChart.setContentColors(chartSecondary, chartGrid, chartContent, chartContent)
        binding.wordWeeklyChart.setContentColors(chartSecondary, chartGrid, chartContent, chartContent)
        styleTab(binding.moodTab, tab == Tab.MOOD)
        styleTab(binding.wordCountTab, tab == Tab.WORD_COUNT)
    }

    private fun buildCharts() {
        val entries = visibleEntries()
        val visibleDates = entries.mapTo(mutableSetOf()) { entry -> entry.date }
        val moods = repository.allMoods().filterKeys { date -> date in visibleDates }
        val today = DiaryDates.today()

        buildDailyChart(moods, today)
        buildWeeklyChart(moods, today)
        buildWordCountCharts(entries, today)
    }

    /** Normal-page entries: entries of a hidden category are not counted. */
    private fun visibleEntries() = repository.listEntries().filter { entry ->
        categoryStore.resolve(entry.category)?.hidden != true
    }

    private fun buildDailyChart(moods: Map<String, Int>, today: String) {
        val points = mutableListOf<MoodChartView.Point>()
        val labels = mutableListOf<Pair<Float, String>>()
        val start = DiaryDates.plusDays(today, -29) ?: today

        for (index in 0..29) {
            val date = DiaryDates.plusDays(start, index) ?: continue
            moods[date]?.let { mood ->
                points += MoodChartView.Point(
                    x = index.toFloat(),
                    value = mood.toFloat(),
                    color = AppearanceCards.chartColor(this, MoodPalette.color(mood))
                )
            }
            if (index in listOf(0, 7, 14, 21, 29)) {
                labels += index.toFloat() to DiaryDates.shortDate(date)
            }
        }

        binding.dailyChart.setData(points, labels, 30)
    }

    private fun buildWeeklyChart(moods: Map<String, Int>, today: String) {
        val points = mutableListOf<MoodChartView.Point>()
        val labels = mutableListOf<Pair<Float, String>>()
        val currentWeekStart = DiaryDates.startOfWeek(today) ?: today
        val weekStarts = (0..11).map { index ->
            DiaryDates.plusDays(currentWeekStart, -7 * (11 - index)) ?: currentWeekStart
        }

        weekStarts.forEachIndexed { index, weekStart ->
            val values = (0..6).mapNotNull { offset ->
                val date = DiaryDates.plusDays(weekStart, offset) ?: return@mapNotNull null
                moods[date]
            }
            if (values.isNotEmpty()) {
                val average = values.average().toFloat()
                val level = average.roundToInt().coerceIn(1, 7)
                points += MoodChartView.Point(
                    x = index.toFloat(),
                    value = average,
                    color = AppearanceCards.chartColor(this, MoodPalette.color(level))
                )
            }
            if (index in listOf(0, 3, 6, 9, 11)) {
                labels += index.toFloat() to DiaryDates.shortDate(weekStart)
            }
        }

        binding.weeklyChart.setData(points, labels, 12)
    }

    // ---------------------------------------------------------------------
    // Word-count statistics
    // ---------------------------------------------------------------------

    private fun buildWordCountCharts(
        entries: List<com.example.dailyrecorder.data.DiaryEntry>,
        today: String
    ) {
        val emptyText = getString(R.string.word_count_chart_empty)
        binding.wordDailyChart.setEmptyText(emptyText)
        binding.wordWeeklyChart.setEmptyText(emptyText)

        if (entries.isEmpty()) {
            binding.wordDailyChart.setData(emptyList(), emptyList(), 30)
            binding.wordWeeklyChart.setData(emptyList(), emptyList(), 12)
            return
        }

        val wordsByDate = entries.associate { entry -> entry.date to entry.wordCount }
        buildWordDailyChart(wordsByDate, today)
        buildWordWeeklyChart(wordsByDate, today)
    }

    private fun buildWordDailyChart(wordsByDate: Map<String, Int>, today: String) {
        val points = mutableListOf<ValueChartView.Point>()
        val labels = mutableListOf<Pair<Float, String>>()
        val start = DiaryDates.plusDays(today, -29) ?: today

        for (index in 0..29) {
            val date = DiaryDates.plusDays(start, index) ?: continue
            points += ValueChartView.Point(
                x = index.toFloat(),
                value = (wordsByDate[date] ?: 0).toFloat()
            )
            if (index in listOf(0, 7, 14, 21, 29)) {
                labels += index.toFloat() to DiaryDates.shortDate(date)
            }
        }

        binding.wordDailyChart.setData(points, labels, 30)
    }

    private fun buildWordWeeklyChart(wordsByDate: Map<String, Int>, today: String) {
        val points = mutableListOf<ValueChartView.Point>()
        val labels = mutableListOf<Pair<Float, String>>()
        val currentWeekStart = DiaryDates.startOfWeek(today) ?: today
        val weekStarts = (0..11).map { index ->
            DiaryDates.plusDays(currentWeekStart, -7 * (11 - index)) ?: currentWeekStart
        }

        weekStarts.forEachIndexed { index, weekStart ->
            val total = (0..6).sumOf { offset ->
                val date = DiaryDates.plusDays(weekStart, offset)
                if (date == null) 0 else wordsByDate[date] ?: 0
            }
            points += ValueChartView.Point(x = index.toFloat(), value = total.toFloat())
            if (index in listOf(0, 3, 6, 9, 11)) {
                labels += index.toFloat() to DiaryDates.shortDate(weekStart)
            }
        }

        binding.wordWeeklyChart.setData(points, labels, 12)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
