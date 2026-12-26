package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.EventRepository
import com.example.dailyrecorder.databinding.ActivityQuickDiaryBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.card.MaterialCardView
import kotlin.math.roundToInt

/**
 * Lets the user pick a ready-made diary sentence. The selected sentence is
 * returned to the diary editor, which inserts it at the cursor.
 */
class QuickDiaryActivity : BaseActivity() {

    companion object {
        const val EXTRA_TEXT = "extra_text"
        private const val EXTRA_DATE = "extra_date"

        fun intent(context: Context, date: String): Intent =
            Intent(context, QuickDiaryActivity::class.java).apply {
                putExtra(
                    EXTRA_DATE,
                    date.takeIf(DiaryDates::isValid) ?: DiaryDates.today()
                )
            }
    }

    private lateinit var binding: ActivityQuickDiaryBinding
    private lateinit var eventRepository: EventRepository
    private lateinit var date: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityQuickDiaryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        eventRepository = EventRepository.from(this)
        date = intent.getStringExtra(EXTRA_DATE)
            ?.takeIf(DiaryDates::isValid)
            ?: DiaryDates.today()
        binding.dateLabel.text = buildDateLabel()

        setupToolbar()
        applyAppearance()
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
        buildTemplates()
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        binding.hintText.setTextColor(AppearanceCards.mutedContentColor(this))
        binding.dateLabel.setTextColor(AppearanceCards.subtitleColor(this))
    }

    private fun buildDateLabel(): String {
        val readable = DiaryDates.displayWithWeekday(date)
        return if (date == DiaryDates.today()) {
            getString(R.string.detail_date_today, readable)
        } else {
            readable
        }
    }

    private fun buildTemplates() {
        binding.templateList.removeAllViews()
        val templates = mutableListOf(
            getString(R.string.quick_diary_tired),
            getString(R.string.quick_diary_nothing)
        )

        val events = eventRepository.eventsForDate(date)
        if (events.isNotEmpty()) {
            templates += getString(
                R.string.quick_diary_schedule_template,
                joinNames(events.map { event -> event.name })
            )
        }

        templates.forEach { text ->
            binding.templateList.addView(createTemplateCard(text))
        }
    }

    private fun joinNames(names: List<String>): String =
        names.joinToString(getString(R.string.quick_diary_names_join))

    private fun createTemplateCard(text: String): MaterialCardView {
        val card = MaterialCardView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
            radius = dp(16).toFloat()
            strokeWidth = dp(1)
            cardElevation = 0f
            isClickable = true
            isFocusable = true
            setOnClickListener { select(text) }
        }
        AppearanceCards.styleCard(card, this)
        card.rippleColor = ColorStateList.valueOf(
            ColorUtils.setAlphaComponent(AppearanceCards.contentColor(this), 0x33)
        )

        val label = TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(AppearanceCards.contentColor(this@QuickDiaryActivity))
            setPadding(dp(18), dp(16), dp(18), dp(16))
            setLineSpacing(0f, 1.15f)
        }
        card.addView(label)
        return card
    }

    private fun select(text: String) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_TEXT, text))
        finish()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
