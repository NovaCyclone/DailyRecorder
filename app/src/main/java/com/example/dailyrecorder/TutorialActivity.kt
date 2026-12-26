package com.example.dailyrecorder

import android.os.Bundle
import com.example.dailyrecorder.data.AppDocuments
import com.example.dailyrecorder.data.GuidanceStore
import com.example.dailyrecorder.databinding.ActivityTutorialBinding
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ThemeUi

/** Read-only in-app view of documents/guidance.txt, styled like a diary page. */
class TutorialActivity : BaseActivity() {

    private lateinit var binding: ActivityTutorialBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTutorialBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        setupToolbar()
        applyAppearance()
        renderTutorial()
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
    }

    private fun renderTutorial() {
        val store = GuidanceStore.from(this)
        val file = store.ensure()
        val content = file?.let(store::read).orEmpty()
        binding.tutorialContent.render(content, AppDocuments.directory(this))
    }
}
