package com.example.dailyrecorder

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import com.example.dailyrecorder.data.CheckInLocation
import com.example.dailyrecorder.data.GeoMath
import com.example.dailyrecorder.databinding.ActivityCheckInLocationBinding
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ThemeUi
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Small map used to move a single check-in.
 *
 * The new position is limited to [RANGE_METERS] around the recorded coordinate
 * so a point keeps belonging to the same place. Only the latitude and longitude
 * are returned to the editor; the place name, note and images are untouched.
 */
class CheckInLocationActivity : BaseActivity() {

    companion object {
        private const val EXTRA_LATITUDE = "extra_latitude"
        private const val EXTRA_LONGITUDE = "extra_longitude"

        const val EXTRA_RESULT_LATITUDE = "extra_result_latitude"
        const val EXTRA_RESULT_LONGITUDE = "extra_result_longitude"

        private const val STATE_LATITUDE = "state_latitude"
        private const val STATE_LONGITUDE = "state_longitude"
        private const val STATE_SELECTED_LATITUDE = "state_selected_latitude"
        private const val STATE_SELECTED_LONGITUDE = "state_selected_longitude"
        private const val STATE_USING_FALLBACK = "state_using_fallback"

        /** How far a check-in may be moved from its recorded position. */
        const val RANGE_METERS = 5_000.0

        private const val RANGE_SOURCE_ID = "check-in-range-source"
        private const val RANGE_FILL_LAYER_ID = "check-in-range-fill-layer"
        private const val RANGE_LINE_LAYER_ID = "check-in-range-line-layer"
        private const val ORIGIN_SOURCE_ID = "check-in-origin-source"
        private const val ORIGIN_LAYER_ID = "check-in-origin-layer"
        private const val PICK_SOURCE_ID = "check-in-pick-source"
        private const val PICK_LAYER_ID = "check-in-pick-layer"

        private const val RANGE_FILL_ALPHA = 0x26
        private const val ORIGIN_RADIUS = 3.5f
        private const val PICK_RADIUS = 8f
        private const val PICK_STROKE_WIDTH = 2.5f
        private const val MAP_PADDING_DP = 36

        /** Opens the picker around [location]. */
        fun createIntent(context: Context, location: CheckInLocation): Intent =
            Intent(context, CheckInLocationActivity::class.java).apply {
                putExtra(EXTRA_LATITUDE, location.latitude)
                putExtra(EXTRA_LONGITUDE, location.longitude)
            }
    }

    private lateinit var binding: ActivityCheckInLocationBinding
    private lateinit var origin: CheckInLocation
    private lateinit var selection: CheckInLocation

    private var styleUrl = MapActivity.PRIMARY_STYLE
    private var usingFallback = false
    private var styleLoaded = false
    private var cameraPlaced = false
    private var listenersAttached = false
    private var mapViewReady = false
    private var mapRef: MapLibreMap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val latitude = if (savedInstanceState != null &&
            savedInstanceState.containsKey(STATE_LATITUDE)
        ) {
            savedInstanceState.getDouble(STATE_LATITUDE)
        } else {
            intent.getDoubleExtra(EXTRA_LATITUDE, Double.NaN)
        }
        val longitude = if (savedInstanceState != null &&
            savedInstanceState.containsKey(STATE_LONGITUDE)
        ) {
            savedInstanceState.getDouble(STATE_LONGITUDE)
        } else {
            intent.getDoubleExtra(EXTRA_LONGITUDE, Double.NaN)
        }
        origin = CheckInLocation(latitude, longitude)
        if (!origin.isValid) {
            finish()
            return
        }
        selection = if (savedInstanceState != null &&
            savedInstanceState.containsKey(STATE_SELECTED_LATITUDE) &&
            savedInstanceState.containsKey(STATE_SELECTED_LONGITUDE)
        ) {
            CheckInLocation(
                savedInstanceState.getDouble(STATE_SELECTED_LATITUDE),
                savedInstanceState.getDouble(STATE_SELECTED_LONGITUDE)
            ).takeIf { location -> location.isValid } ?: origin
        } else {
            origin
        }
        usingFallback = savedInstanceState?.getBoolean(STATE_USING_FALLBACK) ?: false
        styleUrl = if (usingFallback) MapActivity.FALLBACK_STYLE else MapActivity.PRIMARY_STYLE
        // MapView restores its own camera after a configuration change.
        cameraPlaced = savedInstanceState != null

        // MapLibre has to be initialized before the MapView is inflated.
        MapLibre.getInstance(this)
        binding = ActivityCheckInLocationBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        setupToolbar()
        applyAppearance()
        binding.confirmButton.setOnClickListener { confirmSelection() }
        binding.retryButton.setOnClickListener { retry() }
        updateSelectionLabel()

        binding.mapView.onCreate(savedInstanceState)
        mapViewReady = true
        binding.mapView.addOnDidFailLoadingMapListener { _ -> onMapLoadFailed() }
        loadMap()
    }

    override fun onStart() {
        super.onStart()
        if (mapViewReady) binding.mapView.onStart()
    }

    override fun onResume() {
        super.onResume()
        if (mapViewReady) binding.mapView.onResume()
        if (::binding.isInitialized) applyAppearance()
    }

    override fun onPause() {
        if (mapViewReady) binding.mapView.onPause()
        super.onPause()
    }

    override fun onStop() {
        if (mapViewReady) binding.mapView.onStop()
        super.onStop()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (mapViewReady) binding.mapView.onLowMemory()
    }

    override fun onDestroy() {
        mapRef = null
        if (mapViewReady) binding.mapView.onDestroy()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::origin.isInitialized && ::selection.isInitialized) {
            outState.putDouble(STATE_LATITUDE, origin.latitude)
            outState.putDouble(STATE_LONGITUDE, origin.longitude)
            outState.putDouble(STATE_SELECTED_LATITUDE, selection.latitude)
            outState.putDouble(STATE_SELECTED_LONGITUDE, selection.longitude)
            outState.putBoolean(STATE_USING_FALLBACK, usingFallback)
        }
        if (mapViewReady) binding.mapView.onSaveInstanceState(outState)
        super.onSaveInstanceState(outState)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
    }

    // ---------------------------------------------------------------------
    // Map
    // ---------------------------------------------------------------------

    private fun loadMap() {
        binding.mapView.getMapAsync { map ->
            mapRef = map
            map.uiSettings.isAttributionEnabled = true
            map.uiSettings.isLogoEnabled = true
            if (!listenersAttached) {
                listenersAttached = true
                map.addOnMapClickListener { latLng -> handleMapTap(latLng) }
            }
            map.setStyle(Style.Builder().fromUri(styleUrl)) { style ->
                styleLoaded = true
                binding.mapLoading.isVisible = false
                binding.mapError.isVisible = false
                renderRange(style)
                if (!cameraPlaced) {
                    cameraPlaced = true
                    fitRange(map)
                }
            }
        }
    }

    private fun onMapLoadFailed() {
        // Transient tile failures after a successful style load must not
        // replace the map with the error panel.
        if (styleLoaded) return

        if (!usingFallback) {
            usingFallback = true
            styleUrl = MapActivity.FALLBACK_STYLE
            loadMap()
        } else {
            binding.mapLoading.isVisible = false
            binding.mapError.isVisible = true
        }
    }

    private fun retry() {
        styleLoaded = false
        usingFallback = false
        styleUrl = MapActivity.PRIMARY_STYLE
        cameraPlaced = false
        binding.mapError.isVisible = false
        binding.mapLoading.isVisible = true
        loadMap()
    }

    private fun renderRange(style: Style) {
        val themeColor = AppearanceColors.themeColor(this)

        val ring = GeoMath.circleRing(origin.latitude, origin.longitude, RANGE_METERS)
        val polygon = Polygon.fromLngLats(
            listOf(
                ring.map { (latitude, longitude) ->
                    Point.fromLngLat(longitude, latitude)
                }
            )
        )
        style.addSource(GeoJsonSource(RANGE_SOURCE_ID, Feature.fromGeometry(polygon)))
        style.addLayer(
            FillLayer(RANGE_FILL_LAYER_ID, RANGE_SOURCE_ID).withProperties(
                PropertyFactory.fillColor(
                    ColorUtils.setAlphaComponent(themeColor, RANGE_FILL_ALPHA)
                )
            )
        )
        style.addLayer(
            LineLayer(RANGE_LINE_LAYER_ID, RANGE_SOURCE_ID).withProperties(
                PropertyFactory.lineColor(themeColor),
                PropertyFactory.lineWidth(1.5f)
            )
        )

        // The recorded position stays visible as a small dot in the middle.
        style.addSource(GeoJsonSource(ORIGIN_SOURCE_ID, pickFeature(origin)))
        style.addLayer(
            CircleLayer(ORIGIN_LAYER_ID, ORIGIN_SOURCE_ID).withProperties(
                PropertyFactory.circleRadius(ORIGIN_RADIUS),
                PropertyFactory.circleColor(Color.WHITE),
                PropertyFactory.circleStrokeWidth(1.5f),
                PropertyFactory.circleStrokeColor(themeColor)
            )
        )

        style.addSource(GeoJsonSource(PICK_SOURCE_ID, pickFeature(selection)))
        style.addLayer(
            CircleLayer(PICK_LAYER_ID, PICK_SOURCE_ID).withProperties(
                PropertyFactory.circleRadius(PICK_RADIUS),
                PropertyFactory.circleColor(themeColor),
                PropertyFactory.circleStrokeWidth(PICK_STROKE_WIDTH),
                PropertyFactory.circleStrokeColor(Color.WHITE)
            )
        )
    }

    private fun pickFeature(location: CheckInLocation): Feature =
        Feature.fromGeometry(Point.fromLngLat(location.longitude, location.latitude))

    private fun handleMapTap(latLng: LatLng): Boolean {
        val candidate = CheckInLocation(latLng.latitude, latLng.longitude)
        if (!candidate.isValid) return false
        if (!GeoMath.isWithinRange(
                origin.latitude,
                origin.longitude,
                candidate.latitude,
                candidate.longitude,
                RANGE_METERS
            )
        ) {
            toast(R.string.check_in_location_out_of_range)
            return true
        }
        updateSelection(candidate)
        return true
    }

    private fun updateSelection(location: CheckInLocation) {
        selection = location
        updateSelectionLabel()
        mapRef?.style
            ?.getSourceAs<GeoJsonSource>(PICK_SOURCE_ID)
            ?.setGeoJson(pickFeature(location))
    }

    private fun updateSelectionLabel() {
        binding.selectedCoordinates.text = getString(
            R.string.check_in_location_selected,
            String.format(Locale.US, "%.6f, %.6f", selection.latitude, selection.longitude)
        )
    }

    private fun fitRange(map: MapLibreMap) {
        val ring = GeoMath.circleRing(origin.latitude, origin.longitude, RANGE_METERS)
        val builder = LatLngBounds.Builder()
        ring.forEach { (latitude, longitude) ->
            builder.include(LatLng(latitude, longitude))
        }
        runCatching {
            map.moveCamera(
                CameraUpdateFactory.newLatLngBounds(builder.build(), dp(MAP_PADDING_DP))
            )
        }
    }

    private fun confirmSelection() {
        if (!::selection.isInitialized) return
        setResult(
            Activity.RESULT_OK,
            Intent().apply {
                putExtra(EXTRA_RESULT_LATITUDE, selection.latitude)
                putExtra(EXTRA_RESULT_LONGITUDE, selection.longitude)
            }
        )
        finish()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }
}
