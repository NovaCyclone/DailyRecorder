package com.example.dailyrecorder

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import com.example.dailyrecorder.data.ApkPresetExporter
import com.example.dailyrecorder.data.FortuneCategory
import com.example.dailyrecorder.data.FortuneLogic
import com.example.dailyrecorder.data.FortuneLogicStore
import com.example.dailyrecorder.data.FortuneStore
import com.example.dailyrecorder.data.PresetFortunes
import com.example.dailyrecorder.databinding.ActivityCustomFortuneBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.FortuneLogicFormatter
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import kotlin.math.roundToInt

/** Lists the custom draw rules opened from the settings screen. */
class CustomFortuneActivity : BaseActivity() {

    private lateinit var binding: ActivityCustomFortuneBinding
    private lateinit var logicStore: FortuneLogicStore
    private lateinit var store: FortuneStore

    private var exporting = false

    /** `null` shows every category; the chips at the top filter the list. */
    private var selectedCategory: FortuneCategory? = null
    private var suppressFilterCallbacks = false

    private val exportPresetLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        if (uri != null) {
            exportPreset(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCustomFortuneBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        store = FortuneStore.from(this)
        logicStore = FortuneLogicStore.from(this)
        store.ensureMain()
        logicStore.ensureSeeded()

        selectedCategory = savedInstanceState
            ?.getString(STATE_FILTER)
            ?.let { name -> FortuneCategory.entries.firstOrNull { it.name == name } }

        setupToolbar()
        setupFilter()
        binding.mainFileCard.setOnClickListener {
            FortuneLogicActivity.openMain(this)
        }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_new_logic -> {
                    FortuneLogicActivity.openNew(this)
                    true
                }

                R.id.action_export_preset -> {
                    requestExportPreset()
                    true
                }

                else -> false
            }
        }
        applyAppearance()
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
        renderLogics()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        selectedCategory?.let { category -> outState.putString(STATE_FILTER, category.name) }
    }

    /** "全部" plus one chip per category; the list below follows the choice. */
    private fun setupFilter() {
        suppressFilterCallbacks = true
        binding.categoryFilter.removeAllViews()
        binding.categoryFilter.addView(createFilterChip(null))
        FortuneCategory.entries.forEach { category ->
            binding.categoryFilter.addView(createFilterChip(category))
        }
        suppressFilterCallbacks = false
    }

    private fun createFilterChip(category: FortuneCategory?): Chip {
        val label = if (category == null) {
            getString(R.string.custom_fortune_filter_all)
        } else {
            FortuneLogicFormatter.categoryLabel(this, category)
        }
        val chip = Chip(this).apply {
            id = View.generateViewId()
            text = label
            isCheckable = true
            isChecked = category == selectedCategory
        }
        chip.setOnCheckedChangeListener { _, checked ->
            if (!suppressFilterCallbacks && checked) {
                selectedCategory = category
                renderLogics()
            }
        }
        return chip
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun requestExportPreset() {
        if (exporting) return
        if (PresetFortunes.isPreset(this)) return
        if (!ApkPresetExporter.isSupported) {
            Toast.makeText(this, R.string.preset_export_unsupported, Toast.LENGTH_LONG).show()
            return
        }
        exportPresetLauncher.launch(ApkPresetExporter.suggestedFileName())
    }

    /**
     * Copies the current fortunes into a signed copy of this APK. The result
     * keeps every feature but hides this editor and draws the baked-in prompts.
     */
    private fun exportPreset(uri: Uri) {
        if (exporting) return
        exporting = true
        Toast.makeText(this, R.string.preset_export_running, Toast.LENGTH_LONG).show()
        Thread {
            val success = runCatching {
                contentResolver.openOutputStream(uri)?.use { output ->
                    ApkPresetExporter.export(this, output)
                } ?: false
            }.getOrDefault(false)

            runOnUiThread {
                exporting = false
                if (!isFinishing && !isDestroyed) {
                    Toast.makeText(
                        this,
                        if (success) {
                            R.string.preset_export_success
                        } else {
                            R.string.preset_export_failed
                        },
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        AppearanceCards.styleCard(binding.mainFileCard, this)
        binding.mainFileTitle.setTextColor(AppearanceCards.contentColor(this))
        binding.mainFileMeta.setTextColor(AppearanceCards.mutedContentColor(this))
        ImageViewCompat.setImageTintList(
            binding.mainFileChevron,
            ColorStateList.valueOf(
                ColorUtils.setAlphaComponent(AppearanceCards.contentColor(this), 0x99)
            )
        )
        binding.ruleText.setTextColor(AppearanceCards.mutedContentColor(this))
        binding.filterTitle.setTextColor(AppearanceCards.mutedContentColor(this))
        binding.emptySubtitle.setTextColor(AppearanceCards.mutedContentColor(this))
    }

    private fun renderLogics() {
        val allLogics = logicStore.load()
        val logics = selectedCategory
            ?.let { category -> allLogics.filter { logic -> logic.category == category } }
            ?: allLogics
        val mainPrompts = store.readPrompts(FortuneStore.MAIN_FILE_NAME)
        binding.mainFileMeta.text = resources.getQuantityString(
            R.plurals.fortune_main_meta,
            mainPrompts.size,
            mainPrompts.size
        )
        binding.filterContainer.isVisible = allLogics.isNotEmpty()
        binding.logicList.removeAllViews()
        binding.emptyState.isVisible = logics.isEmpty()
        binding.logicList.isVisible = logics.isNotEmpty()
        val noLogicsAtAll = allLogics.isEmpty()
        binding.emptyTitle.setText(
            if (noLogicsAtAll) {
                R.string.custom_fortune_empty_title
            } else {
                R.string.custom_fortune_filter_empty_title
            }
        )
        binding.emptySubtitle.setText(
            if (noLogicsAtAll) {
                R.string.custom_fortune_empty_subtitle
            } else {
                R.string.custom_fortune_filter_empty_subtitle
            }
        )
        logics.forEach { logic -> binding.logicList.addView(createLogicCard(logic)) }
    }

    private fun createLogicCard(logic: FortuneLogic): View {
        val contentColor = AppearanceCards.contentColor(this)
        val mutedColor = AppearanceCards.mutedContentColor(this)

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
            setOnClickListener {
                FortuneLogicActivity.openEdit(this@CustomFortuneActivity, logic.id)
            }
        }
        AppearanceCards.styleCard(card, this)
        card.rippleColor = ColorStateList.valueOf(
            ColorUtils.setAlphaComponent(contentColor, 0x33)
        )

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }

        val title = TextView(this).apply {
            text = FortuneLogicFormatter.summary(this@CustomFortuneActivity, logic)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(contentColor)
        }
        container.addView(title)

        val prompts = store.readPrompts(logic.fileName)
        val meta = TextView(this).apply {
            text = resources.getQuantityString(
                R.plurals.custom_fortune_item_meta,
                prompts.size,
                logic.weight,
                logic.fileName,
                prompts.size
            )
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(mutedColor)
            setPadding(0, dp(6), 0, 0)
        }
        container.addView(meta)

        prompts.firstOrNull()?.let { preview ->
            val previewView = TextView(this).apply {
                text = preview
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(mutedColor)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(8), 0, 0)
            }
            container.addView(previewView)
        }

        card.addView(container)
        return card
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val STATE_FILTER = "custom_fortune_filter"
    }
}
