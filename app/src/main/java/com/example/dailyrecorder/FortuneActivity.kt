package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.DiaryRepository
import com.example.dailyrecorder.data.FortuneDrawer
import com.example.dailyrecorder.data.FortuneLogicStore
import com.example.dailyrecorder.data.FortuneStore
import com.example.dailyrecorder.data.FortuneText
import com.example.dailyrecorder.databinding.ActivityFortuneBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi

/**
 * Daily fortune draw, opened from the diary toolbar.
 *
 * A day can be drawn only on that same day, only once, and only after a diary
 * entry has been written for it. Otherwise the page explains what is missing.
 */
class FortuneActivity : BaseActivity() {

    companion object {
        private const val EXTRA_DATE = "extra_date"

        fun open(context: Context, date: String) {
            val intent = Intent(context, FortuneActivity::class.java).apply {
                putExtra(
                    EXTRA_DATE,
                    date.takeIf(DiaryDates::isValid) ?: DiaryDates.today()
                )
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityFortuneBinding
    private lateinit var repository: DiaryRepository
    private lateinit var store: FortuneStore
    private lateinit var drawer: FortuneDrawer
    private lateinit var date: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFortuneBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        repository = DiaryRepository.from(this)
        store = FortuneStore.from(this)
        drawer = FortuneDrawer.from(this)
        // Create main.txt and seed the default custom logic on first visit.
        store.ensureMain()
        FortuneLogicStore.from(this).ensureSeeded()

        date = requestedDate()
        binding.fortuneDate.text = buildDateLabel()

        setupToolbar()
        binding.drawButton.setOnClickListener { drawFortune() }
        applyAppearance()
        render()
    }

    override fun onResume() {
        super.onResume()
        date = requestedDate()
        binding.fortuneDate.text = buildDateLabel()
        applyAppearance()
        BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
        render()
    }

    private fun requestedDate(): String = intent.getStringExtra(EXTRA_DATE)
        ?.takeIf(DiaryDates::isValid)
        ?: DiaryDates.today()

    /** A fortune can be drawn for today only. */
    private fun isDrawDay(): Boolean = date == DiaryDates.today()

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        val subtitle = AppearanceCards.subtitleColor(this)
        binding.fortuneDate.setTextColor(subtitle)
        ImageViewCompat.setImageTintList(
            binding.fortuneIcon,
            ColorStateList.valueOf(subtitle)
        )
        AppearanceCards.styleCard(binding.fortuneResultCard, this)
        binding.fortuneResultLabel.setTextColor(subtitle)
        binding.fortuneResultText.setTextColor(AppearanceCards.contentColor(this))

        val theme = AppearanceColors.themeColor(this)
        binding.drawButton.backgroundTintList = ColorStateList.valueOf(theme)
        binding.drawButton.setTextColor(ThemePalette.contrastOn(theme))
    }

    private fun buildDateLabel(): String {
        val readableDate = DiaryDates.displayWithWeekday(date)
        return if (date == DiaryDates.today()) {
            getString(R.string.detail_date_today, readableDate)
        } else {
            readableDate
        }
    }

    private fun render() {
        val drawDay = isDrawDay()
        val hasDiary = repository.entryFor(date) != null
        val fortune = repository.readFortune(date)

        when {
            !drawDay -> showMessage(R.string.fortune_only_today)
            !hasDiary -> showMessage(R.string.fortune_no_diary)
            fortune != null -> showFortune(fortune)
            else -> showDrawButton()
        }
    }

    private fun showDrawButton() {
        binding.fortuneResultCard.isVisible = false
        binding.fortuneMessage.isVisible = false
        binding.drawButton.isVisible = true
    }

    private fun showMessage(messageRes: Int) {
        binding.fortuneResultCard.isVisible = false
        binding.drawButton.isVisible = false
        binding.fortuneMessage.isVisible = true
        binding.fortuneMessage.setText(messageRes)
    }

    private fun showFortune(fortune: String) {
        // A `\n` typed into a prompt file marks a line break in the signed text.
        binding.fortuneResultText.text = FortuneText.withLineBreaks(fortune)
        binding.fortuneResultCard.isVisible = true
        binding.drawButton.isVisible = false
        binding.fortuneMessage.isVisible = true
        binding.fortuneMessage.setText(R.string.fortune_already_drawn)
    }

    private fun drawFortune() {
        if (!isDrawDay()) {
            render()
            return
        }
        // The draw is stored on first success; a second tap must not re-roll it.
        if (repository.readFortune(date) != null) {
            render()
            return
        }
        val entry = repository.entryFor(date)
        if (entry == null) {
            render()
            return
        }

        // The weight of the custom logic files depends on the diary and the
        // day's other records.
        val prompt = drawer.draw(date, entry.wordCount)
        if (prompt == null) {
            Toast.makeText(this, R.string.fortune_prompts_missing, Toast.LENGTH_SHORT).show()
            return
        }
        if (!repository.writeFortune(date, prompt)) {
            Toast.makeText(this, R.string.fortune_save_failed, Toast.LENGTH_SHORT).show()
            return
        }
        render()
    }
}
