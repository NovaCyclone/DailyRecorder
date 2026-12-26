package com.example.dailyrecorder

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.dailyrecorder.data.CheckInEntry
import com.example.dailyrecorder.data.CheckInLocation
import com.example.dailyrecorder.data.CheckInRepository
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.LastViewStore
import com.example.dailyrecorder.data.RouteVisibilityStore
import com.example.dailyrecorder.databinding.ActivityMapBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.CheckInRouteSummary
import com.example.dailyrecorder.ui.FootprintItem
import com.example.dailyrecorder.ui.FootprintListAdapter
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Full-screen MapLibre map with the current location and saved check-ins.
 *
 * The default camera is centered on the current location and always keeps the
 * same scale (one screen centimetre ≈ 500 m); the spread of saved check-ins
 * never changes the default zoom.
 *
 * Check-in labels are rendered as MapLibre symbol layers. Labels are recomputed
 * on every camera idle event; when two dots overlap by more than 90% (or their
 * screen centers are closer than 2 px) they collapse into one dot that shows
 * the number of merged check-ins.
 */
class MapActivity : BaseActivity() {

    companion object {
        const val PRIMARY_STYLE = "https://tiles.openfreemap.org/styles/liberty"
        const val FALLBACK_STYLE = "https://demotiles.maplibre.org/style.json"

        const val LOCATION_SOURCE_ID = "current-location-source"
        const val LOCATION_LAYER_ID = "current-location-layer"

        private const val CHECK_IN_MARKER_SOURCE_PREFIX = "check-in-marker-source-"
        private const val CHECK_IN_MARKER_LAYER_PREFIX = "check-in-marker-layer-"
        private const val CHECK_IN_MARKER_COUNT_PREFIX = "check-in-marker-count-"
        private const val CHECK_IN_COUNT_IMAGE_PREFIX = "check-in-count-image-"

        const val CHECK_IN_ROUTE_SOURCE_ID = "check-in-route-source"
        const val CHECK_IN_ROUTE_CASING_LAYER_ID = "check-in-route-casing-layer"
        const val CHECK_IN_ROUTE_LAYER_ID = "check-in-route-layer"

        const val EXTRA_ROUTE_DATE = "extra_route_date"

        private const val STATE_SELECTED_CHECK_IN = "state_selected_check_in"
        private const val STATE_ROUTE_MODE = "state_route_mode"
        private const val STATE_DRAFT_ROUTE_DATE = "state_draft_route_date"
        private const val STATE_DRAFT_ROUTE_IDS = "state_draft_route_ids"
        private const val STATE_VIEW_MODE = "state_view_mode"

        fun openRoute(context: Context, date: String) {
            val intent = Intent(context, MapActivity::class.java).apply {
                putExtra(EXTRA_ROUTE_DATE, date)
            }
            context.startActivity(intent)
        }

        /** 10px diameter, expressed in the density-independent style unit. */
        const val CHECK_IN_DOT_RADIUS = 5f

        /** Two check-ins whose screen centers are closer than this collapse. */
        const val CHECK_IN_MERGE_DISTANCE_PX = 5f

        // Roughly the center of China, shown while the location is being resolved.
        const val DEFAULT_LATITUDE = 35.86
        const val DEFAULT_LONGITUDE = 104.20
        const val DEFAULT_ZOOM = 3.5

        const val METERS_PER_CENTIMETER = 500.0
        const val EQUATOR_METERS_PER_PIXEL_AT_ZOOM_ZERO = 78271.51696
        const val MIN_ZOOM = 3.0
        const val MAX_ZOOM = 19.0
        const val CAMERA_ANIMATION_MS = 900
        const val LOCATION_TIMEOUT_MS = 12_000L

        /**
         * GeoJSON sources added at runtime are not usable on the render thread
         * immediately. Re-applying their features after this short delay makes
         * sure the first frame already contains the saved check-ins.
         */
        const val SOURCE_REGISTRATION_DELAY_MS = 600L
        const val LOCATION_FRESH_MS = 5 * 60 * 1000L
    }

    private enum class ViewMode { MAP, LIST }

    private data class MarkerGroupSpec(
        val latitude: Double,
        val longitude: Double,
        val entries: List<CheckInEntry>
    )

    private data class MarkerGroup(
        val latitude: Double,
        val longitude: Double,
        val entries: List<CheckInEntry>,
        val sourceId: String,
        val circleLayerId: String,
        val countLayerId: String?
    )

    private lateinit var binding: ActivityMapBinding
    private lateinit var checkInRepository: CheckInRepository
    private lateinit var footprintListAdapter: FootprintListAdapter

    private var styleUrl = PRIMARY_STYLE
    private var usingFallback = false
    private var styleLoaded = false
    private var centerOnFirstLoad = true
    private var cameraRestored = false
    private var mapListenersAttached = false
    private var checkInLayersReady = false

    private var mapRef: MapLibreMap? = null
    private var pendingLocation: LatLng? = null
    private var currentLocation: LatLng? = null
    private var currentLocationAtMs = 0L
    private var pendingCheckIn = false
    private var locationRequested = false
    private var locating = false
    private var focusLocationOnResult = false
    private var hasFocusedLocation = false
    private var locationRequestId = 0
    private var locationCancellation: CancellationSignal? = null
    private val handler = Handler(Looper.getMainLooper())
    private var locationTimeout: Runnable? = null
    private val markerSourceRefresh = Runnable { refreshMarkerSources() }
    private val markerGroups = mutableListOf<MarkerGroup>()
    private val markerHitLayers = mutableMapOf<String, MarkerGroup>()
    private val markerCountImageIds = mutableSetOf<String>()
    private var markerSignature = ""

    private var checkIns: List<CheckInEntry> = emptyList()
    private var checkInsById: Map<String, CheckInEntry> = emptyMap()
    private var savedRoutes: Map<String, List<String>> = emptyMap()
    private var appliedCardSignature: String? = null

    private var selectedCheckInId: String? = null
    private var viewMode = ViewMode.MAP
    private var routeMode = false
    private var draftRouteDate: String? = null
    private val draftRouteIds = mutableListOf<String>()
    private var requestedRouteDate: String? = null
    private var requestedRouteApplied = false

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) {
            requestCurrentLocation()
        } else {
            if (pendingCheckIn) {
                failPendingCheckIn(R.string.map_location_permission_denied)
            } else {
                toast(R.string.map_location_permission_denied)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // MapLibre has to be initialized before the MapView is inflated.
        MapLibre.getInstance(this)

        binding = ActivityMapBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        checkInRepository = CheckInRepository.from(this)
        footprintListAdapter = FootprintListAdapter(
            onOpenRoute = { route -> RouteDetailActivity.open(this, route.date) },
            onOpenCheckIn = { entry -> CheckInActivity.open(this, entry.id, editMode = true) }
        )
        binding.checkInList.layoutManager = LinearLayoutManager(this)
        binding.checkInList.adapter = footprintListAdapter

        setupToolbar()
        applyAppearance()
        restoreSelectionState(savedInstanceState)

        binding.mapView.onCreate(savedInstanceState)
        binding.mapView.addOnDidFailLoadingMapListener { _ -> onMapLoadFailed() }
        binding.retryButton.setOnClickListener { retry() }
        binding.locateButton.setOnClickListener { startLocation() }
        applyMode()

        // MapView restores its own camera position after a configuration change.
        cameraRestored = savedInstanceState != null
        centerOnFirstLoad = savedInstanceState == null
        requestedRouteDate = intent.getStringExtra(EXTRA_ROUTE_DATE)
            ?.takeIf(DiaryDates::isValid)
        if (requestedRouteDate != null) {
            // Opening a route should not immediately fly to the current location.
            locationRequested = true
        }
        loadMap()
    }

    override fun onStart() {
        super.onStart()
        binding.mapView.onStart()
    }

    override fun onResume() {
        super.onResume()
        binding.mapView.onResume()
        applyAppearance()
        applyBackground()
        val cardSignature = AppearanceCards.signature(this)
        val cardStyleChanged = cardSignature != appliedCardSignature
        appliedCardSignature = cardSignature
        refreshCheckIns()
        if (cardStyleChanged && footprintListAdapter.itemCount > 0) {
            footprintListAdapter.notifyItemRangeChanged(0, footprintListAdapter.itemCount)
        }
        if (styleLoaded) {
            rebuildCheckInLayers()
        }
        applyMode()
    }

    override fun onPause() {
        LastViewStore.saveMapView(this, viewMode.name)
        binding.mapView.onPause()
        super.onPause()
    }

    override fun onStop() {
        binding.mapView.onStop()
        super.onStop()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        binding.mapView.onLowMemory()
    }

    override fun onDestroy() {
        cancelLocationRequest()
        mapRef = null
        binding.mapView.onDestroy()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_SELECTED_CHECK_IN, selectedCheckInId)
        outState.putBoolean(STATE_ROUTE_MODE, routeMode)
        outState.putString(STATE_DRAFT_ROUTE_DATE, draftRouteDate)
        outState.putStringArrayList(STATE_DRAFT_ROUTE_IDS, ArrayList(draftRouteIds))
        outState.putString(STATE_VIEW_MODE, viewMode.name)
        super.onSaveInstanceState(outState)
        binding.mapView.onSaveInstanceState(outState)
    }

    private fun restoreSelectionState(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) {
            viewMode = LastViewStore.mapView(this)
                ?.let { stored -> runCatching { ViewMode.valueOf(stored) }.getOrNull() }
                ?: ViewMode.MAP
            updateViewAction()
            return
        }
        selectedCheckInId = savedInstanceState.getString(STATE_SELECTED_CHECK_IN)
        routeMode = savedInstanceState.getBoolean(STATE_ROUTE_MODE, false)
        draftRouteDate = savedInstanceState.getString(STATE_DRAFT_ROUTE_DATE)
        draftRouteIds.clear()
        savedInstanceState.getStringArrayList(STATE_DRAFT_ROUTE_IDS)
            ?.let { ids -> draftRouteIds.addAll(ids) }
        viewMode = savedInstanceState.getString(STATE_VIEW_MODE)
            ?.let { stored -> runCatching { ViewMode.valueOf(stored) }.getOrNull() }
            ?: LastViewStore.mapView(this)
                ?.let { stored -> runCatching { ViewMode.valueOf(stored) }.getOrNull() }
            ?: ViewMode.MAP
        updateRouteModeAction()
        updateViewAction()
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_view -> {
                    selectViewMode(
                        if (viewMode == ViewMode.MAP) ViewMode.LIST else ViewMode.MAP
                    )
                    true
                }

                R.id.action_check_in -> {
                    startCheckIn()
                    true
                }

                R.id.action_route -> {
                    if (viewMode != ViewMode.MAP) {
                        selectViewMode(ViewMode.MAP)
                    }
                    toggleRouteMode()
                    true
                }

                else -> false
            }
        }
        updateRouteModeAction()
        updateViewAction()
    }

    private fun updateRouteModeAction() {
        val item = binding.toolbar.menu.findItem(R.id.action_route) ?: return
        item.isVisible = viewMode == ViewMode.MAP
        item.setTitle(
            if (routeMode) R.string.route_mode_end else R.string.route_title
        )
        item.icon = ContextCompat.getDrawable(this, R.drawable.ic_hiking)
        ThemeUi.styleMenu(this, binding.toolbar)
    }

    /** The toolbar view button shows the view it will switch to. */
    private fun updateViewAction() {
        val item = binding.toolbar.menu.findItem(R.id.action_view) ?: return
        if (viewMode == ViewMode.LIST) {
            item.setTitle(R.string.map_view_map)
            item.icon = ContextCompat.getDrawable(this, R.drawable.ic_map)
        } else {
            item.setTitle(R.string.map_view_list)
            item.icon = ContextCompat.getDrawable(this, R.drawable.ic_list)
        }
        ThemeUi.styleMenu(this, binding.toolbar)
    }

    // ---------------------------------------------------------------------
    // Map / list view
    // ---------------------------------------------------------------------

    private fun selectViewMode(mode: ViewMode) {
        if (viewMode == mode) return
        viewMode = mode
        LastViewStore.saveMapView(this, viewMode.name)
        updateViewAction()

        if (mode == ViewMode.LIST) {
            if (routeMode) {
                cancelRouteMode()
            }
            refreshCheckIns()
            applyMode()
            return
        }

        applyMode()
        if (routeMode || !styleLoaded) return
        focusCurrentLocation()
    }

    private fun applyMode() {
        val listMode = viewMode == ViewMode.LIST
        updateViewAction()
        updateRouteModeAction()
        binding.mapContainer.isVisible = !listMode
        binding.listContainer.isVisible = listMode
        binding.locateButton.isVisible = !listMode &&
            styleLoaded &&
            !binding.mapLoading.isVisible &&
            !binding.mapError.isVisible

        if (listMode) {
            applyBackground()
            val hasListContent = checkIns.isNotEmpty() || savedRoutes.isNotEmpty()
            binding.checkInList.isVisible = hasListContent
            binding.listEmpty.isVisible = !hasListContent
        }
    }

    /**
     * Returns the map to the current location at the fixed scale. The saved
     * footprints never drive the default zoom; the camera stays where it is
     * when no location is known yet.
     */
    private fun focusCurrentLocation() {
        val location = currentLocation ?: return
        focusOn(location)
    }

    private fun applyAppearance() {
        val contrast = ThemeUi.apply(this, binding.appBar, binding.toolbar)
        val themeColor = AppearanceColors.themeColor(this)
        binding.locateButton.backgroundTintList = ColorStateList.valueOf(themeColor)
        binding.locateButton.imageTintList = ColorStateList.valueOf(contrast)

        if (styleLoaded) {
            mapRef?.style
                ?.getLayerAs<CircleLayer>(LOCATION_LAYER_ID)
                ?.setProperties(PropertyFactory.circleColor(themeColor))
            updateCheckInMarkers()
        }
    }

    /** The list view shares the home screen background, including its scrim. */
    private fun applyBackground() {
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    // ---------------------------------------------------------------------
    // Map style
    // ---------------------------------------------------------------------

    private fun loadMap() {
        binding.mapView.getMapAsync { map ->
            map.uiSettings.isAttributionEnabled = true
            map.uiSettings.isLogoEnabled = true
            map.uiSettings.isCompassEnabled = true

            map.setStyle(Style.Builder().fromUri(styleUrl)) {
                styleLoaded = true
                mapRef = map
                binding.mapLoading.isVisible = false
                binding.mapError.isVisible = false
                applyMode()

                attachMapListeners(map)
                refreshCheckIns()
                applyRequestedRoute()

                currentLocation?.let { location -> updateLocationDot(map, location) }

                val pending = pendingLocation
                if (pending != null && !requestedRouteApplied) {
                    centerOnFirstLoad = false
                    focusOn(pending)
                } else if (centerOnFirstLoad && !requestedRouteApplied) {
                    centerOnFirstLoad = false
                    // The initial camera uses the fixed scale and never zooms
                    // to fit the saved footprints.
                    val location = currentLocation
                    if (location != null) {
                        focusOn(location)
                    } else {
                        map.moveCamera(fixedScaleCamera(DEFAULT_LATITUDE, DEFAULT_LONGITUDE))
                    }
                }

                if (!locationRequested) {
                    locationRequested = true
                    // Open focused on the current location unless the camera
                    // was restored or a specific route is being opened.
                    startLocation(focusOnResult = !cameraRestored && !requestedRouteApplied)
                }

                // Sources added directly inside the style callback are not
                // always registered by the renderer yet. Building the layers in
                // one deferred pass gives the renderer a registered source.
                binding.mapView.postDelayed({
                    if (!styleLoaded) return@postDelayed
                    rebuildCheckInLayers()
                    refreshCheckIns()
                }, 300L)

            }
        }
    }

    private fun attachMapListeners(map: MapLibreMap) {
        if (mapListenersAttached) return
        mapListenersAttached = true
        map.addOnCameraIdleListener { updateCheckInMarkers() }
        map.addOnMapClickListener { latLng -> handleCheckInClick(latLng) }
    }

    private fun onMapLoadFailed() {
        // Transient tile failures after a successful style load should not
        // replace the map with the error panel.
        if (styleLoaded) return

        if (!usingFallback) {
            usingFallback = true
            styleUrl = FALLBACK_STYLE
            loadMap()
        } else {
            checkInLayersReady = false
            binding.mapLoading.isVisible = false
            binding.mapError.isVisible = true
            applyMode()
        }
    }

    private fun retry() {
        styleLoaded = false
        usingFallback = false
        styleUrl = PRIMARY_STYLE
        checkInLayersReady = false
        binding.mapError.isVisible = false
        binding.mapLoading.isVisible = true
        applyMode()
        loadMap()
    }

    // ---------------------------------------------------------------------
    // Check-in markers
    // ---------------------------------------------------------------------

    private fun rebuildCheckInLayers() {
        if (!styleLoaded) return
        val style = mapRef?.style ?: return

        removeCheckInLayers(style)
        addRouteLayers(style)
        checkInLayersReady = true
        updateCheckInMarkers()
        updateRouteLines()
    }

    private fun addRouteLayers(style: Style) {
        val casingColor = ContextCompat.getColor(this, R.color.card_background)
        val routeColor = ContextCompat.getColor(this, R.color.brand_secondary)

        // Route lines sit below the current-location and check-in layers.
        style.addSource(
            GeoJsonSource(
                CHECK_IN_ROUTE_SOURCE_ID,
                FeatureCollection.fromFeatures(emptyList<Feature>())
            )
        )
        val routeCasing = LineLayer(
            CHECK_IN_ROUTE_CASING_LAYER_ID,
            CHECK_IN_ROUTE_SOURCE_ID
        ).withProperties(
            PropertyFactory.lineColor(casingColor),
            PropertyFactory.lineWidth(7f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            PropertyFactory.lineOpacity(0.75f)
        )
        val routeLine = LineLayer(
            CHECK_IN_ROUTE_LAYER_ID,
            CHECK_IN_ROUTE_SOURCE_ID
        ).withProperties(
            PropertyFactory.lineColor(routeColor),
            PropertyFactory.lineWidth(4f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            PropertyFactory.lineOpacity(0.95f)
        )
        if (style.getLayer(LOCATION_LAYER_ID) != null) {
            style.addLayerBelow(routeCasing, LOCATION_LAYER_ID)
            style.addLayerBelow(routeLine, LOCATION_LAYER_ID)
        } else {
            style.addLayer(routeCasing)
            style.addLayer(routeLine)
        }
    }

    private fun removeCheckInLayers(style: Style) {
        removeMarkerLayers(style)
        style.removeLayer(CHECK_IN_ROUTE_LAYER_ID)
        style.removeLayer(CHECK_IN_ROUTE_CASING_LAYER_ID)
        style.removeSource(CHECK_IN_ROUTE_SOURCE_ID)
        checkInLayersReady = false
    }

    private fun removeMarkerLayers(style: Style) {
        markerHitLayers.keys.forEach { layerId -> style.removeLayer(layerId) }
        markerGroups.forEach { group ->
            group.countLayerId?.let { layerId -> style.removeLayer(layerId) }
            style.removeSource(group.sourceId)
        }
        markerCountImageIds.forEach { imageId ->
            if (style.getImage(imageId) != null) {
                style.removeImage(imageId)
            }
        }
        markerGroups.clear()
        markerHitLayers.clear()
        markerCountImageIds.clear()
        markerSignature = ""
    }

    private fun refreshCheckIns() {
        checkIns = checkInRepository.listEntries()
        checkInsById = checkIns.associateBy { entry -> entry.id }
        savedRoutes = checkInRepository.readAllRoutes()

        if (selectedCheckInId != null && !checkInsById.containsKey(selectedCheckInId)) {
            selectedCheckInId = null
        }
        if (draftRouteIds.isNotEmpty()) {
            draftRouteIds.removeAll { id -> !checkInsById.containsKey(id) }
            if (draftRouteIds.isEmpty()) {
                draftRouteDate = null
            }
        }

        val routeIds = savedRoutes.values.flatten().toSet()
        val items = buildList {
            savedRoutes.forEach { (date, ids) ->
                val routeEntries = ids.mapNotNull { id -> checkInsById[id] }
                val time = routeEntries.maxOfOrNull { entry -> entry.createdAt } ?: 0L
                add(
                    FootprintItem.Route(
                        summary = CheckInRouteSummary(date, ids.size),
                        time = time
                    )
                )
            }
            checkIns
                .filterNot { entry -> entry.id in routeIds }
                .forEach { entry -> add(FootprintItem.CheckIn(entry)) }
        }.sortedByDescending { item -> item.time }

        footprintListAdapter.submitList(items)

        val hasListContent = items.isNotEmpty()
        binding.checkInList.isVisible = hasListContent
        binding.listEmpty.isVisible = !hasListContent
        updateCheckInMarkers()
        updateRouteLines()
    }

    /**
     * Re-applies the single-point data after the source has been registered on
     * the render thread. Without this second pass, MapLibre can keep the source
     * empty and the saved check-ins stay invisible.
     */
    private fun refreshMarkerSources() {
        if (!styleLoaded || !checkInLayersReady) return
        val style = mapRef?.style ?: return
        markerGroups.forEach { group ->
            style.getSourceAs<GeoJsonSource>(group.sourceId)
                ?.setGeoJson(Point.fromLngLat(group.longitude, group.latitude))
        }
    }

    private fun updateCheckInMarkers() {
        if (!styleLoaded || !checkInLayersReady) return
        mapRef ?: return
        val specs = computeMarkerGroupSpecs()
        val signature = markerGroupSignature(specs)
        if (signature != markerSignature) {
            rebuildMarkerLayers(specs)
            return
        }
        updateMarkerStyles()
    }

    /**
     * Groups check-ins whose projected centers are less than one screen pixel
     * apart. This depends on the current camera, so it is recomputed whenever
     * the map becomes idle.
     */
    private fun computeMarkerGroupSpecs(): List<MarkerGroupSpec> {
        if (checkIns.isEmpty()) return emptyList()
        val map = mapRef ?: return emptyList()

        val entries = checkIns
        val screenPoints = entries.map { entry ->
            map.projection.toScreenLocation(
                LatLng(entry.location.latitude, entry.location.longitude)
            )
        }

        val parent = IntArray(entries.size) { index -> index }
        fun find(index: Int): Int {
            var current = index
            while (parent[current] != current) {
                parent[current] = parent[parent[current]]
                current = parent[current]
            }
            return current
        }

        fun union(first: Int, second: Int) {
            val firstRoot = find(first)
            val secondRoot = find(second)
            if (firstRoot != secondRoot) {
                parent[secondRoot] = firstRoot
            }
        }

        val mergeDistanceSquared =
            CHECK_IN_MERGE_DISTANCE_PX * CHECK_IN_MERGE_DISTANCE_PX
        for (first in entries.indices) {
            for (second in first + 1 until entries.size) {
                val dx = screenPoints[first].x - screenPoints[second].x
                val dy = screenPoints[first].y - screenPoints[second].y
                if (dx * dx + dy * dy < mergeDistanceSquared) {
                    union(first, second)
                }
            }
        }

        val grouped = LinkedHashMap<Int, MutableList<Int>>()
        entries.indices.forEach { index ->
            grouped.getOrPut(find(index)) { mutableListOf() }.add(index)
        }

        return grouped.values.map { indices ->
            val groupEntries = indices.map { index -> entries[index] }
            MarkerGroupSpec(
                latitude = groupEntries.sumOf { entry -> entry.location.latitude } /
                    groupEntries.size,
                longitude = groupEntries.sumOf { entry -> entry.location.longitude } /
                    groupEntries.size,
                entries = groupEntries
            )
        }
    }

    private fun markerGroupSignature(specs: List<MarkerGroupSpec>): String {
        val theme = ThemePalette.hex(AppearanceColors.themeColor(this))
        return buildString {
            append(theme)
            specs.forEach { spec ->
                append('|')
                append(spec.entries.mapNotNull { entry -> entry.id }.sorted().joinToString(","))
            }
        }
    }

    private fun rebuildMarkerLayers(specs: List<MarkerGroupSpec>) {
        if (!styleLoaded) return
        val style = mapRef?.style ?: return

        removeMarkerLayers(style)
        val themeColor = AppearanceColors.themeColor(this)
        val countColor = ThemePalette.contrastOn(themeColor)
        val white = ContextCompat.getColor(this, R.color.white)

        specs.forEachIndexed { index, spec ->
            val sourceId = "$CHECK_IN_MARKER_SOURCE_PREFIX$index"
            val circleLayerId = "$CHECK_IN_MARKER_LAYER_PREFIX$index"
            val countLayerId = if (spec.entries.size > 1) {
                "$CHECK_IN_MARKER_COUNT_PREFIX$index"
            } else {
                null
            }
            val group = MarkerGroup(
                latitude = spec.latitude,
                longitude = spec.longitude,
                entries = spec.entries,
                sourceId = sourceId,
                circleLayerId = circleLayerId,
                countLayerId = countLayerId
            )

            style.addSource(
                GeoJsonSource(
                    sourceId,
                    Point.fromLngLat(spec.longitude, spec.latitude)
                )
            )
            style.addLayer(
                CircleLayer(circleLayerId, sourceId).withProperties(
                    PropertyFactory.circleRadius(CHECK_IN_DOT_RADIUS),
                    PropertyFactory.circleColor(themeColor),
                    PropertyFactory.circleStrokeWidth(2f),
                    PropertyFactory.circleStrokeColor(white)
                )
            )

            if (countLayerId != null) {
                val countImageId = "$CHECK_IN_COUNT_IMAGE_PREFIX${spec.entries.size}"
                if (style.getImage(countImageId) == null) {
                    style.addImage(
                        countImageId,
                        createCheckInCountBitmap(spec.entries.size, countColor)
                    )
                    markerCountImageIds += countImageId
                }
                style.addLayer(
                    SymbolLayer(countLayerId, sourceId).withProperties(
                        PropertyFactory.iconImage(countImageId),
                        PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
                        PropertyFactory.iconAllowOverlap(true),
                        PropertyFactory.iconIgnorePlacement(true),
                        PropertyFactory.iconRotationAlignment(
                            Property.ICON_ROTATION_ALIGNMENT_VIEWPORT
                        ),
                        PropertyFactory.iconPitchAlignment(
                            Property.ICON_PITCH_ALIGNMENT_VIEWPORT
                        )
                    )
                )
            }

            markerGroups += group
            markerHitLayers[circleLayerId] = group
        }

        markerSignature = markerGroupSignature(specs)
        updateMarkerStyles()
        updateRouteLines()
        refreshMarkerSources()
        binding.mapView.removeCallbacks(markerSourceRefresh)
        binding.mapView.postDelayed(markerSourceRefresh, SOURCE_REGISTRATION_DELAY_MS)
    }

    private fun updateMarkerStyles() {
        if (!styleLoaded || !checkInLayersReady) return
        val style = mapRef?.style ?: return
        val themeColor = AppearanceColors.themeColor(this)
        val white = ContextCompat.getColor(this, R.color.white)
        val selectedColor = ThemePalette.contrastOn(themeColor)
        val selectable = selectableRouteIds()

        // A merged marker cannot be selected; drop a selection that became merged.
        var selectionCleared = false
        val selected = selectedCheckInId
        if (selected != null) {
            val selectedGroup = markerGroups.firstOrNull { group ->
                group.entries.any { entry -> entry.id == selected }
            }
            if (selectedGroup == null || selectedGroup.entries.size > 1) {
                selectedCheckInId = null
                selectionCleared = true
            }
        }

        markerGroups.forEach { group ->
            val isSelected = selectedCheckInId != null &&
                group.entries.any { entry -> entry.id == selectedCheckInId }
            val dimmed = routeMode &&
                group.entries.none { entry -> selectable.contains(entry.id) }
            val opacity = if (dimmed) 0.25f else 1f

            style.getLayerAs<CircleLayer>(group.circleLayerId)?.setProperties(
                PropertyFactory.circleRadius(CHECK_IN_DOT_RADIUS),
                PropertyFactory.circleColor(themeColor),
                PropertyFactory.circleOpacity(opacity),
                PropertyFactory.circleStrokeWidth(if (isSelected) 3f else 2f),
                PropertyFactory.circleStrokeColor(
                    if (isSelected) selectedColor else white
                )
            )
            group.countLayerId?.let { layerId ->
                style.getLayerAs<SymbolLayer>(layerId)?.setProperties(
                    PropertyFactory.iconOpacity(opacity)
                )
            }
        }
        if (selectionCleared) {
            updateRouteLines()
        }
    }

    private fun updateRouteLines() {
        if (!styleLoaded || !checkInLayersReady) return
        val map = mapRef ?: return
        val style = map.style ?: return
        val source = style.getSourceAs<GeoJsonSource>(CHECK_IN_ROUTE_SOURCE_ID) ?: return
        source.setGeoJson(FeatureCollection.fromFeatures(buildRouteFeatures()))
    }

    private fun buildRouteFeatures(): List<Feature> {
        val visible = linkedMapOf<String, List<String>>()
        val draftDate = if (routeMode) draftRouteDate else null

        // Routes are visible by default; only routes hidden from their detail
        // screen are skipped.
        savedRoutes.forEach { (date, ids) ->
            if (ids.size >= 2 && date != draftDate &&
                RouteVisibilityStore.isVisible(this, date)
            ) {
                visible[date] = ids
            }
        }

        if (routeMode && draftDate != null && draftRouteIds.size >= 2) {
            visible[draftDate] = draftRouteIds.toList()
        }

        return visible.values.mapNotNull { ids ->
            val points = ids
                .mapNotNull { id -> checkInsById[id]?.location }
                .map { location -> Point.fromLngLat(location.longitude, location.latitude) }
            if (points.size < 2) return@mapNotNull null
            Feature.fromGeometry(LineString.fromLngLats(points))
        }
    }

    private fun applyRequestedRoute() {
        if (requestedRouteApplied) return
        if (routeMode || draftRouteIds.isNotEmpty() || selectedCheckInId != null) {
            requestedRouteApplied = true
            requestedRouteDate = null
            return
        }
        val date = requestedRouteDate ?: return
        val ids = savedRoutes[date] ?: checkInRepository.readRoute(date)
        val routeEntries = ids.mapNotNull { id -> checkInsById[id] }
        val entries = routeEntries.ifEmpty {
            checkIns.filter { entry -> entry.id.take(10) == date }
                .sortedWith(compareBy({ entry -> entry.createdAt }, { entry -> entry.id }))
        }
        if (entries.isEmpty()) {
            requestedRouteDate = null
            return
        }

        requestedRouteApplied = true
        requestedRouteDate = null
        selectedCheckInId = entries.first().id
        centerOnFirstLoad = false
        updateCheckInMarkers()
        updateRouteLines()
        focusRoute(entries)
    }

    private fun focusRoute(entries: List<CheckInEntry>) {
        if (!styleLoaded) return
        val map = mapRef ?: return
        val points = entries.map { entry ->
            LatLng(entry.location.latitude, entry.location.longitude)
        }
        val distinctPoints = points.distinct()
        if (distinctPoints.size >= 2) {
            val builder = LatLngBounds.Builder()
            distinctPoints.forEach { point -> builder.include(point) }
            map.animateCamera(
                CameraUpdateFactory.newLatLngBounds(builder.build(), dp(64)),
                CAMERA_ANIMATION_MS
            )
        } else if (points.isNotEmpty()) {
            focusOn(points[0])
        }
    }

    private fun selectableRouteIds(): Set<String> {
        if (!routeMode) return emptySet()
        if (draftRouteIds.isEmpty()) {
            return checkIns.map { entry -> entry.id }.toSet()
        }

        val lastId = draftRouteIds.lastOrNull() ?: return emptySet()
        val date = draftRouteDate ?: return emptySet()
        val sameDay = checkIns
            .filter { entry -> entry.id.take(10) == date }
            .sortedWith(compareBy({ entry -> entry.createdAt }, { entry -> entry.id }))
        val index = sameDay.indexOfFirst { entry -> entry.id == lastId }
        if (index < 0) return emptySet()

        val next = sameDay.getOrNull(index + 1)
        return buildSet {
            add(lastId)
            if (next != null) add(next.id)
        }
    }

    private fun handleCheckInClick(latLng: LatLng): Boolean {
        if (!styleLoaded || !checkInLayersReady) return false
        val entries = queryCheckInEntries(latLng)
        if (entries.isEmpty()) {
            if (!routeMode && selectedCheckInId != null) {
                selectedCheckInId = null
                updateCheckInMarkers()
                updateRouteLines()
                return true
            }
            return false
        }

        return if (routeMode) {
            handleRouteModeClick(latLng, entries)
        } else {
            handleNormalCheckInClick(latLng, entries)
        }
    }

    private fun queryCheckInEntries(latLng: LatLng): List<CheckInEntry> {
        val map = mapRef ?: return emptyList()
        val screen = map.projection.toScreenLocation(latLng)
        val radius = dp(16f)
        val rect = RectF(
            screen.x - radius,
            screen.y - radius,
            screen.x + radius,
            screen.y + radius
        )
        val entries = mutableListOf<CheckInEntry>()
        markerHitLayers.forEach { (layerId, group) ->
            // A merged marker represents several check-ins and cannot be selected.
            if (group.entries.size > 1) return@forEach
            val hits = runCatching {
                map.queryRenderedFeatures(rect, layerId)
            }.getOrDefault(emptyList())
            if (hits.isNotEmpty()) {
                entries += group.entries
            }
        }
        return entries.distinctBy { entry -> entry.id }
    }

    private fun closestEntry(
        latLng: LatLng,
        entries: List<CheckInEntry>
    ): CheckInEntry? {
        if (entries.isEmpty()) return null
        val map = mapRef ?: return entries.firstOrNull()
        val tap = map.projection.toScreenLocation(latLng)
        return entries.minByOrNull { entry ->
            val point = map.projection.toScreenLocation(
                LatLng(entry.location.latitude, entry.location.longitude)
            )
            val dx = point.x - tap.x
            val dy = point.y - tap.y
            dx * dx + dy * dy
        }
    }

    /**
     * First tap selects a point on the map. Tapping the same point (including
     * its merged cluster) again opens the check-in editor.
     */
    private fun handleNormalCheckInClick(
        latLng: LatLng,
        entries: List<CheckInEntry>
    ): Boolean {
        val selected = selectedCheckInId
        if (selected != null) {
            val selectedEntry = entries.firstOrNull { entry -> entry.id == selected }
            val openRadius = dp(10f)
            if (selectedEntry != null &&
                screenDistance(latLng, selectedEntry) <= openRadius * openRadius
            ) {
                openCheckInEditorForExisting(selected)
                return true
            }
        }

        if (entries.size > 1) {
            showCheckInChooser(entries) { entry -> selectCheckIn(entry) }
        } else {
            selectCheckIn(entries[0])
        }
        return true
    }

    private fun selectCheckIn(entry: CheckInEntry) {
        selectedCheckInId = entry.id
        updateCheckInMarkers()
        updateRouteLines()
        val name = entry.placeName.ifBlank { getString(R.string.check_in_untitled) }
        toast(getString(R.string.check_in_selected_hint, name))
    }

    private fun openCheckInEditorForExisting(entryId: String) {
        selectedCheckInId = null
        updateCheckInMarkers()
        updateRouteLines()
        CheckInActivity.open(this, entryId, editMode = true)
    }

    private fun showCheckInChooser(
        entries: List<CheckInEntry>,
        onSelected: (CheckInEntry) -> Unit
    ) {
        val labels = entries.map { entry ->
            val name = entry.placeName.ifBlank { getString(R.string.check_in_untitled) }
            "$name · ${CheckInRepository.displayTime(entry.createdAt)}"
        }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.check_in_choose)
            .setItems(labels) { _, index -> onSelected(entries[index]) }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun handleRouteModeClick(
        latLng: LatLng,
        entries: List<CheckInEntry>
    ): Boolean {
        val selectable = selectableRouteIds()
        val candidates = entries.filter { entry -> selectable.contains(entry.id) }
        if (candidates.isEmpty()) {
            toast(R.string.check_in_route_only_selectable)
            return true
        }

        val lastId = draftRouteIds.lastOrNull()
        val nextId = lastId?.let { id -> nextCheckInOfDay(id)?.id }
        val chosen = if (lastId != null &&
            nextId != null &&
            candidates.any { entry -> entry.id == lastId } &&
            candidates.any { entry -> entry.id == nextId }
        ) {
            // The current and next points can be merged into one cluster; prefer
            // the next point so the route can continue. The toolbar "结束路线"
            // still provides an explicit way to finish.
            val lastDistance = screenDistance(latLng, checkInsById[lastId])
            val nextDistance = screenDistance(latLng, checkInsById[nextId])
            if (nextDistance <= lastDistance) {
                checkInsById[nextId]
            } else {
                checkInsById[lastId]
            } ?: candidates.first()
        } else {
            closestEntry(latLng, candidates) ?: return false
        }

        if (draftRouteIds.isEmpty()) {
            draftRouteDate = chosen.id.take(10)
            draftRouteIds += chosen.id
            selectedCheckInId = chosen.id
            updateCheckInMarkers()
            updateRouteLines()
            toast(R.string.check_in_route_selected_hint)
        } else if (chosen.id == draftRouteIds.lastOrNull()) {
            finishRoute()
        } else {
            draftRouteIds += chosen.id
            selectedCheckInId = chosen.id
            updateCheckInMarkers()
            updateRouteLines()
        }
        return true
    }

    private fun nextCheckInOfDay(lastId: String): CheckInEntry? {
        val date = lastId.take(10)
        val sameDay = checkIns
            .filter { entry -> entry.id.take(10) == date }
            .sortedWith(compareBy({ entry -> entry.createdAt }, { entry -> entry.id }))
        val index = sameDay.indexOfFirst { entry -> entry.id == lastId }
        if (index < 0) return null
        return sameDay.getOrNull(index + 1)
    }

    private fun screenDistance(latLng: LatLng, entry: CheckInEntry?): Float {
        if (entry == null) return Float.MAX_VALUE
        val map = mapRef ?: return Float.MAX_VALUE
        val tap = map.projection.toScreenLocation(latLng)
        val point = map.projection.toScreenLocation(
            LatLng(entry.location.latitude, entry.location.longitude)
        )
        val dx = point.x - tap.x
        val dy = point.y - tap.y
        return dx * dx + dy * dy
    }

    private fun toggleRouteMode() {
        if (routeMode) {
            finishRoute()
        } else {
            startRouteMode()
        }
    }

    private fun startRouteMode() {
        if (checkIns.isEmpty()) {
            toast(R.string.check_in_route_none)
            return
        }
        routeMode = true
        draftRouteDate = null
        draftRouteIds.clear()
        selectedCheckInId = null
        updateRouteModeAction()
        updateCheckInMarkers()
        updateRouteLines()
        toast(R.string.check_in_route_select_hint)
    }

    private fun finishRoute() {
        val date = draftRouteDate
        val ids = draftRouteIds.toList()
        val saved = date != null && ids.size >= 2 &&
            checkInRepository.saveRoute(date, ids)
        if (saved) {
            savedRoutes = checkInRepository.readAllRoutes()
            selectedCheckInId = ids.lastOrNull()
            toast(R.string.check_in_route_saved)
        } else {
            selectedCheckInId = null
            toast(R.string.check_in_route_too_short)
        }

        routeMode = false
        draftRouteDate = null
        draftRouteIds.clear()
        updateRouteModeAction()
        updateCheckInMarkers()
        updateRouteLines()
    }

    /** Leaves route-selection mode without saving the draft. */
    private fun cancelRouteMode() {
        routeMode = false
        draftRouteDate = null
        draftRouteIds.clear()
        selectedCheckInId = null
        updateRouteModeAction()
        updateCheckInMarkers()
        updateRouteLines()
    }

    private fun createCheckInCountBitmap(count: Int, textColor: Int): Bitmap {
        val text = count.toString()
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = sp(if (count >= 10) 6f else 7.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val metrics = textPaint.fontMetrics
        val width = ceil(textPaint.measureText(text)).toInt().coerceAtLeast(1)
        val height = ceil(metrics.descent - metrics.ascent).toInt().coerceAtLeast(1)
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.density = resources.displayMetrics.densityDpi
        Canvas(bitmap).drawText(text, width / 2f, -metrics.ascent, textPaint)
        return bitmap
    }

    private fun startCheckIn() {
        val location = currentLocation
        val isFresh = location != null &&
            System.currentTimeMillis() - currentLocationAtMs <= LOCATION_FRESH_MS
        if (location != null && isFresh) {
            openCheckInEditor(location)
            return
        }
        if (pendingCheckIn) {
            toast(R.string.check_in_waiting_location)
            return
        }
        pendingCheckIn = true
        toast(R.string.check_in_waiting_location)
        if (!locating) {
            startLocation(focusOnResult = false)
        }
    }

    private fun openCheckInEditor(location: LatLng) {
        CheckInActivity.createNew(
            this,
            CheckInLocation(location.latitude, location.longitude)
        )
    }

    // ---------------------------------------------------------------------
    // Location
    // ---------------------------------------------------------------------

    private fun startLocation(focusOnResult: Boolean = true) {
        locationRequested = true
        focusLocationOnResult = focusOnResult
        if (hasLocationPermission()) {
            requestCurrentLocation()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    private fun requestCurrentLocation() {
        if (!hasLocationPermission()) {
            startLocation(focusOnResult = focusLocationOnResult)
            return
        }

        val manager = getSystemService(LocationManager::class.java)
        if (manager == null || !LocationManagerCompat.isLocationEnabled(manager)) {
            if (pendingCheckIn) {
                failPendingCheckIn(R.string.map_location_disabled)
            } else {
                toast(R.string.map_location_disabled)
            }
            return
        }

        val provider = chooseProvider(manager)
        if (provider == null) {
            if (pendingCheckIn) {
                failPendingCheckIn(R.string.check_in_need_location)
            } else {
                toast(R.string.map_location_failed)
            }
            return
        }

        cancelLocationRequest()

        val requestId = ++locationRequestId
        locating = true
        hasFocusedLocation = false
        binding.locateButton.isEnabled = false

        val cancellation = CancellationSignal()
        locationCancellation = cancellation

        // Show the last known point immediately, then refine it with a fresh fix.
        // A stale last-known fix must not be used as a new check-in location.
        bestLastKnownLocation(manager)?.let { location ->
            applyLocation(
                location,
                allowCheckIn = false,
                focusCamera = focusLocationOnResult
            )
        }

        try {
            LocationManagerCompat.getCurrentLocation(
                manager,
                provider,
                cancellation,
                ContextCompat.getMainExecutor(this)
            ) { location ->
                if (requestId != locationRequestId || !locating) {
                    return@getCurrentLocation
                }
                finishLocationRequest()
                if (location != null) {
                    applyLocation(location, focusCamera = focusLocationOnResult)
                } else if (pendingCheckIn) {
                    failPendingCheckIn(R.string.check_in_need_location)
                } else if (!hasFocusedLocation) {
                    toast(R.string.map_location_failed)
                }
            }
        } catch (error: SecurityException) {
            finishLocationRequest()
            if (pendingCheckIn) {
                failPendingCheckIn(R.string.check_in_need_location)
            } else if (!hasFocusedLocation) {
                toast(R.string.map_location_failed)
            }
            return
        } catch (error: IllegalArgumentException) {
            finishLocationRequest()
            if (pendingCheckIn) {
                failPendingCheckIn(R.string.check_in_need_location)
            } else if (!hasFocusedLocation) {
                toast(R.string.map_location_failed)
            }
            return
        }

        val timeout = Runnable {
            if (requestId != locationRequestId || !locating) return@Runnable
            finishLocationRequest()
            if (pendingCheckIn) {
                failPendingCheckIn(R.string.check_in_need_location)
            } else if (!hasFocusedLocation) {
                toast(R.string.map_location_failed)
            }
        }
        locationTimeout = timeout
        handler.postDelayed(timeout, LOCATION_TIMEOUT_MS)
    }

    private fun chooseProvider(manager: LocationManager): String? {
        val fineGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasLocation = fineGranted || coarseGranted

        return when {
            hasLocation && manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ->
                LocationManager.NETWORK_PROVIDER

            fineGranted && manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ->
                LocationManager.GPS_PROVIDER

            else -> null
        }
    }

    @SuppressLint("MissingPermission")
    private fun bestLastKnownLocation(manager: LocationManager): Location? {
        val fineGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val providers = when {
            fineGranted -> listOf(
                LocationManager.NETWORK_PROVIDER,
                LocationManager.GPS_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )

            coarseGranted -> listOf(
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )

            else -> emptyList()
        }

        return providers
            .filter { provider -> manager.isProviderEnabled(provider) }
            .mapNotNull { provider ->
                runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
            }
            .maxByOrNull { location -> location.time }
    }

    private fun finishLocationRequest() {
        locating = false
        locationCancellation?.cancel()
        locationCancellation = null
        locationTimeout?.let { timeout -> handler.removeCallbacks(timeout) }
        locationTimeout = null
        binding.locateButton.isEnabled = true
    }

    private fun cancelLocationRequest() {
        locating = false
        locationCancellation?.cancel()
        locationCancellation = null
        locationTimeout?.let { timeout -> handler.removeCallbacks(timeout) }
        locationTimeout = null
    }

    private fun applyLocation(
        location: Location,
        allowCheckIn: Boolean = true,
        focusCamera: Boolean = true
    ) {
        hasFocusedLocation = true
        val latLng = LatLng(location.latitude, location.longitude)
        currentLocation = latLng
        currentLocationAtMs = if (allowCheckIn) {
            location.time.takeIf { time -> time > 0L } ?: System.currentTimeMillis()
        } else {
            // A cached last-known fix may be old; never treat it as a new check-in.
            0L
        }
        if (focusCamera) {
            focusOn(latLng)
        } else {
            showLocationDot(latLng)
        }

        if (allowCheckIn && pendingCheckIn) {
            pendingCheckIn = false
            openCheckInEditor(latLng)
        }
    }

    /** Draws the current location without changing the camera. */
    private fun showLocationDot(latLng: LatLng) {
        if (!styleLoaded) return
        val map = mapRef ?: return
        updateLocationDot(map, latLng)
    }

    private fun failPendingCheckIn(messageRes: Int) {
        pendingCheckIn = false
        toast(messageRes)
    }

    private fun focusOn(latLng: LatLng) {
        val map = mapRef
        if (map == null || !styleLoaded) {
            pendingLocation = latLng
            return
        }

        pendingLocation = null
        map.animateCamera(fixedScaleCamera(latLng), CAMERA_ANIMATION_MS)
        updateLocationDot(map, latLng)
    }

    private fun updateLocationDot(map: MapLibreMap, latLng: LatLng) {
        val style = map.style ?: return
        val point = Point.fromLngLat(latLng.longitude, latLng.latitude)
        val themeColor = AppearanceColors.themeColor(this)

        val existingSource = style.getSourceAs<GeoJsonSource>(LOCATION_SOURCE_ID)
        if (existingSource != null) {
            existingSource.setGeoJson(point)
            style.getLayerAs<CircleLayer>(LOCATION_LAYER_ID)
                ?.setProperties(PropertyFactory.circleColor(themeColor))
            return
        }

        style.addSource(GeoJsonSource(LOCATION_SOURCE_ID, point))
        binding.mapView.postDelayed({
            style.getSourceAs<GeoJsonSource>(LOCATION_SOURCE_ID)?.setGeoJson(point)
        }, SOURCE_REGISTRATION_DELAY_MS)
        val locationLayer = CircleLayer(LOCATION_LAYER_ID, LOCATION_SOURCE_ID).withProperties(
            PropertyFactory.circleRadius(7f),
            PropertyFactory.circleColor(themeColor),
            PropertyFactory.circleStrokeWidth(3f),
            PropertyFactory.circleStrokeColor(
                ContextCompat.getColor(this, R.color.white)
            )
        )
        val firstMarkerLayer = markerGroups.firstOrNull()?.circleLayerId
        if (firstMarkerLayer != null && style.getLayer(firstMarkerLayer) != null) {
            // Keep the current-location dot below the saved check-in dots.
            style.addLayerBelow(locationLayer, firstMarkerLayer)
        } else {
            style.addLayer(locationLayer)
        }
    }

    /** Camera update that keeps the fixed 1 cm ≈ 500 m scale at [latLng]. */
    private fun fixedScaleCamera(latLng: LatLng) = CameraUpdateFactory.newLatLngZoom(
        latLng,
        zoomForFiveHundredMetersPerCentimeter(latLng.latitude)
    )

    /** Same as [fixedScaleCamera] for a raw coordinate pair. */
    private fun fixedScaleCamera(latitude: Double, longitude: Double) =
        fixedScaleCamera(LatLng(latitude, longitude))

    /**
     * MapLibre uses 512 px tiles, so at zoom 0 one map pixel covers
     * 78271.51696 m at the equator. This solves the zoom at which one
     * physical centimetre of the screen spans 500 m at the given latitude.
     */
    private fun zoomForFiveHundredMetersPerCentimeter(latitude: Double): Double {
        val metrics = resources.displayMetrics
        val physicalDpi = metrics.xdpi.takeIf { dpi -> dpi.isFinite() && dpi > 1f }
            ?: metrics.densityDpi.toFloat()
        val pixelsPerCentimeter = physicalDpi / 2.54f
        if (pixelsPerCentimeter <= 0f) return DEFAULT_ZOOM

        val metersPerPixel = METERS_PER_CENTIMETER / pixelsPerCentimeter
        val latitudeFactor = cos(Math.toRadians(latitude)).coerceAtLeast(0.01)
        val zoom = ln(
            EQUATOR_METERS_PER_PIXEL_AT_ZOOM_ZERO * latitudeFactor / metersPerPixel
        ) / ln(2.0)

        return zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private fun dp(value: Float): Float =
        value * resources.displayMetrics.density

    private fun sp(value: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        value,
        resources.displayMetrics
    )

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
