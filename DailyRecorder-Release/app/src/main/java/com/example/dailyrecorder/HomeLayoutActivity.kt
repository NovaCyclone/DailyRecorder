package com.example.dailyrecorder

import android.content.res.ColorStateList
import android.os.Bundle
import android.widget.Toast
import com.example.dailyrecorder.data.HomeEntry
import com.example.dailyrecorder.data.HomeLayout
import com.example.dailyrecorder.data.HomeLayoutStore
import com.example.dailyrecorder.data.HomeRegion
import com.example.dailyrecorder.databinding.ActivityHomeLayoutBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.HomeGridMode
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.chip.Chip

/**
 * Lets the user choose the home entries, frame their rectangular cells on the
 * 3x6 grid and connect each area to an entry.
 */
class HomeLayoutActivity : BaseActivity() {

    private lateinit var binding: ActivityHomeLayoutBinding
    private val selectedEntries = mutableListOf<HomeEntry>()
    private val regions = mutableListOf<HomeRegion>()
    private var suppressChipCallbacks = false
    private var showText = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHomeLayoutBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        if (HomeGridMode.isAdaptive(this)) {
            toast(R.string.home_layout_unavailable)
            finish()
            return
        }

        val stored = HomeLayoutStore.load(this)
        selectedEntries.addAll(stored.entries)
        regions.addAll(stored.regions)
        showText = stored.showText

        setupToolbar()
        setupChips()
        setupEditors()
        setupStyleControls()
        applyAppearance()
        BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
        refreshEditors()
    }

    override fun onResume() {
        super.onResume()
        if (HomeGridMode.isAdaptive(this)) {
            toast(R.string.home_layout_unavailable)
            finish()
            return
        }
        applyAppearance()
        BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun setupChips() {
        suppressChipCallbacks = true
        binding.entryChipGroup.removeAllViews()
        HomeEntry.values().forEach { entry ->
            val chip = Chip(this).apply {
                text = getString(entry.titleRes)
                isCheckable = true
                isChecked = entry in selectedEntries
                tag = entry.id
            }
            chip.setOnCheckedChangeListener { _, _ ->
                if (!suppressChipCallbacks) onChipSelectionChanged()
            }
            binding.entryChipGroup.addView(chip)
        }
        suppressChipCallbacks = false
    }

    private fun setupEditors() {
        binding.gridEditor.onRegionsChanged = { updated ->
            regions.clear()
            regions.addAll(updated)
            binding.mappingView.submit(
                regions.toList(),
                selectedEntries.toList()
            )
            updateHints()
        }
        binding.gridEditor.onLimitReached = {
            toast(
                resources.getQuantityString(
                    R.plurals.home_layout_max_regions,
                    targetCount(),
                    targetCount()
                )
            )
        }
        binding.mappingView.onMappingChanged = { updated ->
            regions.clear()
            regions.addAll(updated)
            binding.gridEditor.submitRegions(regions.toList())
            binding.mappingView.submit(
                regions.toList(),
                selectedEntries.toList()
            )
            updateHints()
        }
        binding.clearRegionsButton.setOnClickListener {
            regions.clear()
            refreshEditors()
        }
        binding.saveButton.setOnClickListener { saveLayout() }
    }

    private fun setupStyleControls() {
        binding.showTextSwitch.isChecked = showText
        binding.showTextSwitch.setOnCheckedChangeListener { _, checked ->
            showText = checked
        }
    }

    private fun onChipSelectionChanged() {
        selectedEntries.clear()
        HomeEntry.values().forEachIndexed { index, entry ->
            val chip = binding.entryChipGroup.getChildAt(index) as? Chip
            if (chip?.isChecked == true) selectedEntries += entry
        }

        // Drop mappings for entries that are no longer selected.
        regions.removeAll { region ->
            region.entry?.let { entry -> entry !in selectedEntries } == true
        }
        while (regions.size > targetCount()) {
            regions.removeAt(regions.lastIndex)
        }
        refreshEditors()
    }

    private fun refreshEditors() {
        binding.gridEditor.rows = HomeLayoutStore.ROWS
        binding.gridEditor.maxRegions = targetCount()
        binding.gridEditor.submitRegions(regions.toList())
        binding.mappingView.submit(
            regions.toList(),
            selectedEntries.toList()
        )
        updateHints()
    }

    private fun updateHints() {
        binding.gridTitle.setText(R.string.home_layout_grid_title)
        binding.entriesHint.text = getString(
            R.string.home_layout_entries_hint,
            selectedEntries.size
        )
        binding.gridHint.text = resources.getQuantityString(
            R.plurals.home_layout_grid_hint,
            targetCount(),
            targetCount()
        )
        binding.regionCount.text = getString(
            R.string.home_layout_region_count,
            regions.size,
            targetCount()
        )
    }

    private fun targetCount(): Int = selectedEntries.size

    private fun saveLayout() {
        if (selectedEntries.isEmpty()) {
            toast(R.string.home_layout_need_entry)
            return
        }
        if (regions.size != targetCount()) {
            toast(
                resources.getQuantityString(
                    R.plurals.home_layout_need_regions,
                    targetCount(),
                    targetCount()
                )
            )
            return
        }
        if (regions.any { region -> region.entry == null }) {
            toast(R.string.home_layout_need_connections)
            return
        }

        val layout = HomeLayout(
            entries = selectedEntries.toList(),
            regions = regions.toList(),
            showText = showText
        )
        if (HomeLayoutStore.validateRegions(layout.entries, layout.regions) == null) {
            toast(R.string.home_layout_need_connections)
            return
        }
        HomeLayoutStore.save(this, layout)
        toast(R.string.home_layout_saved)
        finish()
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        val content = AppearanceCards.contentColor(this)
        val muted = AppearanceCards.mutedContentColor(this)
        listOf(binding.entriesTitle, binding.gridTitle, binding.mappingTitle)
            .forEach { text -> text.setTextColor(content) }
        binding.cardStyleTitle.setTextColor(content)
        listOf(binding.entriesHint, binding.gridHint, binding.regionCount, binding.mappingHint)
            .forEach { text -> text.setTextColor(muted) }
        binding.showTextSwitch.setTextColor(content)

        val theme = AppearanceColors.themeColor(this)
        binding.saveButton.backgroundTintList = ColorStateList.valueOf(theme)
        binding.saveButton.setTextColor(ThemePalette.contrastOn(theme))
        binding.clearRegionsButton.setTextColor(theme)
    }

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
