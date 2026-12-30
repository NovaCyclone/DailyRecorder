package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.DiaryRepository
import com.example.dailyrecorder.data.ImportantEvent
import com.example.dailyrecorder.data.ImportantEventOccurrences
import com.example.dailyrecorder.data.ImportantEventRepository
import com.example.dailyrecorder.data.NoteCategoryStore
import com.example.dailyrecorder.databinding.ActivityImportantEventSearchBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.DiaryAdapter
import com.example.dailyrecorder.ui.ThemeUi

/**
 * "事件检索" page for one important-event class.
 *
 * It lists the diaries containing an occurrence of the class, newest first.
 * The right-most toolbar action edits the class; the one beside it opens the
 * calendar with the class's dates highlighted.
 */
class ImportantEventSearchActivity : BaseActivity() {

    companion object {
        private const val EXTRA_EVENT_ID = "extra_event_id"

        fun open(context: Context, eventId: String) {
            val intent = Intent(context, ImportantEventSearchActivity::class.java).apply {
                putExtra(EXTRA_EVENT_ID, eventId)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityImportantEventSearchBinding
    private lateinit var diaryRepository: DiaryRepository
    private lateinit var importantEventRepository: ImportantEventRepository
    private lateinit var categoryStore: NoteCategoryStore

    private var eventId: String? = null
    private var event: ImportantEvent? = null
    private var appliedCardSignature: String? = null

    private val adapter = DiaryAdapter { entry ->
        DiaryActivity.open(
            context = this,
            date = entry.date,
            editMode = entry.date == DiaryDates.today()
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityImportantEventSearchBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        diaryRepository = DiaryRepository.from(this)
        importantEventRepository = ImportantEventRepository.from(this)
        categoryStore = NoteCategoryStore.from(this, NoteCategoryStore.DIARY_ROOT)

        eventId = intent.getStringExtra(EXTRA_EVENT_ID)?.takeIf { id -> id.isNotBlank() }
        val id = eventId
        event = id?.let { value -> importantEventRepository.eventById(value) }
        if (id == null || event == null) {
            eventId = null
            Toast.makeText(this, R.string.important_event_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.backButton.setOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_edit -> {
                    ImportantEventEditActivity.open(this, id)
                    true
                }

                R.id.action_calendar -> {
                    CalendarActivity.openForEvent(this, id)
                    true
                }

                else -> false
            }
        }

        applyAppearance()
        updateTitle()
        refreshEntries()
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || isDestroyed) return
        val id = eventId ?: return
        val loaded = importantEventRepository.eventById(id)
        if (loaded == null) {
            // The class was deleted from the editor while this page was open.
            Toast.makeText(this, R.string.important_event_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        event = loaded

        val cardSignature = AppearanceCards.signature(this)
        val cardStyleChanged = cardSignature != appliedCardSignature
        appliedCardSignature = cardSignature

        applyAppearance()
        updateTitle()
        refreshEntries()
        if (cardStyleChanged && adapter.itemCount > 0) {
            adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    private fun refreshEntries() {
        val id = eventId ?: return
        val hiddenCategories = categoryStore.categories()
            .filter { category -> category.hidden }
            .mapTo(mutableSetOf()) { category -> category.id }
        val entries = ImportantEventOccurrences.diaryEntries(
            eventId = id,
            diaryRepository = diaryRepository,
            importantEventRepository = importantEventRepository,
            hiddenCategoryIds = hiddenCategories
        )
        adapter.submitList(entries)
        val isEmpty = entries.isEmpty()
        binding.emptyState.isVisible = isEmpty
        binding.recyclerView.isVisible = !isEmpty
    }

    private fun updateTitle() {
        binding.toolbar.title = event?.name?.takeIf { name -> name.isNotBlank() }
            ?: getString(R.string.important_event_untitled)
        binding.toolbar.subtitle = getString(R.string.important_event_search_title)
    }

    private fun applyAppearance() {
        ThemeUi.apply(
            this,
            binding.appBar,
            binding.toolbar,
            binding.backButton
        )
    }
}
