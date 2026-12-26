package com.example.dailyrecorder.data

import com.example.dailyrecorder.R

/** The destinations that can be placed on the home screen. */
enum class HomeEntry(
    val id: String,
    val titleRes: Int,
    val descriptionRes: Int,
    val iconRes: Int
) {
    DIARY(
        id = "diary",
        titleRes = R.string.diary_title,
        descriptionRes = R.string.entry_diary_description,
        iconRes = R.drawable.ic_notebook
    ),
    SCHEDULE(
        id = "schedule",
        titleRes = R.string.schedule_title,
        descriptionRes = R.string.entry_schedule_description,
        iconRes = R.drawable.ic_calendar
    ),
    MAP(
        id = "map",
        titleRes = R.string.map_title,
        descriptionRes = R.string.entry_map_description,
        iconRes = R.drawable.ic_map
    ),
    ACCOUNTING(
        id = "accounting",
        titleRes = R.string.accounting_title,
        descriptionRes = R.string.entry_accounting_description,
        iconRes = R.drawable.ic_accounting
    ),
    LONG_NOTE(
        id = "long_note",
        titleRes = R.string.long_note_title,
        descriptionRes = R.string.entry_long_note_description,
        iconRes = R.drawable.ic_long_note
    ),
    IMPORTANT_EVENT(
        id = "important_event",
        titleRes = R.string.important_event_title,
        descriptionRes = R.string.entry_important_event_description,
        iconRes = R.drawable.ic_star
    ),
    REMEMBER(
        id = "remember",
        titleRes = R.string.remember_title,
        descriptionRes = R.string.entry_remember_description,
        iconRes = R.drawable.ic_book_open
    );

    companion object {
        fun fromId(value: String?): HomeEntry? =
            values().firstOrNull { entry -> entry.id == value }
    }
}
