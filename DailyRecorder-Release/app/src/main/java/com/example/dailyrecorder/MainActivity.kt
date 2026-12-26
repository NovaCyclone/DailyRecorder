package com.example.dailyrecorder

import android.content.Intent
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
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.DiaryEntry
import com.example.dailyrecorder.data.DiaryRepository
import com.example.dailyrecorder.databinding.ActivityMainBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.DiaryAdapter
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi

/**
 * Diary list. The toolbar search filters by date, title and body, the same way
 * the long-note list does.
 */
class MainActivity : BaseActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: DiaryRepository
    private var appliedCardSignature: String? = null

    private var allEntries: List<DiaryEntry> = emptyList()
    private var searchQuery = ""

    /** Diary bodies, read once per list refresh and only while searching. */
    private var bodyCache: Map<String, String>? = null
    private var searchView: SearchView? = null

    private val adapter = DiaryAdapter { entry ->
        // Today's diary opens in edit mode, older entries open in read-only mode.
        DiaryActivity.open(
            context = this,
            date = entry.date,
            editMode = entry.date == DiaryDates.today()
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        repository = DiaryRepository.from(this)

        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        binding.backButton.setOnClickListener { finish() }

        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_new -> {
                    DiaryActivity.createNew(this, DiaryDates.today())
                    true
                }

                R.id.action_calendar -> {
                    openCalendar()
                    true
                }

                R.id.action_mood_chart -> {
                    startActivity(Intent(this, MoodChartActivity::class.java))
                    true
                }

                else -> false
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
        applyBackground()
    }

    private fun openCalendar() {
        startActivity(Intent(this, CalendarActivity::class.java))
    }

    // ---------------------------------------------------------------------
    // Search
    // ---------------------------------------------------------------------

    private fun setupSearch() {
        val item = binding.toolbar.menu.findItem(R.id.action_search) ?: return
        val view = SearchView(this).apply {
            queryHint = getString(R.string.diary_search_hint)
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
        bodyCache = null
        applyFilter()
    }

    /** Diary bodies for the current list; reading is deferred until a search runs. */
    private fun searchBodies(): Map<String, String> {
        bodyCache?.let { cached -> return cached }
        val bodies = allEntries.associate { entry -> entry.date to repository.read(entry.date) }
        bodyCache = bodies
        return bodies
    }

    private fun applyFilter() {
        val query = searchQuery.trim()
        val entries = if (query.isEmpty()) {
            allEntries
        } else {
            val bodies = searchBodies()
            allEntries.filter { entry ->
                entry.date.contains(query, ignoreCase = true) ||
                    entry.displayDate.contains(query, ignoreCase = true) ||
                    entry.title.contains(query, ignoreCase = true) ||
                    bodies[entry.date].orEmpty().contains(query, ignoreCase = true)
            }
        }
        adapter.submitList(entries)

        val isEmpty = entries.isEmpty()
        binding.emptyState.isVisible = isEmpty
        binding.recyclerView.isVisible = !isEmpty
        if (isEmpty) {
            if (query.isEmpty()) {
                binding.emptyTitle.setText(R.string.empty_title)
                binding.emptySubtitle.setText(R.string.empty_subtitle)
            } else {
                binding.emptyTitle.setText(R.string.diary_search_empty_title)
                binding.emptySubtitle.setText(R.string.diary_search_empty_subtitle)
            }
        }
    }

    // ---------------------------------------------------------------------
    // Appearance
    // ---------------------------------------------------------------------

    private fun applyAppearance() {
        ThemeUi.apply(
            this,
            binding.appBar,
            binding.toolbar,
            binding.backButton
        )
        styleSearchView()
    }

    private fun applyBackground() {
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }
}
