package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import com.example.dailyrecorder.data.RememberData
import com.example.dailyrecorder.data.RememberEntry
import com.example.dailyrecorder.data.RememberRepository
import com.example.dailyrecorder.databinding.ActivityRememberReciteBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

/**
 * Recite page. Shows a random data row of the entry with all of its content;
 * 下一个 switches to another randomly picked data row. Each displayed row's
 * recite count is increased by one.
 */
class RememberReciteActivity : BaseActivity() {

    /**
     * Which rows this recite session may pick:
     * [ALL] = every unremembered row, [STARRED] = starred and unremembered,
     * [REMEMBERED] = remembered rows only.
     */
    enum class Scope { ALL, STARRED, REMEMBERED }

    companion object {
        private const val EXTRA_ENTRY_ID = "extra_entry_id"
        private const val EXTRA_SCOPE = "extra_scope"

        fun open(context: Context, entryId: String, scope: Scope = Scope.ALL) {
            val intent = Intent(context, RememberReciteActivity::class.java).apply {
                putExtra(EXTRA_ENTRY_ID, entryId)
                putExtra(EXTRA_SCOPE, scope.name)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityRememberReciteBinding
    private lateinit var repository: RememberRepository

    private var entry: RememberEntry? = null
    private var datas: List<RememberData> = emptyList()
    private var scope = Scope.ALL
    private var currentId: String? = null
    private var currentData: RememberData? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRememberReciteBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        repository = RememberRepository.from(this)

        val entryId = intent.getStringExtra(EXTRA_ENTRY_ID).orEmpty()
        scope = runCatching {
            Scope.valueOf(intent.getStringExtra(EXTRA_SCOPE) ?: Scope.ALL.name)
        }.getOrDefault(Scope.ALL)
        entry = repository.entryById(entryId)
        if (entry == null) {
            Toast.makeText(this, R.string.remember_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        datas = repository.datasForEntry(entryId)

        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_edit -> {
                    val current = currentData ?: return@setOnMenuItemClickListener false
                    RememberDataEditActivity.edit(this, current.id)
                    true
                }

                R.id.action_delete -> {
                    if (currentData == null) return@setOnMenuItemClickListener false
                    confirmDelete()
                    true
                }

                else -> false
            }
        }
        binding.nextButton.setOnClickListener { showNext() }
        binding.rememberButton.setOnClickListener { markRemembered() }
        binding.starButton.setOnClickListener { markStarred() }

        applyAppearance()
        showNext()
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || isDestroyed) return
        refreshCurrentOrNext()
        applyAppearance()
        BackgroundUi.applyEditorBackground(
            this,
            binding.backgroundImage,
            binding.backgroundScrim
        )
    }

    /**
     * Reloads the entry/content after returning from the edit screen. Keeps the
     * currently displayed row (without counting another recitation); when that
     * row no longer exists, picks the next eligible row instead.
     */
    private fun refreshCurrentOrNext() {
        val entryId = entry?.id ?: return
        val loadedEntry = repository.entryById(entryId)
        if (loadedEntry == null) {
            finish()
            return
        }
        entry = loadedEntry
        datas = repository.datasForEntry(entryId)
        val current = currentId?.let { id -> repository.dataById(id) }
        if (current != null) {
            currentData = current
            render(current)
        } else {
            currentId = null
            currentData = null
            showNext()
        }
    }

    private fun confirmDelete() {
        val current = currentData ?: return
        val entry = entry ?: return
        val values = current.values.associate { value -> value.contentId to value.value }
        val name = entry.contents
            .firstOrNull()
            ?.let { content -> values[content.id] }
            ?.takeIf { text -> text.isNotBlank() }
            ?: getString(R.string.remember_untitled)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.remember_delete_data_title)
            .setMessage(getString(R.string.remember_delete_data_message_with_name, name))
            .setPositiveButton(R.string.remember_delete_confirm) { _, _ ->
                if (repository.deleteData(current.id)) {
                    Toast.makeText(this, R.string.remember_deleted, Toast.LENGTH_SHORT).show()
                    currentId = null
                    currentData = null
                    showNext()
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

    private fun showEmpty() {
        binding.reciteScroll.isVisible = false
        binding.emptyState.isVisible = true
        binding.nextButton.isEnabled = false
        binding.nextButton.alpha = 0.4f
        binding.rememberButton.isEnabled = false
        binding.rememberButton.alpha = 0.4f
        binding.starButton.isEnabled = false
        binding.starButton.alpha = 0.4f
        binding.rememberButton.setText(R.string.remember_remembered_button)
        binding.starButton.setText(R.string.remember_star_button)
    }

    private fun showNext() {
        val entryId = entry?.id ?: return
        datas = repository.datasForEntry(entryId)
        // Normal recite only picks unremembered rows; the starred and
        // remembered pages narrow the pool to that page's own rows.
        val available = datas.filter { data ->
            when (scope) {
                Scope.ALL -> !data.remembered
                Scope.STARRED -> !data.remembered && data.starred
                Scope.REMEMBERED -> data.remembered
            }
        }
        if (available.isEmpty()) {
            showEmpty()
            return
        }
        val candidates = if (available.size > 1 && currentId != null) {
            available.filter { data -> data.id != currentId }
        } else {
            available
        }
        val picked = candidates.random()
        val latest = repository.dataById(picked.id) ?: picked
        currentId = latest.id
        currentData = latest
        repository.incrementReciteCount(latest.id)
        render(latest)
    }

    private fun render(data: RememberData) {
        val entry = entry ?: return
        binding.reciteScroll.isVisible = true
        binding.emptyState.isVisible = false
        binding.nextButton.isEnabled = true
        binding.nextButton.alpha = 1f
        binding.rememberButton.isEnabled = true
        binding.rememberButton.alpha = 1f
        binding.starButton.isEnabled = true
        binding.starButton.alpha = 1f
        updateActionButtons(data)

        val container = binding.reciteContainer
        container.removeAllViews()
        val muted = AppearanceCards.mutedContentColor(this)
        val content = AppearanceCards.contentColor(this)
        val empty = getString(R.string.remember_empty_value)
        val values = data.values.associate { value -> value.contentId to value.value }

        if (entry.contents.isEmpty()) {
            val hint = TextView(this).apply {
                text = getString(R.string.remember_no_contents)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(muted)
            }
            container.addView(hint)
            return
        }
        entry.contents.forEach { item ->
            val label = TextView(this).apply {
                text = item.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(muted)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = if (container.childCount == 0) 0 else dp(22)
                }
            }
            val value = TextView(this).apply {
                text = values[item.id]?.takeIf { text -> text.isNotBlank() } ?: empty
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                setTextColor(content)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(6)
                }
            }
            container.addView(label)
            container.addView(value)
        }
    }

    private fun markRemembered() {
        val current = currentData ?: return
        val target = !current.remembered
        if (repository.setRemembered(current.id, target)) {
            val updated = current.copy(remembered = target)
            currentData = updated
            datas = datas.map { data -> if (data.id == updated.id) updated else data }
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
        if (repository.setStarred(current.id, target)) {
            val updated = current.copy(starred = target)
            currentData = updated
            datas = datas.map { data -> if (data.id == updated.id) updated else data }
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

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        binding.emptyState.setTextColor(AppearanceCards.mutedContentColor(this))
        val theme = AppearanceColors.themeColor(this)
        val contrast = ThemePalette.contrastOn(theme)
        listOf(binding.nextButton, binding.rememberButton, binding.starButton).forEach { button ->
            button.backgroundTintList = ColorStateList.valueOf(theme)
            button.setTextColor(contrast)
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
