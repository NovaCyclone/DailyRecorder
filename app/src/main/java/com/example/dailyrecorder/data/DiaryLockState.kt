package com.example.dailyrecorder.data

/**
 * Per-diary visibility.
 *
 *  - NORMAL: plain text, listed everywhere;
 *  - LOCKED: the title stays visible, the body/images are AES-GCM encrypted;
 *  - HIDDEN: title, body and images are encrypted and the entry is omitted
 *    from the diary list and the calendar until the hidden list is revealed.
 */
enum class DiaryLockState {
    NORMAL,
    LOCKED,
    HIDDEN;

    val isProtected: Boolean
        get() = this != NORMAL

    companion object {
        fun fromStored(value: String?): DiaryLockState =
            entries.firstOrNull { state ->
                state.name.equals(value?.trim(), ignoreCase = true)
            } ?: NORMAL
    }
}
