package com.example.dailyrecorder

import android.os.Bundle
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.dailyrecorder.data.ImportantEventRepository
import com.example.dailyrecorder.databinding.ActivityImportantEventsBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ImportantEventAdapter
import com.example.dailyrecorder.ui.ThemeUi

/**
 * Important-event list. The toolbar's right-most action creates a new event;
 * tapping a card opens the editor, which also offers 保存 / 删除.
 */
class ImportantEventsActivity : BaseActivity() {

    private lateinit var binding: ActivityImportantEventsBinding
    private lateinit var repository: ImportantEventRepository
    private var appliedCardSignature: String? = null

    private val adapter = ImportantEventAdapter { event ->
        ImportantEventSearchActivity.open(this, event.id)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityImportantEventsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        repository = ImportantEventRepository.from(this)

        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.backButton.setOnClickListener { finish() }

        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_new) {
                ImportantEventEditActivity.createNew(this)
                true
            } else {
                false
            }
        }
        applyAppearance()
    }

    override fun onResume() {
        super.onResume()
        val cardSignature = AppearanceCards.signature(this)
        val cardStyleChanged = cardSignature != appliedCardSignature
        appliedCardSignature = cardSignature
        applyAppearance()
        refreshEvents()
        if (cardStyleChanged && adapter.itemCount > 0) {
            adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    private fun refreshEvents() {
        val events = repository.events()
        adapter.submitList(events)
        val isEmpty = events.isEmpty()
        binding.emptyState.isVisible = isEmpty
        binding.recyclerView.isVisible = !isEmpty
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
