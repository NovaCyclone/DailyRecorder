package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.data.RememberData
import com.example.dailyrecorder.data.RememberEntry
import com.example.dailyrecorder.data.RememberRepository
import com.example.dailyrecorder.databinding.ActivityRememberDetailBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.RememberDataAdapter
import com.example.dailyrecorder.ui.ThemeUi

/**
 * Detail of one remember entry with three separate pages: marked (left,
 * reached by swiping right), main (middle) and remembered (right, reached by
 * swiping left). Each page owns its own list, so switching pages never runs a
 * list add/remove animation.
 */
class RememberDetailActivity : BaseActivity() {

    private enum class Page { STARRED, MAIN, REMEMBERED }

    companion object {
        private const val EXTRA_ENTRY_ID = "extra_entry_id"

        fun open(context: Context, entryId: String) {
            val intent = Intent(context, RememberDetailActivity::class.java).apply {
                putExtra(EXTRA_ENTRY_ID, entryId)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityRememberDetailBinding
    private lateinit var repository: RememberRepository

    private var entryId: String? = null
    private var entry: RememberEntry? = null
    private var appliedCardSignature: String? = null

    private val pages = listOf(Page.STARRED, Page.MAIN, Page.REMEMBERED)
    private var pageIndex = 1
    private val page: Page
        get() = pages[pageIndex]
    private var pageAnimating = false
    private var swipeStartX = 0f
    private var swipeStartY = 0f
    private var swipeTracking = false
    private var suppressCardClick = false

    private val starredAdapter = RememberDataAdapter(
        contentsProvider = { entry?.contents.orEmpty() }
    ) { data -> openData(data) }
    private val mainAdapter = RememberDataAdapter(
        contentsProvider = { entry?.contents.orEmpty() }
    ) { data -> openData(data) }
    private val rememberedAdapter = RememberDataAdapter(
        contentsProvider = { entry?.contents.orEmpty() }
    ) { data -> openData(data) }

    private fun openData(data: RememberData) {
        if (suppressCardClick) return
        repository.incrementReciteCount(data.id)
        RememberDataDetailActivity.open(this, data.id)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRememberDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        repository = RememberRepository.from(this)

        entryId = intent.getStringExtra(EXTRA_ENTRY_ID)?.takeIf { id -> id.isNotBlank() }
        val id = entryId
        entry = id?.let { value -> repository.entryById(value) }
        if (id == null || entry == null) {
            Toast.makeText(this, R.string.remember_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setupList(binding.starredRecyclerView, starredAdapter)
        setupList(binding.mainRecyclerView, mainAdapter)
        setupList(binding.rememberedRecyclerView, rememberedAdapter)
        binding.backButton.setOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_new -> {
                    RememberDataEditActivity.createNew(this, id)
                    true
                }

                R.id.action_edit -> {
                    RememberEditActivity.open(this, id)
                    true
                }

                R.id.action_recite -> {
                    val scope = when (page) {
                        Page.STARRED -> RememberReciteActivity.Scope.STARRED
                        Page.MAIN -> RememberReciteActivity.Scope.ALL
                        Page.REMEMBERED -> RememberReciteActivity.Scope.REMEMBERED
                    }
                    RememberReciteActivity.open(this, id, scope)
                    true
                }

                R.id.action_search -> {
                    RememberSearchActivity.open(this, id)
                    true
                }

                else -> false
            }
        }

        applyAppearance()
        refreshData()
        showPageImmediately(page)
    }

    private fun setupList(recyclerView: RecyclerView, adapter: RememberDataAdapter) {
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter
        // Each page keeps its own list; do not animate rows appearing or
        // disappearing when a page or the data changes.
        recyclerView.itemAnimator = null
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || isDestroyed) return
        val id = entryId ?: return
        val loaded = repository.entryById(id)
        if (loaded == null) {
            Toast.makeText(this, R.string.remember_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        entry = loaded

        val cardSignature = AppearanceCards.signature(this)
        val cardStyleChanged = cardSignature != appliedCardSignature
        appliedCardSignature = cardSignature
        applyAppearance()
        refreshData()
        showPageImmediately(page)
        if (cardStyleChanged) {
            listOf(starredAdapter, mainAdapter, rememberedAdapter).forEach { adapter ->
                if (adapter.itemCount > 0) {
                    adapter.notifyItemRangeChanged(0, adapter.itemCount)
                }
            }
        }
        BackgroundUi.applyEditorBackground(
            this,
            binding.backgroundImage,
            binding.backgroundScrim
        )
    }

    private fun refreshData() {
        val id = entryId ?: return
        val all = repository.datasForEntry(id)
        submitPage(
            starredAdapter,
            binding.starredRecyclerView,
            binding.starredEmptyState,
            all.filter { data -> data.starred }
        )
        submitPage(
            mainAdapter,
            binding.mainRecyclerView,
            binding.mainEmptyState,
            all.filter { data -> !data.remembered }
        )
        submitPage(
            rememberedAdapter,
            binding.rememberedRecyclerView,
            binding.rememberedEmptyState,
            all.filter { data -> data.remembered }
        )
    }

    private fun submitPage(
        adapter: RememberDataAdapter,
        recyclerView: RecyclerView,
        emptyState: View,
        datas: List<RememberData>
    ) {
        adapter.submitList(datas)
        val isEmpty = datas.isEmpty()
        emptyState.isVisible = isEmpty
        recyclerView.isVisible = !isEmpty
    }

    private fun movePage(step: Int) {
        if (pageAnimating) return
        val target = (pageIndex + step).coerceIn(pages.indices)
        if (target == pageIndex) return
        val fromIndex = pageIndex
        pageIndex = target
        updateTitle()
        animatePageChange(fromIndex, target)
    }

    private fun animatePageChange(fromIndex: Int, toIndex: Int) {
        val width = binding.pager.width
            .takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels
        val fromView = viewFor(pages[fromIndex])
        val toView = viewFor(pages[toIndex])
        val forward = toIndex > fromIndex

        pageAnimating = true
        fromView.visibility = View.VISIBLE
        toView.visibility = View.VISIBLE
        fromView.translationX = 0f
        toView.translationX = if (forward) width.toFloat() else -width.toFloat()

        fromView.animate()
            .withLayer()
            .translationX(if (forward) -width.toFloat() else width.toFloat())
            .setDuration(260L)
            .setInterpolator(DecelerateInterpolator())
            .start()
        toView.animate()
            .withLayer()
            .translationX(0f)
            .setDuration(260L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                pageAnimating = false
                fromView.visibility = View.INVISIBLE
                fromView.translationX = 0f
                toView.translationX = 0f
            }
            .start()
    }

    private fun showPageImmediately(target: Page) {
        pages.forEach { item -> viewFor(item).animate().cancel() }
        pageAnimating = false
        pages.forEach { item ->
            val view = viewFor(item)
            if (item == target) {
                view.visibility = View.VISIBLE
                view.translationX = 0f
                view.alpha = 1f
            } else {
                view.visibility = View.INVISIBLE
                view.translationX = 0f
                view.alpha = 1f
            }
        }
        updateTitle()
    }

    private fun viewFor(item: Page): View = when (item) {
        Page.STARRED -> binding.starredPage
        Page.MAIN -> binding.mainPage
        Page.REMEMBERED -> binding.rememberedPage
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        trackPageSwipe(event)
        return super.dispatchTouchEvent(event)
    }

    private fun trackPageSwipe(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeStartX = event.x
                swipeStartY = event.y
                swipeTracking = true
                suppressCardClick = false
            }

            MotionEvent.ACTION_UP -> {
                if (swipeTracking) {
                    val deltaX = event.x - swipeStartX
                    val deltaY = event.y - swipeStartY
                    if (kotlin.math.abs(deltaX) > kotlin.math.abs(deltaY) &&
                        kotlin.math.abs(deltaX) > dp(80)
                    ) {
                        // The card under this horizontal swipe must not open.
                        suppressCardClick = true
                        movePage(if (deltaX < 0) 1 else -1)
                    }
                }
                swipeTracking = false
            }

            MotionEvent.ACTION_CANCEL -> swipeTracking = false
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun updateTitle() {
        binding.toolbar.title = entry?.name?.takeIf { name -> name.isNotBlank() }
            ?: getString(R.string.remember_untitled)
        binding.toolbar.subtitle = getString(
            when (page) {
                Page.MAIN -> R.string.remember_page_main
                Page.REMEMBERED -> R.string.remember_page_remembered
                Page.STARRED -> R.string.remember_page_starred
            }
        )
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
