package com.example.dailyrecorder

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SearchView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.DiaryEntry
import com.example.dailyrecorder.data.DiaryLockState
import com.example.dailyrecorder.data.DiaryRepository
import com.example.dailyrecorder.data.NoteCategoryStore
import com.example.dailyrecorder.databinding.ActivityMainBinding
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.security.SecurityWork
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.CategoryDialogs
import com.example.dailyrecorder.ui.CategoryRow
import com.example.dailyrecorder.ui.CategoryUi
import com.example.dailyrecorder.ui.DiaryAdapter
import com.example.dailyrecorder.ui.NoteCategoryAdapter
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi

/**
 * Diary list with three horizontal pages:
 *  - the category page (left of the diary page), listing this module's categories;
 *  - the normal page (ordinary and locked diaries);
 *  - the hidden page (hidden diaries only).
 *
 * The hidden page first shows an in-page PIN screen when hidden entries exist.
 * Page changes use a short horizontal flip/slide animation.
 */
class MainActivity : BaseActivity() {

    private enum class Page { CATEGORY, NORMAL, HIDDEN }

    private companion object {
        private const val STATE_PAGE = "state_page"
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: DiaryRepository
    private lateinit var categoryStore: NoteCategoryStore
    private var appliedCardSignature: String? = null

    private val pageOrder = listOf(Page.CATEGORY, Page.NORMAL, Page.HIDDEN)
    private var pageIndex = 0
    private val page: Page
        get() = pageOrder[pageIndex]
    private var pageAnimating = false
    private var searchQuery = ""
    private var swipeStartX = 0f
    private var swipeStartY = 0f
    private var swipeTracking = false
    private var suppressCardClick = false

    private var categoryEntries: List<DiaryEntry> = emptyList()
    private var normalEntries: List<DiaryEntry> = emptyList()
    private var hiddenEntries: List<DiaryEntry> = emptyList()
    private var normalBodyCache: Map<String, String>? = null
    private var hiddenBodyCache: Map<String, String>? = null
    private var normalListLoaded = false
    private var hiddenListLoaded = false
    private var categoryColors: Map<String, Int> = emptyMap()
    private var categorySignature: String = ""

    private var hiddenPinVerifying = false
    private var searchView: SearchView? = null

    private val normalAdapter = DiaryAdapter(
        onOpen = { entry -> openEntry(entry) },
        categoryResolver = { reference ->
            CategoryUi.badge(categoryStore.resolve(reference), categoryColors)
        }
    )
    private val hiddenAdapter = DiaryAdapter(
        onOpen = { entry -> openEntry(entry) },
        categoryResolver = { reference ->
            CategoryUi.badge(categoryStore.resolve(reference), categoryColors)
        }
    )
    private val categoryAdapter = NoteCategoryAdapter(R.plurals.diary_category_count) { row ->
        openCategory(row)
    }

    private val hiddenForgotLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            SecuritySession.revealDiaryHidden()
            refreshHiddenList()
            showHiddenList(animate = true)
            Toast.makeText(this, R.string.forgot_reset_done, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar, handleIme = true)

        val restoredPage = savedInstanceState?.getString(STATE_PAGE)
            ?.let { stored -> runCatching { Page.valueOf(stored) }.getOrNull() }
            ?: Page.NORMAL
        pageIndex = pageOrder.indexOf(restoredPage).coerceAtLeast(0)
        repository = DiaryRepository.from(this)
        categoryStore = NoteCategoryStore.from(this, NoteCategoryStore.DIARY_ROOT)

        setupLists()
        binding.backButton.setOnClickListener { handleBack() }
        binding.categoryPageButton.setOnClickListener {
            goToPage(pageOrder.indexOf(Page.CATEGORY), animate = true)
        }
        binding.normalPageButton.setOnClickListener {
            goToPage(pageOrder.indexOf(Page.NORMAL), animate = true)
        }
        binding.hiddenPageButton.setOnClickListener {
            goToPage(pageOrder.indexOf(Page.HIDDEN), animate = true)
        }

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

                R.id.action_new_category -> {
                    addCategory()
                    true
                }

                else -> false
            }
        }

        setupSearch()
        setupHiddenPinPage()
        setupBackHandling()
        refreshNormalList()
        prepareCurrentPage()
        showPageImmediately(page)
        binding.pager.post { showPageImmediately(page) }
        applyAppearance()
    }

    override fun onResume() {
        super.onResume()
        val cardSignature = AppearanceCards.signature(this)
        val cardStyleChanged = cardSignature != appliedCardSignature
        appliedCardSignature = cardSignature
        applyAppearance()
        val hiddenWasLoaded = hiddenListLoaded
        refreshNormalList()
        refreshCategoryList()
        if (hiddenWasLoaded && SecuritySession.isDiaryHiddenRevealed()) {
            refreshHiddenList()
        }
        prepareCurrentPage()
        showPageImmediately(page)
        if (cardStyleChanged) {
            if (normalAdapter.itemCount > 0) {
                normalAdapter.notifyItemRangeChanged(0, normalAdapter.itemCount)
            }
            if (hiddenAdapter.itemCount > 0) {
                hiddenAdapter.notifyItemRangeChanged(0, hiddenAdapter.itemCount)
            }
            if (categoryAdapter.itemCount > 0) {
                categoryAdapter.notifyItemRangeChanged(0, categoryAdapter.itemCount)
            }
        }
        applyBackground()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_PAGE, page.name)
        super.onSaveInstanceState(outState)
    }

    private fun setupLists() {
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = normalAdapter
        binding.hiddenRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.hiddenRecyclerView.adapter = hiddenAdapter
        binding.categoryRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.categoryRecyclerView.adapter = categoryAdapter
    }

    private fun openCalendar() {
        startActivity(Intent(this, CalendarActivity::class.java))
    }

    private fun openEntry(entry: DiaryEntry) {
        if (suppressCardClick) return
        // A hidden entry is only visible after the hidden page was unlocked, so
        // it is already unlocked for this session. Locked entries are gated by
        // DiaryActivity itself, which asks for the diary PIN before decrypting.
        if (entry.security == DiaryLockState.HIDDEN) {
            SecuritySession.markDiaryUnlocked(entry.date)
        }
        // Today's diary opens in edit mode, older entries open in read-only mode.
        DiaryActivity.open(
            context = this,
            date = entry.date,
            editMode = entry.date == DiaryDates.today()
        )
    }

    // ---------------------------------------------------------------------
    // Categories
    // ---------------------------------------------------------------------

    private fun openCategory(row: CategoryRow) {
        if (suppressCardClick) return
        if (row.trash) {
            TrashActivity.open(this, TrashActivity.MODULE_DIARY)
            return
        }
        val category = row.category
        if (category == null) {
            CategoryDiariesActivity.openUncategorized(this)
        } else {
            CategoryDiariesActivity.open(this, category.id, category.name)
        }
    }

    private fun addCategory() {
        CategoryDialogs.showAdd(this, categoryStore) {
            refreshCategoryList()
        }
    }

    private fun refreshCategoryList() {
        val categories = categoryStore.categories()
        val colors = CategoryUi.colors(this, categories)
        val signature = CategoryUi.signature(categories)
        val labelsChanged = colors != categoryColors || signature != categorySignature
        categoryColors = colors
        categorySignature = signature
        if (labelsChanged) {
            // A rename or a palette change does not change the entries, so the
            // category labels of the cards have to be rebound explicitly.
            binding.recyclerView.post {
                if (normalAdapter.itemCount > 0) {
                    normalAdapter.notifyItemRangeChanged(0, normalAdapter.itemCount)
                }
            }
            binding.hiddenRecyclerView.post {
                if (hiddenAdapter.itemCount > 0) {
                    hiddenAdapter.notifyItemRangeChanged(0, hiddenAdapter.itemCount)
                }
            }
        }
        val counts = HashMap<String, Int>()
        var uncategorized = 0
        categoryEntries.forEach { entry ->
            val category = categoryStore.resolve(entry.category)
            if (category == null) {
                uncategorized++
            } else {
                counts[category.id] = (counts[category.id] ?: 0) + 1
            }
        }
        val trashCount = repository.trashCount()
        val rows = buildList {
            add(
                CategoryRow(
                    category = null,
                    count = trashCount,
                    color = AppearanceColors.themeColor(this@MainActivity),
                    trash = true,
                    locked = TrashActivity.requiresPin(
                        this@MainActivity,
                        TrashActivity.MODULE_DIARY
                    )
                )
            )
            addAll(
                categories.map { category ->
                    CategoryRow(
                        category = category,
                        count = counts[category.id] ?: 0,
                        color = categoryColors[category.id] ?: CategoryUi.uncategorizedColor
                    )
                }
            )
            add(
                CategoryRow(
                    category = null,
                    count = uncategorized,
                    color = CategoryUi.uncategorizedColor
                )
            )
        }
        categoryAdapter.submitList(rows)

        // The recently-deleted row is always present, so the old completely
        // empty category page no longer exists.
        binding.categoryRecyclerView.isVisible = true
        binding.categoryEmptyState.isVisible = false
    }

    /**
     * The category page is the only page that creates categories and never
     * creates diaries, so the toolbar actions follow the current page.
     */
    private fun updateChromeForPage() {
        val isCategory = page == Page.CATEGORY
        binding.toolbar.title = getString(
            if (isCategory) R.string.diary_categories_title else R.string.diary_title
        )
        val menu = binding.toolbar.menu
        val search = menu.findItem(R.id.action_search)
        if (isCategory && search != null && search.isActionViewExpanded) {
            search.collapseActionView()
        }
        search?.let { item -> item.isVisible = !isCategory }
        menu.findItem(R.id.action_calendar)?.isVisible = !isCategory
        menu.findItem(R.id.action_mood_chart)?.isVisible = !isCategory
        menu.findItem(R.id.action_new)?.isVisible = !isCategory
        menu.findItem(R.id.action_new_category)?.isVisible = isCategory
        ThemeUi.styleMenu(this, binding.toolbar)
    }

    // ---------------------------------------------------------------------
    // Page switching / animation
    // ---------------------------------------------------------------------

    private fun goToPage(targetIndex: Int, animate: Boolean) {
        if (targetIndex !in pageOrder.indices || targetIndex == pageIndex) return
        if (pageAnimating) return
        val fromIndex = pageIndex
        val target = pageOrder[targetIndex]
        preparePage(target)
        pageIndex = targetIndex
        updatePageIndicator()
        updateChromeForPage()
        if (animate) {
            animatePageChange(fromIndex, targetIndex)
        } else {
            showPageImmediately(target)
        }
    }

    private fun movePage(step: Int) {
        val target = (pageIndex + step).coerceIn(pageOrder.indices)
        if (target != pageIndex) goToPage(target, animate = true)
    }

    private fun prepareCurrentPage() {
        preparePage(page)
    }

    private fun preparePage(target: Page) {
        when (target) {
            Page.CATEGORY -> refreshCategoryList()
            Page.NORMAL -> if (!normalListLoaded) refreshNormalList()
            Page.HIDDEN -> prepareHiddenPage()
        }
    }

    private fun viewFor(page: Page): View = when (page) {
        Page.CATEGORY -> binding.categoryPage
        Page.NORMAL -> binding.normalPage
        Page.HIDDEN -> binding.hiddenPage
    }

    private fun animatePageChange(fromIndex: Int, toIndex: Int) {
        val width = binding.pager.width
            .takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels
        val fromPage = pageOrder[fromIndex]
        val toPage = pageOrder[toIndex]
        val fromView = viewFor(fromPage)
        val toView = viewFor(toPage)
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
                if (toPage == Page.HIDDEN) focusHiddenPinIfNeeded()
            }
            .start()
    }

    private fun showPageImmediately(target: Page) {
        pageOrder.forEach { item -> viewFor(item).animate().cancel() }
        pageAnimating = false
        pageOrder.forEach { item ->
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
        updatePageIndicator()
        updateChromeForPage()
    }

    private fun handleBack() {
        when (page) {
            Page.CATEGORY, Page.HIDDEN -> goToPage(
                pageOrder.indexOf(Page.NORMAL),
                animate = true
            )

            Page.NORMAL -> finish()
        }
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val search = searchView
                if (search != null && !search.isIconified) {
                    search.setQuery("", false)
                    search.isIconified = true
                    return
                }
                if (page == Page.CATEGORY || page == Page.HIDDEN) {
                    goToPage(pageOrder.indexOf(Page.NORMAL), animate = true)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    // ---------------------------------------------------------------------
    // Hidden page PIN
    // ---------------------------------------------------------------------

    private fun setupHiddenPinPage() {
        binding.hiddenPinInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                binding.hiddenPinError.visibility = View.INVISIBLE
                if (s?.length == 4) verifyHiddenPin()
            }
        })
        binding.hiddenPinInput.setOnEditorActionListener { _, _, _ ->
            verifyHiddenPin()
            true
        }
        binding.hiddenPinConfirm.setOnClickListener { verifyHiddenPin() }
        binding.hiddenPinForgot.setOnClickListener {
            hiddenForgotLauncher.launch(Intent(this, ForgotPasswordActivity::class.java))
        }
    }

    private fun prepareHiddenPage() {
        if (SecuritySession.isDiaryHiddenRevealed()) {
            if (!hiddenListLoaded) refreshHiddenList()
            showHiddenList(animate = false)
        } else {
            hiddenEntries = emptyList()
            hiddenBodyCache = null
            applyFilter(Page.HIDDEN)
            // Even when there is no hidden entry yet, entering the hidden page
            // requires the PIN.  After unlocking it shows the empty-state text.
            showHiddenPinPage()
        }
    }

    private fun showHiddenPinPage() {
        binding.hiddenListPage.visibility = View.GONE
        binding.hiddenPinPage.visibility = View.VISIBLE
        binding.hiddenPinPage.alpha = 1f
        binding.hiddenPinPage.translationX = 0f
        binding.hiddenPinInput.setText("")
        binding.hiddenPinError.visibility = View.INVISIBLE
        val hasPin = SecurityStore.hasPin(this)
        binding.hiddenPinInput.isEnabled = hasPin
        binding.hiddenPinConfirm.isEnabled = hasPin
        binding.hiddenPinSubtitle.setText(
            if (hasPin) R.string.security_hidden_subtitle else R.string.security_pin_not_set
        )
    }

    private fun showHiddenList(animate: Boolean) {
        binding.hiddenPinInput.clearFocus()
        hideKeyboard()
        val width = binding.pager.width
            .takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels

        if (!animate) {
            binding.hiddenPinPage.animate().cancel()
            binding.hiddenPinPage.visibility = View.GONE
            binding.hiddenPinPage.alpha = 1f
            binding.hiddenPinPage.translationX = 0f
            binding.hiddenListPage.visibility = View.VISIBLE
            binding.hiddenListPage.alpha = 1f
            binding.hiddenListPage.translationX = 0f
            return
        }

        binding.hiddenListPage.visibility = View.VISIBLE
        binding.hiddenListPage.alpha = 0f
        binding.hiddenListPage.translationX = width * 0.18f
        binding.hiddenListPage.animate()
            .alpha(1f)
            .translationX(0f)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator())
            .start()
        binding.hiddenPinPage.animate()
            .alpha(0f)
            .translationX(-width * 0.18f)
            .setDuration(180L)
            .withEndAction {
                binding.hiddenPinPage.visibility = View.GONE
                binding.hiddenPinPage.alpha = 1f
                binding.hiddenPinPage.translationX = 0f
            }
            .start()
    }

    private fun verifyHiddenPin() {
        if (hiddenPinVerifying) return
        val pin = binding.hiddenPinInput.text?.toString().orEmpty()
        if (!SecurityStore.hasPin(this)) {
            showHiddenPinError(getString(R.string.security_pin_not_set))
            return
        }
        if (!SecurityStore.isValidPin(pin)) {
            showHiddenPinError(getString(R.string.security_pin_invalid))
            return
        }
        val remaining = SecurityStore.lockoutRemainingMillis(this)
        if (remaining > 0L) {
            showHiddenPinLockout(remaining)
            return
        }

        hiddenPinVerifying = true
        binding.hiddenPinConfirm.isEnabled = false
        binding.hiddenPinInput.isEnabled = false
        showHiddenPinError(getString(R.string.security_verifying))
        val appContext = applicationContext
        SecurityWork.run(task = { SecurityStore.verifyPin(appContext, pin) }) result@{ result ->
            if (isFinishing || isDestroyed) return@result
            hiddenPinVerifying = false
            binding.hiddenPinConfirm.isEnabled = true
            binding.hiddenPinInput.isEnabled = true
            if (!result.getOrDefault(false)) {
                binding.hiddenPinInput.setText("")
                val lockout = SecurityStore.lockoutRemainingMillis(appContext)
                if (lockout > 0L) {
                    showHiddenPinLockout(lockout)
                } else {
                    showHiddenPinError(getString(R.string.security_wrong_pin))
                }
                return@result
            }

            SecuritySession.revealDiaryHidden()
            refreshHiddenList()
            showHiddenList(animate = true)
            Toast.makeText(this, R.string.diary_hidden_revealed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showHiddenPinLockout(remainingMillis: Long) {
        val seconds = ((remainingMillis + 999L) / 1000L).coerceAtLeast(1L)
        showHiddenPinError(getString(R.string.security_lockout, seconds))
    }

    private fun showHiddenPinError(message: CharSequence) {
        binding.hiddenPinError.text = message
        binding.hiddenPinError.visibility = View.VISIBLE
    }

    private fun focusHiddenPinIfNeeded() {
        if (page != Page.HIDDEN ||
            binding.hiddenPinPage.visibility != View.VISIBLE ||
            !SecurityStore.hasPin(this)
        ) {
            return
        }
        binding.hiddenPinInput.requestFocus()
        binding.hiddenPinInput.postDelayed({
            if (!isFinishing && !isDestroyed && page == Page.HIDDEN) {
                val manager =
                    getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                manager?.showSoftInput(binding.hiddenPinInput, InputMethodManager.SHOW_IMPLICIT)
            }
        }, 120L)
    }

    private fun hideKeyboard() {
        val manager = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        manager?.hideSoftInputFromWindow(binding.hiddenPinInput.windowToken, 0)
    }

    // ---------------------------------------------------------------------
    // Swipe paging
    // ---------------------------------------------------------------------

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        trackPageSwipe(ev)
        return super.dispatchTouchEvent(ev)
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
                        // Generic paging: left swipe moves one page forward
                        // (normal -> hidden), right swipe moves one page back
                        // (hidden -> normal).  No gesture is bound to a
                        // concrete page, so more pages can be appended.
                        movePage(if (deltaX < 0) 1 else -1)
                    }
                }
                swipeTracking = false
            }

            MotionEvent.ACTION_CANCEL -> swipeTracking = false
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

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
        applyFilter(Page.NORMAL)
        applyFilter(Page.HIDDEN)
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
    // List data
    // ---------------------------------------------------------------------

    private fun refreshNormalList() {
        categoryEntries = repository.listEntries(includeHidden = false)
        normalEntries = categoryEntries.filter { entry ->
            categoryStore.resolve(entry.category)?.hidden != true
        }
        normalListLoaded = true
        normalBodyCache = null
        applyFilter(Page.NORMAL)
    }

    private fun refreshHiddenList() {
        if (SecuritySession.isDiaryHiddenRevealed()) {
            val hiddenByCategory = categoryEntries.filter { entry ->
                categoryStore.resolve(entry.category)?.hidden == true
            }
            // The hidden page contains both individually hidden diaries and
            // every diary of a hidden category, each as its own card.
            hiddenEntries = (repository.hiddenEntries() + hiddenByCategory)
                .distinctBy { entry -> entry.date }
                .sortedByDescending { entry -> entry.date }
            hiddenListLoaded = true
        } else {
            hiddenEntries = emptyList()
            hiddenListLoaded = false
        }
        hiddenBodyCache = null
        applyFilter(Page.HIDDEN)
    }

    private fun applyFilter(target: Page) {
        when (target) {
            Page.CATEGORY -> Unit

            Page.NORMAL -> {
                val entries = filteredNormal()
                normalAdapter.submitList(entries)
                val empty = entries.isEmpty()
                binding.recyclerView.isVisible = !empty
                binding.emptyState.isVisible = empty
                if (empty) {
                    setEmptyTexts(
                        title = binding.emptyTitle,
                        subtitle = binding.emptySubtitle,
                        emptyTitle = R.string.empty_title,
                        emptySubtitle = R.string.empty_subtitle
                    )
                }
            }

            Page.HIDDEN -> {
                val entries = filteredHidden()
                hiddenAdapter.submitList(entries)
                val empty = entries.isEmpty()
                binding.hiddenRecyclerView.isVisible = !empty
                binding.hiddenEmptyState.isVisible = empty
                if (empty) {
                    setEmptyTexts(
                        title = binding.hiddenEmptyTitle,
                        subtitle = binding.hiddenEmptySubtitle,
                        emptyTitle = R.string.diary_hidden_empty_title,
                        emptySubtitle = R.string.diary_hidden_empty_subtitle
                    )
                }
            }
        }
    }

    private fun setEmptyTexts(
        title: android.widget.TextView,
        subtitle: android.widget.TextView,
        emptyTitle: Int,
        emptySubtitle: Int
    ) {
        if (searchQuery.trim().isEmpty()) {
            title.setText(emptyTitle)
            subtitle.setText(emptySubtitle)
        } else {
            title.setText(R.string.diary_search_empty_title)
            subtitle.setText(R.string.diary_search_empty_subtitle)
        }
    }

    private fun filteredNormal(): List<DiaryEntry> {
        val query = searchQuery.trim()
        if (query.isEmpty()) return normalEntries
        normalBodyCache?.let { cache ->
            return normalEntries.filter { entry -> matches(entry, cache[entry.date].orEmpty(), query) }
        }
        val bodies = normalEntries.associate { entry ->
            entry.date to if (entry.security == DiaryLockState.LOCKED) {
                ""
            } else {
                repository.read(entry.date)
            }
        }
        normalBodyCache = bodies
        return normalEntries.filter { entry -> matches(entry, bodies[entry.date].orEmpty(), query) }
    }

    private fun filteredHidden(): List<DiaryEntry> {
        val query = searchQuery.trim()
        if (query.isEmpty()) return hiddenEntries
        hiddenBodyCache?.let { cache ->
            return hiddenEntries.filter { entry -> matches(entry, cache[entry.date].orEmpty(), query) }
        }
        val bodies = hiddenEntries.associate { entry ->
            entry.date to repository.read(entry.date)
        }
        hiddenBodyCache = bodies
        return hiddenEntries.filter { entry -> matches(entry, bodies[entry.date].orEmpty(), query) }
    }

    private fun matches(entry: DiaryEntry, body: String, query: String): Boolean =
        entry.date.contains(query, ignoreCase = true) ||
            entry.displayDate.contains(query, ignoreCase = true) ||
            entry.title.contains(query, ignoreCase = true) ||
            body.contains(query, ignoreCase = true)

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
        styleHiddenPinPage()
        styleEmptyStates()
        updatePageIndicator()
        updateChromeForPage()
    }

    private fun styleHiddenPinPage() {
        val cardColor = AppearanceCards.cardColor(this)
        val borderColor = AppearanceCards.borderColor(this)
        val content = AppearanceCards.contentColor(this)
        val secondary = AppearanceCards.mutedContentColor(this)

        binding.hiddenPinCard.setCardBackgroundColor(cardColor)
        binding.hiddenPinCard.setStrokeColor(borderColor)
        binding.hiddenPinTitle.setTextColor(content)
        binding.hiddenPinSubtitle.setTextColor(secondary)
        binding.hiddenPinError.setTextColor(secondary)
        binding.hiddenPinInput.setTextColor(content)
        binding.hiddenPinInputLayout.setHintTextColor(ColorStateList.valueOf(secondary))

        val theme = AppearanceColors.themeColor(this)
        binding.hiddenPinConfirm.backgroundTintList = ColorStateList.valueOf(theme)
        binding.hiddenPinConfirm.setTextColor(ThemePalette.contrastOn(theme))
    }

    private fun styleEmptyStates() {
        val content = AppearanceCards.contentColor(this)
        val secondary = AppearanceCards.mutedContentColor(this)
        listOf(binding.emptyTitle, binding.hiddenEmptyTitle, binding.categoryEmptyTitle)
            .forEach { title ->
                title.setTextColor(content)
            }
        listOf(
            binding.emptySubtitle,
            binding.hiddenEmptySubtitle,
            binding.categoryEmptySubtitle
        ).forEach { subtitle ->
            subtitle.setTextColor(secondary)
        }
    }

    private fun updatePageIndicator() {
        val active = AppearanceColors.themeColor(this)
        val inactive = ColorUtils.setAlphaComponent(
            AppearanceCards.mutedContentColor(this),
            0x66
        )
        val dots = listOf(
            Page.CATEGORY to binding.categoryDot,
            Page.NORMAL to binding.normalDot,
            Page.HIDDEN to binding.hiddenDot
        )
        dots.forEach { (item, dot) ->
            val selected = page == item
            dot.backgroundTintList = ColorStateList.valueOf(
                if (selected) active else inactive
            )
            dot.animate()
                .scaleX(if (selected) 1.35f else 1f)
                .scaleY(if (selected) 1.35f else 1f)
                .setDuration(180L)
                .start()
        }
    }

    private fun applyBackground() {
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }
}
