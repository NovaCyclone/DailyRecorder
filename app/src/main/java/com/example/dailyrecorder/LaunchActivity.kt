package com.example.dailyrecorder

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.HomeEntry
import com.example.dailyrecorder.data.HomeLayoutStore
import com.example.dailyrecorder.data.HomeRegion
import com.example.dailyrecorder.databinding.ActivityLaunchBinding
import com.example.dailyrecorder.databinding.ItemHomeEntryBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.HomeGridMode
import com.example.dailyrecorder.ui.ThemeUi
import kotlin.math.roundToInt

/**
 * Start screen of the app. Cards are generated from the user's 3x6 home layout
 * and use the same configurable background as the diary list.
 *
 * This is the launcher activity and the app's home screen, not a splash screen
 * in front of another activity, so the custom-splash lint check does not apply.
 */
@SuppressLint("CustomSplashScreen")
class LaunchActivity : BaseActivity() {

    private lateinit var binding: ActivityLaunchBinding
    private var lastGridMode: HomeGridMode.Mode? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLaunchBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_fortune -> {
                    // The draw is always for today's diary.
                    FortuneActivity.open(this, DiaryDates.today())
                    true
                }

                R.id.action_settings -> {
                    startActivity(Intent(this, SettingsActivity::class.java))
                    true
                }

                else -> false
            }
        }
        applyAppearance()
        renderHome()
        binding.homeGrid.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val mode = gridModeFor(
                (right - left - binding.homeGrid.paddingLeft - binding.homeGrid.paddingRight),
                (bottom - top - binding.homeGrid.paddingTop - binding.homeGrid.paddingBottom)
            )
            if (mode != lastGridMode) {
                lastGridMode = mode
                renderHome()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        renderHome()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
    }

    private fun renderHome() {
        val layout = HomeLayoutStore.load(this)
        val mode = currentGridMode()
        lastGridMode = mode
        binding.homeGrid.columns = mode.columns
        binding.homeGrid.rows = mode.rows

        val cards = mutableListOf<Pair<View, HomeRegion>>()
        if (mode.adaptive) {
            // The desktop editor is unavailable in this mode. Fill one
            // feature per cell of the automatic 4-column, 2-row grid: four on
            // the top row and the remaining three on the bottom row.
            layout.entries.forEachIndexed { index, entry ->
                val region = HomeRegion(
                    col = index % mode.columns,
                    row = index / mode.columns,
                    colSpan = 1,
                    rowSpan = 1,
                    entry = entry
                )
                cards += createCard(entry, layout.showText, region)
            }
        } else {
            layout.regions.forEach { region ->
                val entry = region.entry ?: return@forEach
                cards += createCard(entry, layout.showText, region)
            }
        }
        binding.homeGrid.setCards(cards)
    }

    private fun currentGridMode(): HomeGridMode.Mode {
        val grid = binding.homeGrid
        return gridModeFor(
            grid.width - grid.paddingLeft - grid.paddingRight,
            grid.height - grid.paddingTop - grid.paddingBottom
        )
    }

    private fun gridModeFor(width: Int, height: Int): HomeGridMode.Mode {
        return if (width > 0 && height > 0) {
            HomeGridMode.resolve(width, height)
        } else {
            HomeGridMode.forScreen(this)
        }
    }

    private fun createCard(
        entry: HomeEntry,
        showText: Boolean,
        region: HomeRegion
    ): Pair<View, HomeRegion> {
        val card = ItemHomeEntryBinding.inflate(
            layoutInflater,
            binding.homeGrid,
            false
        )
        styleCard(card, entry, showText, region)
        card.root.contentDescription = getString(entry.descriptionRes)
        card.root.setOnClickListener { openEntry(entry) }
        return card.root to region
    }

    private fun styleCard(
        card: ItemHomeEntryBinding,
        entry: HomeEntry,
        showText: Boolean,
        region: HomeRegion
    ) {
        AppearanceCards.styleCard(card.root, this)
        val metrics = cardMetrics(region)
        applyMetrics(card, metrics)

        val iconTint = AppearanceColors.mutedColor(this)
        val titleColor = if (AppearanceColors.isNightMode(this)) {
            Color.WHITE
        } else {
            Color.BLACK
        }
        val plate = if (AppearanceColors.isNightMode(this)) {
            AppearanceColors.alternativeDark(this)
        } else {
            AppearanceColors.alternativeLight(this)
        }
        card.iconPlate.backgroundTintList = ColorStateList.valueOf(plate)
        ImageViewCompat.setImageTintList(
            card.icon,
            ColorStateList.valueOf(iconTint)
        )
        card.icon.setImageResource(entry.iconRes)
        card.title.setText(entry.titleRes)
        card.title.setTextColor(titleColor)
        card.title.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.titleSizeSp)
        card.title.isVisible = showText
    }

    /**
     * 1x1 and 2x1 cards keep the original icon size. A 1x2 card uses the 2x2
     * icon and text size. Every card that is at least two cells wide and two
     * cells tall uses the larger 2x2 style instead of growing further with the
     * region.
     */
    private fun cardMetrics(region: HomeRegion): CardMetrics {
        return when {
            region.colSpan >= 2 && region.rowSpan >= 2 -> LARGE_CARD_METRICS
            region.colSpan == 1 && region.rowSpan == 2 -> TALL_CARD_METRICS
            else -> COMPACT_CARD_METRICS
        }
    }

    private fun applyMetrics(card: ItemHomeEntryBinding, metrics: CardMetrics) {
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).roundToInt()

        card.iconPlate.layoutParams = card.iconPlate.layoutParams.apply {
            width = dp(metrics.plateSizeDp)
            height = dp(metrics.plateSizeDp)
        }
        card.icon.layoutParams = card.icon.layoutParams.apply {
            width = dp(metrics.iconSizeDp)
            height = dp(metrics.iconSizeDp)
        }
        val titleParams = card.title.layoutParams as LinearLayout.LayoutParams
        titleParams.topMargin = dp(metrics.titleMarginTopDp)
        card.title.layoutParams = titleParams
        val padding = dp(metrics.paddingDp)
        card.content.setPadding(padding, padding, padding, padding)
    }

    private data class CardMetrics(
        val plateSizeDp: Int,
        val iconSizeDp: Int,
        val titleSizeSp: Float,
        val titleMarginTopDp: Int,
        val paddingDp: Int
    )

    private companion object {
        /** Matches item_home_entry.xml: the original size for single-cell cards. */
        val COMPACT_CARD_METRICS = CardMetrics(
            plateSizeDp = 44,
            iconSizeDp = 26,
            titleSizeSp = 18f,
            titleMarginTopDp = 9,
            paddingDp = 8
        )

        /** 1x2 uses the 2x2 icon size and text size. */
        val TALL_CARD_METRICS = CardMetrics(
            plateSizeDp = 64,
            iconSizeDp = 40,
            titleSizeSp = 20f,
            titleMarginTopDp = 9,
            paddingDp = 8
        )

        /** The size a 2x2 card uses; larger regions never grow beyond this. */
        val LARGE_CARD_METRICS = CardMetrics(
            plateSizeDp = 64,
            iconSizeDp = 40,
            titleSizeSp = 20f,
            titleMarginTopDp = 11,
            paddingDp = 10
        )
    }

    private fun openEntry(entry: HomeEntry) {
        val target = when (entry) {
            HomeEntry.DIARY -> MainActivity::class.java
            HomeEntry.SCHEDULE -> ScheduleActivity::class.java
            HomeEntry.MAP -> MapActivity::class.java
            HomeEntry.ACCOUNTING -> AccountingActivity::class.java
            HomeEntry.LONG_NOTE -> LongNotesActivity::class.java
            HomeEntry.IMPORTANT_EVENT -> ImportantEventsActivity::class.java
            HomeEntry.REMEMBER -> RememberActivity::class.java
        }
        startActivity(Intent(this, target))
    }
}
