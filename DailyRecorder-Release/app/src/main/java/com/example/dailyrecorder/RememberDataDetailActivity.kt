package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.example.dailyrecorder.data.RememberData
import com.example.dailyrecorder.data.RememberEntry
import com.example.dailyrecorder.data.RememberRepository
import com.example.dailyrecorder.databinding.ActivityRememberDataDetailBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

/** View of one data row: every content value, the recite count, edit and delete. */
class RememberDataDetailActivity : BaseActivity() {

    companion object {
        private const val EXTRA_DATA_ID = "extra_data_id"

        fun open(context: Context, dataId: String) {
            val intent = Intent(context, RememberDataDetailActivity::class.java).apply {
                putExtra(EXTRA_DATA_ID, dataId)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityRememberDataDetailBinding
    private lateinit var repository: RememberRepository

    private var dataId: String = ""
    private var currentData: RememberData? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRememberDataDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        repository = RememberRepository.from(this)

        dataId = intent.getStringExtra(EXTRA_DATA_ID).orEmpty()
        if (!loadAndRender()) {
            Toast.makeText(this, R.string.remember_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.rememberButton.setOnClickListener { markRemembered() }
        binding.starButton.setOnClickListener { markStarred() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_edit -> {
                    RememberDataEditActivity.edit(this, dataId)
                    true
                }

                R.id.action_delete -> {
                    confirmDelete()
                    true
                }

                else -> false
            }
        }

        applyAppearance()
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || isDestroyed) return
        if (!loadAndRender()) {
            finish()
            return
        }
        applyAppearance()
        BackgroundUi.applyEditorBackground(
            this,
            binding.backgroundImage,
            binding.backgroundScrim
        )
    }

    private fun loadAndRender(): Boolean {
        val data = repository.dataById(dataId) ?: return false
        val entry = repository.entryById(data.entryId) ?: return false
        currentData = data
        binding.toolbar.title = entry.name.takeIf { name -> name.isNotBlank() }
            ?: getString(R.string.remember_untitled)
        updateActionButtons(data)
        render(
            entry,
            data,
            data.values.associate { value -> value.contentId to value.value }
        )
        return true
    }

    private fun markRemembered() {
        val current = currentData ?: return
        val target = !current.remembered
        if (repository.setRemembered(dataId, target)) {
            val updated = current.copy(remembered = target)
            currentData = updated
            updateActionButtons(updated)
            Toast.makeText(
                this,
                if (target) R.string.remember_marked_remembered
                else R.string.remember_unmarked_remembered,
                Toast.LENGTH_SHORT
            ).show()
        } else {
            Toast.makeText(this, R.string.remember_save_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun markStarred() {
        val current = currentData ?: return
        val target = !current.starred
        if (repository.setStarred(dataId, target)) {
            val updated = current.copy(starred = target)
            currentData = updated
            updateActionButtons(updated)
            Toast.makeText(
                this,
                if (target) R.string.remember_marked_starred
                else R.string.remember_unmarked_starred,
                Toast.LENGTH_SHORT
            ).show()
        } else {
            Toast.makeText(this, R.string.remember_save_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateActionButtons(data: RememberData) {
        binding.rememberButton.setText(
            if (data.remembered) R.string.remember_unmark_remembered_button
            else R.string.remember_remembered_button
        )
        binding.starButton.setText(
            if (data.starred) R.string.remember_unmark_star_button
            else R.string.remember_star_button
        )
    }

    private fun confirmDelete() {
        val data = repository.dataById(dataId) ?: return
        val entry = repository.entryById(data.entryId)
        val values = data.values.associate { value -> value.contentId to value.value }
        val name = entry?.contents
            ?.firstOrNull()
            ?.let { content -> values[content.id] }
            ?.takeIf { text -> text.isNotBlank() }
            ?: getString(R.string.remember_untitled)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.remember_delete_data_title)
            .setMessage(getString(R.string.remember_delete_data_message_with_name, name))
            .setPositiveButton(R.string.remember_delete_confirm) { _, _ ->
                if (repository.deleteData(dataId)) {
                    Toast.makeText(this, R.string.remember_deleted, Toast.LENGTH_SHORT).show()
                    setResult(RESULT_OK)
                    finish()
                } else {
                    Toast.makeText(
                        this,
                        R.string.remember_delete_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun render(
        entry: RememberEntry,
        data: RememberData,
        values: Map<String, String>
    ) {
        val container = binding.detailContainer
        container.removeAllViews()
        val muted = AppearanceCards.mutedContentColor(this)
        val content = AppearanceCards.contentColor(this)
        val empty = getString(R.string.remember_empty_value)
        if (entry.contents.isEmpty()) {
            val hint = TextView(this).apply {
                text = getString(R.string.remember_no_contents)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(muted)
            }
            container.addView(hint)
        } else {
            entry.contents.forEach { item ->
                val label = TextView(this).apply {
                    text = item.name
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(muted)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = if (container.childCount == 0) 0 else dp(18)
                    }
                }
                val value = TextView(this).apply {
                    text = values[item.id]?.takeIf { text -> text.isNotBlank() } ?: empty
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                    setTextColor(content)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = dp(4)
                    }
                }
                container.addView(label)
                container.addView(value)
            }
        }
        val count = TextView(this).apply {
            text = getString(R.string.remember_recite_count, data.reciteCount)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(muted)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(28)
            }
        }
        container.addView(count)
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        val theme = AppearanceColors.themeColor(this)
        val contrast = ThemePalette.contrastOn(theme)
        listOf(binding.rememberButton, binding.starButton).forEach { button ->
            button.backgroundTintList = ColorStateList.valueOf(theme)
            button.setTextColor(contrast)
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
