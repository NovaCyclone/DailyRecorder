package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputFilter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.dailyrecorder.data.AccountingChartStats
import com.example.dailyrecorder.data.AccountingEntry
import com.example.dailyrecorder.data.AccountingRepository
import com.example.dailyrecorder.data.CategoryColorStore
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.MonetPaletteStore
import com.example.dailyrecorder.databinding.ActivityAccountingCategoryBinding
import com.example.dailyrecorder.ui.AccountingCategoryAdapter
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearancePalette
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.CategoryColors
import com.example.dailyrecorder.ui.CategoryGroup
import com.example.dailyrecorder.ui.ColorPickerDialog
import com.example.dailyrecorder.ui.MutedTextStyler
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt


/**
 * Categories of the month selected on the accounting screen. Every category
 * lists its bills, and its name and its chart color can be edited.
 */
class AccountingCategoryActivity : BaseActivity() {

    companion object {
        private const val EXTRA_MONTH = "extra_month"
        private const val SWATCH_COLUMNS = 5
        private const val MAX_SWATCHES = 25
        private const val MIN_COLOR_CONTRAST = 1.6

        fun intent(context: Context, month: String): Intent =
            Intent(context, AccountingCategoryActivity::class.java).apply {
                putExtra(EXTRA_MONTH, month)
            }
    }

    private lateinit var binding: ActivityAccountingCategoryBinding
    private lateinit var repository: AccountingRepository
    private lateinit var adapter: AccountingCategoryAdapter

    private var month: String = DiaryDates.today().take(7)
    private var appliedCardSignature: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAccountingCategoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        repository = AccountingRepository.from(this)
        month = intent.getStringExtra(EXTRA_MONTH)
            ?.takeIf(DiaryDates::isValidMonth)
            ?: month

        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }

        adapter = AccountingCategoryAdapter { group -> showEditDialog(group) }
        binding.categoryList.layoutManager = LinearLayoutManager(this)
        binding.categoryList.adapter = adapter

        applyAppearance()
        loadCategories()
    }

    override fun onResume() {
        super.onResume()
        val cardSignature = AppearanceCards.signature(this)
        val cardStyleChanged = cardSignature != appliedCardSignature
        appliedCardSignature = cardSignature
        applyAppearance()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
        loadCategories()
        if (cardStyleChanged && adapter.itemCount > 0) {
            adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        binding.monthLabel.setTextColor(AppearanceCards.subtitleColor(this))
        binding.emptyState.setTextColor(AppearanceCards.mutedContentColor(this))
    }

    private fun loadCategories() {
        val year = DiaryDates.yearOf(month)
        val monthNumber = DiaryDates.monthNumber(month)
        binding.monthLabel.text = getString(
            R.string.accounting_categories_subtitle,
            getString(R.string.calendar_year_month, year, monthNumber)
        )

        val entries = repository.listEntries(month)
        val grouped = entries
            .groupBy { entry -> AccountingChartStats.categoryOf(entry) }
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<String, List<AccountingEntry>>> { group ->
                    group.value.sumOf { entry -> entry.amount.toDoubleOrNull() ?: 0.0 }
                }.thenBy { group -> group.key }
            )
        val colorByCategory = CategoryColors.resolve(
            this,
            grouped.map { group -> group.key },
            AppearanceColors.cardColor(this)
        )

        val groups = grouped.map { (category, categoryEntries) ->
            CategoryGroup(
                name = category,
                color = colorByCategory[category] ?: AppearanceCards.subtitleColor(this),
                totalLabel = formatAmount(
                    categoryEntries.sumOf { entry -> entry.amount.toDoubleOrNull() ?: 0.0 }
                ),
                entries = categoryEntries.sortedByDescending { entry -> entry.date }
            )
        }
        adapter.submitList(groups)

        binding.emptyState.isVisible = groups.isEmpty()
        binding.categoryList.isVisible = groups.isNotEmpty()
    }

    // ---------------------------------------------------------------------
    // Category editing
    // ---------------------------------------------------------------------

    private fun showEditDialog(group: CategoryGroup) {
        var pickedColor = CategoryColorStore.color(this, group.name) ?: group.color

        val nameInput = EditText(this).apply {
            hint = getString(R.string.accounting_category_name_hint)
            setText(group.name)
            setTextColor(AppearanceCards.contentColor(this@AccountingCategoryActivity))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = ContextCompat.getDrawable(this@AccountingCategoryActivity, R.drawable.bg_form_field)
            maxLines = 1
            filters = arrayOf(InputFilter.LengthFilter(20))
        }
        MutedTextStyler.applyMutedHint(nameInput, this)

        val swatch = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
        }
        fun paintSwatch(color: Int) {
            swatch.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
        }
        paintSwatch(pickedColor)

        val colorLabel = TextView(this).apply {
            text = getString(R.string.accounting_category_color_label)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(AppearanceCards.contentColor(this@AccountingCategoryActivity))
            setPadding(dp(10), 0, 0, 0)
        }
        val colorHint = TextView(this).apply {
            text = getString(R.string.accounting_category_color_hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(AppearanceCards.mutedContentColor(this@AccountingCategoryActivity))
            setPadding(dp(10), 0, 0, 0)
        }
        val colorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(6))
            isClickable = true
            isFocusable = true
            addView(swatch)
            addView(colorLabel)
            addView(colorHint)
        }
        colorRow.setOnClickListener {
            showColorChooser(pickedColor) { color ->
                pickedColor = color
                paintSwatch(color)
            }
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(
                nameInput,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            addView(
                colorRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.accounting_category_edit_title)
            .setView(container)
            .setPositiveButton(R.string.dialog_confirm, null)
            .setNegativeButton(R.string.dialog_cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    applyEdit(group, nameInput.text?.toString().orEmpty(), pickedColor, dialog)
                }
        }
        dialog.show()
    }

    /** Monet colors of the current background; the picker wheel stays available. */
    private fun showColorChooser(initial: Int, onPicked: (Int) -> Unit) {
        val grid = GridLayout(this).apply {
            columnCount = SWATCH_COLUMNS
            useDefaultMargins = false
            setPadding(dp(16), dp(8), dp(16), 0)
        }
        // A wheel of up to 25 swatches can exceed a short screen, so it scrolls.
        val scroll = ScrollView(this).apply {
            addView(
                grid,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.accounting_category_color_title)
            .setView(scroll)
            .setNeutralButton(R.string.accounting_category_color_picker) { _, _ ->
                ColorPickerDialog.show(
                    this,
                    initial,
                    R.string.accounting_category_color_title
                ) { color -> onPicked(color) }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .create()

        colorCandidates().forEach { color ->
            grid.addView(
                colorSwatch(color, color == initial) { picked ->
                    onPicked(picked)
                    dialog.dismiss()
                }
            )
        }
        dialog.show()
    }

    /**
     * Candidate colors sampled from 一键莫奈取色, ordered by contrast against the
     * card so the wedges stay readable; without an extraction the built-in event
     * palette is offered instead.
     */
    private fun colorCandidates(): List<Int> {
        val monet = MonetPaletteStore.Role.values().flatMap { role ->
            MonetPaletteStore.colors(this, role, emptyList())
        }
        val source = monet.ifEmpty { AppearancePalette.eventColors(this) }
        val cardColor = AppearanceColors.cardColor(this)
        val scored = source
            .map { color -> color or 0xFF000000.toInt() }
            .distinct()
            .sortedByDescending { color -> ColorUtils.calculateContrast(color, cardColor) }
        val readable = scored.filter { color ->
            ColorUtils.calculateContrast(color, cardColor) >= MIN_COLOR_CONTRAST
        }
        return (readable.ifEmpty { scored }).take(MAX_SWATCHES)
    }

    private fun colorSwatch(color: Int, selected: Boolean, onPick: (Int) -> Unit): FrameLayout {
        val size = dp(44)
        val cell = FrameLayout(this).apply {
            layoutParams = GridLayout.LayoutParams().apply {
                width = size
                height = size
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }
            isClickable = true
            isFocusable = true
            contentDescription = ThemePalette.hex(color)
            setOnClickListener { onPick(color) }
        }
        val circle = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                setStroke(
                    dp(if (selected) 3 else 1),
                    if (selected) {
                        AppearanceColors.themeColor(this@AccountingCategoryActivity)
                    } else {
                        AppearanceCards.borderColor(this@AccountingCategoryActivity)
                    }
                )
            }
        }
        cell.addView(circle)
        return cell
    }

    private fun applyEdit(
        group: CategoryGroup,
        rawName: String,
        color: Int,
        dialog: androidx.appcompat.app.AlertDialog
    ) {
        val name = rawName.trim().replace('|', '｜')
        if (name.isEmpty()) {
            toast(R.string.accounting_category_empty_name)
            return
        }
        if (!name.equals(group.name, ignoreCase = true)) {
            if (!repository.renameCategory(group.name, name)) {
                toast(R.string.accounting_category_duplicate_name)
                return
            }
            CategoryColorStore.rename(this, group.name, name)
        }
        CategoryColorStore.save(this, name, color)
        dialog.dismiss()
        loadCategories()
    }

    private fun formatAmount(value: Double): String {
        val rounded = value.roundToInt()
        return if (abs(value - rounded) < 0.005) {
            rounded.toString()
        } else {
            String.format(Locale.US, "%.2f", value)
        }
    }

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
