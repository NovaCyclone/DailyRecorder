package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.widget.Toast
import androidx.core.view.isVisible
import com.example.dailyrecorder.data.NoteCategory
import com.example.dailyrecorder.data.NoteCategoryStore
import com.example.dailyrecorder.databinding.ActivityEditCategoryBinding
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.CategoryUi
import com.example.dailyrecorder.ui.ChartPalette
import com.example.dailyrecorder.ui.MonetColorChooser
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The dedicated "编辑分类" page. Apart from renaming and recoloring, a category
 * can be hidden here: its entries then move to the hidden page, while its row
 * stays on the category page behind the PIN.
 */
class EditCategoryActivity : BaseActivity() {

    companion object {
        private const val EXTRA_ROOT = "extra_category_root"
        private const val EXTRA_CATEGORY_ID = "extra_category_id"
        private const val EXTRA_COUNT = "extra_category_count"

        fun open(context: Context, root: String, categoryId: String, count: Int) {
            val intent = Intent(context, EditCategoryActivity::class.java).apply {
                putExtra(EXTRA_ROOT, root)
                putExtra(EXTRA_CATEGORY_ID, categoryId)
                putExtra(EXTRA_COUNT, count)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityEditCategoryBinding
    private lateinit var store: NoteCategoryStore
    private var rootName: String = NoteCategoryStore.DIARY_ROOT
    private var category: NoteCategory? = null
    private var color: Int? = null
    private var autoColor: Int = ChartPalette.OTHER
    private var count = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rootName = intent.getStringExtra(EXTRA_ROOT) ?: NoteCategoryStore.DIARY_ROOT
        binding = ActivityEditCategoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        store = NoteCategoryStore.from(this, rootName)
        val categoryId = intent.getStringExtra(EXTRA_CATEGORY_ID).orEmpty()
        category = store.find(categoryId)
        val current = category
        if (current == null) {
            Toast.makeText(this, R.string.note_category_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        count = intent.getIntExtra(EXTRA_COUNT, 0)

        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.title = getString(R.string.note_category_edit_title)

        val categories = store.categories()
        val index = categories.indexOfFirst { item -> item.id == current.id }.coerceAtLeast(0)
        autoColor = CategoryUi.palette(this, categories.size.coerceAtLeast(1))
            .getOrElse(index) { ChartPalette.OTHER }
        color = current.color
        binding.nameInput.setText(current.name)
        binding.nameInput.setSelection(binding.nameInput.text?.length ?: 0)
        binding.hiddenSwitch.isChecked = current.hidden
        refreshColor()

        binding.colorRow.setOnClickListener {
            MonetColorChooser.show(
                this,
                color ?: autoColor,
                R.string.note_category_color_title
            ) { picked ->
                color = picked
                refreshColor()
            }
        }
        binding.hiddenSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked && !SecurityStore.hasPin(this)) {
                binding.hiddenSwitch.isChecked = false
                Toast.makeText(
                    this,
                    R.string.note_category_hide_need_pin,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        binding.saveButton.setOnClickListener { save() }
        binding.deleteButton.setOnClickListener { confirmDelete() }
        binding.deleteButton.isVisible = true

        applyAppearance()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    /** The registry this editor belongs to, used by the module security gate. */
    fun categoryRoot(): String = rootName

    override fun onResume() {
        super.onResume()
        if (isFinishing || isDestroyed) return
        applyAppearance()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    private fun refreshColor() {
        val shown = color ?: autoColor
        binding.colorSwatch.backgroundTintList = ColorStateList.valueOf(shown)
        binding.colorValue.text = ThemePalette.hex(shown)
    }

    private fun save() {
        val current = category ?: return
        val name = binding.nameInput.text?.toString().orEmpty()
        val problem = store.checkName(name, exceptId = current.id)
        if (problem != null) {
            Toast.makeText(this, problem.messageRes(), Toast.LENGTH_SHORT).show()
            return
        }
        val hidden = binding.hiddenSwitch.isChecked
        if (hidden && !current.hidden && !SecurityStore.hasPin(this)) {
            Toast.makeText(this, R.string.note_category_hide_need_pin, Toast.LENGTH_SHORT).show()
            return
        }
        if (!store.update(current.id, name, color, hidden)) {
            Toast.makeText(this, R.string.note_category_save_failed, Toast.LENGTH_SHORT).show()
            return
        }
        finish()
    }

    private fun confirmDelete() {
        val current = category ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.note_category_delete_title)
            .setMessage(
                getString(
                    R.string.note_category_delete_message,
                    current.name,
                    count
                )
            )
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.note_category_delete_confirm) { _, _ ->
                if (store.remove(current.id)) {
                    finish()
                } else {
                    Toast.makeText(
                        this,
                        R.string.note_category_save_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .show()
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        val content = AppearanceCards.contentColor(this)
        val secondary = AppearanceCards.mutedContentColor(this)
        val card = AppearanceCards.cardColor(this)
        val border = AppearanceCards.borderColor(this)
        binding.nameInput.setTextColor(content)
        binding.colorLabel.setTextColor(content)
        binding.colorValue.setTextColor(secondary)
        binding.hiddenLabel.setTextColor(content)
        binding.hiddenHint.setTextColor(secondary)
        binding.nameCard.setCardBackgroundColor(card)
        binding.nameCard.setStrokeColor(border)
        binding.colorCard.setCardBackgroundColor(card)
        binding.colorCard.setStrokeColor(border)
        binding.hiddenCard.setCardBackgroundColor(card)
        binding.hiddenCard.setStrokeColor(border)
        binding.nameLabel.setTextColor(content)
        binding.deleteButton.setTextColor(AppearanceColors.themeColor(this))
        val theme = AppearanceColors.themeColor(this)
        binding.saveButton.backgroundTintList = ColorStateList.valueOf(theme)
        binding.saveButton.setTextColor(ThemePalette.contrastOn(theme))
    }

    private fun NoteCategoryStore.NameProblem.messageRes(): Int = when (this) {
        NoteCategoryStore.NameProblem.EMPTY -> R.string.note_category_empty_name
        NoteCategoryStore.NameProblem.TOO_LONG -> R.string.note_category_long_name
        NoteCategoryStore.NameProblem.INVALID_CHARACTER -> R.string.note_category_invalid_name
        NoteCategoryStore.NameProblem.DUPLICATE -> R.string.note_category_duplicate
    }
}
