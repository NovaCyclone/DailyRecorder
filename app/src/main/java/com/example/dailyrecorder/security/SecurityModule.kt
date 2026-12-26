package com.example.dailyrecorder.security

import com.example.dailyrecorder.R

/**
 * The home-screen areas that can require the app password before they open.
 *
 * The flag only controls access to the module's screens. Data that a diary
 * references (a schedule event, a footprint or an important-event card) is
 * still readable from the diary itself, because the diary does not ask for the
 * referenced module's password.
 */
enum class SecurityModule(
    val key: String,
    val titleRes: Int,
    val descriptionRes: Int
) {
    DIARY(
        key = "diary",
        titleRes = R.string.security_module_diary,
        descriptionRes = R.string.security_module_diary_hint
    ),
    SCHEDULE(
        key = "schedule",
        titleRes = R.string.security_module_schedule,
        descriptionRes = R.string.security_module_schedule_hint
    ),
    MAP(
        key = "map",
        titleRes = R.string.security_module_map,
        descriptionRes = R.string.security_module_map_hint
    ),
    ACCOUNTING(
        key = "accounting",
        titleRes = R.string.security_module_accounting,
        descriptionRes = R.string.security_module_accounting_hint
    ),
    LONG_NOTE(
        key = "long_note",
        titleRes = R.string.security_module_long_note,
        descriptionRes = R.string.security_module_long_note_hint
    ),
    IMPORTANT_EVENT(
        key = "important_event",
        titleRes = R.string.security_module_important_event,
        descriptionRes = R.string.security_module_important_event_hint
    );

    companion object {
        fun fromKey(value: String?): SecurityModule? =
            values().firstOrNull { module -> module.key == value }
    }
}
