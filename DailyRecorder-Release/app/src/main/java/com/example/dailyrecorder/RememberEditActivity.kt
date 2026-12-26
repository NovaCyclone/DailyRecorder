package com.example.dailyrecorder

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import com.example.dailyrecorder.data.RememberContent
import com.example.dailyrecorder.data.RememberEntry
import com.example.dailyrecorder.data.RememberRepository
import com.example.dailyrecorder.databinding.ActivityRememberEditBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.MutedTextStyler
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

/**
 * Creates or edits one remember entry: its name and up to five content fields
 * (name editable, plus whether the content is shown on the list card).
 *
 * Deleting a content that already exists asks for confirmation because the
 * value stored in every data row of the entry is deleted with it. On save the
 * repository applies exactly that rule.
 */
class RememberEditActivity : BaseActivity() {

    companion object {
        private const val EXTRA_ENTRY_ID = "extra_entry_id"

        private const val STATE_ENTRY_ID = "state_entry_id"
        private const val STATE_NAME = "state_name"
        private const val STATE_CONTENTS_SAVED = "state_contents_saved"
        private const val STATE_CONTENT_IDS = "state_content_ids"
        private const val STATE_CONTENT_NAMES = "state_content_names"
        private const val STATE_CONTENT_VISIBLE = "state_content_visible"

        fun createNew(context: Context) {
            context.startActivity(Intent(context, RememberEditActivity::class.java))
        }

        fun open(context: Context, entryId: String) {
            val intent = Intent(context, RememberEditActivity::class.java).apply {
                putExtra(EXTRA_ENTRY_ID, entryId)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityRememberEditBinding
    private lateinit var repository: RememberRepository

    private var entryId: String? = null
    private var originalEntry: RememberEntry? = null
    private var createdAt = 0L

    private val contents = mutableListOf<RememberContent>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRememberEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar, handleIme = true)
        repository = RememberRepository.from(this)

        entryId = savedInstanceState?.getString(STATE_ENTRY_ID)
            ?: intent.getStringExtra(EXTRA_ENTRY_ID)
        originalEntry = entryId?.let { id -> repository.entryById(id) }
        if (entryId != null && originalEntry == null) {
            toast(R.string.remember_open_failed)
            finish()
            return
        }
        createdAt = originalEntry?.createdAt ?: System.currentTimeMillis()
        restoreContents(savedInstanceState)

        binding.titleText.setText(
            if (originalEntry == null) {
                R.string.remember_new_title
            } else {
                R.string.remember_edit_title
            }
        )
        binding.deleteButton.isVisible = originalEntry != null
        binding.nameInput.setText(
            savedInstanceState?.getString(STATE_NAME) ?: originalEntry?.name.orEmpty()
        )
        binding.nameInput.filters = arrayOf(
            InputFilter.LengthFilter(RememberRepository.MAX_ENTRY_NAME_LENGTH)
        )
        MutedTextStyler.applyMutedHint(binding.nameInput, this)

        binding.backButton.setOnClickListener { finish() }
        binding.saveButton.setOnClickListener { save() }
        binding.deleteButton.setOnClickListener { confirmDelete() }
        binding.addContentButton.setOnClickListener { addContent() }

        rebuildContentRows()
        updateContentSection()
        applyAppearance()
        if (savedInstanceState == null && originalEntry == null) {
            binding.nameInput.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                binding.nameInput.requestFocus()
                val manager =
                    getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                manager?.showSoftInput(binding.nameInput, 0)
            }, 150)
        }
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        BackgroundUi.applyEditorBackground(
            this,
            binding.backgroundImage,
            binding.backgroundScrim
        )
    }

    private fun restoreContents(savedInstanceState: Bundle?) {
        val saved = savedInstanceState?.getBoolean(STATE_CONTENTS_SAVED, false) == true
        val ids = savedInstanceState?.getStringArrayList(STATE_CONTENT_IDS).orEmpty()
        val names = savedInstanceState?.getStringArrayList(STATE_CONTENT_NAMES).orEmpty()
        val visible = savedInstanceState?.getBooleanArray(STATE_CONTENT_VISIBLE) ?: BooleanArray(0)
        when {
            saved -> {
                ids.zip(names).forEachIndexed { index, (id, name) ->
                    if (contents.size < RememberRepository.MAX_CONTENTS) {
                        contents += RememberContent(
                            id = id,
                            name = name,
                            visible = visible.getOrElse(index) { true }
                        )
                    }
                }
            }

            originalEntry != null -> {
                contents += originalEntry?.contents.orEmpty()
                    .take(RememberRepository.MAX_CONTENTS)
            }

            else -> {
                contents += RememberContent(id = RememberRepository.newId(), name = "")
            }
        }
    }

    private fun rebuildContentRows() {
        binding.contentsContainer.removeAllViews()
        contents.forEach { content ->
            binding.contentsContainer.addView(createContentRow(content))
        }
    }

    private fun createContentRow(content: RememberContent): View {
        val muted = AppearanceCards.mutedContentColor(this)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(8), dp(6))
            background = ContextCompat.getDrawable(
                this@RememberEditActivity,
                R.drawable.bg_form_field
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val nameInput = androidx.appcompat.widget.AppCompatEditText(this).apply {
            setSingleLine(true)
            background = null
            hint = getString(R.string.remember_content_name_hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(AppearanceCards.contentColor(this@RememberEditActivity))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(
                InputFilter.LengthFilter(RememberRepository.MAX_CONTENT_NAME_LENGTH)
            )
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        }
        MutedTextStyler.applyMutedHint(nameInput, this)
        nameInput.setText(content.name)
        nameInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val index = contents.indexOfFirst { item -> item.id == content.id }
                if (index >= 0) {
                    contents[index] = contents[index].copy(name = s?.toString().orEmpty())
                }
            }
        })

        val delete = ImageView(this).apply {
            setImageResource(R.drawable.ic_close)
            ImageViewCompat.setImageTintList(this, ColorStateList.valueOf(muted))
            contentDescription = getString(R.string.remember_delete_content)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { confirmRemoveContent(content.id) }
        }
        topRow.addView(nameInput)
        topRow.addView(delete)

        val visibility = SwitchCompat(this).apply {
            text = getString(R.string.remember_content_visible)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(muted)
            isChecked = content.visible
            setOnCheckedChangeListener { _, checked ->
                val index = contents.indexOfFirst { item -> item.id == content.id }
                if (index >= 0) {
                    contents[index] = contents[index].copy(visible = checked)
                }
            }
        }
        row.addView(topRow)
        row.addView(visibility)
        return row
    }

    private fun updateContentSection() {
        binding.contentsCount.text = getString(
            R.string.remember_contents_count,
            contents.size,
            RememberRepository.MAX_CONTENTS
        )
        val canAdd = contents.size < RememberRepository.MAX_CONTENTS
        binding.addContentButton.isVisible = canAdd
        binding.maxContentsHint.isVisible = !canAdd
    }

    private fun addContent() {
        if (contents.size >= RememberRepository.MAX_CONTENTS) {
            toast(R.string.remember_max_contents)
            return
        }
        contents += RememberContent(id = RememberRepository.newId(), name = "")
        rebuildContentRows()
        updateContentSection()
        binding.formScroll.post {
            if (!isFinishing && !isDestroyed) {
                binding.formScroll.smoothScrollTo(0, binding.contentsContainer.bottom)
            }
        }
    }

    private fun confirmRemoveContent(id: String) {
        val content = contents.firstOrNull { item -> item.id == id } ?: return
        val existed = originalEntry?.contents?.any { item -> item.id == id } == true
        if (existed) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.remember_delete_content)
                .setMessage(R.string.remember_delete_content_message)
                .setPositiveButton(R.string.remember_delete_confirm) { _, _ ->
                    performRemoveContent(content.id)
                }
                .setNegativeButton(R.string.dialog_cancel, null)
                .show()
        } else {
            performRemoveContent(content.id)
        }
    }

    private fun performRemoveContent(id: String) {
        if (contents.none { content -> content.id == id }) return
        contents.removeAll { content -> content.id == id }
        rebuildContentRows()
        updateContentSection()
    }

    private fun save() {
        val name = binding.nameInput.text?.toString().orEmpty().trim()
        if (name.isEmpty()) {
            toast(R.string.remember_name_required)
            binding.nameInput.requestFocus()
            return
        }
        val cleaned = contents.map { content ->
            content.copy(name = content.name.trim())
        }
        if (cleaned.any { content -> content.name.isEmpty() }) {
            toast(R.string.remember_content_name_required)
            return
        }
        if (cleaned.map { content -> content.name.lowercase() }.distinct().size != cleaned.size) {
            toast(R.string.remember_content_exists)
            return
        }

        val now = System.currentTimeMillis()
        val entry = RememberEntry(
            id = entryId ?: RememberRepository.newId(),
            name = name,
            contents = cleaned.take(RememberRepository.MAX_CONTENTS),
            createdAt = if (createdAt > 0L) createdAt else now,
            updatedAt = now
        )
        if (!repository.saveEntry(entry)) {
            toast(R.string.remember_save_failed)
            return
        }
        toast(R.string.remember_saved)
        setResult(Activity.RESULT_OK)
        finish()
    }

    private fun confirmDelete() {
        val id = entryId
        if (id == null) {
            finish()
            return
        }
        val displayName = binding.nameInput.text?.toString()?.trim()
            ?.takeIf { name -> name.isNotBlank() }
            ?: originalEntry?.name?.takeIf { name -> name.isNotBlank() }
            ?: getString(R.string.remember_untitled)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.remember_delete_title)
            .setMessage(getString(R.string.remember_delete_message, displayName))
            .setPositiveButton(R.string.remember_delete_confirm) { _, _ ->
                if (repository.deleteEntry(id)) {
                    toast(R.string.remember_deleted)
                    setResult(Activity.RESULT_OK)
                    finish()
                } else {
                    toast(R.string.remember_delete_failed)
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_ENTRY_ID, entryId)
        outState.putString(STATE_NAME, binding.nameInput.text?.toString().orEmpty())
        outState.putBoolean(STATE_CONTENTS_SAVED, true)
        outState.putStringArrayList(
            STATE_CONTENT_IDS,
            ArrayList(contents.map { content -> content.id })
        )
        outState.putStringArrayList(
            STATE_CONTENT_NAMES,
            ArrayList(contents.map { content -> content.name })
        )
        outState.putBooleanArray(
            STATE_CONTENT_VISIBLE,
            contents.map { content -> content.visible }.toBooleanArray()
        )
        super.onSaveInstanceState(outState)
    }

    private fun applyAppearance() {
        ThemeUi.applyTextAppBar(
            this,
            binding.appBar,
            binding.backButton,
            binding.titleText,
            binding.saveButton,
            binding.deleteButton
        )
        val subtitle = AppearanceCards.subtitleColor(this)
        val muted = AppearanceCards.mutedContentColor(this)
        binding.nameLabel.setTextColor(subtitle)
        binding.contentsTitle.setTextColor(subtitle)
        binding.contentsCount.setTextColor(muted)
        binding.maxContentsHint.setTextColor(muted)
        binding.addContentButton.setTextColor(AppearanceColors.themeColor(this))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }
}
