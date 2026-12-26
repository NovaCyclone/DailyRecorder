package com.example.dailyrecorder

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import com.example.dailyrecorder.alarm.AlarmSound
import com.example.dailyrecorder.data.BitmapDecoder
import com.example.dailyrecorder.data.BorderColorStore
import com.example.dailyrecorder.data.CardStyleStore
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.DiaryRepository
import com.example.dailyrecorder.data.DiaryTag
import com.example.dailyrecorder.data.EventRepository
import com.example.dailyrecorder.data.ImageFileTypes
import com.example.dailyrecorder.data.ScheduleEvent
import com.example.dailyrecorder.data.ScheduleEventType
import com.example.dailyrecorder.data.WordCount
import com.example.dailyrecorder.databinding.ActivityDiaryBinding
import com.example.dailyrecorder.markdown.MarkdownParser
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ImagePreviewDialog
import com.example.dailyrecorder.ui.MoodPalette
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class DiaryActivity : BaseActivity() {

    private enum class Mode { VIEW, EDIT }

    companion object {
        private const val EXTRA_DATE = "extra_date"
        private const val EXTRA_EDIT_MODE = "extra_edit_mode"
        private const val EXTRA_IS_NEW = "extra_is_new"

        private const val STATE_DATE = "state_date"
        private const val STATE_IS_NEW = "state_is_new"
        private const val STATE_MODE = "state_mode"
        private const val STATE_TITLE = "state_title"
        private const val STATE_CONTENT = "state_content"
        private const val STATE_TAGS = "state_tags"

        /** Opens (or creates) the diary of [date] in edit mode. */
        fun createNew(context: Context, date: String = DiaryDates.today()) {
            val intent = Intent(context, DiaryActivity::class.java).apply {
                putExtra(
                    EXTRA_DATE,
                    date.takeIf(DiaryDates::isValid) ?: DiaryDates.today()
                )
                putExtra(EXTRA_EDIT_MODE, true)
                putExtra(EXTRA_IS_NEW, true)
            }
            context.startActivity(intent)
        }

        fun open(context: Context, date: String, editMode: Boolean) {
            val intent = Intent(context, DiaryActivity::class.java).apply {
                putExtra(EXTRA_DATE, date)
                putExtra(EXTRA_EDIT_MODE, editMode)
                putExtra(EXTRA_IS_NEW, false)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityDiaryBinding
    private lateinit var repository: DiaryRepository
    private lateinit var eventRepository: EventRepository
    private lateinit var date: String

    private var isNew = false
    private var mode = Mode.EDIT
    private var currentTitle = ""
    private var currentContent = ""
    private var currentTags: List<DiaryTag> = emptyList()
    private var lastImageSignature: String? = null
    private var suppressImageStripRefresh = false
    private var hasBackgroundImage = false
    private val moodButtons = mutableListOf<TextView>()
    private val formatButtons = mutableListOf<TextView>()

    private val imageStripRefresh = Runnable { refreshImageStrip() }

    private val imagePicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            importImage(uri)
        }
    }

    private val quickDiaryLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data?.getStringExtra(QuickDiaryActivity.EXTRA_TEXT)
            if (!text.isNullOrBlank()) {
                insertQuickDiary(text)
            }
        }
    }

    private val imageWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

        override fun afterTextChanged(s: Editable?) {
            updateWordCount()
            if (suppressImageStripRefresh || mode != Mode.EDIT) return
            binding.editText.removeCallbacks(imageStripRefresh)
            binding.editText.postDelayed(imageStripRefresh, 350)
        }
    }

    private val titleWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

        override fun afterTextChanged(s: Editable?) {
            updateWordCount()
        }
    }

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            finishWithSave()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDiaryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar, handleIme = true)
        repository = DiaryRepository.from(this)
        eventRepository = EventRepository.from(this)

        restoreOrPrepareState(savedInstanceState)
        setupToolbar()
        applyAppearance()
        setupMoodSelector()
        setupTagButtons()
        setupFormatBar()
        binding.quickDiaryRow.setOnClickListener { openQuickDiary() }
        binding.titleEdit.addTextChangedListener(titleWatcher)
        binding.editText.addTextChangedListener(imageWatcher)
        binding.dateLabel.text = buildDateLabel()
        refreshMoodSelection()
        render(showKeyboard = savedInstanceState == null && mode == Mode.EDIT)
        onBackPressedDispatcher.addCallback(this, backCallback)
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        hasBackgroundImage = BackgroundUi.apply(
            this,
            binding.backgroundImage,
            binding.backgroundScrim
        )
        styleDateLabel(hasBackgroundImage)
        refreshMoodSelection()
        renderTags()
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)

        val subtitle = AppearanceCards.subtitleColor(this)
        binding.titleLabel.setTextColor(subtitle)
        binding.wordCount.setTextColor(subtitle)
        binding.addScheduleTagButton.setTextColor(subtitle)
        binding.quickDiaryLabel.setTextColor(subtitle)
        ImageViewCompat.setImageTintList(
            binding.quickDiaryIcon,
            ColorStateList.valueOf(subtitle)
        )
        formatButtons.forEach { button -> button.setTextColor(subtitle) }
    }

    private fun styleDateLabel(hasBackground: Boolean) {
        val mood = if (mode == Mode.VIEW) repository.readMood(date) else null
        when {
            mood != null -> {
                binding.dateLabel.background = moodDateLabelDrawable(mood)
                binding.dateLabel.setTextColor(
                    if (CardStyleStore.isOpaque(this)) {
                        MoodPalette.textColor(mood)
                    } else if (isNightMode()) {
                        Color.WHITE
                    } else {
                        Color.BLACK
                    }
                )
                binding.dateLabel.setPadding(dp(14), dp(6), dp(14), dp(6))
            }

            hasBackground -> {
                binding.dateLabel.background = AppearanceCards.timeChipDrawable(
                    this,
                    strokeWidthDp = 1f,
                    strokeColor = BorderColorStore.color(this)
                )
                binding.dateLabel.setTextColor(Color.BLACK)
                binding.dateLabel.setPadding(dp(14), dp(6), dp(14), dp(6))
            }

            else -> {
                binding.dateLabel.background = null
                binding.dateLabel.setTextColor(AppearanceCards.subtitleColor(this))
                binding.dateLabel.setPadding(0, 0, 0, 0)
            }
        }
    }

    private fun moodDateLabelDrawable(level: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20).toFloat()
            setColor(
                AppearanceCards.alphaOrOpaque(
                    this@DiaryActivity,
                    MoodPalette.color(level),
                    0x4D
                )
            )
            setStroke(dp(1), BorderColorStore.color(this@DiaryActivity))
        }
    }

    private fun isNightMode(): Boolean {
        val uiMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return uiMode == Configuration.UI_MODE_NIGHT_YES
    }

    // ---------------------------------------------------------------------
    // Mood
    // ---------------------------------------------------------------------

    private fun setupMoodSelector() {
        MoodPalette.LEVELS.forEach { level ->
            val size = dp(34)
            val button = TextView(this).apply {
                text = String.format(Locale.getDefault(), "%d", level)
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(MoodPalette.textColor(level))
                layoutParams = LinearLayout.LayoutParams(0, size, 1f).apply {
                    marginEnd = dp(3)
                }
                isClickable = true
                isFocusable = true
                contentDescription = getString(
                    R.string.mood_content_description,
                    level,
                    getString(MoodPalette.labelRes(level))
                )
                setOnClickListener { toggleMood(level) }
            }
            moodButtons += button
            binding.moodButtons.addView(button)
        }
    }

    private fun refreshMoodSelection() {
        if (!::binding.isInitialized || moodButtons.isEmpty()) return
        val selected = repository.readMood(date)
        moodButtons.forEachIndexed { index, button ->
            val level = MoodPalette.LEVELS[index]
            val isSelected = level == selected
            button.isSelected = isSelected
            button.background = moodButtonDrawable(level, isSelected)
        }
    }

    private fun moodButtonDrawable(level: Int, selected: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(MoodPalette.color(level))
            setStroke(
                if (selected) dp(3) else dp(1),
                BorderColorStore.color(this@DiaryActivity)
            )
        }
    }

    private fun toggleMood(level: Int) {
        val current = repository.readMood(date)
        if (current == level) {
            repository.deleteMood(date)
        } else {
            repository.writeMood(date, level)
        }
        refreshMoodSelection()
    }

    // ---------------------------------------------------------------------
    // Diary tags (schedule events; imported tags are preserved verbatim)
    // ---------------------------------------------------------------------

    private data class ResolvedTag(
        val tag: DiaryTag,
        val key: String,
        val label: String,
        val color: Int,
        val details: String
    )

    private fun setupTagButtons() {
        binding.addScheduleTagButton.setOnClickListener {
            showScheduleTagPicker()
        }
    }

    private fun renderTags() {
        if (!::binding.isInitialized) return
        val resolved = currentTags
            .mapNotNull { tag -> resolveTag(tag) }
            .distinctBy { tag -> tag.key }

        binding.editTagBar.removeAllViews()
        binding.viewTagBar.removeAllViews()
        resolved.forEach { tag ->
            binding.editTagBar.addView(createTagChip(tag, editing = true))
            binding.viewTagBar.addView(createTagChip(tag, editing = false))
        }

        binding.editTagsScroll.isVisible = mode == Mode.EDIT && resolved.isNotEmpty()
        binding.viewTagsScroll.isVisible = mode == Mode.VIEW && resolved.isNotEmpty()
    }

    private fun resolveTag(tag: DiaryTag): ResolvedTag? {
        return when (tag) {
            is DiaryTag.Event -> {
                val event = eventRepository.eventById(tag.eventId) ?: return null
                ResolvedTag(
                    tag = DiaryTag.Event(event.id),
                    key = "event:${event.id}",
                    label = event.name.ifBlank {
                        getString(R.string.diary_tag_untitled_event)
                    },
                    color = event.color,
                    details = eventTagDetails(event)
                )
            }

            // Imported route/check-in tags are opaque Raw lines. They stay in
            // the .tags file untouched and are simply not rendered.
            is DiaryTag.Raw -> null
        }
    }

    private fun createTagChip(tag: ResolvedTag, editing: Boolean): FrameLayout {
        val contrast = ThemePalette.contrastOn(tag.color)
        val container = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(8)
            }
        }

        val labelView = TextView(this).apply {
            text = tag.label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(contrast)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(AppearanceCards.alphaOrOpaque(this@DiaryActivity, tag.color, 0xB3))
                setStroke(dp(1), BorderColorStore.color(this@DiaryActivity))
            }
            setPadding(
                dp(12),
                dp(6),
                dp(if (editing) 24 else 12),
                dp(6)
            )
        }
        container.addView(labelView)

        if (editing) {
            val close = ImageView(this).apply {
                setImageResource(R.drawable.ic_close)
                ImageViewCompat.setImageTintList(
                    this,
                    ColorStateList.valueOf(contrast)
                )
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(ColorUtils.setAlphaComponent(contrast, 0x33))
                }
                contentDescription = getString(R.string.diary_tag_remove)
                layoutParams = FrameLayout.LayoutParams(dp(16), dp(16)).apply {
                    gravity = Gravity.TOP or Gravity.END
                }
                isVisible = false
                setOnClickListener {
                    removeTag(tag.tag)
                }
            }
            container.addView(close)
            labelView.setOnClickListener {
                close.isVisible = !close.isVisible
            }
        } else {
            labelView.isClickable = true
            labelView.isFocusable = true
            labelView.setOnClickListener { showTagDetails(tag) }
        }

        return container
    }

    private fun removeTag(tag: DiaryTag) {
        if (mode != Mode.EDIT) return
        val previous = currentTags
        currentTags = currentTags.filterNot { existing -> existing == tag }
        if (currentTags == previous) return

        captureEditor()
        if (!saveContent()) {
            currentTags = previous
            toast(R.string.save_failed)
            return
        }
        renderTags()
    }

    private fun showTagDetails(tag: ResolvedTag) {
        MaterialAlertDialogBuilder(this)
            .setTitle(tag.label)
            .setMessage(tag.details)
            .setPositiveButton(R.string.dialog_close, null)
            .show()
    }

    private fun eventTagDetails(event: ScheduleEvent): String {
        val time = when (event.type) {
            ScheduleEventType.ALL_DAY -> getString(R.string.event_all_day)
            ScheduleEventType.ALARM -> event.startLabel
            ScheduleEventType.DEADLINE -> event.startLabel
            ScheduleEventType.TIMED -> event.timeRangeLabel
        }
        val type = when (event.type) {
            ScheduleEventType.TIMED -> R.string.event_type_timed
            ScheduleEventType.ALARM -> R.string.event_type_alarm
            ScheduleEventType.DEADLINE -> R.string.event_type_deadline
            ScheduleEventType.ALL_DAY -> R.string.event_type_all_day
        }
        return buildString {
            appendLine(
                getString(
                    R.string.diary_detail_date,
                    DiaryDates.displayWithWeekday(event.date)
                )
            )
            appendLine(getString(R.string.diary_detail_time, time))
            appendLine(getString(R.string.diary_detail_type, getString(type)))
            if (event.isAlarm) {
                appendLine(
                    getString(
                        R.string.alarm_ringtone_label,
                        AlarmSound.displayName(this@DiaryActivity, event)
                    )
                )
            }
            if (event.note.isNotBlank()) {
                append(getString(R.string.diary_detail_note, event.note))
            }
        }.trimEnd()
    }

    private fun showScheduleTagPicker() {
        val events = eventRepository.eventsForDate(date)
        if (events.isEmpty()) {
            toast(R.string.diary_tag_no_events)
            return
        }
        val labels = events.map { event ->
            val name = event.name.ifBlank {
                getString(R.string.diary_tag_untitled_event)
            }
            val time = event.timeLabel.ifBlank { getString(R.string.event_all_day) }
            "$name · $time"
        }.toTypedArray()

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.diary_add_event)
            .setItems(labels) { _, index ->
                addTag(DiaryTag.Event(events[index].id))
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun addTag(tag: DiaryTag) {
        if (currentTags.contains(tag)) {
            toast(R.string.diary_tag_event_exists)
            return
        }

        val previous = currentTags
        currentTags = previous + tag
        if (mode == Mode.EDIT) {
            captureEditor()
        }
        if (!saveContent()) {
            currentTags = previous
            toast(R.string.save_failed)
            return
        }
        renderTags()
    }

    private fun restoreOrPrepareState(savedInstanceState: Bundle?) {
        val requestedDate = savedInstanceState?.getString(STATE_DATE)
            ?: intent.getStringExtra(EXTRA_DATE)
            ?: DiaryDates.today()
        date = requestedDate.takeIf(DiaryDates::isValid) ?: DiaryDates.today()

        isNew = savedInstanceState?.getBoolean(STATE_IS_NEW)
            ?: intent.getBooleanExtra(EXTRA_IS_NEW, false)
        mode = savedInstanceState?.getString(STATE_MODE)
            ?.let { stored -> runCatching { Mode.valueOf(stored) }.getOrNull() }
            ?: if (intent.getBooleanExtra(EXTRA_EDIT_MODE, false)) Mode.EDIT else Mode.VIEW

        if (savedInstanceState == null) {
            if (isNew) {
                val alreadyExists = repository.exists(date)
                // Tapping 新建 on a day that already has a diary should edit that
                // diary instead of replacing its content with an empty file.
                repository.ensureMonthDirectory(date)
                if (alreadyExists) {
                    isNew = false
                } else {
                    // The empty txt exists until the user actually writes something;
                    // it is removed on exit if the diary is still untouched.
                    repository.createEmpty(date)
                }
            }
        } else if (isNew) {
            // The autosave in onPause may have removed an untouched new diary.
            repository.ensureMonthDirectory(date)
            repository.createEmpty(date)
        }

        val storedContent = if (savedInstanceState == null) repository.readContent(date) else null
        currentTitle = savedInstanceState?.getString(STATE_TITLE) ?: storedContent?.title.orEmpty()
        currentContent = savedInstanceState?.getString(STATE_CONTENT) ?: storedContent?.body.orEmpty()
        currentTags = savedInstanceState?.getStringArrayList(STATE_TAGS)
            ?.mapNotNull(DiaryTag::decode)
            ?: repository.readTags(date)
        lastImageSignature = null
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finishWithSave() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_toggle_mode -> {
                    toggleMode()
                    true
                }

                R.id.action_insert_image -> {
                    requestImageInsert()
                    true
                }

                R.id.action_delete -> {
                    confirmDeleteDiary()
                    true
                }

                else -> false
            }
        }
    }

    private fun buildDateLabel(): String {
        val readableDate = DiaryDates.displayWithWeekday(date)
        return if (date == DiaryDates.today()) {
            getString(R.string.detail_date_today, readableDate)
        } else {
            readableDate
        }
    }

    private fun render(showKeyboard: Boolean) {
        val editing = mode == Mode.EDIT
        binding.titleBar.isVisible = editing
        binding.titleDivider.isVisible = editing
        binding.moodRow.isVisible = editing
        binding.addTagRow.isVisible = editing
        binding.viewScroll.isVisible = !editing
        binding.editText.isVisible = editing
        binding.editFormatDivider.isVisible = editing
        binding.editFormatScroll.isVisible = editing
        binding.quickDiaryRow.isVisible = editing
        styleDateLabel(hasBackgroundImage)

        if (editing) {
            if (binding.titleEdit.text?.toString() != currentTitle) {
                binding.titleEdit.setText(currentTitle)
                binding.titleEdit.setSelection(currentTitle.length)
            }
            if (binding.editText.text?.toString() != currentContent) {
                suppressImageStripRefresh = true
                binding.editText.setText(currentContent)
                suppressImageStripRefresh = false
                binding.editText.setSelection(binding.editText.text?.length ?: 0)
            }
            refreshImageStrip()
            updateWordCount()
            if (showKeyboard) {
                showKeyboard()
            }
        } else {
            lastImageSignature = null
            binding.editImageContainer.isVisible = false
            hideKeyboard()
            renderReadOnly()
            updateWordCount()
        }
        renderTags()
        updateModeAction()
    }

    private fun renderReadOnly() {
        val title = currentTitle.trim()
        binding.viewTitle.isVisible = title.isNotEmpty()
        binding.viewTitleDivider.isVisible = title.isNotEmpty()
        binding.viewTitle.text = title
        binding.markdownView.render(currentContent, repository.monthDirectory(date))
    }

    private fun updateWordCount() {
        if (!::binding.isInitialized) return
        val title = if (mode == Mode.EDIT) {
            binding.titleEdit.text?.toString().orEmpty()
        } else {
            currentTitle
        }
        val body = if (mode == Mode.EDIT) {
            binding.editText.text?.toString().orEmpty()
        } else {
            currentContent
        }
        val count = WordCount.count(title) + WordCount.countMarkdown(body)
        binding.wordCount.text = resources.getQuantityString(R.plurals.word_count, count, count)
    }

    private fun updateModeAction() {
        val item = binding.toolbar.menu.findItem(R.id.action_toggle_mode) ?: return
        val image = binding.toolbar.menu.findItem(R.id.action_insert_image)
        val delete = binding.toolbar.menu.findItem(R.id.action_delete)
        if (mode == Mode.EDIT) {
            item.setTitle(R.string.action_save)
            item.icon = ContextCompat.getDrawable(this, R.drawable.ic_save)
            image?.isVisible = true
            delete?.isVisible = true
        } else {
            item.setTitle(R.string.mode_edit)
            item.icon = ContextCompat.getDrawable(this, R.drawable.ic_edit)
            image?.isVisible = false
            delete?.isVisible = false
        }
        ThemeUi.styleMenu(this, binding.toolbar)
    }

    private fun toggleMode() {
        if (mode == Mode.EDIT) {
            captureEditor()
            if (!saveContent()) {
                Toast.makeText(this, R.string.save_failed, Toast.LENGTH_SHORT).show()
                return
            }
            refreshMoodSelection()
            mode = Mode.VIEW
            render(showKeyboard = false)
        } else {
            mode = Mode.EDIT
            render(showKeyboard = true)
        }
    }

    // ---------------------------------------------------------------------
    // Quick diary templates
    // ---------------------------------------------------------------------

    private fun openQuickDiary() {
        if (mode != Mode.EDIT) {
            mode = Mode.EDIT
            render(showKeyboard = false)
        }
        captureEditor()
        quickDiaryLauncher.launch(QuickDiaryActivity.intent(this, date))
    }

    /**
     * Inserts a quick-diary sentence at the cursor (or over the selection) and
     * saves the day's diary immediately.
     */
    private fun insertQuickDiary(text: String) {
        if (mode != Mode.EDIT) {
            mode = Mode.EDIT
            render(showKeyboard = false)
        }

        val editor = binding.editText
        val content = editor.text ?: return
        val start = min(editor.selectionStart, editor.selectionEnd)
            .coerceAtLeast(0)
            .coerceAtMost(content.length)
        val end = max(editor.selectionStart, editor.selectionEnd)
            .coerceAtLeast(0)
            .coerceAtMost(content.length)
        val before = content.subSequence(0, start).toString()
        val after = content.subSequence(end, content.length).toString()
        val leading = if (before.isNotEmpty() && !before.endsWith("\n")) "\n" else ""
        val trailing = if (after.isNotEmpty() && !after.startsWith("\n")) "\n" else ""
        val insertion = leading + text + trailing

        content.replace(start, end, insertion)
        editor.setSelection(start + leading.length + text.length)
        captureEditor()
        updateWordCount()
        if (!saveContent()) {
            toast(R.string.save_failed)
        }
        showKeyboard()
    }

    private fun confirmDeleteDiary() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.diary_delete_title)
            .setMessage(R.string.diary_delete_message)
            .setPositiveButton(R.string.diary_delete_confirm) { _, _ ->
                deleteDiary()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun deleteDiary() {
        if (repository.delete(date)) {
            // Prevent onPause from saving the editor back after the files are gone.
            mode = Mode.VIEW
            finish()
        } else {
            Toast.makeText(this, R.string.diary_delete_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun captureEditor() {
        currentTitle = binding.titleEdit.text?.toString().orEmpty().trim()
        currentContent = binding.editText.text?.toString().orEmpty()
    }

    /**
     * Persists the current title and text, or removes both when the diary is
     * still blank. Returns whether the file operation succeeded.
     */
    private fun saveContent(): Boolean {
        val hasTags = currentTags.isNotEmpty()
        return if (currentTitle.isBlank() && currentContent.isBlank() && !hasTags) {
            // Empty diaries are removed so the home screen does not keep a label.
            repository.delete(date)
        } else {
            val contentSaved = repository.save(date, currentTitle, currentContent)
            val tagsSaved = repository.saveTags(date, currentTags)
            contentSaved && tagsSaved
        }
    }

    private fun finishWithSave() {
        if (isFinishing) return

        if (mode == Mode.EDIT) {
            captureEditor()
        }
        val saved = if (mode == Mode.EDIT) saveContent() else true

        if (!saved) {
            Toast.makeText(this, R.string.save_failed, Toast.LENGTH_SHORT).show()
            return
        }
        finish()
    }

    override fun onPause() {
        super.onPause()
        if (mode == Mode.EDIT) {
            captureEditor()
            saveContent()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (mode == Mode.EDIT) {
            captureEditor()
        }
        outState.putString(STATE_DATE, date)
        outState.putBoolean(STATE_IS_NEW, isNew)
        outState.putString(STATE_MODE, mode.name)
        outState.putString(STATE_TITLE, currentTitle)
        outState.putString(STATE_CONTENT, currentContent)
        outState.putStringArrayList(
            STATE_TAGS,
            ArrayList(currentTags.map { tag -> tag.encode() })
        )
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (::binding.isInitialized) {
            binding.editText.removeCallbacks(imageStripRefresh)
        }
        super.onDestroy()
    }

    // ---------------------------------------------------------------------
    // Markdown formatting toolbar
    // ---------------------------------------------------------------------

    private fun setupFormatBar() {
        val actions: List<Pair<Int, () -> Unit>> = listOf(
            R.string.format_bold to { wrapSelection("**", "**") },
            R.string.format_italic to { wrapSelection("*", "*") },
            R.string.format_strike to { wrapSelection("~~", "~~") },
            R.string.format_heading to { toggleLinePrefix("# ") },
            R.string.format_list to { toggleLinePrefix("- ") },
            R.string.format_quote to { toggleLinePrefix("> ") },
            R.string.format_code to { wrapSelection("`", "`") },
            R.string.format_link to { insertLink() },
            R.string.format_image to { requestImageInsert() }
        )

        actions.forEach { (labelRes, action) ->
            val button = TextView(this).apply {
                setText(labelRes)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(AppearanceCards.subtitleColor(this@DiaryActivity))
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = ContextCompat.getDrawable(
                    this@DiaryActivity,
                    R.drawable.bg_format_chip
                )
                isClickable = true
                isFocusable = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(8)
                }
                setOnClickListener {
                    if (mode != Mode.EDIT) return@setOnClickListener
                    action()
                    binding.editText.requestFocus()
                }
            }
            formatButtons += button
            binding.editFormatBar.addView(button)
        }
    }

    private fun wrapSelection(prefix: String, suffix: String) {
        val editor = binding.editText
        val text = editor.text ?: return
        val start = min(editor.selectionStart, editor.selectionEnd)
            .coerceAtLeast(0)
            .coerceAtMost(text.length)
        val end = max(editor.selectionStart, editor.selectionEnd)
            .coerceAtLeast(0)
            .coerceAtMost(text.length)
        val selected = text.subSequence(start, end).toString()
        val replacement = prefix + selected + suffix

        text.replace(start, end, replacement)
        if (selected.isEmpty()) {
            editor.setSelection(start + prefix.length)
        } else {
            editor.setSelection(start + replacement.length)
        }
        afterEditorChange()
    }

    private fun toggleLinePrefix(prefix: String) {
        val editor = binding.editText
        val text = editor.text ?: return
        val fullText = text.toString()
        val selection = min(editor.selectionStart, editor.selectionEnd)
            .coerceAtLeast(0)
            .coerceAtMost(fullText.length)
        val lineStart = if (selection == 0) {
            0
        } else {
            fullText.lastIndexOf('\n', selection - 1).let { index ->
                if (index < 0) 0 else index + 1
            }
        }

        if (fullText.startsWith(prefix, lineStart)) {
            text.delete(lineStart, lineStart + prefix.length)
            editor.setSelection((selection - prefix.length).coerceIn(lineStart, text.length))
        } else {
            text.insert(lineStart, prefix)
            editor.setSelection((selection + prefix.length).coerceAtMost(text.length))
        }
        afterEditorChange()
    }

    private fun insertLink() {
        val editor = binding.editText
        val text = editor.text ?: return
        val start = min(editor.selectionStart, editor.selectionEnd)
            .coerceAtLeast(0)
            .coerceAtMost(text.length)
        val end = max(editor.selectionStart, editor.selectionEnd)
            .coerceAtLeast(0)
            .coerceAtMost(text.length)
        val selected = text.subSequence(start, end).toString()
        val label = selected.ifEmpty { getString(R.string.link_placeholder) }
        val url = "https://"
        val replacement = "[$label]($url)"

        text.replace(start, end, replacement)
        val urlStart = start + 1 + label.length + 2
        editor.setSelection(urlStart, urlStart + url.length)
        afterEditorChange()
    }

    private fun afterEditorChange() {
        captureEditor()
        updateWordCount()
        if (!saveContent()) {
            Toast.makeText(this, R.string.save_failed, Toast.LENGTH_SHORT).show()
        }
        binding.editText.removeCallbacks(imageStripRefresh)
        binding.editText.postDelayed(imageStripRefresh, 150)
    }

    // ---------------------------------------------------------------------
    // Image insertion / deletion
    // ---------------------------------------------------------------------

    private fun requestImageInsert() {
        if (mode != Mode.EDIT) {
            mode = Mode.EDIT
            render(showKeyboard = false)
        } else {
            captureEditor()
        }
        imagePicker.launch("image/*")
    }

    private fun importImage(uri: Uri) {
        val resolver = contentResolver
        val mimeType = runCatching { resolver.getType(uri) }.getOrNull()
        val displayName = queryDisplayName(uri)
        val extension = ImageFileTypes.extensionFor(mimeType, displayName)
        val diaryDate = date

        Toast.makeText(this, R.string.image_importing, Toast.LENGTH_SHORT).show()
        Thread {
            val imported = runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    repository.saveImage(diaryDate, extension, input)
                }
            }.getOrNull()

            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    imported?.delete()
                    return@runOnUiThread
                }
                if (imported != null) {
                    insertImageMarkdown(imported.name)
                } else {
                    Toast.makeText(
                        this,
                        R.string.image_insert_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }.start()
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun insertImageMarkdown(fileName: String) {
        if (mode != Mode.EDIT) {
            mode = Mode.EDIT
            render(showKeyboard = false)
        }

        val editor = binding.editText
        val text = editor.text ?: return
        val start = min(editor.selectionStart, editor.selectionEnd)
            .coerceAtLeast(0)
            .coerceAtMost(text.length)
        val end = max(editor.selectionStart, editor.selectionEnd)
            .coerceAtLeast(0)
            .coerceAtMost(text.length)

        val before = text.subSequence(0, start).toString()
        val after = text.subSequence(end, text.length).toString()
        val leading = if (before.isNotEmpty() && !before.endsWith("\n")) "\n" else ""
        val trailing = if (after.isNotEmpty() && !after.startsWith("\n")) "\n" else ""
        val snippet = "![${getString(R.string.image_default_alt)}]($fileName)"
        val insertion = leading + snippet + trailing

        text.replace(start, end, insertion)
        editor.setSelection(start + insertion.length)
        captureEditor()
        if (!saveContent()) {
            Toast.makeText(this, R.string.save_failed, Toast.LENGTH_SHORT).show()
        }
        lastImageSignature = null
        refreshImageStrip()
        showKeyboard()
    }

    private fun refreshImageStrip() {
        if (mode != Mode.EDIT) {
            binding.editImageContainer.isVisible = false
            return
        }

        val targets = MarkdownParser.imageTargets(currentEditorText())
        val files = targets
            .mapNotNull { target -> repository.imageFile(date, target) }
            .distinctBy { file -> file.name }
        val signature = files.joinToString("|") { file -> file.name }

        if (signature == lastImageSignature) {
            binding.editImageContainer.isVisible = files.isNotEmpty()
            return
        }

        lastImageSignature = signature
        binding.editImageStrip.removeAllViews()
        files.forEach { file ->
            binding.editImageStrip.addView(createImageThumbnail(file))
        }
        binding.editImageContainer.isVisible = files.isNotEmpty()
        binding.editImageLabel.text = resources.getQuantityString(
            R.plurals.edit_images_label,
            files.size,
            files.size
        )
    }

    private fun createImageThumbnail(file: File): ImageView {
        val size = dp(58)
        val thumbnail = ShapeableImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginEnd = dp(8)
            }
            scaleType = ImageView.ScaleType.CENTER_CROP
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, dp(10).toFloat())
                .build()
            contentDescription = getString(
                R.string.inserted_image_content_description,
                file.name
            )
            setOnLongClickListener {
                confirmDeleteImage(file.name)
                true
            }
        }

        val bitmap = BitmapDecoder.decodeFile(file, size * 2, size * 2)
        if (bitmap != null) {
            thumbnail.setImageBitmap(bitmap)
            thumbnail.setOnClickListener {
                val preview = BitmapDecoder.decodeFile(file, 2048, 4096) ?: bitmap
                ImagePreviewDialog.show(this@DiaryActivity, preview, file.name)
            }
        } else {
            thumbnail.setBackgroundResource(R.drawable.bg_thumbnail_placeholder)
            thumbnail.setImageResource(R.drawable.ic_image)
            thumbnail.setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        return thumbnail
    }

    private fun confirmDeleteImage(fileName: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.image_delete_title)
            .setMessage(getString(R.string.image_delete_message, fileName))
            .setPositiveButton(R.string.image_delete_confirm) { _, _ ->
                deleteImage(fileName)
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun deleteImage(fileName: String) {
        val editor = binding.editText
        val updated = MarkdownParser.removeImageReferences(currentEditorText(), fileName)
        val selection = editor.selectionStart.coerceAtLeast(0)

        suppressImageStripRefresh = true
        editor.setText(updated)
        suppressImageStripRefresh = false
        editor.setSelection(selection.coerceAtMost(updated.length))
        currentContent = updated
        updateWordCount()

        if (!saveContent()) {
            Toast.makeText(this, R.string.save_failed, Toast.LENGTH_SHORT).show()
            return
        }
        if (!repository.deleteImage(date, fileName)) {
            Toast.makeText(this, R.string.image_delete_file_failed, Toast.LENGTH_SHORT).show()
        }
        lastImageSignature = null
        refreshImageStrip()
        showKeyboard()
    }

    private fun currentEditorText(): String = if (mode == Mode.EDIT) {
        binding.editText.text?.toString().orEmpty()
    } else {
        currentContent
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }

    private fun showKeyboard() {
        binding.editText.requestFocus()
        binding.editText.postDelayed({
            if (mode == Mode.EDIT && !isFinishing) {
                val inputMethodManager =
                    getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                inputMethodManager?.showSoftInput(binding.editText, 0)
            }
        }, 120)
    }

    private fun hideKeyboard() {
        val inputMethodManager =
            getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        inputMethodManager?.hideSoftInputFromWindow(binding.editText.windowToken, 0)
        binding.editText.clearFocus()
    }
}
