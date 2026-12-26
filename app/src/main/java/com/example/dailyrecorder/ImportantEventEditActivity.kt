package com.example.dailyrecorder

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputFilter
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import com.example.dailyrecorder.data.ImportantEvent
import com.example.dailyrecorder.data.ImportantEventElement
import com.example.dailyrecorder.data.ImportantEventRepository
import com.example.dailyrecorder.databinding.ActivityImportantEventEditBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.MutedTextStyler
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

/**
 * Defines or edits one important-event class.
 *
 * The page contains the class name and the list of event elements. An element
 * is only a variable name here; its concrete value is filled in later, when the
 * class is inserted into a diary. A new class starts with 时间 / 地点 / 人物,
 * and every element can be deleted. While fewer than
 * [ImportantEventRepository.MAX_ELEMENTS] elements exist, a new variable name
 * can be added.
 *
 * The app bar has the back button on the left, then 删除 and 保存 from left to
 * right, so 保存 is the right-most action.
 */
class ImportantEventEditActivity : BaseActivity() {

    companion object {
        private const val EXTRA_EVENT_ID = "extra_event_id"

        private const val STATE_EVENT_ID = "state_event_id"
        private const val STATE_NAME = "state_name"
        private const val STATE_NEW_ELEMENT = "state_new_element"
        private const val STATE_ELEMENTS_SAVED = "state_elements_saved"
        private const val STATE_ELEMENT_IDS = "state_element_ids"
        private const val STATE_ELEMENT_NAMES = "state_element_names"

        fun createNew(context: Context) {
            context.startActivity(Intent(context, ImportantEventEditActivity::class.java))
        }

        fun open(context: Context, eventId: String) {
            val intent = Intent(context, ImportantEventEditActivity::class.java).apply {
                putExtra(EXTRA_EVENT_ID, eventId)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityImportantEventEditBinding
    private lateinit var repository: ImportantEventRepository

    private var eventId: String? = null
    private var originalEvent: ImportantEvent? = null
    private var createdAt = 0L

    private val elements = mutableListOf<ImportantEventElement>()
    private val elementLabels = mutableMapOf<String, TextView>()
    private val elementVisibilitySwitches = mutableMapOf<String, SwitchCompat>()
    private val elementDeleteButtons = mutableMapOf<String, ImageView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityImportantEventEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar, handleIme = true)
        repository = ImportantEventRepository.from(this)

        eventId = savedInstanceState?.getString(STATE_EVENT_ID)
            ?: intent.getStringExtra(EXTRA_EVENT_ID)
        originalEvent = eventId?.let { id -> repository.eventById(id) }
        if (eventId != null && originalEvent == null) {
            toast(R.string.important_event_open_failed)
            finish()
            return
        }
        createdAt = originalEvent?.createdAt ?: System.currentTimeMillis()
        restoreElements(savedInstanceState)

        binding.titleText.setText(
            if (originalEvent == null) {
                R.string.important_event_new_title
            } else {
                R.string.important_event_edit_title
            }
        )
        binding.nameInput.setText(
            savedInstanceState?.getString(STATE_NAME) ?: originalEvent?.name.orEmpty()
        )
        binding.newElementInput.setText(savedInstanceState?.getString(STATE_NEW_ELEMENT).orEmpty())
        binding.nameInput.filters = arrayOf(
            InputFilter.LengthFilter(ImportantEventRepository.MAX_EVENT_NAME_LENGTH)
        )
        binding.newElementInput.filters = arrayOf(
            InputFilter.LengthFilter(ImportantEventRepository.MAX_ELEMENT_NAME_LENGTH)
        )
        MutedTextStyler.applyMutedHint(binding.nameInput, this)
        MutedTextStyler.applyMutedHint(binding.newElementInput, this)

        binding.backButton.setOnClickListener { finish() }
        binding.saveButton.setOnClickListener { save() }
        binding.deleteButton.setOnClickListener { confirmDelete() }
        binding.addElementButton.setOnClickListener { addElement() }
        binding.newElementInput.setOnEditorActionListener { _, _, _ ->
            addElement()
            true
        }

        rebuildElementRows()
        updateElementSection()
        applyAppearance()
        if (savedInstanceState == null && originalEvent == null) {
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
    }

    // ---------------------------------------------------------------------
    // Elements (variable names)
    // ---------------------------------------------------------------------

    private fun restoreElements(savedInstanceState: Bundle?) {
        val elementsSaved = savedInstanceState?.getBoolean(STATE_ELEMENTS_SAVED, false) == true
        val ids = savedInstanceState?.getStringArrayList(STATE_ELEMENT_IDS).orEmpty()
        val names = savedInstanceState?.getStringArrayList(STATE_ELEMENT_NAMES).orEmpty()
        val storedEvent = originalEvent
        when {
            elementsSaved -> {
                ids.zip(names).forEach { (id, name) ->
                    if (name.isNotBlank() && elements.size < ImportantEventRepository.MAX_ELEMENTS) {
                        elements += ImportantEventElement(id = id, name = name)
                    }
                }
            }

            storedEvent != null -> {
                elements += storedEvent.elements
                    .take(ImportantEventRepository.MAX_ELEMENTS)
            }

            else -> {
                // A new class starts from the built-in 时间 / 地点 / 人物 names.
                elements += repository.defaultElements()
                    .take(ImportantEventRepository.MAX_ELEMENTS)
            }
        }
    }

    private fun rebuildElementRows() {
        binding.elementsContainer.removeAllViews()
        elementLabels.clear()
        elementVisibilitySwitches.clear()
        elementDeleteButtons.clear()

        elements.forEach { element ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(8), dp(8), dp(6))
                background = ContextCompat.getDrawable(
                    this@ImportantEventEditActivity,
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
            val label = TextView(this).apply {
                text = element.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(AppearanceCards.contentColor(this@ImportantEventEditActivity))
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }
            val delete = ImageView(this).apply {
                setImageResource(R.drawable.ic_close)
                ImageViewCompat.setImageTintList(
                    this,
                    ColorStateList.valueOf(
                        AppearanceCards.mutedContentColor(this@ImportantEventEditActivity)
                    )
                )
                contentDescription = getString(R.string.important_event_delete_element)
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setOnClickListener { removeElement(element.id) }
            }
            topRow.addView(label)
            topRow.addView(delete)

            val visibility = SwitchCompat(this).apply {
                text = getString(R.string.important_event_element_visible)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(AppearanceCards.mutedContentColor(this@ImportantEventEditActivity))
                isChecked = element.visible
                setOnCheckedChangeListener { _, checked ->
                    val index = elements.indexOfFirst { item -> item.id == element.id }
                    if (index >= 0) {
                        elements[index] = elements[index].copy(visible = checked)
                    }
                }
            }
            row.addView(topRow)
            row.addView(visibility)
            binding.elementsContainer.addView(row)
            elementLabels[element.id] = label
            elementVisibilitySwitches[element.id] = visibility
            elementDeleteButtons[element.id] = delete
        }
    }

    private fun updateElementSection() {
        val canAdd = elements.size < ImportantEventRepository.MAX_ELEMENTS
        binding.newElementSection.isVisible = canAdd
        binding.maxElementsHint.isVisible = !canAdd
        binding.elementsHint.setText(
            if (elements.isEmpty()) {
                R.string.important_event_empty_elements_hint
            } else {
                R.string.important_event_elements_hint
            }
        )
    }

    private fun addElement() {
        val name = binding.newElementInput.text?.toString().orEmpty().trim()
        if (name.isEmpty()) {
            toast(R.string.important_event_element_name_required)
            return
        }
        if (elements.size >= ImportantEventRepository.MAX_ELEMENTS) {
            toast(R.string.important_event_max_elements)
            updateElementSection()
            return
        }
        if (elements.any { element -> element.name.equals(name, ignoreCase = true) }) {
            toast(R.string.important_event_element_exists)
            return
        }

        elements += ImportantEventElement(
            id = ImportantEventRepository.newId(),
            name = name.take(ImportantEventRepository.MAX_ELEMENT_NAME_LENGTH)
        )
        binding.newElementInput.setText("")
        rebuildElementRows()
        updateElementSection()
        toast(R.string.important_event_element_added)
        binding.formScroll.post {
            if (!isFinishing && !isDestroyed) {
                binding.formScroll.smoothScrollTo(0, binding.elementsContainer.bottom)
            }
        }
    }

    private fun removeElement(id: String) {
        if (elements.none { element -> element.id == id }) return
        val existed = originalEvent?.elements?.any { element -> element.id == id } == true
        if (existed) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.important_event_delete_element)
                .setMessage(R.string.important_event_delete_element_message)
                .setPositiveButton(R.string.important_event_delete_confirm) { _, _ ->
                    performRemoveElement(id)
                }
                .setNegativeButton(R.string.dialog_cancel, null)
                .show()
        } else {
            performRemoveElement(id)
        }
    }

    private fun performRemoveElement(id: String) {
        if (elements.none { element -> element.id == id }) return
        elements.removeAll { element -> element.id == id }
        rebuildElementRows()
        updateElementSection()
        toast(R.string.important_event_element_removed)
    }

    // ---------------------------------------------------------------------
    // Save / delete
    // ---------------------------------------------------------------------

    private fun save() {
        val name = binding.nameInput.text?.toString().orEmpty().trim()
        if (name.isEmpty()) {
            toast(R.string.important_event_name_required)
            binding.nameInput.requestFocus()
            return
        }

        val now = System.currentTimeMillis()
        val event = ImportantEvent(
            id = eventId ?: ImportantEventRepository.newId(),
            name = name,
            elements = elements.toList(),
            createdAt = if (createdAt > 0L) createdAt else now,
            updatedAt = now
        )
        if (!repository.saveEvent(event)) {
            toast(R.string.important_event_save_failed)
            return
        }
        toast(R.string.important_event_saved)
        setResult(Activity.RESULT_OK)
        finish()
    }

    private fun confirmDelete() {
        if (eventId == null) {
            // Nothing has been written yet, so leaving is the same as deleting
            // the unsaved draft.
            finish()
            return
        }
        val displayName = binding.nameInput.text?.toString()?.trim()
            ?.takeIf { name -> name.isNotBlank() }
            ?: originalEvent?.name?.takeIf { name -> name.isNotBlank() }
            ?: getString(R.string.important_event_untitled)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.important_event_delete_title)
            .setMessage(getString(R.string.important_event_delete_message, displayName))
            .setPositiveButton(R.string.important_event_delete_confirm) { _, _ ->
                deleteEvent()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun deleteEvent() {
        val id = eventId ?: return
        if (!repository.deleteEvent(id)) {
            toast(R.string.important_event_delete_failed)
            return
        }
        toast(R.string.important_event_deleted)
        setResult(Activity.RESULT_OK)
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_EVENT_ID, eventId)
        outState.putString(STATE_NAME, binding.nameInput.text?.toString().orEmpty())
        outState.putString(STATE_NEW_ELEMENT, binding.newElementInput.text?.toString().orEmpty())
        outState.putBoolean(STATE_ELEMENTS_SAVED, true)
        outState.putStringArrayList(
            STATE_ELEMENT_IDS,
            ArrayList(elements.map { element -> element.id })
        )
        outState.putStringArrayList(
            STATE_ELEMENT_NAMES,
            ArrayList(elements.map { element -> element.name })
        )
        super.onSaveInstanceState(outState)
    }

    // ---------------------------------------------------------------------
    // Appearance
    // ---------------------------------------------------------------------

    private fun applyAppearance() {
        ThemeUi.applyTextAppBar(
            this,
            binding.appBar,
            binding.backButton,
            binding.titleText,
            binding.deleteButton,
            binding.saveButton
        )

        val subtitle = AppearanceCards.subtitleColor(this)
        val content = AppearanceCards.contentColor(this)
        val muted = AppearanceCards.mutedContentColor(this)
        listOf(binding.nameLabel, binding.elementsTitle, binding.newElementTitle)
            .forEach { label -> label.setTextColor(subtitle) }
        elementLabels.values.forEach { label -> label.setTextColor(content) }
        elementDeleteButtons.values.forEach { icon ->
            ImageViewCompat.setImageTintList(
                icon,
                ColorStateList.valueOf(muted)
            )
        }
        elementVisibilitySwitches.values.forEach { switch ->
            switch.setTextColor(muted)
        }
        binding.addElementButton.setTextColor(AppearanceColors.themeColor(this))
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }
}
