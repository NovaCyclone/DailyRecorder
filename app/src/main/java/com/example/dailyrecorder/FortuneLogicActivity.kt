package com.example.dailyrecorder

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.doAfterTextChanged
import com.example.dailyrecorder.data.FortuneCategory
import com.example.dailyrecorder.data.FortuneComparator
import com.example.dailyrecorder.data.FortuneControl
import com.example.dailyrecorder.data.FortuneDurationComparator
import com.example.dailyrecorder.data.FortuneLogic
import com.example.dailyrecorder.data.FortuneLogicStore
import com.example.dailyrecorder.data.FortuneRules
import com.example.dailyrecorder.data.FortuneStore
import com.example.dailyrecorder.data.FortuneStreak
import com.example.dailyrecorder.data.FortuneText
import com.example.dailyrecorder.data.ScheduleEvent
import com.example.dailyrecorder.databinding.ActivityFortuneLogicBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.FortuneLogicFormatter
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Creates or edits one custom draw rule: its category / control / constraint,
 * its optional streak ("持续时间") condition, its weight and the prompt lines
 * of its own txt file.
 */
class FortuneLogicActivity : BaseActivity() {

    companion object {
        private const val EXTRA_LOGIC_ID = "extra_logic_id"
        private const val EXTRA_MAIN_MODE = "extra_main_mode"

        fun openNew(context: Context) {
            context.startActivity(Intent(context, FortuneLogicActivity::class.java))
        }

        fun openEdit(context: Context, logicId: String) {
            val intent = Intent(context, FortuneLogicActivity::class.java).apply {
                putExtra(EXTRA_LOGIC_ID, logicId)
            }
            context.startActivity(intent)
        }

        /** Opens the prompt editor of the fixed-weight `main.txt`. */
        fun openMain(context: Context) {
            val intent = Intent(context, FortuneLogicActivity::class.java).apply {
                putExtra(EXTRA_MAIN_MODE, true)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityFortuneLogicBinding
    private lateinit var store: FortuneStore
    private lateinit var logicStore: FortuneLogicStore

    private var mainMode = false
    private var existing: FortuneLogic? = null
    private var category = FortuneCategory.DIARY
    private var control = FortuneControl.WORD_COUNT
    private var comparator = FortuneComparator.GREATER
    private var durationComparator = FortuneDurationComparator.NONE
    private var fileName = ""
    private var lastControl: FortuneControl? = null
    private val prompts = mutableListOf<String>()

    /** Set by every user edit so leaving the screen can save instead of lose. */
    private var dirty = false

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            requestExit()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFortuneLogicBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar, handleIme = true)

        logicStore = FortuneLogicStore.from(this)
        store = logicStore.store
        val logics = logicStore.load()
        mainMode = intent.getBooleanExtra(EXTRA_MAIN_MODE, false)
        existing = if (mainMode) {
            null
        } else {
            intent.getStringExtra(EXTRA_LOGIC_ID)?.let { id ->
                logics.firstOrNull { logic -> logic.id == id }
            }
        }

        if (mainMode) {
            fileName = FortuneStore.MAIN_FILE_NAME
            store.ensureMain()
            prompts += store.readPrompts(fileName)
        } else if (existing != null) {
            val logic = existing!!
            category = logic.category
            control = logic.control
            comparator = logic.comparator
            durationComparator = logic.durationComparator
            fileName = logic.fileName
            prompts += store.readPrompts(fileName)
            binding.weightInput.setText(String.format(Locale.US, "%d", logic.weight))
            if (logic.requiresDuration) {
                binding.durationValue1Input.setText(
                    String.format(Locale.US, "%d", logic.durationValue1)
                )
                if (logic.durationComparator == FortuneDurationComparator.BETWEEN) {
                    binding.durationValue2Input.setText(
                        String.format(Locale.US, "%d", logic.durationValue2)
                    )
                }
            }
            fillValues(logic)
        } else {
            category = FortuneCategory.DIARY
            control = FortuneControl.WORD_COUNT
            comparator = FortuneComparator.GREATER
            fileName = logicStore.nextFileName(category, control, logics)
            binding.weightInput.setText(
                String.format(Locale.US, "%d", FortuneLogicStore.DEFAULT_WEIGHT)
            )
        }

        setupToolbar()
        binding.addPromptButton.setOnClickListener { showAddPromptDialog() }
        binding.saveButton.setOnClickListener {
            if (mainMode) saveMain() else save()
        }
        if (mainMode) {
            setupMainMode()
        } else {
            binding.categoryField.setOnClickListener { showCategoryPicker() }
            binding.controlField.setOnClickListener { showControlPicker() }
            binding.comparatorField.setOnClickListener { showComparatorPicker() }
            binding.durationField.setOnClickListener { showDurationPicker() }
            binding.deleteButton.setOnClickListener { confirmDelete() }
            binding.deleteButton.isVisible = existing != null
            applyConditionUi()
        }

        applyAppearance()
        renderPrompts()
        observeFieldChanges()
        onBackPressedDispatcher.addCallback(this, backCallback)
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
        renderPrompts()
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { requestExit() }
        binding.toolbar.setTitle(
            when {
                mainMode -> R.string.fortune_main_title
                existing == null -> R.string.fortune_logic_new_title
                else -> R.string.fortune_logic_edit_title
            }
        )
    }

    /** Watches the numeric fields so leaving can save instead of discard. */
    private fun observeFieldChanges() {
        listOf(
            binding.weightInput,
            binding.value1Input,
            binding.value2Input,
            binding.durationValue1Input,
            binding.durationValue2Input
        ).forEach { input ->
            input.doAfterTextChanged { dirty = true }
        }
    }

    /**
     * Leaving the editor first tries to persist the current state. Only when it
     * cannot be saved (for example an invalid weight) the user is asked whether
     * to discard the changes, so adding prompt lines and pressing back no
     * longer loses them.
     */
    private fun requestExit() {
        if (!dirty) {
            finish()
            return
        }
        val saved = if (mainMode) trySaveMain() else trySaveLogic()
        if (saved) {
            toast(R.string.fortune_logic_saved)
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.fortune_logic_unsaved_title)
            .setMessage(R.string.fortune_logic_unsaved_message)
            .setPositiveButton(R.string.fortune_logic_unsaved_discard) { _, _ ->
                dirty = false
                finish()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        val theme = AppearanceColors.themeColor(this)
        binding.saveButton.backgroundTintList = ColorStateList.valueOf(theme)
        binding.saveButton.setTextColor(ThemePalette.contrastOn(theme))
    }

    /** `main.txt` keeps its fixed weight 1, so only its prompts are editable. */
    private fun setupMainMode() {
        binding.mainModeHint.isVisible = true
        binding.selectorRow.isVisible = false
        binding.durationSection.isVisible = false
        binding.conditionHelp.isVisible = false
        binding.paramLabel.isVisible = false
        binding.paramRow.isVisible = false
        binding.weightLabel.isVisible = false
        binding.weightInput.isVisible = false
        binding.weightHint.isVisible = false
        binding.deleteButton.isVisible = false
        binding.promptEmpty.setText(R.string.fortune_main_prompts_empty)
        binding.fileLabel.text = getString(R.string.fortune_logic_file, fileName)
    }

    private fun saveMain() {
        if (!trySaveMain()) return
        toast(R.string.fortune_logic_saved)
        finish()
    }

    private fun trySaveMain(): Boolean {
        if (prompts.isEmpty()) {
            toast(R.string.fortune_main_prompts_empty)
            return false
        }
        if (!store.writePrompts(FortuneStore.MAIN_FILE_NAME, prompts)) {
            toast(R.string.fortune_logic_save_failed)
            return false
        }
        return true
    }

    // ---------------------------------------------------------------------
    // Category / control / constraint
    // ---------------------------------------------------------------------

    private fun fillValues(logic: FortuneLogic) {
        when {
            FortuneRules.isDate(control) -> {
                binding.value1Input.setText(
                    FortuneLogicFormatter.formatMonthDay(logic.value1.roundToInt())
                )
                binding.value2Input.setText(
                    FortuneLogicFormatter.formatMonthDay(logic.value2.roundToInt())
                )
            }

            FortuneRules.isTime(control) -> {
                binding.value1Input.setText(ScheduleEvent.formatTime(logic.value1.roundToInt()))
                binding.value2Input.setText(ScheduleEvent.formatTime(logic.value2.roundToInt()))
            }

            FortuneRules.isInteger(control) -> {
                binding.value1Input.setText(
                    String.format(Locale.US, "%d", logic.value1.roundToInt())
                )
                binding.value2Input.setText(
                    String.format(Locale.US, "%d", logic.value2.roundToInt())
                )
            }

            else -> {
                binding.value1Input.setText(FortuneLogicFormatter.formatDecimal(logic.value1))
                binding.value2Input.setText(FortuneLogicFormatter.formatDecimal(logic.value2))
            }
        }
    }

    private fun applyConditionUi() {
        val controls = FortuneRules.controlsFor(category)
        if (control !in controls) {
            control = controls.first()
        }
        // 日期只用 是 / 介于；其他条件保持 大于 / 小于 / 介于。
        val comparators = FortuneRules.comparatorsFor(control)
        if (comparator !in comparators) {
            comparator = comparators.first()
        }

        binding.categoryField.text = FortuneLogicFormatter.categoryLabel(this, category)
        binding.controlField.text = FortuneLogicFormatter.controlLabel(this, category, control)
        binding.comparatorField.text = FortuneLogicFormatter.comparatorLabel(this, comparator)
        binding.conditionHelp.text = FortuneLogicFormatter.help(this, category, control)

        val between = comparator == FortuneComparator.BETWEEN
        binding.value2Input.isVisible = between
        binding.rangeDash.isVisible = between

        if (lastControl != null && lastControl != control) {
            // The old numbers no longer mean the same thing under a new control.
            binding.value1Input.setText("")
            binding.value2Input.setText("")
        }
        lastControl = control

        val inputType = when {
            FortuneRules.isDate(control) || FortuneRules.isTime(control) ->
                InputType.TYPE_CLASS_TEXT

            FortuneRules.isDecimal(control) -> InputType.TYPE_CLASS_NUMBER or
                InputType.TYPE_NUMBER_FLAG_DECIMAL or
                InputType.TYPE_NUMBER_FLAG_SIGNED

            else -> InputType.TYPE_CLASS_NUMBER
        }
        binding.value1Input.inputType = inputType
        binding.value2Input.inputType = inputType

        binding.paramLabel.setText(FortuneLogicFormatter.parameterLabel(this, control))
        binding.value1Input.hint = getString(
            if (between) hintBetween(control, first = true) else hintSingle(control)
        )
        binding.value2Input.hint = getString(
            if (between) hintBetween(control, first = false) else hintSingle(control)
        )

        if (existing == null) {
            val prefix = FortuneRules.filePrefix(category, control)
            if (!fileName.startsWith(prefix)) {
                fileName = logicStore.nextFileName(category, control, logicStore.load())
            }
        }
        binding.fileLabel.text = getString(R.string.fortune_logic_file, fileName)

        applyDurationUi()
    }

    /** The optional "consecutive days" condition under the selector row. */
    private fun applyDurationUi() {
        binding.durationField.text = FortuneLogicFormatter.durationComparatorLabel(
            this,
            durationComparator
        )
        val durationBetween = durationComparator == FortuneDurationComparator.BETWEEN
        val required = durationComparator != FortuneDurationComparator.NONE
        binding.durationInputRow.isVisible = required
        binding.durationValue2Input.isVisible = durationBetween
        binding.durationDash.isVisible = durationBetween
        binding.durationValue1Input.inputType = InputType.TYPE_CLASS_NUMBER
        binding.durationValue2Input.inputType = InputType.TYPE_CLASS_NUMBER
        binding.durationValue1Input.hint = getString(
            if (durationBetween) R.string.fortune_hint_min else R.string.fortune_hint_days
        )
        binding.durationValue2Input.hint = getString(R.string.fortune_hint_days_max)
    }

    private fun hintSingle(control: FortuneControl): Int = when {
        FortuneRules.isDate(control) -> R.string.fortune_hint_date
        FortuneRules.isTime(control) -> R.string.fortune_hint_time
        FortuneRules.isMood(control) -> R.string.fortune_hint_mood
        FortuneRules.isDecimal(control) -> R.string.fortune_hint_decimal
        else -> R.string.fortune_hint_number
    }

    private fun hintBetween(control: FortuneControl, first: Boolean): Int = when {
        FortuneRules.isDate(control) ->
            if (first) R.string.fortune_hint_date_min else R.string.fortune_hint_date_max

        FortuneRules.isTime(control) ->
            if (first) R.string.fortune_hint_time_min else R.string.fortune_hint_time_max

        else -> if (first) R.string.fortune_hint_min else R.string.fortune_hint_max
    }

    private fun showCategoryPicker() {
        val options = FortuneCategory.entries.toList()
        val labels = options.map { value ->
            FortuneLogicFormatter.categoryLabel(this, value)
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.fortune_category_label)
            .setSingleChoiceItems(labels, options.indexOf(category)) { dialog, which ->
                category = options[which]
                dirty = true
                applyConditionUi()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun showControlPicker() {
        val options = FortuneRules.controlsFor(category)
        val labels = options.map { value ->
            FortuneLogicFormatter.controlLabel(this, category, value)
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.fortune_control_label)
            .setSingleChoiceItems(labels, options.indexOf(control)) { dialog, which ->
                control = options[which]
                dirty = true
                applyConditionUi()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun showComparatorPicker() {
        val options = FortuneRules.comparatorsFor(control)
        val labels = options.map { value ->
            FortuneLogicFormatter.comparatorLabel(this, value)
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.fortune_comparator_label)
            .setSingleChoiceItems(labels, options.indexOf(comparator)) { dialog, which ->
                comparator = options[which]
                dirty = true
                applyConditionUi()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun showDurationPicker() {
        val options = FortuneDurationComparator.entries.toList()
        val labels = options.map { value ->
            FortuneLogicFormatter.durationComparatorLabel(this, value)
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.fortune_duration_label)
            .setSingleChoiceItems(labels, options.indexOf(durationComparator)) { dialog, which ->
                durationComparator = options[which]
                dirty = true
                applyConditionUi()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    // ---------------------------------------------------------------------
    // Prompt texts
    // ---------------------------------------------------------------------

    private fun renderPrompts() {
        binding.promptList.removeAllViews()
        binding.promptEmpty.isVisible = prompts.isEmpty()
        binding.promptCount.text = resources.getQuantityString(
            R.plurals.fortune_logic_prompt_count,
            prompts.size,
            prompts.size
        )
        prompts.forEachIndexed { index, prompt ->
            binding.promptList.addView(createPromptRow(index, prompt))
        }
    }

    private fun createPromptRow(index: Int, prompt: String): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_form_field)
            setPadding(dp(14), dp(8), dp(4), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }

        val text = TextView(this).apply {
            this.text = prompt
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(ContextCompat.getColor(this@FortuneLogicActivity, R.color.ink))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), dp(8), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { showPrompt(prompt, index) }
        }
        row.addView(text)

        val delete = ImageButton(this).apply {
            setImageResource(R.drawable.ic_close)
            background = null
            contentDescription = getString(R.string.fortune_logic_prompt_delete)
            ImageViewCompat.setImageTintList(
                this,
                ColorStateList.valueOf(AppearanceCards.mutedContentColor(this@FortuneLogicActivity))
            )
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener {
                prompts.removeAt(index)
                dirty = true
                renderPrompts()
            }
        }
        row.addView(delete)
        return row
    }

    /** Tapping a prompt edits it in place; line breaks stay inside this prompt. */
    private fun showPrompt(prompt: String, index: Int) {
        val input = EditText(this).apply {
            setText(FortuneText.withLineBreaks(prompt))
            setSelection(text.length)
            hint = getString(R.string.fortune_logic_prompt_edit_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val container = FrameLayout(this).apply {
            setPadding(dp(20), dp(4), dp(20), 0)
            addView(
                input,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.fortune_logic_prompt_edit_title)
            .setView(container)
            .setPositiveButton(R.string.fortune_logic_save, null)
            .setNegativeButton(R.string.dialog_cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                // Prompts live one per line in the txt files, so real line
                // breaks typed here become the "\n" escape again.
                val updated = input.text?.toString().orEmpty()
                    .replace("\r\n", "\n")
                    .replace("\n", "\\n")
                    .trim()
                if (updated.isEmpty()) {
                    toast(R.string.fortune_logic_prompt_add_empty)
                    return@setOnClickListener
                }
                if (index !in prompts.indices) {
                    dialog.dismiss()
                    return@setOnClickListener
                }
                prompts[index] = updated
                dirty = true
                renderPrompts()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun showAddPromptDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.fortune_logic_prompt_add_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val container = FrameLayout(this).apply {
            setPadding(dp(20), dp(4), dp(20), 0)
            addView(
                input,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.fortune_logic_prompt_add_title)
            .setView(container)
            .setPositiveButton(R.string.fortune_logic_prompt_add_confirm, null)
            .setNegativeButton(R.string.dialog_cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val lines = input.text?.toString().orEmpty()
                    .split('\n')
                    .map { line -> line.trim() }
                    .filter { line -> line.isNotEmpty() }
                if (lines.isEmpty()) {
                    toast(R.string.fortune_logic_prompt_add_empty)
                    return@setOnClickListener
                }
                prompts += lines
                dirty = true
                renderPrompts()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    // ---------------------------------------------------------------------
    // Save / delete
    // ---------------------------------------------------------------------

    private fun save() {
        if (!trySaveLogic()) return
        toast(R.string.fortune_logic_saved)
        finish()
    }

    /** Validates and persists, without leaving the screen on success. */
    private fun trySaveLogic(): Boolean {
        val weight = binding.weightInput.text?.toString()?.trim()?.toIntOrNull()
        if (weight == null || weight !in 1..FortuneLogicStore.MAX_WEIGHT) {
            toast(R.string.fortune_logic_invalid_weight)
            return false
        }
        val values = readValues() ?: return false
        val duration = readDuration() ?: return false

        return persist(
            FortuneLogic(
                id = existing?.id ?: logicStore.newId(),
                category = category,
                control = control,
                comparator = comparator,
                weight = weight,
                fileName = fileName,
                value1 = values.first,
                value2 = values.second,
                durationComparator = durationComparator,
                durationValue1 = duration.first,
                durationValue2 = duration.second
            )
        )
    }

    /** Whole days of the optional streak condition; `0 to 0` when unused. */
    private fun readDuration(): Pair<Int, Int>? {
        if (durationComparator == FortuneDurationComparator.NONE) return 0 to 0
        val first = readInt(binding.durationValue1Input)
            ?: return invalid(R.string.fortune_logic_invalid_duration)
        if (first !in 1..FortuneStreak.MAX_INPUT_DAYS) {
            return invalid(R.string.fortune_logic_invalid_duration)
        }
        if (durationComparator != FortuneDurationComparator.BETWEEN) {
            return first to 0
        }
        val second = readInt(binding.durationValue2Input)
            ?: return invalid(R.string.fortune_logic_invalid_duration)
        if (second !in 1..FortuneStreak.MAX_INPUT_DAYS) {
            return invalid(R.string.fortune_logic_invalid_duration)
        }
        if (first > second) {
            return invalid(R.string.fortune_logic_invalid_duration_range)
        }
        return first to second
    }

    private fun readValues(): Pair<Double, Double>? {
        val between = comparator == FortuneComparator.BETWEEN
        return when {
            FortuneRules.isDate(control) -> {
                val first = parseMonthDay(binding.value1Input.text?.toString().orEmpty())
                    ?: return invalid(R.string.fortune_logic_invalid_date)
                val second = if (between) {
                    parseMonthDay(binding.value2Input.text?.toString().orEmpty())
                        ?: return invalid(R.string.fortune_logic_invalid_date)
                } else {
                    0
                }
                if (between && first > second) {
                    return invalid(R.string.fortune_logic_invalid_date_range)
                }
                first.toDouble() to second.toDouble()
            }

            FortuneRules.isTime(control) -> {
                val first = parseTime(binding.value1Input.text?.toString().orEmpty())
                    ?: return invalid(R.string.fortune_logic_invalid_time)
                val second = if (between) {
                    parseTime(binding.value2Input.text?.toString().orEmpty())
                        ?: return invalid(R.string.fortune_logic_invalid_time)
                } else {
                    0
                }
                if (between && first > second) {
                    return invalid(R.string.fortune_logic_invalid_time_range)
                }
                first.toDouble() to second.toDouble()
            }

            FortuneRules.isDecimal(control) -> {
                val first = readDouble(binding.value1Input)
                    ?: return invalid(R.string.fortune_logic_invalid_number)
                val second = if (between) {
                    readDouble(binding.value2Input)
                        ?: return invalid(R.string.fortune_logic_invalid_number)
                } else {
                    0.0
                }
                if (!first.isFinite() || !second.isFinite()) {
                    return invalid(R.string.fortune_logic_invalid_number)
                }
                if (between && first > second) {
                    return invalid(R.string.fortune_logic_invalid_range)
                }
                when (control) {
                    FortuneControl.LATITUDE -> {
                        if (first !in -90.0..90.0 ||
                            (between && second !in -90.0..90.0)
                        ) {
                            return invalid(R.string.fortune_logic_invalid_coordinates)
                        }
                    }

                    FortuneControl.LONGITUDE -> {
                        if (first !in -180.0..180.0 ||
                            (between && second !in -180.0..180.0)
                        ) {
                            return invalid(R.string.fortune_logic_invalid_coordinates)
                        }
                    }

                    FortuneControl.AMOUNT -> {
                        if (first < 0.0 || (between && second < 0.0)) {
                            return invalid(R.string.fortune_logic_invalid_number)
                        }
                    }

                    else -> Unit
                }
                first to second
            }

            FortuneRules.isMood(control) -> {
                val first = readInt(binding.value1Input)
                    ?: return invalid(R.string.fortune_logic_invalid_mood)
                if (first !in FortuneRules.MIN_MOOD..FortuneRules.MAX_MOOD) {
                    return invalid(R.string.fortune_logic_invalid_mood)
                }
                if (!between) return first.toDouble() to 0.0
                val second = readInt(binding.value2Input)
                    ?: return invalid(R.string.fortune_logic_invalid_mood)
                if (second !in FortuneRules.MIN_MOOD..FortuneRules.MAX_MOOD ||
                    first > second
                ) {
                    return invalid(R.string.fortune_logic_invalid_mood_range)
                }
                first.toDouble() to second.toDouble()
            }

            else -> {
                val first = readInt(binding.value1Input)
                    ?: return invalid(R.string.fortune_logic_invalid_number)
                val second = if (between) {
                    readInt(binding.value2Input)
                        ?: return invalid(R.string.fortune_logic_invalid_number)
                } else {
                    0
                }
                if (first < 0 || second < 0) {
                    return invalid(R.string.fortune_logic_invalid_number)
                }
                if (between && first > second) {
                    return invalid(R.string.fortune_logic_invalid_range)
                }
                first.toDouble() to second.toDouble()
            }
        }
    }

    private fun <T> invalid(messageRes: Int): T? {
        toast(messageRes)
        return null
    }

    private fun persist(logic: FortuneLogic): Boolean {
        if (!store.writePrompts(logic.fileName, prompts)) {
            toast(R.string.fortune_logic_save_failed)
            return false
        }
        val logics = logicStore.load().toMutableList()
        val index = logics.indexOfFirst { item -> item.id == logic.id }
        if (index >= 0) {
            logics[index] = logic
        } else {
            logics += logic
        }
        if (!logicStore.save(logics)) {
            toast(R.string.fortune_logic_save_failed)
            return false
        }
        return true
    }

    private fun confirmDelete() {
        val logic = existing ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.fortune_logic_delete_title)
            .setMessage(
                getString(
                    R.string.fortune_logic_delete_message,
                    FortuneLogicFormatter.summary(this, logic)
                )
            )
            .setPositiveButton(R.string.fortune_logic_delete) { _, _ -> deleteLogic(logic) }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun deleteLogic(logic: FortuneLogic) {
        val remaining = logicStore.load().filterNot { item -> item.id == logic.id }
        if (!logicStore.save(remaining)) {
            toast(R.string.fortune_logic_delete_failed)
            return
        }
        store.deleteFile(logic.fileName)
        finish()
    }

    // ---------------------------------------------------------------------
    // Parsing helpers
    // ---------------------------------------------------------------------

    private fun readInt(input: EditText): Int? =
        input.text?.toString()?.trim()?.toIntOrNull()

    private fun readDouble(input: EditText): Double? =
        input.text?.toString()?.trim()?.toDoubleOrNull()

    /** Accepts H:mm and HH:mm between 00:00 and 23:59. */
    private fun parseTime(text: String): Int? {
        val match = Regex("""^(\d{1,2}):(\d{2})$""").find(text.trim()) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    /**
     * Accepts `M-D`, `M/D` or `M月D日` and returns `月 * 100 + 日`.
     * The range must not cross the year, checked by the caller.
     */
    private fun parseMonthDay(text: String): Int? {
        val match = Regex("""^\s*(\d{1,2})\s*[-/月]\s*(\d{1,2})\s*日?\s*$""")
            .find(text) ?: return null
        val month = match.groupValues[1].toIntOrNull() ?: return null
        val day = match.groupValues[2].toIntOrNull() ?: return null
        if (month !in 1..12) return null
        if (day !in 1..daysInMonth(month)) return null
        return month * 100 + day
    }

    /** February allows the 29th so leap days can be targeted. */
    private fun daysInMonth(month: Int): Int = when (month) {
        2 -> 29
        4, 6, 9, 11 -> 30
        else -> 31
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }
}
