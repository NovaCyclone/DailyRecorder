package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.dailyrecorder.data.LongNoteEntry
import com.example.dailyrecorder.data.LongNoteLockState
import com.example.dailyrecorder.data.LongNoteRepository
import com.example.dailyrecorder.data.NoteCategory
import com.example.dailyrecorder.data.NoteCategoryStore
import com.example.dailyrecorder.databinding.ActivityCategoryEntriesBinding
import com.example.dailyrecorder.security.SecurityModule
import com.example.dailyrecorder.security.SecurityPurpose
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.CategoryUi
import com.example.dailyrecorder.ui.LongNoteAdapter
import com.example.dailyrecorder.ui.ThemeUi

/**
 * Long notes of one category. Long notes have no date, so this page only has
 * the back arrow and the category editor; there is no calendar view.
 */
class CategoryNotesActivity : BaseActivity() {

    companion object {
        private const val EXTRA_CATEGORY_ID = "extra_category_id"
        private const val EXTRA_CATEGORY_NAME = "extra_category_name"
        private const val EXTRA_UNCATEGORIZED = "extra_uncategorized"

        fun open(context: Context, categoryId: String, categoryName: String) {
            val intent = Intent(context, CategoryNotesActivity::class.java).apply {
                putExtra(EXTRA_CATEGORY_ID, categoryId)
                putExtra(EXTRA_CATEGORY_NAME, categoryName)
            }
            context.startActivity(intent)
        }

        fun openUncategorized(context: Context) {
            val intent = Intent(context, CategoryNotesActivity::class.java).apply {
                putExtra(EXTRA_UNCATEGORIZED, true)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityCategoryEntriesBinding
    private lateinit var repository: LongNoteRepository
    private lateinit var categoryStore: NoteCategoryStore

    private var categoryId: String? = null
    private var categoryName: String = ""
    private var uncategorized = false
    private var category: NoteCategory? = null
    private var lastKnownHidden = false
    private var appliedCardSignature: String? = null
    private var pendingLockedId: Int? = null
    private var categoryColors: Map<String, Int> = emptyMap()
    private var categorySignature: String = ""

    private val adapter = LongNoteAdapter(
        onOpen = { entry -> openEntry(entry) },
        categoryResolver = { reference ->
            CategoryUi.badge(categoryStore.resolve(reference), categoryColors)
        }
    )

    private val lockedPinLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val pending = pendingLockedId
        pendingLockedId = null
        if (result.resultCode == RESULT_OK && pending != null) {
            SecuritySession.markLongNoteUnlocked(pending)
            LongNoteActivity.open(this, pending, editMode = false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = LongNoteRepository.from(this)
        categoryStore = NoteCategoryStore.from(this, NoteCategoryStore.LONG_NOTE_ROOT)

        categoryId = intent.getStringExtra(EXTRA_CATEGORY_ID)?.takeIf { id -> id.isNotBlank() }
        categoryName = intent.getStringExtra(EXTRA_CATEGORY_NAME).orEmpty()
        uncategorized = intent.getBooleanExtra(EXTRA_UNCATEGORIZED, false)
        category = categoryId?.let { id -> categoryStore.find(id) }
        if (!uncategorized && category == null) {
            Toast.makeText(this, R.string.note_category_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        lastKnownHidden = category?.hidden == true

        binding = ActivityCategoryEntriesBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.backButton.setOnClickListener { finish() }
        binding.emptyTitle.setText(R.string.note_category_notes_empty_title)
        binding.emptySubtitle.setText(R.string.note_category_notes_empty_subtitle)
        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_edit) {
                editCategory()
                true
            } else {
                false
            }
        }
        binding.toolbar.menu.findItem(R.id.action_calendar)?.isVisible = false
        binding.toolbar.menu.findItem(R.id.action_edit)?.isVisible = !uncategorized

        applyAppearance()
        refreshEntries()
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || isDestroyed) return
        val id = categoryId
        if (!uncategorized && id != null) {
            val loaded = categoryStore.find(id)
            if (loaded == null) {
                Toast.makeText(this, R.string.note_category_open_failed, Toast.LENGTH_SHORT).show()
                finish()
                return
            }
            if (loaded.hidden && !lastKnownHidden) {
                SecuritySession.markCategoryUnlocked(SecurityModule.LONG_NOTE, loaded.id)
            }
            lastKnownHidden = loaded.hidden
            category = loaded
        }
        val cardSignature = AppearanceCards.signature(this)
        val cardStyleChanged = cardSignature != appliedCardSignature
        appliedCardSignature = cardSignature
        applyAppearance()
        refreshEntries()
        if (cardStyleChanged && adapter.itemCount > 0) {
            adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    /** The category id used by the hidden-category PIN gate. */
    fun categoryKey(): String = categoryId.orEmpty()

    /** True when this category is hidden and its PIN was not entered yet. */
    fun isCategoryHiddenAndLocked(): Boolean {
        val current = category ?: return false
        return current.hidden &&
            !SecuritySession.isCategoryUnlocked(SecurityModule.LONG_NOTE, current.id)
    }

    private fun openEntry(entry: LongNoteEntry) {
        if (entry.security == LongNoteLockState.HIDDEN) {
            SecuritySession.markLongNoteUnlocked(entry.id)
        } else if (entry.security == LongNoteLockState.LOCKED &&
            !SecuritySession.isLongNoteUnlocked(entry.id)
        ) {
            if (!SecurityStore.hasPin(this)) {
                Toast.makeText(this, R.string.diary_security_need_pin, Toast.LENGTH_SHORT).show()
                return
            }
            pendingLockedId = entry.id
            lockedPinLauncher.launch(
                PinActivity.createIntent(
                    context = this,
                    purpose = SecurityPurpose.LONG_NOTE,
                    date = entry.id.toString(),
                    titleRes = R.string.security_long_note_locked_title
                )
            )
            return
        }
        LongNoteActivity.open(this, entry.id, editMode = false)
    }

    override fun onDestroy() {
        if (isFinishing) {
            categoryId?.let { id ->
                SecuritySession.lockCategory(SecurityModule.LONG_NOTE, id)
            }
        }
        super.onDestroy()
    }

    private fun matches(entry: LongNoteEntry): Boolean {
        val resolved = categoryStore.resolve(entry.category)
        return if (uncategorized) {
            resolved == null
        } else {
            resolved != null && resolved.id == categoryId
        }
    }

    private fun refreshEntries() {
        val categories = categoryStore.categories()
        val colors = CategoryUi.colors(this, categories)
        val signature = CategoryUi.signature(categories)
        val labelsChanged = colors != categoryColors || signature != categorySignature
        categoryColors = colors
        categorySignature = signature
        val entries = repository.listEntries(includeHidden = category?.hidden == true)
            .filter { entry -> matches(entry) }
        adapter.submitList(entries)
        if (labelsChanged) {
            binding.recyclerView.post {
                if (adapter.itemCount > 0) {
                    adapter.notifyItemRangeChanged(0, adapter.itemCount)
                }
            }
        }
        binding.emptyState.isVisible = entries.isEmpty()
        binding.recyclerView.isVisible = entries.isNotEmpty()
        updateTitle(entries.size)
    }

    private fun updateTitle(count: Int) {
        binding.toolbar.title = if (uncategorized) {
            getString(R.string.note_category_uncategorized)
        } else {
            category?.name?.takeIf { name -> name.isNotBlank() } ?: categoryName
        }
        binding.toolbar.subtitle = resources.getQuantityString(
            R.plurals.long_note_category_count,
            count,
            count
        )
    }

    private fun editCategory() {
        val current = category ?: return
        EditCategoryActivity.open(
            context = this,
            root = NoteCategoryStore.LONG_NOTE_ROOT,
            categoryId = current.id,
            count = adapter.itemCount
        )
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar, binding.backButton)
        binding.emptyTitle.setTextColor(AppearanceCards.contentColor(this))
        binding.emptySubtitle.setTextColor(AppearanceCards.mutedContentColor(this))
    }
}
