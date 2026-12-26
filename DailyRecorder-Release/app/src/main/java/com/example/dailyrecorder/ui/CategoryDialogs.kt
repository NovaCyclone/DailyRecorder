package com.example.dailyrecorder.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.NoteCategory
import com.example.dailyrecorder.data.NoteCategoryStore
import com.example.dailyrecorder.databinding.DialogNoteCategoryBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Add / edit dialogs of the diary and long-note categories. The same dialog
 * is used from the category page (add) and from the "显示对应…" page (edit,
 * color, delete).
 */
object CategoryDialogs {

    fun showAdd(activity: Activity, store: NoteCategoryStore, onSaved: () -> Unit) {
        show(
            activity = activity,
            store = store,
            category = null,
            count = 0,
            onChanged = onSaved,
            onDeleted = null
        )
    }

    fun showEdit(
        activity: Activity,
        store: NoteCategoryStore,
        category: NoteCategory,
        count: Int,
        onChanged: () -> Unit,
        onDeleted: () -> Unit
    ) {
        show(
            activity = activity,
            store = store,
            category = category,
            count = count,
            onChanged = onChanged,
            onDeleted = onDeleted
        )
    }

    private fun show(
        activity: Activity,
        store: NoteCategoryStore,
        category: NoteCategory?,
        count: Int,
        onChanged: () -> Unit,
        onDeleted: (() -> Unit)?
    ) {
        val binding = DialogNoteCategoryBinding.inflate(LayoutInflater.from(activity))
        MutedTextStyler.install(binding.root, activity)
        val categories = store.categories()
        val palette = CategoryUi.palette(activity, (categories.size + 1).coerceAtLeast(1))
        val categoryIndex = category?.let { current ->
            categories.indexOfFirst { existing -> existing.id == current.id }
        }?.takeIf { index -> index >= 0 } ?: categories.size
        val autoColor = palette.getOrElse(categoryIndex) { ChartPalette.OTHER }
        var color = category?.color

        fun refreshColor() {
            val shown = color ?: autoColor
            binding.colorSwatch.backgroundTintList = ColorStateList.valueOf(shown)
            binding.colorValue.text = ThemePalette.hex(shown)
        }

        refreshColor()
        binding.nameInput.setText(category?.name.orEmpty())
        binding.nameInput.setSelection(binding.nameInput.text?.length ?: 0)
        binding.deleteButton.isVisible = category != null
        binding.colorRow.setOnClickListener {
            MonetColorChooser.show(
                activity,
                color ?: autoColor,
                R.string.note_category_color_title
            ) { picked ->
                color = picked
                refreshColor()
            }
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(
                if (category == null) {
                    R.string.note_category_add_title
                } else {
                    R.string.note_category_edit_title
                }
            )
            .setView(binding.root)
            .setPositiveButton(R.string.dialog_confirm, null)
            .setNegativeButton(R.string.dialog_cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = binding.nameInput.text?.toString().orEmpty()
                val problem = store.checkName(name, exceptId = category?.id)
                if (problem != null) {
                    Toast.makeText(activity, problem.messageRes(), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val saved = if (category == null) {
                    store.add(name, color) != null
                } else {
                    store.rename(category.id, name) && store.setColor(category.id, color)
                }
                if (!saved) {
                    Toast.makeText(
                        activity,
                        R.string.note_category_save_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setOnClickListener
                }
                dialog.dismiss()
                onChanged()
            }
            binding.deleteButton.setOnClickListener {
                if (category == null) return@setOnClickListener
                dialog.dismiss()
                confirmDelete(activity, store, category, count, onDeleted)
            }
        }
        dialog.show()
    }

    private fun confirmDelete(
        activity: Activity,
        store: NoteCategoryStore,
        category: NoteCategory,
        count: Int,
        onDeleted: (() -> Unit)?
    ) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.note_category_delete_title)
            .setMessage(
                activity.getString(
                    R.string.note_category_delete_message,
                    category.name,
                    count
                )
            )
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.note_category_delete_confirm) { _, _ ->
                if (store.remove(category.id)) {
                    onDeleted?.invoke()
                } else {
                    Toast.makeText(
                        activity,
                        R.string.note_category_save_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .show()
    }

    private fun NoteCategoryStore.NameProblem.messageRes(): Int = when (this) {
        NoteCategoryStore.NameProblem.EMPTY -> R.string.note_category_empty_name
        NoteCategoryStore.NameProblem.TOO_LONG -> R.string.note_category_long_name
        NoteCategoryStore.NameProblem.INVALID_CHARACTER -> R.string.note_category_invalid_name
        NoteCategoryStore.NameProblem.DUPLICATE -> R.string.note_category_duplicate
    }
}
