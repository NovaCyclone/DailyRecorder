package com.example.dailyrecorder.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/**
 * One rectangular area on the home screen's invisible grid.
 *
 * [entry] is null while the user is still drawing/connecting areas in the
 * editor.
 */
data class HomeRegion(
    val col: Int,
    val row: Int,
    val colSpan: Int,
    val rowSpan: Int,
    val entry: HomeEntry? = null
) {
    val cells: List<Pair<Int, Int>>
        get() = buildList {
            for (column in col until col + colSpan) {
                for (line in row until row + rowSpan) {
                    add(column to line)
                }
            }
        }

    fun overlaps(other: HomeRegion): Boolean {
        if (col + colSpan <= other.col || other.col + other.colSpan <= col) return false
        if (row + rowSpan <= other.row || other.row + other.rowSpan <= row) return false
        return true
    }
}

/** Saved home screen state: selected entries, areas and text visibility. */
data class HomeLayout(
    val entries: List<HomeEntry>,
    val regions: List<HomeRegion>,
    val showText: Boolean = true
)

/**
 * Persists the home layout in SharedPreferences. Invalid or incomplete data
 * falls back to a simple full-width stack for the selected entries.
 */
object HomeLayoutStore {

    const val COLUMNS = 3
    const val ROWS = 6

    private const val PREFS_NAME = "home_layout"
    private const val KEY_ENTRIES = "entries"
    private const val KEY_REGIONS = "regions"
    private const val KEY_SHOW_TEXT = "show_text"

    fun load(context: Context): HomeLayout {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedEntries = prefs.getString(KEY_ENTRIES, null)
        val selected = if (storedEntries == null) {
            HomeEntry.values().toList()
        } else {
            storedEntries.split(',')
                .mapNotNull { id -> HomeEntry.fromId(id) }
                .distinct()
                .ifEmpty { HomeEntry.values().toList() }
        }
        val showText = prefs.getBoolean(KEY_SHOW_TEXT, true)
        val storedRegions = parseRegions(prefs.getString(KEY_REGIONS, null))
        val valid = storedRegions?.let { regions -> validateRegions(selected, regions) }
        return if (valid != null) {
            HomeLayout(selected, valid, showText)
        } else {
            HomeLayout(selected, defaultRegions(selected), showText)
        }
    }

    fun save(context: Context, layout: HomeLayout) {
        val entries = JSONArray()
        layout.entries.forEach { entry -> entries.put(entry.id) }

        val regions = JSONArray()
        layout.regions.forEach { region ->
            val entry = region.entry ?: return@forEach
            regions.put(JSONObject().apply {
                put("entry", entry.id)
                put("col", region.col)
                put("row", region.row)
                put("colSpan", region.colSpan)
                put("rowSpan", region.rowSpan)
            })
        }

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putString(KEY_ENTRIES, layout.entries.joinToString(",") { it.id })
                putString(KEY_REGIONS, regions.toString())
                putBoolean(KEY_SHOW_TEXT, layout.showText)
            }
    }

    /** Returns a validated copy, or null when the regions are incomplete. */
    fun validateRegions(
        entries: List<HomeEntry>,
        regions: List<HomeRegion>
    ): List<HomeRegion>? {
        if (entries.isEmpty() || regions.size != entries.size) return null
        if (regions.any { region ->
                region.colSpan <= 0 ||
                    region.rowSpan <= 0 ||
                    region.col < 0 ||
                    region.row < 0 ||
                    region.col + region.colSpan > COLUMNS ||
                    region.row + region.rowSpan > ROWS
            }
        ) {
            return null
        }
        if (regions.any { region -> region.entry == null || region.entry !in entries }) {
            return null
        }
        if (regions.mapNotNull { region -> region.entry }.distinct().size != entries.size) {
            return null
        }
        if (regions.any { first ->
                regions.any { second -> first !== second && first.overlaps(second) }
            }
        ) {
            return null
        }
        return regions.toList()
    }

    /** Simple fallback: a desktop-like arrangement for every selected entry. */
    fun defaultRegions(entries: List<HomeEntry>): List<HomeRegion> {
        if (entries.isEmpty()) return emptyList()
        // The shipped desktop: the diary card beside the accounting card, then
        // the long note next to the larger schedule card. The bottom two rows
        // stay empty.
        if (entries.size == HomeEntry.values().size) {
            return entries.map { entry -> desktopRegion(entry) }
        }

        val base = ROWS / entries.size
        val extra = ROWS % entries.size
        var row = 0
        return entries.mapIndexed { index, entry ->
            val span = (base + if (index < extra) 1 else 0).coerceAtLeast(1)
            HomeRegion(
                col = 0,
                row = row,
                colSpan = COLUMNS,
                rowSpan = span,
                entry = entry
            ).also { row += span }
        }
    }

    /** Fixed desktop position of each entry when the whole desktop is shown. */
    private fun desktopRegion(entry: HomeEntry): HomeRegion = when (entry) {
        HomeEntry.DIARY -> HomeRegion(0, 0, 2, 2, entry)
        HomeEntry.ACCOUNTING -> HomeRegion(2, 0, 1, 2, entry)
        HomeEntry.LONG_NOTE -> HomeRegion(0, 2, 1, 2, entry)
        HomeEntry.SCHEDULE -> HomeRegion(1, 2, 2, 2, entry)
    }

    /**
     * Reads the saved areas. Returns null for layouts written before the motto
     * area was removed: they reserved a cell that no longer exists, so the home
     * screen rebuilds its default arrangement instead of leaving a blank row.
     */
    private fun parseRegions(raw: String?): List<HomeRegion>? {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val parsed = mutableListOf<HomeRegion>()
        var hasMottoArea = false
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            if (item.optBoolean("motto", false)) {
                hasMottoArea = true
                continue
            }
            val entry = HomeEntry.fromId(item.optString("entry")) ?: continue
            parsed += HomeRegion(
                col = item.optInt("col", -1),
                row = item.optInt("row", -1),
                colSpan = item.optInt("colSpan", 0),
                rowSpan = item.optInt("rowSpan", 0),
                entry = entry
            )
        }
        return if (hasMottoArea) null else parsed
    }
}
