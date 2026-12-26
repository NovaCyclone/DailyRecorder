package com.example.dailyrecorder.data

/**
 * A link attached to a diary page. Tags are stored in `<date>.tags`, one line
 * per tag. Schedule events, check-ins and routes are rendered as chips under
 * the diary header; an important event is rendered as a card.
 */
sealed interface DiaryTag {

    data class Event(val eventId: String) : DiaryTag

    data class CheckIn(val checkInId: String) : DiaryTag

    /** A filled important-event occurrence, inserted into the diary as a card. */
    data class ImportantEvent(val instanceId: String) : DiaryTag

    /** A whole day's route, shown as one chip instead of individual points. */
    data class Route(val date: String) : DiaryTag

    fun encode(): String = when (this) {
        is Event -> "event:$eventId"
        is CheckIn -> "checkin:$checkInId"
        is ImportantEvent -> "important:$instanceId"
        is Route -> "route:$date"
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
                "checkin" -> CheckIn(payload)
                "important" -> ImportantEvent(payload)
                "route" -> Route(payload)
                else -> null
            }
        }
    }
}
