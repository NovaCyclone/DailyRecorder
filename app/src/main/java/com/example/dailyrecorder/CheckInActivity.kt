package com.example.dailyrecorder

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.example.dailyrecorder.data.BitmapDecoder
import com.example.dailyrecorder.data.CheckInEntry
import com.example.dailyrecorder.data.CheckInLocation
import com.example.dailyrecorder.data.CheckInRepository
import com.example.dailyrecorder.data.CheckInSavePolicy
import com.example.dailyrecorder.data.CheckInSaveReason
import com.example.dailyrecorder.data.GeoMath
import com.example.dailyrecorder.data.ImageFileTypes
import com.example.dailyrecorder.data.PlaceNameResolver
import com.example.dailyrecorder.data.WordCount
import com.example.dailyrecorder.databinding.ActivityCheckInBinding
import com.example.dailyrecorder.markdown.MarkdownParser
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ImagePreviewDialog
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

/**
 * Editor and reader for a check-in. The layout follows the diary screen but
 * intentionally has no mood selector.
 */
class CheckInActivity : BaseActivity() {

    private enum class Mode { VIEW, EDIT }

    companion object {
        private const val EXTRA_ENTRY_ID = "extra_entry_id"
        private const val EXTRA_LATITUDE = "extra_latitude"
        private const val EXTRA_LONGITUDE = "extra_longitude"
        private const val EXTRA_EDIT_MODE = "extra_edit_mode"

        private const val STATE_ENTRY_ID = "state_entry_id"
        private const val STATE_IS_NEW = "state_is_new"
        private const val STATE_MODE = "state_mode"
        private const val STATE_TITLE = "state_title"
        private const val STATE_CONTENT = "state_content"
        private const val STATE_LATITUDE = "state_latitude"
        private const val STATE_LONGITUDE = "state_longitude"
        private const val STATE_CREATED_AT = "state_created_at"

        /** Starts a new check-in at [location]. */
        fun createNew(context: Context, location: CheckInLocation) {
            val intent = Intent(context, CheckInActivity::class.java).apply {
                putExtra(EXTRA_LATITUDE, location.latitude)
                putExtra(EXTRA_LONGITUDE, location.longitude)
                putExtra(EXTRA_EDIT_MODE, true)
            }
            context.startActivity(intent)
        }

        /** Opens an existing check-in, in read-only mode unless [editMode]. */
        fun open(context: Context, entryId: String, editMode: Boolean = false) {
            val intent = Intent(context, CheckInActivity::class.java).apply {
                putExtra(EXTRA_ENTRY_ID, entryId)
                putExtra(EXTRA_EDIT_MODE, editMode)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityCheckInBinding
    private lateinit var repository: CheckInRepository

    private lateinit var entryId: String
    private lateinit var location: CheckInLocation
    private var createdAt = 0L
    private var isNew = false
    private var mode = Mode.EDIT
    private var currentTitle = ""
    private var currentContent = ""
    private var autoPlaceName: String? = null
    private var placeNameRequested = false

    /**
     * Incremented whenever a place-name lookup starts or the coordinates move.
     * A late geocoder result whose generation no longer matches is dropped, so
     * moving a check-in cannot bring back the name of its old position.
     */
    private var placeNameGeneration = 0
    private var lastImageSignature: String? = null
    private var suppressImageStripRefresh = false
    private var hasBackgroundImage = false
    private var deleted = false
    private val formatButtons = mutableListOf<TextView>()

    private val imageStripRefresh = Runnable { refreshImageStrip() }

    private val imagePicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            importImage(uri)
        }
    }

    private val locationPicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode != Activity.RESULT_OK || data == null) {
            return@registerForActivityResult
        }
        val picked = CheckInLocation(
            data.getDoubleExtra(CheckInLocationActivity.EXTRA_RESULT_LATITUDE, Double.NaN),
            data.getDoubleExtra(CheckInLocationActivity.EXTRA_RESULT_LONGITUDE, Double.NaN)
        )
        if (picked.isValid) {
            applyPickedLocation(picked)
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
        binding = ActivityCheckInBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar, handleIme = true)
        repository = CheckInRepository.from(this)

        if (!restoreOrPrepareState(savedInstanceState)) return

        setupToolbar()
        applyAppearance()
        setupFormatBar()
        binding.titleEdit.addTextChangedListener(titleWatcher)
        binding.editText.addTextChangedListener(imageWatcher)
        binding.changeLocationButton.setOnClickListener { openLocationPicker() }
        binding.dateLabel.text = getString(
            R.string.check_in_time_label,
            CheckInRepository.displayTime(createdAt)
        )
        updateCoordinatesLabel()
        render(showKeyboard = savedInstanceState == null && mode == Mode.EDIT)
        resolvePlaceNameIfNeeded()

        onBackPressedDispatcher.addCallback(this, backCallback)
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        hasBackgroundImage = BackgroundUi.applyEditorBackground(
            this,
            binding.backgroundImage,
            binding.backgroundScrim
        )
        styleDateLabel(hasBackgroundImage)
        resolvePlaceNameIfNeeded()
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)

        val subtitle = AppearanceCards.subtitleColor(this)
        binding.titleLabel.setTextColor(subtitle)
        binding.wordCount.setTextColor(subtitle)
        binding.viewPlaceHeading.setTextColor(subtitle)
        binding.changeLocationButton.setTextColor(subtitle)
        formatButtons.forEach { button -> button.setTextColor(subtitle) }
    }

    private fun styleDateLabel(hasBackground: Boolean) {
        if (hasBackground) {
            binding.dateLabel.background = AppearanceCards.timeChipDrawable(
                this,
                strokeWidthDp = 1.5f,
                strokeColor = Color.WHITE
            )
            binding.dateLabel.setTextColor(Color.BLACK)
            binding.dateLabel.setPadding(dp(14), dp(6), dp(14), dp(6))
        } else {
            binding.dateLabel.background = null
            binding.dateLabel.setTextColor(AppearanceCards.subtitleColor(this))
            binding.dateLabel.setPadding(0, 0, 0, 0)
        }
    }

    private fun restoreOrPrepareState(savedInstanceState: Bundle?): Boolean {
        if (savedInstanceState != null) {
            val storedId = savedInstanceState.getString(STATE_ENTRY_ID)
            if (storedId == null || !repository.isValidId(storedId)) {
                toast(R.string.check_in_open_failed)
                finish()
                return false
            }
            entryId = storedId
            isNew = savedInstanceState.getBoolean(STATE_IS_NEW, false)
            mode = savedInstanceState.getString(STATE_MODE)
                ?.let { stored -> runCatching { Mode.valueOf(stored) }.getOrNull() }
                ?: Mode.EDIT
            currentTitle = savedInstanceState.getString(STATE_TITLE).orEmpty()
            currentContent = savedInstanceState.getString(STATE_CONTENT).orEmpty()
            location = CheckInLocation(
                savedInstanceState.getDouble(STATE_LATITUDE),
                savedInstanceState.getDouble(STATE_LONGITUDE)
            )
            createdAt = savedInstanceState.getLong(STATE_CREATED_AT, System.currentTimeMillis())
            if (!location.isValid) {
                val stored = repository.readEntry(entryId)
                if (stored == null) {
                    toast(R.string.check_in_open_failed)
                    finish()
                    return false
                }
                location = stored.location
                createdAt = stored.createdAt
            }
            return true
        }

        val existingId = intent.getStringExtra(EXTRA_ENTRY_ID)
        if (existingId != null) {
            val entry = repository.readEntry(existingId)
            if (entry == null) {
                toast(R.string.check_in_open_failed)
                finish()
                return false
            }
            applyEntry(entry)
            mode = if (intent.getBooleanExtra(EXTRA_EDIT_MODE, false)) {
                Mode.EDIT
            } else {
                Mode.VIEW
            }
            isNew = false
            return true
        }

        val latitude = intent.getDoubleExtra(EXTRA_LATITUDE, Double.NaN)
        val longitude = intent.getDoubleExtra(EXTRA_LONGITUDE, Double.NaN)
        val requestedLocation = CheckInLocation(latitude, longitude)
        if (!requestedLocation.isValid) {
            toast(R.string.check_in_need_location)
            finish()
            return false
        }

        entryId = repository.newEntryId()
        location = requestedLocation
        createdAt = System.currentTimeMillis()
        isNew = true
        mode = Mode.EDIT
        return true
    }

    private fun applyEntry(entry: CheckInEntry) {
        entryId = entry.id
        currentTitle = entry.placeName
        currentContent = entry.body
        location = entry.location
        createdAt = entry.createdAt
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finishWithSave() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_insert_image -> {
                    requestImageInsert()
                    true
                }

                R.id.action_toggle_mode -> {
                    toggleMode()
                    true
                }

                R.id.action_delete_check_in -> {
                    confirmDeleteCheckIn()
                    true
                }

                else -> false
            }
        }
    }

    private fun render(showKeyboard: Boolean) {
        val editing = mode == Mode.EDIT
        binding.titleBar.isVisible = editing
        binding.titleDivider.isVisible = editing
        binding.editHint.isVisible = editing
        binding.changeLocationButton.isVisible = editing
        binding.viewScroll.isVisible = !editing
        binding.editText.isVisible = editing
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
        updateModeAction()
    }

    private fun renderReadOnly() {
        val title = currentTitle.trim()
        binding.viewPlaceHeading.isVisible = title.isNotEmpty()
        binding.viewTitle.isVisible = title.isNotEmpty()
        binding.viewTitleDivider.isVisible = title.isNotEmpty()
        binding.viewTitle.text = title
        binding.markdownView.render(currentContent, repository.monthDirectory(entryId))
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
        binding.wordCount.text = resources.getQuantityString(
            R.plurals.word_count,
            count,
            count
        )
    }

    private fun updateModeAction() {
        val toggle = binding.toolbar.menu.findItem(R.id.action_toggle_mode) ?: return
        val image = binding.toolbar.menu.findItem(R.id.action_insert_image)
        val delete = binding.toolbar.menu.findItem(R.id.action_delete_check_in)
        if (mode == Mode.EDIT) {
            toggle.setTitle(R.string.action_save)
            toggle.icon = ContextCompat.getDrawable(this, R.drawable.ic_save)
            image?.isVisible = true
        } else {
            toggle.setTitle(R.string.mode_edit)
            toggle.icon = ContextCompat.getDrawable(this, R.drawable.ic_edit)
            image?.isVisible = false
        }
        delete?.isVisible = mode == Mode.EDIT && !isNew && !deleted
        ThemeUi.styleMenu(this, binding.toolbar)
    }

    private fun toggleMode() {
        if (mode == Mode.EDIT) {
            captureEditor()
            if (!saveContent(CheckInSaveReason.EXPLICIT)) {
                toast(R.string.save_failed)
                return
            }
            mode = Mode.VIEW
            render(showKeyboard = false)
        } else {
            mode = Mode.EDIT
            render(showKeyboard = true)
        }
    }

    private fun captureEditor() {
        currentTitle = binding.titleEdit.text?.toString().orEmpty().trim()
        currentContent = binding.editText.text?.toString().orEmpty()
    }

    private fun saveContent(
        reason: CheckInSaveReason = CheckInSaveReason.AUTO
    ): Boolean {
        val place = currentTitle.trim()
        val body = currentContent
        val persist = CheckInSavePolicy.shouldPersist(
            isNew = isNew,
            placeName = place,
            body = body,
            autoPlaceName = autoPlaceName,
            reason = reason
        )
        if (!persist) {
            return repository.deleteEntry(entryId)
        }

        // The place name may still be unknown when the user saves (no network,
        // or the geocoder has not answered yet). Store a placeholder name so
        // the location the user saved is never thrown away.
        val onlyLocation = place.isBlank() && body.isBlank()
        val storedPlace = if (onlyLocation) {
            getString(R.string.check_in_untitled)
        } else {
            place
        }
        val saved = repository.saveEntry(entryId, storedPlace, body, location)
        if (saved) {
            // From now on the entry exists on disk, so later automatic saves
            // must update it instead of treating it as an empty new check-in.
            isNew = false
            if (onlyLocation) {
                currentTitle = storedPlace
            }
        }
        return saved
    }

    private fun resolvePlaceNameIfNeeded() {
        if (deleted || placeNameRequested || !::location.isInitialized) return
        val existingPlace = if (mode == Mode.EDIT) {
            binding.titleEdit.text?.toString().orEmpty().trim()
        } else {
            currentTitle.trim()
        }
        if (existingPlace.isNotEmpty()) return

        placeNameRequested = true
        val generation = ++placeNameGeneration
        PlaceNameResolver.resolve(
            this,
            location.latitude,
            location.longitude
        ) { resolved ->
            // A lookup started for another position must not name this one.
            if (generation != placeNameGeneration) return@resolve
            if (deleted || resolved.isNullOrBlank() || isFinishing || isDestroyed) {
                return@resolve
            }
            if (!::entryId.isInitialized) return@resolve

            val current = if (mode == Mode.EDIT) {
                binding.titleEdit.text?.toString().orEmpty().trim()
            } else {
                currentTitle.trim()
            }
            // A placeholder saved before the geocoder answered is still
            // replaceable by the real place name.
            val canReplacePlaceholder = autoPlaceName == null &&
                current == getString(R.string.check_in_untitled)
            if (current.isNotEmpty() && !canReplacePlaceholder) return@resolve

            currentTitle = resolved
            autoPlaceName = resolved
            if (mode == Mode.EDIT) {
                binding.titleEdit.setText(resolved)
                binding.titleEdit.setSelection(resolved.length)
                updateWordCount()
            } else {
                renderReadOnly()
            }
            // Persist a resolved name for existing check-ins or entries that
            // already have body text. A new, otherwise empty check-in is still
            // treated as empty by saveContent().
            if (mode == Mode.EDIT) {
                captureEditor()
            }
            saveContent()
        }
    }

    // ---------------------------------------------------------------------
    // Location editing
    // ---------------------------------------------------------------------

    private fun updateCoordinatesLabel() {
        binding.coordinatesLabel.text = getString(
            R.string.check_in_coordinates_label,
            String.format(Locale.US, "%.6f, %.6f", location.latitude, location.longitude)
        )
    }

    private fun openLocationPicker() {
        if (mode != Mode.EDIT || !::location.isInitialized) return
        captureEditor()
        locationPicker.launch(CheckInLocationActivity.createIntent(this, location))
    }

    /**
     * Applies a position picked on the map. For a check-in that is already
     * stored, only the location sidecar is rewritten so the place name, note
     * and images can never be lost by moving the point. A check-in that has not
     * been saved yet keeps the new position in memory and writes it with the
     * next save.
     */
    private fun applyPickedLocation(picked: CheckInLocation) {
        if (picked.latitude == location.latitude &&
            picked.longitude == location.longitude
        ) {
            return
        }
        // The picker already limits the choice; checking again keeps the rule
        // even if a result ever arrives from somewhere else.
        if (!GeoMath.isWithinRange(
                location.latitude,
                location.longitude,
                picked.latitude,
                picked.longitude,
                CheckInLocationActivity.RANGE_METERS
            )
        ) {
            toast(R.string.check_in_location_out_of_range)
            return
        }
        location = picked
        updateCoordinatesLabel()
        forgetAutoPlaceName()
        if (!deleted && !isNew && ::entryId.isInitialized) {
            if (!repository.updateLocation(entryId, picked)) {
                toast(R.string.save_failed)
            }
        }
        resolvePlaceNameIfNeeded()
    }

    /**
     * Drops the place name the geocoder produced for the previous position and
     * cancels its pending lookup. A name typed by the user, or one that is
     * already stored for an existing check-in, is kept.
     */
    private fun forgetAutoPlaceName() {
        placeNameGeneration++
        placeNameRequested = false
        val autoName = autoPlaceName ?: return
        if (!isNew) return

        val current = if (mode == Mode.EDIT) {
            binding.titleEdit.text?.toString().orEmpty().trim()
        } else {
            currentTitle.trim()
        }
        if (current == autoName) {
            currentTitle = ""
            if (mode == Mode.EDIT) {
                binding.titleEdit.setText("")
                updateWordCount()
            }
        }
        autoPlaceName = null
    }

    private fun finishWithSave() {
        if (isFinishing) return
        if (!::entryId.isInitialized) {
            finish()
            return
        }
        if (!deleted && mode == Mode.EDIT) {
            captureEditor()
            if (!saveContent(CheckInSaveReason.EXIT)) {
                toast(R.string.save_failed)
                return
            }
        }
        finish()
    }

    private fun confirmDeleteCheckIn() {
        if (deleted || isNew || !::entryId.isInitialized) return
        captureEditor()
        val title = currentTitle.trim().ifBlank {
            getString(R.string.check_in_untitled)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.check_in_delete_title)
            .setMessage(getString(R.string.check_in_delete_message, title))
            .setPositiveButton(R.string.check_in_delete_confirm) { _, _ ->
                deleteCheckIn()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun deleteCheckIn() {
        if (!::entryId.isInitialized) return
        if (!repository.deleteEntry(entryId)) {
            toast(R.string.check_in_delete_failed)
            return
        }
        deleted = true
        toast(R.string.check_in_deleted)
        finish()
    }

    override fun onPause() {
        super.onPause()
        if (!deleted && ::entryId.isInitialized && mode == Mode.EDIT) {
            captureEditor()
            saveContent()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (!::entryId.isInitialized) {
            super.onSaveInstanceState(outState)
            return
        }
        if (mode == Mode.EDIT) {
            captureEditor()
        }
        outState.putString(STATE_ENTRY_ID, entryId)
        outState.putBoolean(STATE_IS_NEW, isNew)
        outState.putString(STATE_MODE, mode.name)
        outState.putString(STATE_TITLE, currentTitle)
        outState.putString(STATE_CONTENT, currentContent)
        outState.putDouble(STATE_LATITUDE, location.latitude)
        outState.putDouble(STATE_LONGITUDE, location.longitude)
        outState.putLong(STATE_CREATED_AT, createdAt)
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
                setTextColor(AppearanceCards.subtitleColor(this@CheckInActivity))
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = ContextCompat.getDrawable(
                    this@CheckInActivity,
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
            toast(R.string.save_failed)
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
        val targetId = entryId

        toast(R.string.image_importing)
        Thread {
            val imported = runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    repository.saveImage(targetId, extension, input)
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
                    toast(R.string.image_insert_failed)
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
            toast(R.string.save_failed)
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
            .mapNotNull { target -> repository.imageFile(entryId, target) }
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
                ImagePreviewDialog.show(this@CheckInActivity, preview, file.name)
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
            .setMessage(getString(R.string.check_in_image_delete_message, fileName))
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
            toast(R.string.save_failed)
            return
        }
        if (!repository.deleteImage(entryId, fileName)) {
            toast(R.string.image_delete_file_failed)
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

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }
}
