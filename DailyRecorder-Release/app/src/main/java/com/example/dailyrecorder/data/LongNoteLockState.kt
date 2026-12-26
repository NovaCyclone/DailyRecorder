package com.example.dailyrecorder.data

/**
 * Per-long-note visibility.  Locked notes keep their title visible; hidden
 * notes encrypt the title too and are omitted from the normal list.
 */
enum class LongNoteLockState {
    NORMAL,
    LOCKED,
    HIDDEN;

    val isProtected: Boolean
        get() = this != NORMAL

    companion object {
        fun fromStored(value: String?): LongNoteLockState =
            entries.firstOrNull { state ->
                state.name.equals(value?.trim(), ignoreCase = true)
            } ?: NORMAL
    }
}
