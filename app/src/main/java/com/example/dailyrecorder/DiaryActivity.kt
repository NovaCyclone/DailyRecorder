package com.example.dailyrecorder

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.Spannable
import android.text.SpannableString
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import com.example.dailyrecorder.alarm.AlarmSound
import com.example.dailyrecorder.data.BitmapDecoder
import com.example.dailyrecorder.data.BorderColorStore
import com.example.dailyrecorder.data.CardStyleStore
import com.example.dailyrecorder.data.CheckInEntry
import com.example.dailyrecorder.data.CheckInRepository
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.DiaryLockState
import com.example.dailyrecorder.data.DiaryRepository
import com.example.dailyrecorder.data.DiaryTag
import com.example.dailyrecorder.data.EventRepository
import com.example.dailyrecorder.data.ImageFileTypes
import com.example.dailyrecorder.data.ImportantEventInstance
import com.example.dailyrecorder.data.ImportantEventRepository
import com.example.dailyrecorder.data.ImportantEventValue
import com.example.dailyrecorder.data.NoteCategoryRef
import com.example.dailyrecorder.data.NoteCategoryStore
import com.example.dailyrecorder.data.ScheduleEvent
import com.example.dailyrecorder.data.ScheduleEventType
import com.example.dailyrecorder.data.WordCount
import com.example.dailyrecorder.databinding.ActivityDiaryBinding
import com.example.dailyrecorder.markdown.MarkdownParser
import com.example.dailyrecorder.security.SecurityModule
import com.example.dailyrecorder.security.SecurityPurpose
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.security.SecurityWork
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.CategoryUi
import com.example.dailyrecorder.ui.ImagePreviewDialog
import com.example.dailyrecorder.ui.MoodPalette
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.card.MaterialCardView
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
    private lateinit var categoryStore: NoteCategoryStore
    private lateinit var eventRepository: EventRepository
    private lateinit var checkInRepository: CheckInRepository
    private lateinit var importantEventRepository: ImportantEventRepository
    private lateinit var date: String

    private var isNew = false
    private var mode = Mode.EDIT
    private var lastRenderedMode: Mode? = null
    private var currentSecurity = DiaryLockState.NORMAL
    private var contentLoaded = false
    private var pendingSecurityUnlock = false
    private var securityPinLaunched = false
    private var securityChangeRunning = false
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

    private val importantEventLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        onImportantEventEditorResult(result)
    }

    private val diaryPinLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        securityPinLaunched = false
        if (result.resultCode == Activity.RESULT_OK) {
            loadProtectedContent()
        } else {
            finish()
        }
    }

    private val imageWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

        override fun afterTextChanged(s: Editable?) {
            updateWordCount()
            if (suppressImageStripRefresh || mode != Mode.EDIT) return
            binding.editText.post { scrollCursorIntoView() }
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
        categoryStore = NoteCategoryStore.from(this, NoteCategoryStore.DIARY_ROOT)
        eventRepository = EventRepository.from(this)
        checkInRepository = CheckInRepository.from(this)
        importantEventRepository = ImportantEventRepository.from(this)

        date = resolveRequestedDate(savedInstanceState)
        currentSecurity = repository.readState(date)
        val appLocked = SecurityStore.hasPin(this) &&
            SecurityStore.isAppLockEnabled(this) &&
            !SecuritySession.isAppUnlocked()
        val diaryLocked = currentSecurity != DiaryLockState.NORMAL &&
            !SecuritySession.isDiaryUnlocked(date)
        val diaryModuleLocked = SecurityStore.hasPin(this) &&
            SecurityStore.isModuleLocked(this, SecurityModule.DIARY) &&
            !SecuritySession.isModuleUnlocked(SecurityModule.DIARY)
        pendingSecurityUnlock = appLocked || diaryLocked || diaryModuleLocked

        restoreOrPrepareState(savedInstanceState, loadContent = !pendingSecurityUnlock)
        setupToolbar()
        applyAppearance()
        setupMoodSelector()
        setupTagButtons()
        setupCategoryRow()
        setupFormatBar()
        binding.titleEdit.addTextChangedListener(titleWatcher)
        binding.editText.addTextChangedListener(imageWatcher)
        binding.editText.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                binding.editText.post { scrollCursorIntoView() }
            }
        }
        val dateText = buildDateLabel()
        binding.dateLabel.text = dateText
        binding.editDateLabel.text = dateText
        refreshMoodSelection()
        render(showKeyboard = !pendingSecurityUnlock && savedInstanceState == null && mode == Mode.EDIT)
        onBackPressedDispatcher.addCallback(this, backCallback)
    }

    override fun onResume() {
        super.onResume()
        // After the app lock clears the in-memory session, a protected diary
        // must not stay readable just because its views were already loaded.
        if (contentLoaded &&
            currentSecurity != DiaryLockState.NORMAL &&
            !SecuritySession.isDiaryUnlocked(date)
        ) {
            finish()
            return
        }
        applyAppearance()
        hasBackgroundImage = BackgroundUi.applyEditorBackground(
            this,
            binding.backgroundImage,
            binding.backgroundScrim
        )
        styleDateLabel(hasBackgroundImage)
        refreshMoodSelection()
        if (pendingSecurityUnlock) {
            tryUnlockProtectedContent()
            return
        }
        renderTags()
        refreshCategoryChip()
    }

    private fun resolveRequestedDate(savedInstanceState: Bundle?): String {
        val requested = savedInstanceState?.getString(STATE_DATE)
            ?: intent.getStringExtra(EXTRA_DATE)
            ?: DiaryDates.today()
        return requested.takeIf(DiaryDates::isValid) ?: DiaryDates.today()
    }

    /**
     * The app lock is handled by BaseActivity first.  Once the app is unlocked
     * (or if only this diary is locked), ask for the diary PIN and only then
     * decrypt and render the content.
     */
    private fun tryUnlockProtectedContent() {
        val appLocked = SecurityStore.hasPin(this) &&
            SecurityStore.isAppLockEnabled(this) &&
            !SecuritySession.isAppUnlocked()
        if (appLocked) return
        if (SecurityStore.hasPin(this) &&
            SecurityStore.isModuleLocked(this, SecurityModule.DIARY) &&
            !SecuritySession.isModuleUnlocked(SecurityModule.DIARY)
        ) {
            return
        }

        currentSecurity = repository.readState(date)
        if (currentSecurity == DiaryLockState.NORMAL ||
            SecuritySession.isDiaryUnlocked(date)
        ) {
            loadProtectedContent()
            return
        }

        if (!SecurityStore.hasPin(this)) {
            toast(R.string.diary_security_need_pin)
            finish()
            return
        }
        if (securityPinLaunched) return
        securityPinLaunched = true
        diaryPinLauncher.launch(
            PinActivity.createIntent(
                context = this,
                purpose = SecurityPurpose.DIARY,
                date = date
            )
        )
    }

    private fun loadProtectedContent() {
        if (contentLoaded) {
            render(showKeyboard = false)
            return
        }
        val stored = repository.readContent(date)
        if (stored == null) {
            toast(R.string.security_key_missing)
            finish()
            return
        }
        currentTitle = stored.title
        currentContent = stored.body
        currentTags = repository.readTags(date)
        currentSecurity = repository.readState(date)
        contentLoaded = true
        pendingSecurityUnlock = false
        render(showKeyboard = false)
        updateModeAction()
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)

        val subtitle = AppearanceCards.subtitleColor(this)
        binding.titleLabel.setTextColor(subtitle)
        binding.wordCount.setTextColor(subtitle)
        binding.editWordCount.setTextColor(subtitle)
        binding.addScheduleTagButton.setTextColor(subtitle)
        binding.addCheckInTagButton.setTextColor(subtitle)
        binding.addImportantEventTagButton.setTextColor(subtitle)
        binding.categoryChip.setTextColor(subtitle)
        formatButtons.forEach { button -> button.setTextColor(subtitle) }
    }

    private fun styleDateLabel(hasBackground: Boolean) {
        val mood = if (mode == Mode.VIEW) repository.readMood(date) else null
        styleDateLabel(binding.dateLabel, mood, hasBackground)
        styleDateLabel(binding.editDateLabel, mood, hasBackground)
    }

    private fun styleDateLabel(label: TextView, mood: Int?, hasBackground: Boolean) {
        when {
            mood != null -> {
                label.background = moodDateLabelDrawable(mood)
                label.setTextColor(
                    if (CardStyleStore.isOpaque(this)) {
                        MoodPalette.textColor(mood)
                    } else if (isNightMode()) {
                        Color.WHITE
                    } else {
                        Color.BLACK
                    }
                )
                label.setPadding(dp(14), dp(6), dp(14), dp(6))
            }

            hasBackground -> {
                label.background = AppearanceCards.timeChipDrawable(
                    this,
                    strokeWidthDp = 1f,
                    strokeColor = BorderColorStore.color(this)
                )
                label.setTextColor(Color.BLACK)
                label.setPadding(dp(14), dp(6), dp(14), dp(6))
            }

            else -> {
                label.background = null
                label.setTextColor(AppearanceCards.subtitleColor(this))
                label.setPadding(0, 0, 0, 0)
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
    // Category
    // ---------------------------------------------------------------------

    private fun setupCategoryRow() {
        binding.categoryChip.setOnClickListener { showCategoryPicker() }
    }

    private fun refreshCategoryChip() {
        val categories = categoryStore.categories()
        val category = categoryStore.resolve(repository.readCategory(date))
        val name = category?.name ?: getString(R.string.note_category_uncategorized)
        val color = CategoryUi.colorOf(this, category, categories)
        val label = SpannableString("● $name")
        label.setSpan(
            ForegroundColorSpan(color),
            0,
            1,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        binding.categoryChip.text = label
    }

    private fun showCategoryPicker() {
        val categories = categoryStore.categories()
        val current = categoryStore.resolve(repository.readCategory(date))
        val labels = buildList {
            add(getString(R.string.note_category_uncategorized))
            addAll(categories.map { category -> category.name })
        }
        val checked = (categories.indexOfFirst { category -> category.id == current?.id } + 1)
            .coerceIn(0, labels.lastIndex)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.note_category_label)
            .setSingleChoiceItems(labels.toTypedArray(), checked) { dialog, which ->
                val reference = if (which == 0) {
                    null
                } else {
                    val category = categories[which - 1]
                    NoteCategoryRef(category.id, category.name)
                }
                repository.writeCategory(date, reference)
                refreshCategoryChip()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    // ---------------------------------------------------------------------
    // Diary tags (schedule events / check-ins / routes)
    // ---------------------------------------------------------------------

    private data class ResolvedTag(
        val tag: DiaryTag,
        val key: String,
        val label: String,
        val color: Int,
        val details: String,
        val importantInstance: ImportantEventInstance? = null,
        val importantValues: List<ImportantEventValue> = emptyList()
    )

    private fun setupTagButtons() {
        binding.addScheduleTagButton.setOnClickListener {
            showScheduleTagPicker()
        }
        binding.addCheckInTagButton.setOnClickListener {
            showCheckInTagPicker()
        }
        binding.addImportantEventTagButton.setOnClickListener {
            openImportantEventOccurrencePage()
        }
    }

    private fun renderTags() {
        if (!::binding.isInitialized) return
        val resolved = currentTags
            .mapNotNull { tag -> resolveTag(tag) }
            .distinctBy { tag -> tag.key }
        val chips = resolved.filterNot { tag -> tag.tag is DiaryTag.ImportantEvent }
        val cards = resolved.filter { tag -> tag.tag is DiaryTag.ImportantEvent }

        binding.editTagBar.removeAllViews()
        binding.viewTagBar.removeAllViews()
        chips.forEach { tag ->
            binding.editTagBar.addView(createTagChip(tag, editing = true))
            binding.viewTagBar.addView(createTagChip(tag, editing = false))
        }

        binding.editTagsScroll.isVisible = mode == Mode.EDIT && chips.isNotEmpty()
        binding.viewTagsScroll.isVisible = mode == Mode.VIEW && chips.isNotEmpty()

        binding.editImportantEventCards.removeAllViews()
        binding.viewImportantEventCards.removeAllViews()
        val editing = mode == Mode.EDIT
        cards.forEach { tag ->
            val card = createImportantEventCard(tag, editing)
            if (editing) {
                binding.editImportantEventCards.addView(card)
            } else {
                binding.viewImportantEventCards.addView(card)
            }
        }
        binding.editImportantEventCards.isVisible = editing && cards.isNotEmpty()
        binding.viewImportantEventCards.isVisible = !editing && cards.isNotEmpty()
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

            is DiaryTag.CheckIn -> {
                val entry = checkInRepository.readEntry(tag.checkInId) ?: return null
                val day = entry.id.take(10)
                val route = checkInRepository.readRoute(day)
                if (route.size >= 2 && route.contains(entry.id)) {
                    resolveRoute(day)
                } else {
                    ResolvedTag(
                        tag = DiaryTag.CheckIn(entry.id),
                        key = "checkin:${entry.id}",
                        label = entry.placeName.ifBlank {
                            getString(R.string.diary_tag_untitled_check_in)
                        },
                        color = AppearanceColors.themeColor(this),
                        details = checkInTagDetails(entry)
                    )
                }
            }

            is DiaryTag.ImportantEvent -> {
                val instance = importantEventRepository.instanceById(tag.instanceId)
                    ?: return null
                // Follow the current class name and element names while the
                // class still exists; fall back to the snapshots after the
                // class or one of its elements was deleted.
                val event = importantEventRepository.eventById(instance.eventId)
                val elementNames = event?.elements
                    ?.associate { element -> element.id to element.name }
                    .orEmpty()
                val values = instance.filledValues.map { value ->
                    value.copy(
                        elementName = elementNames[value.elementId]
                            ?: value.elementName
                    )
                }
                ResolvedTag(
                    tag = DiaryTag.ImportantEvent(instance.id),
                    key = "important:${instance.id}",
                    label = event?.name?.takeIf { name -> name.isNotBlank() }
                        ?: instance.eventName.ifBlank {
                            getString(R.string.important_event_untitled)
                        },
                    color = AppearanceColors.themeColor(this),
                    details = importantEventDetails(values),
                    importantInstance = instance,
                    importantValues = values
                )
            }

            is DiaryTag.Route -> resolveRoute(tag.date)
        }
    }

    private fun resolveRoute(date: String): ResolvedTag? {
        val ids = checkInRepository.readRoute(date)
        val entries = ids.mapNotNull { id -> checkInRepository.readEntry(id) }
        if (entries.size < 2) return null
        val names = entries.map { entry ->
            entry.placeName.ifBlank {
                getString(R.string.diary_tag_untitled_check_in)
            }
        }
        return ResolvedTag(
            tag = DiaryTag.Route(date),
            key = "route:$date",
            label = names.joinToString("-"),
            color = AppearanceColors.themeColor(this),
            details = routeTagDetails(entries)
        )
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

    /**
     * A filled important event is a full card in the diary instead of a small
     * chip, because it carries several element values. It can be tapped to read
     * the details and removed from the diary in edit mode.
     */
    private fun createImportantEventCard(tag: ResolvedTag, editing: Boolean): View {
        if (tag.importantInstance == null) return View(this)
        val card = MaterialCardView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
            radius = dp(14).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            setCardBackgroundColor(AppearanceCards.cardColor(this@DiaryActivity))
            strokeColor = AppearanceCards.borderColor(this@DiaryActivity)
            rippleColor = ColorStateList.valueOf(
                ColorUtils.setAlphaComponent(
                    AppearanceCards.contentColor(this@DiaryActivity),
                    0x33
                )
            )
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val instanceId = tag.importantInstance?.id ?: return@setOnClickListener
                importantEventLauncher.launch(
                    ImportantEventOccurrenceEditActivity.editIntent(
                        this@DiaryActivity,
                        instanceId
                    )
                )
            }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_star)
                ImageViewCompat.setImageTintList(
                    this,
                    ColorStateList.valueOf(AppearanceColors.themeColor(this@DiaryActivity))
                )
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            }
        )
        header.addView(
            TextView(this).apply {
                text = tag.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(AppearanceCards.contentColor(this@DiaryActivity))
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    marginStart = dp(8)
                }
            }
        )
        if (editing) {
            header.addView(
                ImageView(this).apply {
                    setImageResource(R.drawable.ic_close)
                    ImageViewCompat.setImageTintList(
                        this,
                        ColorStateList.valueOf(
                            AppearanceCards.mutedContentColor(this@DiaryActivity)
                        )
                    )
                    contentDescription = getString(R.string.diary_tag_remove)
                    layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
                    setOnClickListener { removeTag(tag.tag) }
                }
            )
        }
        content.addView(header)

        val filled = tag.importantValues
        if (filled.isEmpty()) {
            content.addView(
                TextView(this).apply {
                    setText(R.string.important_event_no_values)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(AppearanceCards.mutedContentColor(this@DiaryActivity))
                    setPadding(0, dp(6), 0, 0)
                }
            )
        } else {
            filled.forEach { value ->
                content.addView(
                    TextView(this).apply {
                        text = getString(
                            R.string.important_event_value_line,
                            value.elementName,
                            value.value
                        )
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        setTextColor(AppearanceCards.mutedContentColor(this@DiaryActivity))
                        setPadding(0, dp(6), 0, 0)
                        maxLines = 3
                        ellipsize = TextUtils.TruncateAt.END
                    }
                )
            }
        }

        card.addView(content)
        card.contentDescription = tag.label
        return card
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
        if (tag is DiaryTag.ImportantEvent) {
            // The card is the only reference to this filled occurrence.
            importantEventRepository.deleteInstance(tag.instanceId)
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

    private fun checkInTagDetails(entry: CheckInEntry): String = buildString {
        appendLine(
            getString(
                R.string.diary_detail_time,
                CheckInRepository.displayTime(entry.createdAt)
            )
        )
        appendLine(
            getString(
                R.string.check_in_coordinates_label,
                String.format(
                    Locale.US,
                    "%.6f, %.6f",
                    entry.location.latitude,
                    entry.location.longitude
                )
            )
        )
        if (entry.body.isNotBlank()) {
            appendLine()
            append(entry.body.trim())
        }
    }.trimEnd()

    private fun routeTagDetails(entries: List<CheckInEntry>): String =
        entries.mapIndexed { index, entry ->
            val name = entry.placeName.ifBlank {
                getString(R.string.diary_tag_untitled_check_in)
            }
            "${index + 1}. $name · ${CheckInRepository.displayTime(entry.createdAt)}"
        }.joinToString("\n")

    private fun importantEventDetails(values: List<ImportantEventValue>): String {
        if (values.isEmpty()) {
            return getString(R.string.important_event_no_values)
        }
        return values.joinToString("\n") { value ->
            getString(
                R.string.important_event_value_line,
                value.elementName,
                value.value
            )
        }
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

    private fun showCheckInTagPicker() {
        val route = checkInRepository.readRoute(date)
        if (route.size >= 2) {
            addTag(DiaryTag.Route(date))
            return
        }

        val entries = checkInRepository.listEntries()
            .filter { entry -> entry.id.take(10) == date }
        if (entries.isEmpty()) {
            toast(R.string.diary_tag_no_check_ins)
            return
        }
        val labels = entries.map { entry ->
            val name = entry.placeName.ifBlank {
                getString(R.string.diary_tag_untitled_check_in)
            }
            "$name · ${CheckInRepository.displayTime(entry.createdAt)}"
        }.toTypedArray()

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.diary_add_check_in)
            .setItems(labels) { _, index ->
                addTag(DiaryTag.CheckIn(entries[index].id))
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun openImportantEventOccurrencePage() {
        if (importantEventRepository.events().isEmpty()) {
            toast(R.string.diary_tag_no_important_events)
            return
        }
        importantEventLauncher.launch(
            ImportantEventOccurrenceEditActivity.createIntent(this)
        )
    }

    private fun onImportantEventEditorResult(result: ActivityResult) {
        if (result.resultCode != Activity.RESULT_OK) return
        val data = result.data ?: return

        val deletedId = data.getStringExtra(
            ImportantEventOccurrenceEditActivity.RESULT_DELETED_INSTANCE_ID
        )
        if (!deletedId.isNullOrBlank()) {
            removeImportantEventInstanceTag(deletedId)
            return
        }

        val instanceId = data.getStringExtra(
            ImportantEventOccurrenceEditActivity.RESULT_INSTANCE_ID
        )
        if (!instanceId.isNullOrBlank()) {
            onImportantEventInstanceSaved(instanceId)
        }
    }

    private fun onImportantEventInstanceSaved(instanceId: String) {
        val tag = DiaryTag.ImportantEvent(instanceId)
        if (currentTags.contains(tag)) {
            // Editing an existing card only changed the instance itself.
            renderTags()
            return
        }

        val before = currentTags
        addTag(tag)
        if (currentTags.contains(tag) && currentTags != before) {
            binding.contentScroll.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                val cards = binding.editImportantEventCards
                if (cards.isVisible) {
                    binding.contentScroll.smoothScrollTo(0, cards.top)
                }
            }, 80)
        }
    }

    private fun removeImportantEventInstanceTag(instanceId: String) {
        val tag = DiaryTag.ImportantEvent(instanceId)
        if (!currentTags.contains(tag)) {
            renderTags()
            return
        }
        currentTags = currentTags.filterNot { existing -> existing == tag }
        if (mode == Mode.EDIT) {
            captureEditor()
        }
        if (!saveContent()) {
            toast(R.string.save_failed)
        }
        renderTags()
    }

    private fun addTag(tag: DiaryTag) {
        if (currentTags.contains(tag)) {
            val message = when (tag) {
                is DiaryTag.Event -> R.string.diary_tag_event_exists
                is DiaryTag.CheckIn -> R.string.diary_tag_check_in_exists
                is DiaryTag.ImportantEvent -> R.string.diary_tag_important_event_exists
                is DiaryTag.Route -> R.string.diary_tag_route_exists
            }
            toast(message)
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

    private fun restoreOrPrepareState(savedInstanceState: Bundle?, loadContent: Boolean = true) {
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

        if (!loadContent) {
            currentTitle = ""
            currentContent = ""
            currentTags = emptyList()
            lastImageSignature = null
            contentLoaded = false
            return
        }

        val storedContent = if (savedInstanceState == null) repository.readContent(date) else null
        currentTitle = savedInstanceState?.getString(STATE_TITLE) ?: storedContent?.title.orEmpty()
        currentContent = savedInstanceState?.getString(STATE_CONTENT) ?: storedContent?.body.orEmpty()
        currentTags = savedInstanceState?.getStringArrayList(STATE_TAGS)
            ?.mapNotNull(DiaryTag::decode)
            ?: repository.readTags(date)
        currentSecurity = repository.readState(date)
        contentLoaded = true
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

                R.id.action_security -> {
                    showSecurityDialog()
                    true
                }

                else -> false
            }
        }
    }

    private fun showSecurityDialog() {
        if (!SecurityStore.hasPin(this)) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.diary_security_title)
                .setMessage(R.string.diary_security_need_pin)
                .setPositiveButton(R.string.security_confirm, null)
                .show()
            return
        }

        val options = arrayOf(
            getString(R.string.diary_security_hidden),
            getString(R.string.diary_security_locked),
            getString(R.string.diary_security_normal)
        )
        val checked = when (currentSecurity) {
            DiaryLockState.HIDDEN -> 0
            DiaryLockState.LOCKED -> 1
            DiaryLockState.NORMAL -> 2
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.diary_security_title)
            .setSingleChoiceItems(options, checked) { dialog, which ->
                dialog.dismiss()
                val target = when (which) {
                    0 -> DiaryLockState.HIDDEN
                    1 -> DiaryLockState.LOCKED
                    else -> DiaryLockState.NORMAL
                }
                applySecurityState(target)
            }
            .setNegativeButton(R.string.security_cancel, null)
            .show()
    }

    private fun applySecurityState(target: DiaryLockState) {
        if (target == currentSecurity) return
        if (!contentLoaded) return
        if (mode == Mode.EDIT) {
            captureEditor()
        }
        // Persist the latest editor text under the old state first, then
        // re-encrypt or decrypt it with the new state.
        if (!saveContent()) {
            toast(R.string.save_failed)
            return
        }

        // Re-encrypting images and state can take a noticeable amount of time
        // for photo-heavy diaries; keep it off the main thread.
        securityChangeRunning = true
        val progress = MaterialAlertDialogBuilder(this)
            .setMessage(R.string.security_working)
            .setCancelable(false)
            .create()
        progress.show()
        SecurityWork.run(task = { repository.setState(date, target) }) result@{ result ->
            securityChangeRunning = false
            if (isFinishing || isDestroyed) return@result
            progress.dismiss()
            if (!result.getOrDefault(false)) {
                toast(R.string.diary_security_failed)
                return@result
            }
            currentSecurity = target
            if (target != DiaryLockState.NORMAL) {
                toast(R.string.diary_security_saved)
                mode = Mode.VIEW
                finish()
            } else {
                toast(R.string.diary_security_saved)
                render(showKeyboard = false)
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
        val modeChanged = lastRenderedMode != mode
        lastRenderedMode = mode
        binding.titleBar.isVisible = editing
        binding.titleDivider.isVisible = editing
        binding.dateRow.isVisible = !editing
        binding.editDateRow.isVisible = editing
        binding.moodRow.isVisible = editing
        binding.addTagRow.isVisible = editing
        binding.categoryRow.isVisible = editing
        binding.editText.isVisible = editing
        binding.viewTitle.isVisible = !editing
        binding.viewTitleDivider.isVisible = !editing
        binding.markdownView.isVisible = !editing
        binding.editFormatDivider.isVisible = editing
        binding.editFormatScroll.isVisible = editing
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
        refreshCategoryChip()
        updateModeAction()
        if (modeChanged) {
            binding.contentScroll.scrollTo(0, 0)
        }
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
        val text = resources.getQuantityString(R.plurals.word_count, count, count)
        binding.wordCount.text = text
        binding.editWordCount.text = text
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
    // Delete
    // ---------------------------------------------------------------------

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
        if (mode == Mode.EDIT) {
            captureEditor()
        }
        // A diary emptied in the editor is auto-removed, not kept in the
        // recently-deleted folder (this matches saveContent).
        if (currentTitle.isBlank() && currentContent.isBlank() && currentTags.isEmpty()) {
            repository.delete(date)
            mode = Mode.VIEW
            finish()
            return
        }
        if (!saveContent()) {
            Toast.makeText(this, R.string.save_failed, Toast.LENGTH_SHORT).show()
            return
        }
        val encryptTrash = SecurityStore.isTrashEncrypted(this, SecurityModule.DIARY)
        if (repository.moveToTrash(date, encryptTrash)) {
            // The entry stays restorable for the retention period; its
            // important-event links are kept alive with it.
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
        if (!contentLoaded) return false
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
        if (securityChangeRunning) return
        if (!contentLoaded) {
            finish()
            return
        }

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
        if (mode == Mode.EDIT && contentLoaded && !securityChangeRunning) {
            captureEditor()
            saveContent()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (mode == Mode.EDIT && contentLoaded && !securityChangeRunning) {
            captureEditor()
        }
        outState.putString(STATE_DATE, date)
        outState.putBoolean(STATE_IS_NEW, isNew)
        outState.putString(STATE_MODE, mode.name)
        if (contentLoaded) {
            outState.putString(STATE_TITLE, currentTitle)
            outState.putString(STATE_CONTENT, currentContent)
            outState.putStringArrayList(
                STATE_TAGS,
                ArrayList(currentTags.map { tag -> tag.encode() })
            )
        }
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
        binding.editText.post { scrollCursorIntoView() }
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
                scrollCursorIntoView()
                binding.editText.postDelayed({
                    if (mode == Mode.EDIT && !isFinishing && !isDestroyed) {
                        scrollCursorIntoView()
                    }
                }, 250)
            }
        }, 120)
    }

    /**
     * The header rows now live inside the same scroll view as the editor, so
     * the editor itself no longer scrolls. Keep the cursor visible while the
     * user types by asking the surrounding scroll view to reveal its line.
     */
    private fun scrollCursorIntoView() {
        if (mode != Mode.EDIT) return
        val editor = binding.editText
        if (editor.width <= 0) return
        val length = editor.text?.length ?: 0
        val offset = editor.selectionStart.coerceIn(0, length)
        val layout = editor.layout ?: return
        val line = layout.getLineForOffset(offset)
        val top = layout.getLineTop(line) + editor.paddingTop - dp(8)
        val bottom = layout.getLineBottom(line) + editor.paddingBottom + dp(8)
        editor.requestRectangleOnScreen(
            Rect(0, top.coerceAtLeast(0), editor.width, bottom),
            true
        )
    }

    private fun hideKeyboard() {
        val inputMethodManager =
            getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        inputMethodManager?.hideSoftInputFromWindow(binding.editText.windowToken, 0)
        binding.editText.clearFocus()
    }
}
