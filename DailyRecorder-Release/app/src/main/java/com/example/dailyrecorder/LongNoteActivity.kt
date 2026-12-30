package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.Spannable
import android.text.SpannableString
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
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
import com.example.dailyrecorder.data.ImageFileTypes
import com.example.dailyrecorder.data.LongNoteLockState
import com.example.dailyrecorder.data.LongNoteRepository
import com.example.dailyrecorder.data.NoteCategoryRef
import com.example.dailyrecorder.data.NoteCategoryStore
import com.example.dailyrecorder.data.WordCount
import com.example.dailyrecorder.databinding.ActivityLongNoteBinding
import com.example.dailyrecorder.markdown.MarkdownParser
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.CategoryUi
import com.example.dailyrecorder.security.SecurityModule
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.security.SecurityWork
import com.example.dailyrecorder.ui.ImagePreviewDialog
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Long-note editor / preview.
 *
 * It reuses the diary writing experience (separate title, Markdown body,
 * formatting bar and inline images) but has no mood, no date and no tags.
 */
class LongNoteActivity : BaseActivity() {

    private enum class Mode { VIEW, EDIT }

    companion object {
        private const val EXTRA_ID = "extra_id"
        private const val EXTRA_EDIT_MODE = "extra_edit_mode"
        private const val EXTRA_IS_NEW = "extra_is_new"

        private const val STATE_ID = "state_id"
        private const val STATE_IS_NEW = "state_is_new"
        private const val STATE_MODE = "state_mode"
        private const val STATE_TITLE = "state_title"
        private const val STATE_CONTENT = "state_content"

        /** Creates a new long note and opens it in edit mode. */
        fun createNew(context: Context) {
            val intent = Intent(context, LongNoteActivity::class.java).apply {
                putExtra(EXTRA_EDIT_MODE, true)
                putExtra(EXTRA_IS_NEW, true)
            }
            context.startActivity(intent)
        }

        fun open(context: Context, id: Int, editMode: Boolean) {
            val intent = Intent(context, LongNoteActivity::class.java).apply {
                putExtra(EXTRA_ID, id)
                putExtra(EXTRA_EDIT_MODE, editMode)
                putExtra(EXTRA_IS_NEW, false)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityLongNoteBinding
    private lateinit var repository: LongNoteRepository
    private lateinit var categoryStore: NoteCategoryStore

    private var id = -1
    private var isNew = false
    private var mode = Mode.EDIT
    private var currentTitle = ""
    private var currentContent = ""
    private var currentSecurity = LongNoteLockState.NORMAL
    private var contentLoaded = false
    private var securityChangeRunning = false
    private var lastImageSignature: String? = null
    private var suppressImageStripRefresh = false
    private val formatButtons = mutableListOf<TextView>()

    private val imageStripRefresh = Runnable { refreshImageStrip() }

    private val imagePicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            importImage(uri)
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
        binding = ActivityLongNoteBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar, handleIme = true)
        repository = LongNoteRepository.from(this)
        categoryStore = NoteCategoryStore.from(this, NoteCategoryStore.LONG_NOTE_ROOT)

        val requestedId = savedInstanceState?.getInt(STATE_ID, -1)
            ?: intent.getIntExtra(EXTRA_ID, -1)
        if (requestedId > 0) {
            val state = repository.readState(requestedId)
            if (state.isProtected && !SecuritySession.isLongNoteUnlocked(requestedId)) {
                toast(R.string.long_note_locked_need_password)
                finish()
                return
            }
        }

        restoreOrPrepareState(savedInstanceState)
        if (id <= 0 || isFinishing) return

        setupToolbar()
        applyAppearance()
        setupFormatBar()
        setupCategoryRow()
        binding.titleEdit.addTextChangedListener(titleWatcher)
        binding.editText.addTextChangedListener(imageWatcher)
        render(showKeyboard = savedInstanceState == null && mode == Mode.EDIT)
        onBackPressedDispatcher.addCallback(this, backCallback)
    }

    override fun onResume() {
        super.onResume()
        if (contentLoaded &&
            currentSecurity.isProtected &&
            !SecuritySession.isLongNoteUnlocked(id)
        ) {
            finish()
            return
        }
        applyAppearance()
        BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
        refreshCategoryChip()
    }

    // ---------------------------------------------------------------------
    // Category
    // ---------------------------------------------------------------------

    private fun setupCategoryRow() {
        binding.categoryChip.setOnClickListener { showCategoryPicker() }
    }

    private fun refreshCategoryChip() {
        if (!::binding.isInitialized || id <= 0) return
        val categories = categoryStore.categories()
        val category = categoryStore.resolve(repository.readCategory(id))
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
        if (id <= 0) return
        val categories = categoryStore.categories()
        val current = categoryStore.resolve(repository.readCategory(id))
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
                repository.writeCategory(id, reference)
                refreshCategoryChip()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)

        val subtitle = AppearanceCards.subtitleColor(this)
        binding.titleLabel.setTextColor(subtitle)
        binding.wordCount.setTextColor(subtitle)
        binding.categoryChip.setTextColor(subtitle)
        formatButtons.forEach { button -> button.setTextColor(subtitle) }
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
                    confirmDeleteNote()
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

    private fun restoreOrPrepareState(savedInstanceState: Bundle?) {
        id = savedInstanceState?.getInt(STATE_ID, -1) ?: intent.getIntExtra(EXTRA_ID, -1)
        isNew = savedInstanceState?.getBoolean(STATE_IS_NEW)
            ?: intent.getBooleanExtra(EXTRA_IS_NEW, false)
        mode = savedInstanceState?.getString(STATE_MODE)
            ?.let { stored -> runCatching { Mode.valueOf(stored) }.getOrNull() }
            ?: if (intent.getBooleanExtra(EXTRA_EDIT_MODE, false)) Mode.EDIT else Mode.VIEW

        if (id <= 0) {
            if (!isNew) {
                toast(R.string.long_note_open_failed)
                finish()
                return
            }
            val created = repository.createEmpty()
            if (created == null) {
                toast(R.string.long_note_create_failed)
                finish()
                return
            }
            id = created
            isNew = true
        } else if (isNew) {
            // The autosave in onPause may have removed an untouched new note.
            repository.ensureEmpty(id)
        }

        currentSecurity = repository.readState(id)
        val storedContent = if (savedInstanceState == null) repository.readContent(id) else null
        currentTitle = savedInstanceState?.getString(STATE_TITLE) ?: storedContent?.title.orEmpty()
        currentContent = savedInstanceState?.getString(STATE_CONTENT)
            ?: storedContent?.body.orEmpty()
        contentLoaded = true
        lastImageSignature = null
    }

    private fun showSecurityDialog() {
        if (!SecurityStore.hasPin(this)) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.long_note_security_title)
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
            LongNoteLockState.HIDDEN -> 0
            LongNoteLockState.LOCKED -> 1
            LongNoteLockState.NORMAL -> 2
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.long_note_security_title)
            .setSingleChoiceItems(options, checked) { dialog, which ->
                dialog.dismiss()
                val target = when (which) {
                    0 -> LongNoteLockState.HIDDEN
                    1 -> LongNoteLockState.LOCKED
                    else -> LongNoteLockState.NORMAL
                }
                applySecurityState(target)
            }
            .setNegativeButton(R.string.security_cancel, null)
            .show()
    }

    private fun applySecurityState(target: LongNoteLockState) {
        if (target == currentSecurity) return
        if (mode == Mode.EDIT) captureEditor()
        if (!saveContent()) {
            toast(R.string.save_failed)
            return
        }
        securityChangeRunning = true
        val progress = MaterialAlertDialogBuilder(this)
            .setMessage(R.string.security_working)
            .setCancelable(false)
            .create()
        progress.show()
        SecurityWork.run(task = { repository.setState(id, target) }) result@{ result ->
            securityChangeRunning = false
            if (isFinishing || isDestroyed) return@result
            progress.dismiss()
            if (!result.getOrDefault(false)) {
                toast(R.string.diary_security_failed)
                return@result
            }
            currentSecurity = target
            if (target != LongNoteLockState.NORMAL) {
                toast(R.string.diary_security_saved)
                mode = Mode.VIEW
                finish()
            } else {
                toast(R.string.diary_security_saved)
                render(showKeyboard = false)
            }
        }
    }

    private fun render(showKeyboard: Boolean) {
        val editing = mode == Mode.EDIT
        binding.titleBar.isVisible = editing
        binding.titleDivider.isVisible = editing
        binding.categoryRow.isVisible = editing
        binding.viewScroll.isVisible = !editing
        binding.editText.isVisible = editing
        binding.editFormatDivider.isVisible = editing
        binding.editFormatScroll.isVisible = editing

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
        refreshCategoryChip()
        updateModeAction()
    }

    private fun renderReadOnly() {
        val title = currentTitle.trim()
        binding.viewTitle.isVisible = title.isNotEmpty()
        binding.viewTitleDivider.isVisible = title.isNotEmpty()
        binding.viewTitle.text = title
        binding.markdownView.render(currentContent, repository.storageDirectory)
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
            mode = Mode.VIEW
            render(showKeyboard = false)
        } else {
            mode = Mode.EDIT
            render(showKeyboard = true)
        }
    }

    private fun confirmDeleteNote() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.long_note_delete_title)
            .setMessage(R.string.long_note_delete_message)
            .setPositiveButton(R.string.long_note_delete_confirm) { _, _ ->
                deleteNote()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun deleteNote() {
        captureEditor()
        // An emptied note is auto-removed instead of going to recently deleted.
        if (currentTitle.isBlank() && currentContent.isBlank()) {
            repository.delete(id)
            mode = Mode.VIEW
            finish()
            return
        }
        if (!saveContent()) {
            Toast.makeText(this, R.string.save_failed, Toast.LENGTH_SHORT).show()
            return
        }
        val encryptTrash = SecurityStore.isTrashEncrypted(this, SecurityModule.LONG_NOTE)
        if (repository.moveToTrash(id, encryptTrash)) {
            // Prevent onPause from saving the editor back after the files are gone.
            mode = Mode.VIEW
            finish()
        } else {
            Toast.makeText(this, R.string.long_note_delete_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun captureEditor() {
        currentTitle = binding.titleEdit.text?.toString().orEmpty().trim()
        currentContent = binding.editText.text?.toString().orEmpty()
    }

    /** Saves the note, or deletes it when it is still completely empty. */
    private fun saveContent(): Boolean =
        if (currentTitle.isBlank() && currentContent.isBlank()) {
            repository.delete(id)
        } else {
            repository.save(id, currentTitle, currentContent)
        }

    private fun finishWithSave() {
        if (isFinishing) return
        if (securityChangeRunning) return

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
        if (mode == Mode.EDIT && !securityChangeRunning) {
            captureEditor()
            saveContent()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (mode == Mode.EDIT && !securityChangeRunning) {
            captureEditor()
        }
        outState.putInt(STATE_ID, id)
        outState.putBoolean(STATE_IS_NEW, isNew)
        outState.putString(STATE_MODE, mode.name)
        outState.putString(STATE_TITLE, currentTitle)
        outState.putString(STATE_CONTENT, currentContent)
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
                setTextColor(AppearanceCards.subtitleColor(this@LongNoteActivity))
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = ContextCompat.getDrawable(
                    this@LongNoteActivity,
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
        val noteId = id

        Toast.makeText(this, R.string.image_importing, Toast.LENGTH_SHORT).show()
        Thread {
            val imported = runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    repository.saveImage(noteId, extension, input)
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
            .mapNotNull { target -> repository.imageFile(id, target) }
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
                ImagePreviewDialog.show(this@LongNoteActivity, preview, file.name)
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
        if (!repository.deleteImage(fileName)) {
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
