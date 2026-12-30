package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.DiaryEntry
import com.example.dailyrecorder.data.DiaryLockState
import com.example.dailyrecorder.data.DiaryRepository
import com.example.dailyrecorder.data.NoteCategory
import com.example.dailyrecorder.data.NoteCategoryStore
import com.example.dailyrecorder.databinding.ActivityCategoryEntriesBinding
import com.example.dailyrecorder.security.SecurityModule
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.CategoryUi
import com.example.dailyrecorder.ui.DiaryAdapter
import com.example.dailyrecorder.ui.ThemeUi

/**
 * Diaries of one category ("显示对应日记").
 *
 * The toolbar has a back arrow on the left and, on the right, the calendar
 * (which highlights the category's dates) left of the category editor. There
 * is deliberately no "new diary" action: a filtered list must not create an
 * entry that the current filter would hide again.
 */
class CategoryDiariesActivity : BaseActivity() {

    companion object {
        private const val EXTRA_CATEGORY_ID = "extra_category_id"
        private const val EXTRA_CATEGORY_NAME = "extra_category_name"
        private const val EXTRA_UNCATEGORIZED = "extra_uncategorized"

        fun open(context: Context, categoryId: String, categoryName: String) {
            val intent = Intent(context, CategoryDiariesActivity::class.java).apply {
                putExtra(EXTRA_CATEGORY_ID, categoryId)
                putExtra(EXTRA_CATEGORY_NAME, categoryName)
            }
            context.startActivity(intent)
        }

        fun openUncategorized(context: Context) {
            val intent = Intent(context, CategoryDiariesActivity::class.java).apply {
                putExtra(EXTRA_UNCATEGORIZED, true)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityCategoryEntriesBinding
    private lateinit var repository: DiaryRepository
    private lateinit var categoryStore: NoteCategoryStore

    private var categoryId: String? = null
    private var categoryName: String = ""
    private var uncategorized = false
    private var category: NoteCategory? = null
    private var lastKnownHidden = false
    private var appliedCardSignature: String? = null
    private var categoryColors: Map<String, Int> = emptyMap()
    private var categorySignature: String = ""

    private val adapter = DiaryAdapter(
        onOpen = { entry -> openDiary(entry) },
        categoryResolver = { reference ->
            CategoryUi.badge(categoryStore.resolve(reference), categoryColors)
        }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = DiaryRepository.from(this)
        categoryStore = NoteCategoryStore.from(this, NoteCategoryStore.DIARY_ROOT)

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
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_edit -> {
                    editCategory()
                    true
                }

                R.id.action_calendar -> {
                    openCalendar()
                    true
                }

                else -> false
            }
        }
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
                // Hiding the category from its own editor keeps the current
                // screen accessible until the user leaves it.
                SecuritySession.markCategoryUnlocked(SecurityModule.DIARY, loaded.id)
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

    private fun openDiary(entry: DiaryEntry) {
        if (entry.security == DiaryLockState.HIDDEN) {
            SecuritySession.markDiaryUnlocked(entry.date)
        }
        DiaryActivity.open(
            context = this,
            date = entry.date,
            editMode = entry.date == DiaryDates.today()
        )
    }

    /** The category id used by the hidden-category PIN gate. */
    fun categoryKey(): String = categoryId.orEmpty()

    /** True when this category is hidden and its PIN was not entered yet. */
    fun isCategoryHiddenAndLocked(): Boolean {
        val current = category ?: return false
        return current.hidden &&
            !SecuritySession.isCategoryUnlocked(SecurityModule.DIARY, current.id)
    }

    override fun onDestroy() {
        if (isFinishing) {
            categoryId?.let { id ->
                SecuritySession.lockCategory(SecurityModule.DIARY, id)
            }
        }
        super.onDestroy()
    }

    private fun matches(entry: DiaryEntry): Boolean {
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
            R.plurals.diary_category_count,
            count,
            count
        )
    }

    private fun editCategory() {
        val current = category ?: return
        EditCategoryActivity.open(
            context = this,
            root = NoteCategoryStore.DIARY_ROOT,
            categoryId = current.id,
            count = adapter.itemCount
        )
    }

    private fun openCalendar() {
        if (uncategorized) {
            CalendarActivity.openForUncategorized(this)
        } else {
            val id = categoryId ?: return
            CalendarActivity.openForCategory(
                context = this,
                categoryId = id,
                categoryName = category?.name ?: categoryName
            )
        }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar, binding.backButton)
        binding.emptyTitle.setTextColor(AppearanceCards.contentColor(this))
        binding.emptySubtitle.setTextColor(AppearanceCards.mutedContentColor(this))
    }
}
