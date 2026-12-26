package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.dailyrecorder.data.CheckInRepository
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.RouteVisibilityStore
import com.example.dailyrecorder.databinding.ActivityRouteDetailBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.FootprintItem
import com.example.dailyrecorder.ui.FootprintListAdapter
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Shows the check-ins that make up one saved route. */
class RouteDetailActivity : BaseActivity() {

    companion object {
        private const val EXTRA_DATE = "extra_date"

        fun open(context: Context, date: String) {
            val intent = Intent(context, RouteDetailActivity::class.java).apply {
                putExtra(EXTRA_DATE, date)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityRouteDetailBinding
    private lateinit var repository: CheckInRepository
    private lateinit var adapter: FootprintListAdapter
    private var date = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRouteDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        date = intent.getStringExtra(EXTRA_DATE)
            ?.takeIf(DiaryDates::isValid)
            .orEmpty()
        if (date.isEmpty()) {
            finish()
            return
        }

        repository = CheckInRepository.from(this)
        adapter = FootprintListAdapter(
            onOpenRoute = { },
            onOpenCheckIn = { entry ->
                CheckInActivity.open(this, entry.id, editMode = true)
            }
        )
        binding.checkInList.layoutManager = LinearLayoutManager(this)
        binding.checkInList.adapter = adapter

        setupToolbar()
        applyAppearance()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
        loadEntries()
    }

    override fun onResume() {
        super.onResume()
        if (!::adapter.isInitialized) return
        applyAppearance()
        updateVisibilityAction()
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
        loadEntries()
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.title = getString(R.string.route_title)
        binding.toolbar.subtitle = DiaryDates.displayWithWeekday(date)
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_route_visibility -> {
                    toggleRouteVisibility()
                    true
                }

                R.id.action_delete_route -> {
                    confirmDeleteRoute()
                    true
                }

                else -> false
            }
        }
        updateVisibilityAction()
    }

    /** Shows an open eye while the route is hidden and a closed eye while visible. */
    private fun updateVisibilityAction() {
        val item = binding.toolbar.menu.findItem(R.id.action_route_visibility) ?: return
        val visible = RouteVisibilityStore.isVisible(this, date)
        item.setIcon(if (visible) R.drawable.ic_eye_off else R.drawable.ic_eye)
        item.title = getString(
            if (visible) R.string.route_visibility_hide else R.string.route_visibility_show
        )
        // The new icon must follow the toolbar contrast color too.
        ThemeUi.styleMenu(this, binding.toolbar)
    }

    private fun toggleRouteVisibility() {
        val visible = RouteVisibilityStore.isVisible(this, date)
        RouteVisibilityStore.setVisible(this, date, !visible)
        updateVisibilityAction()
    }

    private fun confirmDeleteRoute() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.route_delete_title)
            .setMessage(R.string.route_delete_message)
            .setPositiveButton(R.string.route_delete_confirm) { _, _ ->
                deleteRoute()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun deleteRoute() {
        if (repository.deleteRoute(date)) {
            // A route rebuilt for the same day must not inherit the hidden state.
            RouteVisibilityStore.setVisible(this, date, true)
            finish()
        } else {
            Toast.makeText(this, R.string.route_delete_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        binding.emptyTitle.setTextColor(AppearanceCards.contentColor(this))
        binding.emptySubtitle.setTextColor(AppearanceCards.mutedContentColor(this))
        binding.emptyIcon.imageTintList = ColorStateList.valueOf(
            AppearanceCards.subtitleColor(this)
        )
    }

    private fun loadEntries() {
        val items = repository.readRouteEntries(date)
            .map { entry -> FootprintItem.CheckIn(entry) }
        adapter.submitList(items)
        binding.checkInList.isVisible = items.isNotEmpty()
        binding.emptyState.isVisible = items.isEmpty()
    }
}
