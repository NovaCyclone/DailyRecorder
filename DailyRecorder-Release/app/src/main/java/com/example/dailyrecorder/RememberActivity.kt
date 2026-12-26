package com.example.dailyrecorder

import android.os.Bundle
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.dailyrecorder.data.RememberRepository
import com.example.dailyrecorder.databinding.ActivityRememberBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.RememberEntryAdapter
import com.example.dailyrecorder.ui.ThemeUi

/** Remember list: cards of the saved entries, with 新建 on the far right. */
class RememberActivity : BaseActivity() {

    private lateinit var binding: ActivityRememberBinding
    private lateinit var repository: RememberRepository
    private var appliedCardSignature: String? = null

    private val adapter = RememberEntryAdapter { entry ->
        RememberDetailActivity.open(this, entry.id)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRememberBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        repository = RememberRepository.from(this)

        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.backButton.setOnClickListener { finish() }

        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_new) {
                RememberEditActivity.createNew(this)
                true
            } else {
                false
            }
        }
        applyAppearance()
        refreshEntries()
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
        BackgroundUi.applyEditorBackground(
            this,
            binding.backgroundImage,
            binding.backgroundScrim
        )
    }

    private fun refreshEntries() {
        val entries = repository.entries()
        adapter.submitList(entries)
        val isEmpty = entries.isEmpty()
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
