package com.example.dailyrecorder

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import androidx.appcompat.widget.SearchView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.dailyrecorder.data.LongNoteEntry
import com.example.dailyrecorder.data.LongNoteRepository
import com.example.dailyrecorder.databinding.ActivityLongNotesBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.LongNoteAdapter
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi

/**
 * Long-note list. It mirrors the diary list, but entries have no date and are
 * ordered by their last edit instead. The toolbar search filters by title and
 * body text.
 */
class LongNotesActivity : BaseActivity() {

    private lateinit var binding: ActivityLongNotesBinding
    private lateinit var repository: LongNoteRepository
    private var appliedCardSignature: String? = null

    private var allEntries: List<LongNoteEntry> = emptyList()
    private var searchBodies: Map<Int, String> = emptyMap()
    private var searchQuery = ""
    private var searchView: SearchView? = null

    private val adapter = LongNoteAdapter { entry ->
        LongNoteActivity.open(this, entry.id, editMode = false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLongNotesBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        repository = LongNoteRepository.from(this)

        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        binding.backButton.setOnClickListener { finish() }

        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_new) {
                LongNoteActivity.createNew(this)
                true
            } else {
                false
            }
        }
        setupSearch()
        applyAppearance()
    }

    override fun onResume() {
        super.onResume()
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

    // ---------------------------------------------------------------------
    // Search
    // ---------------------------------------------------------------------

    private fun setupSearch() {
        val item = binding.toolbar.menu.findItem(R.id.action_search) ?: return
        val view = SearchView(this).apply {
            queryHint = getString(R.string.long_note_search_hint)
            setIconifiedByDefault(true)
        }
        item.actionView = view
        searchView = view
        view.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                setSearchQuery(query.orEmpty())
                view.clearFocus()
                return true
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                setSearchQuery(newText.orEmpty())
                return true
            }
        })
        item.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(item: MenuItem): Boolean {
                view.post { styleSearchView() }
                return true
            }

            override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                view.setQuery("", false)
                setSearchQuery("")
                return true
            }
        })
        styleSearchView()
    }

    private fun setSearchQuery(query: String) {
        searchQuery = query
        applyFilter()
    }

    private fun styleSearchView() {
        val view = searchView ?: return
        val contrast = ThemePalette.contrastOn(AppearanceColors.themeColor(this))
        view.findViewById<EditText>(androidx.appcompat.R.id.search_src_text)?.apply {
            setTextColor(contrast)
            setHintTextColor(ColorUtils.setAlphaComponent(contrast, 0xB3))
        }
        view.findViewById<View>(androidx.appcompat.R.id.search_plate)
            ?.setBackgroundColor(Color.TRANSPARENT)
        view.findViewById<View>(androidx.appcompat.R.id.search_edit_frame)
            ?.setBackgroundColor(Color.TRANSPARENT)
        val tint = ColorStateList.valueOf(contrast)
        listOf(
            androidx.appcompat.R.id.search_close_btn,
            androidx.appcompat.R.id.search_button,
            androidx.appcompat.R.id.search_go_btn,
            androidx.appcompat.R.id.search_voice_btn
        ).forEach { id ->
            view.findViewById<ImageView>(id)?.let { icon ->
                ImageViewCompat.setImageTintList(icon, tint)
            }
        }
    }

    // ---------------------------------------------------------------------
    // List
    // ---------------------------------------------------------------------

    private fun refreshEntries() {
        allEntries = repository.listEntries()
        searchBodies = allEntries.associate { entry ->
            entry.id to repository.read(entry.id)
        }
        applyFilter()
    }

    private fun applyFilter() {
        val query = searchQuery.trim()
        val entries = if (query.isEmpty()) {
            allEntries
        } else {
            allEntries.filter { entry ->
                entry.title.contains(query, ignoreCase = true) ||
                    searchBodies[entry.id].orEmpty().contains(query, ignoreCase = true)
            }
        }
        adapter.submitList(entries)

        val isEmpty = entries.isEmpty()
        binding.emptyState.isVisible = isEmpty
        binding.recyclerView.isVisible = !isEmpty
        if (isEmpty) {
            if (query.isNotEmpty()) {
                binding.emptyTitle.setText(R.string.long_notes_search_empty_title)
                binding.emptySubtitle.setText(R.string.long_notes_search_empty_subtitle)
            } else {
                binding.emptyTitle.setText(R.string.long_notes_empty_title)
                binding.emptySubtitle.setText(R.string.long_notes_empty_subtitle)
            }
        }
    }

    private fun applyAppearance() {
        ThemeUi.apply(
            this,
            binding.appBar,
            binding.toolbar,
            binding.backButton
        )
        styleSearchView()
    }
}
