package com.example.dailyrecorder

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.example.dailyrecorder.data.ImportantEvent
import com.example.dailyrecorder.data.ImportantEventElement
import com.example.dailyrecorder.data.ImportantEventInstance
import com.example.dailyrecorder.data.ImportantEventRepository
import com.example.dailyrecorder.data.ImportantEventValue
import com.example.dailyrecorder.databinding.ActivityImportantEventOccurrenceEditBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.MutedTextStyler
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

/**
 * Form used from the diary to insert or edit one important-event occurrence.
 *
 * Unlike [ImportantEventEditActivity], which defines the class and its variable
 * names, this page fills in the concrete values of one occurrence. New
 * occurrences can choose the class inline (no dialog); existing occurrences
 * keep their class. Saving returns the instance id to the diary, which then
 * inserts or refreshes the card.
 */
class ImportantEventOccurrenceEditActivity : BaseActivity() {

    companion object {
        private const val EXTRA_INSTANCE_ID = "extra_instance_id"

        private const val STATE_SELECTED_EVENT_ID = "state_selected_event_id"
        private const val STATE_ELEMENT_IDS = "state_element_ids"
        private const val STATE_ELEMENT_VALUES = "state_element_values"

        const val RESULT_INSTANCE_ID = "result_instance_id"
        const val RESULT_DELETED_INSTANCE_ID = "result_deleted_instance_id"

        fun createIntent(context: Context): Intent =
            Intent(context, ImportantEventOccurrenceEditActivity::class.java)

        fun editIntent(context: Context, instanceId: String): Intent =
            Intent(context, ImportantEventOccurrenceEditActivity::class.java).apply {
                putExtra(EXTRA_INSTANCE_ID, instanceId)
            }
    }

    private lateinit var binding: ActivityImportantEventOccurrenceEditBinding
    private lateinit var repository: ImportantEventRepository

    private var originalInstance: ImportantEventInstance? = null
    private var isNew = true
    private val events = mutableListOf<ImportantEvent>()
    private var selectedEvent: ImportantEvent? = null
    private val elements = mutableListOf<ImportantEventElement>()
    private val elementInputs = mutableMapOf<String, EditText>()
    private val elementLabels = mutableMapOf<String, TextView>()
    private val initialValues = mutableMapOf<String, String>()
    private var suppressChipCallbacks = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityImportantEventOccurrenceEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar, handleIme = true)
        repository = ImportantEventRepository.from(this)

        val instanceId = intent.getStringExtra(EXTRA_INSTANCE_ID)
            ?.takeIf { id -> id.isNotBlank() }
        if (instanceId != null) {
            val instance = repository.instanceById(instanceId)
            if (instance == null) {
                toast(R.string.important_event_open_failed)
                finish()
                return
            }
            originalInstance = instance
            isNew = false
            selectedEvent = repository.eventById(instance.eventId)
            val event = selectedEvent
            if (event != null) {
                elements += event.elements.take(ImportantEventRepository.MAX_ELEMENTS)
            } else {
                // The class was deleted; keep editing the stored snapshots.
                elements += instance.values.map { value ->
                    ImportantEventElement(value.elementId, value.elementName)
                }
            }
            instance.values.forEach { value ->
                initialValues[value.elementId] = value.value
            }
        } else {
            events += repository.events()
            if (events.isEmpty()) {
                toast(R.string.diary_tag_no_important_events)
                finish()
                return
            }
            val restoredId = savedInstanceState?.getString(STATE_SELECTED_EVENT_ID)
            selectedEvent = events.firstOrNull { event -> event.id == restoredId }
                ?: events.first()
            selectedEvent?.elements
                ?.take(ImportantEventRepository.MAX_ELEMENTS)
                ?.let { list -> elements += list }
        }

        restoreDraftValues(savedInstanceState)
        setupToolbar()
        setupEventChooser()
        updateEventName()
        rebuildElementFields()
        applyAppearance()

        if (savedInstanceState == null && isNew && elements.isNotEmpty()) {
            binding.formScroll.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                focusFirstElement()
            }, 150)
        }
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
    }

    private fun restoreDraftValues(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) return
        val ids = savedInstanceState.getStringArrayList(STATE_ELEMENT_IDS).orEmpty()
        val values = savedInstanceState.getStringArrayList(STATE_ELEMENT_VALUES).orEmpty()
        ids.zip(values).forEach { (id, value) ->
            initialValues[id] = value
        }
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setTitle(
            if (isNew) {
                R.string.important_event_occurrence_new_title
            } else {
                R.string.important_event_edit_title
            }
        )
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_save -> {
                    save()
                    true
                }

                R.id.action_delete -> {
                    delete()
                    true
                }

                else -> false
            }
        }
    }

    private fun setupEventChooser() {
        val showChooser = isNew && events.size > 1
        binding.eventSelectHint.isVisible = showChooser
        binding.eventChipGroup.isVisible = showChooser
        if (!showChooser) return

        binding.eventChipGroup.removeAllViews()
        suppressChipCallbacks = true
        events.forEach { event ->
            val chip = Chip(this).apply {
                text = event.name.ifBlank {
                    getString(R.string.important_event_untitled)
                }
                isCheckable = true
                isChecked = event.id == selectedEvent?.id
                tag = event.id
            }
            chip.setOnCheckedChangeListener { _, checked ->
                if (checked && !suppressChipCallbacks) {
                    onEventSelected(event)
                }
            }
            binding.eventChipGroup.addView(chip)
        }
        suppressChipCallbacks = false
    }

    private fun onEventSelected(event: ImportantEvent) {
        if (selectedEvent?.id == event.id) return
        selectedEvent = event
        elements.clear()
        elements += event.elements.take(ImportantEventRepository.MAX_ELEMENTS)
        initialValues.clear()
        updateEventName()
        rebuildElementFields()
    }

    private fun updateEventName() {
        val name = selectedEvent?.name?.takeIf { value -> value.isNotBlank() }
            ?: originalInstance?.eventName?.takeIf { value -> value.isNotBlank() }
            ?: getString(R.string.important_event_untitled)
        binding.eventNameValue.text = name
    }

    private fun rebuildElementFields() {
        binding.elementsContainer.removeAllViews()
        elementInputs.clear()
        elementLabels.clear()

        elements.forEach { element ->
            val label = TextView(this).apply {
                text = element.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(AppearanceCards.subtitleColor(this@ImportantEventOccurrenceEditActivity))
                setPadding(0, dp(14), 0, dp(6))
            }
            val input = EditText(this).apply {
                hint = getString(R.string.important_event_value_hint, element.name)
                setText(
                    initialValues[element.id]
                        ?: originalInstance?.values
                            ?.firstOrNull { value -> value.elementName == element.name }
                            ?.value
                        ?: ""
                )
                setTextColor(
                    ContextCompat.getColor(
                        this@ImportantEventOccurrenceEditActivity,
                        R.color.diary_text
                    )
                )
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = ContextCompat.getDrawable(
                    this@ImportantEventOccurrenceEditActivity,
                    R.drawable.bg_form_field
                )
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                filters = arrayOf(
                    InputFilter.LengthFilter(ImportantEventRepository.MAX_VALUE_LENGTH)
                )
                minLines = 2
                maxLines = 4
                gravity = Gravity.TOP or Gravity.START
            }
            MutedTextStyler.applyMutedHint(input, this)

            binding.elementsContainer.addView(
                label,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            binding.elementsContainer.addView(
                input,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            elementInputs[element.id] = input
            elementLabels[element.id] = label
        }

        val hasElements = elements.isNotEmpty()
        binding.elementsHint.isVisible = hasElements
        binding.noElementsHint.isVisible = !hasElements
    }

    private fun focusFirstElement() {
        val element = elements.firstOrNull() ?: return
        val input = elementInputs[element.id] ?: return
        input.requestFocus()
        val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        manager?.showSoftInput(input, 0)
    }

    // ---------------------------------------------------------------------
    // Save / delete
    // ---------------------------------------------------------------------

    private fun save() {
        val event = selectedEvent
        if (isNew && event == null) {
            toast(R.string.important_event_save_failed)
            return
        }

        val values = elements.mapNotNull { element ->
            val value = elementInputs[element.id]?.text?.toString().orEmpty().trim()
            if (value.isEmpty()) {
                null
            } else {
                ImportantEventValue(
                    elementId = element.id,
                    elementName = element.name,
                    value = value
                )
            }
        }

        val original = originalInstance
        if (original == null) {
            val instance = repository.createInstance(event!!, values)
            if (instance == null) {
                toast(R.string.important_event_save_failed)
                return
            }
            setResult(
                Activity.RESULT_OK,
                Intent().putExtra(RESULT_INSTANCE_ID, instance.id)
            )
        } else {
            val updated = original.copy(
                eventName = event?.name?.takeIf { name -> name.isNotBlank() }
                    ?: original.eventName,
                values = values
            )
            if (!repository.saveInstance(updated)) {
                toast(R.string.important_event_save_failed)
                return
            }
            setResult(
                Activity.RESULT_OK,
                Intent().putExtra(RESULT_INSTANCE_ID, updated.id)
            )
        }
        finish()
    }

    private fun delete() {
        val original = originalInstance
        if (original == null) {
            // A new draft has nothing to delete; leaving simply discards it.
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.important_event_instance_delete_title)
            .setMessage(R.string.important_event_instance_delete_message)
            .setPositiveButton(R.string.important_event_delete_confirm) { _, _ ->
                if (!repository.deleteInstance(original.id)) {
                    toast(R.string.important_event_instance_delete_failed)
                    return@setPositiveButton
                }
                setResult(
                    Activity.RESULT_OK,
                    Intent().putExtra(RESULT_DELETED_INSTANCE_ID, original.id)
                )
                finish()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_SELECTED_EVENT_ID, selectedEvent?.id)
        outState.putStringArrayList(
            STATE_ELEMENT_IDS,
            ArrayList(elements.map { element -> element.id })
        )
        outState.putStringArrayList(
            STATE_ELEMENT_VALUES,
            ArrayList(
                elements.map { element ->
                    elementInputs[element.id]?.text?.toString().orEmpty()
                }
            )
        )
        super.onSaveInstanceState(outState)
    }

    // ---------------------------------------------------------------------
    // Appearance
    // ---------------------------------------------------------------------

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        val subtitle = AppearanceCards.subtitleColor(this)
        binding.eventLabel.setTextColor(subtitle)
        binding.elementsTitle.setTextColor(subtitle)
        binding.eventNameValue.setTextColor(AppearanceCards.contentColor(this))
        elementLabels.values.forEach { label -> label.setTextColor(subtitle) }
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
