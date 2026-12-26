package com.example.dailyrecorder.data

/**
 * A link attached to a diary page. Tags are stored in `<date>.tags`, one line
 * per tag, and are rendered as colored chips under the diary header.
 *
 * The release edition only understands schedule-event tags. Any other line,
 * including `route:` and `checkin:` tags from an imported backup, is kept as an
 * opaque [Raw] line: it is written back unchanged and never interpreted.
 */
sealed interface DiaryTag {

    data class Event(val eventId: String) : DiaryTag

    /** An imported tag this edition does not understand, preserved verbatim. */
    data class Raw(val line: String) : DiaryTag

    fun encode(): String = when (this) {
        is Event -> "event:$eventId"
        is Raw -> line
    }

    companion object {
        fun decode(line: String): DiaryTag? {
            val value = line.trim()
            if (value.isEmpty()) return null
            val separator = value.indexOf(':')
            if (separator <= 0 || separator == value.lastIndex) return null
            val type = value.substring(0, separator)
            val payload = value.substring(separator + 1).trim()
            if (payload.isEmpty()) return null
            return when (type) {
                "event" -> Event(payload)
                else -> Raw(value)
            }
        }
    }
}
