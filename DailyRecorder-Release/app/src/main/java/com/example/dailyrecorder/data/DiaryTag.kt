package com.example.dailyrecorder.data

/**
 * A link attached to a diary page. Tags are stored in `<date>.tags`, one line
 * per tag. Schedule events are rendered as chips under the diary header; an
 * important event is rendered as a card.
 *
 * This edition has no check-in or route feature. Any other line, including
 * `checkin:` and `route:` tags from an imported backup, is kept as an opaque
 * [Raw] line: it is written back unchanged and never interpreted.
 */
sealed interface DiaryTag {

    data class Event(val eventId: String) : DiaryTag

    /** A filled important-event occurrence, inserted into the diary as a card. */
    data class ImportantEvent(val instanceId: String) : DiaryTag

    /** An imported tag this edition does not understand, preserved verbatim. */
    data class Raw(val line: String) : DiaryTag

    fun encode(): String = when (this) {
        is Event -> "event:$eventId"
        is ImportantEvent -> "important:$instanceId"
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
                "important" -> ImportantEvent(payload)
                else -> Raw(value)
            }
        }
    }
}
