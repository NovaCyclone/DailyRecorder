package com.example.dailyrecorder.data

import com.example.dailyrecorder.R

/** The four destinations that can be placed on the home screen. */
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
    );

    companion object {
        fun fromId(value: String?): HomeEntry? =
            values().firstOrNull { entry -> entry.id == value }
    }
}
