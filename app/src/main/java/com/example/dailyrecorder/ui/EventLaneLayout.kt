package com.example.dailyrecorder.ui

import com.example.dailyrecorder.data.ScheduleEvent
import kotlin.math.max

/** Position of an event inside a day column, including overlap lanes. */
data class EventPlacement(
    val event: ScheduleEvent,
    val lane: Int,
    val laneCount: Int
)

/**
 * Assigns overlapping events to separate horizontal lanes so blocks never hide
 * each other. Events that merely touch (one ends when the next starts) are kept
 * in the same lane.
 */
object EventLaneLayout {

    fun place(
        events: List<ScheduleEvent>,
        minimumDurationMinutes: Int = 0
    ): List<EventPlacement> {
        if (events.isEmpty()) return emptyList()

        // Stable sort: equal start times keep their input (insertion) order,
        // so the event added first is placed in the leftmost lane.
        val sorted = events.sortedBy { event -> event.startMinute }
        val result = mutableListOf<EventPlacement>()
        var clusterStart = 0

        while (clusterStart < sorted.size) {
            var clusterEnd = effectiveEnd(sorted[clusterStart], minimumDurationMinutes)
            var clusterStop = clusterStart + 1
            while (clusterStop < sorted.size &&
                sorted[clusterStop].startMinute < clusterEnd
            ) {
                clusterEnd = max(
                    clusterEnd,
                    effectiveEnd(sorted[clusterStop], minimumDurationMinutes)
                )
                clusterStop++
            }

            val laneEnds = mutableListOf<Int>()
            val assignments = mutableListOf<Pair<ScheduleEvent, Int>>()
            for (index in clusterStart until clusterStop) {
                val event = sorted[index]
                val eventEnd = effectiveEnd(event, minimumDurationMinutes)
                var lane = laneEnds.indexOfFirst { end -> end <= event.startMinute }
                if (lane < 0) {
                    lane = laneEnds.size
                    laneEnds.add(eventEnd)
                } else {
                    laneEnds[lane] = eventEnd
                }
                assignments += event to lane
            }

            val laneCount = max(1, laneEnds.size)
            assignments.forEach { (event, lane) ->
                result += EventPlacement(event, lane, laneCount)
            }
            clusterStart = clusterStop
        }

        return result
    }

    /**
     * Marks (alarms) have no duration. Giving them one minute of layout height
     * makes several alarms at the same minute occupy separate lanes instead of
     * drawing on top of each other.
     */
    private fun effectiveEnd(event: ScheduleEvent, minimumDurationMinutes: Int): Int {
        val rawEnd = if (event.endMinute <= event.startMinute) {
            event.startMinute + 1
        } else {
            event.endMinute
        }
        return max(
            rawEnd,
            event.startMinute + minimumDurationMinutes
        ).coerceAtMost(24 * 60)
    }
}
