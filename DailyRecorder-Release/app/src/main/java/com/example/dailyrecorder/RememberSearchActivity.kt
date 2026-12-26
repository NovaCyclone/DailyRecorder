package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Toast
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.dailyrecorder.data.RememberData
import com.example.dailyrecorder.data.RememberEntry
import com.example.dailyrecorder.data.RememberRepository
import com.example.dailyrecorder.databinding.ActivityRememberSearchBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.MutedTextStyler
import com.example.dailyrecorder.ui.RememberDataAdapter
import com.example.dailyrecorder.ui.ThemeUi

/**
 * Search and sort page for the data rows of one remember entry. The query
 * matches stored content values, and the sort button switches between the
 * default order and descending recite count.
 */
class RememberSearchActivity : BaseActivity() {

    companion object {
        private const val EXTRA_ENTRY_ID = "extra_entry_id"
        private const val STATE_QUERY = "state_query"
        private const val STATE_SORT_RECITED = "state_sort_recited"

        fun open(context: Context, entryId: String) {
            val intent = Intent(context, RememberSearchActivity::class.java).apply {
                putExtra(EXTRA_ENTRY_ID, entryId)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityRememberSearchBinding
    private lateinit var repository: RememberRepository

    private var entryId: String = ""
    private var entry: RememberEntry? = null
    private var datas: List<RememberData> = emptyList()
    private var query: String = ""
    private var sortByRecited = false

    private val adapter = RememberDataAdapter(
        contentsProvider = { entry?.contents.orEmpty() }
    ) { data ->
        repository.incrementReciteCount(data.id)
        RememberDataDetailActivity.open(this, data.id)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRememberSearchBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar, handleIme = true)
        repository = RememberRepository.from(this)

        entryId = intent.getStringExtra(EXTRA_ENTRY_ID).orEmpty()
        entry = repository.entryById(entryId)
        if (entry == null) {
            Toast.makeText(this, R.string.remember_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        query = savedInstanceState?.getString(STATE_QUERY).orEmpty()
        sortByRecited = savedInstanceState?.getBoolean(STATE_SORT_RECITED, false) == true

        binding.backButton.setOnClickListener { finish() }
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.searchInput.setText(query)
        binding.searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty()
                applyFilter()
            }
        })
        binding.sortButton.setOnClickListener {
            sortByRecited = !sortByRecited
            updateSortButton()
            applyFilter()
        }
        updateSortButton()
        applyAppearance()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || isDestroyed) return
        val loaded = repository.entryById(entryId)
        if (loaded == null) {
            Toast.makeText(this, R.string.remember_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        entry = loaded
        applyAppearance()
        refresh()
        BackgroundUi.applyEditorBackground(
            this,
            binding.backgroundImage,
            binding.backgroundScrim
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_QUERY, query)
        outState.putBoolean(STATE_SORT_RECITED, sortByRecited)
        super.onSaveInstanceState(outState)
    }

    private fun refresh() {
        datas = repository.datasForEntry(entryId)
        applyFilter()
    }

    private fun applyFilter() {
        val text = query.trim()
        val filtered = if (text.isEmpty()) {
            datas
        } else {
            datas.filter { data ->
                data.values.any { value ->
                    value.value.contains(text, ignoreCase = true)
                }
            }
        }
        val ordered = if (sortByRecited) {
            filtered.sortedWith(
                compareByDescending<RememberData> { data -> data.reciteCount }
                    .thenByDescending { data -> data.createdAt }
            )
        } else {
            filtered
        }
        adapter.submitList(ordered)
        val isEmpty = ordered.isEmpty()
        binding.emptyState.isVisible = isEmpty
        binding.recyclerView.isVisible = !isEmpty
        if (isEmpty) {
            binding.emptyState.setText(
                if (datas.isEmpty()) R.string.remember_data_empty_title else R.string.remember_search_empty
            )
        }
    }

    private fun updateSortButton() {
        binding.sortButton.setText(
            if (sortByRecited) R.string.remember_sort_recited else R.string.remember_sort_default
        )
    }

    private fun applyAppearance() {
        ThemeUi.apply(
            this,
            binding.appBar,
            binding.toolbar,
            binding.backButton
        )
        val content = AppearanceCards.contentColor(this)
        val muted = AppearanceCards.mutedContentColor(this)
        binding.searchInput.setTextColor(content)
        MutedTextStyler.applyMutedHint(binding.searchInput, this)
        ImageViewCompat.setImageTintList(
            binding.searchIcon,
            android.content.res.ColorStateList.valueOf(muted)
        )
        binding.sortButton.setTextColor(AppearanceCards.subtitleColor(this))
        binding.emptyState.setTextColor(muted)
    }
}
