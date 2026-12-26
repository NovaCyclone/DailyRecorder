package com.example.dailyrecorder.ui

import com.example.dailyrecorder.data.ScheduleEvent
import com.example.dailyrecorder.data.ScheduleEventType
import org.junit.Assert.assertEquals
import org.junit.Test

class EventLaneLayoutTest {

    private fun event(id: String, start: Int, end: Int): ScheduleEvent = ScheduleEvent(
        id = id,
        name = id,
        date = "2026-10-23",
        startMinute = start,
        endMinute = end
    )

    @Test
    fun `touching events share one lane`() {
        val placements = EventLaneLayout.place(
            listOf(
                event("a", 9 * 60, 10 * 60),
                event("b", 10 * 60, 11 * 60)
            )
        )

        assertEquals(listOf("a", "b"), placements.map { it.event.id })
        assertEquals(listOf(0, 0), placements.map { it.lane })
        assertEquals(listOf(1, 1), placements.map { it.laneCount })
    }

    @Test
    fun `overlapping events get separate lanes`() {
        val placements = EventLaneLayout.place(
            listOf(
                event("a", 9 * 60, 11 * 60),
                event("b", 10 * 60, 12 * 60)
            )
        )

        assertEquals(listOf(0, 1), placements.map { it.lane })
        assertEquals(listOf(2, 2), placements.map { it.laneCount })
    }

    @Test
    fun `a three way overlap uses three lanes`() {
        val placements = EventLaneLayout.place(
            listOf(
                event("a", 9 * 60, 12 * 60),
                event("b", 9 * 60 + 30, 10 * 60 + 30),
                event("c", 10 * 60, 11 * 60)
            )
        )

        assertEquals(listOf(0, 1, 2), placements.map { it.lane })
        assertEquals(listOf(3, 3, 3), placements.map { it.laneCount })
    }

    @Test
    fun `events with the same start keep their input order`() {
        val placements = EventLaneLayout.place(
            listOf(
                event("first", 9 * 60, 11 * 60),
                event("second", 9 * 60, 10 * 60)
            )
        )

        assertEquals(listOf("first", "second"), placements.map { it.event.id })
        assertEquals(listOf(0, 1), placements.map { it.lane })
        assertEquals(listOf(2, 2), placements.map { it.laneCount })
    }

    @Test
    fun `alarms at the same minute get separate lanes`() {
        val first = event("first", 9 * 60, 9 * 60).copy(
            type = ScheduleEventType.ALARM
        )
        val second = event("second", 9 * 60, 9 * 60).copy(
            type = ScheduleEventType.ALARM
        )
        val placements = EventLaneLayout.place(listOf(first, second))

        assertEquals(listOf(0, 1), placements.map { it.lane })
        assertEquals(listOf(2, 2), placements.map { it.laneCount })
    }

    @Test
    fun `an alarm inside a timed event gets its own lane`() {
        val timed = event("timed", 9 * 60, 10 * 60)
        val alarm = event("alarm", 9 * 60 + 30, 9 * 60 + 30).copy(
            type = ScheduleEventType.ALARM
        )
        val placements = EventLaneLayout.place(listOf(timed, alarm))

        assertEquals(listOf("timed", "alarm"), placements.map { it.event.id })
        assertEquals(listOf(0, 1), placements.map { it.lane })
        assertEquals(listOf(2, 2), placements.map { it.laneCount })
    }

    @Test
    fun `minimum visual duration separates short adjacent events`() {
        val placements = EventLaneLayout.place(
            listOf(
                event("short", 9 * 60, 9 * 60 + 5),
                event("next", 9 * 60 + 10, 9 * 60 + 15)
            ),
            minimumDurationMinutes = 30
        )

        assertEquals(listOf("short", "next"), placements.map { it.event.id })
        assertEquals(listOf(0, 1), placements.map { it.lane })
        assertEquals(listOf(2, 2), placements.map { it.laneCount })
    }

    @Test
    fun `separate overlap clusters do not share lane counts`() {
        val placements = EventLaneLayout.place(
            listOf(
                event("a", 9 * 60, 10 * 60),
                event("b", 9 * 60 + 30, 10 * 60 + 30),
                event("c", 11 * 60, 12 * 60)
            )
        )

        assertEquals(listOf("a", "b", "c"), placements.map { it.event.id })
        assertEquals(listOf(0, 1, 0), placements.map { it.lane })
        assertEquals(listOf(2, 2, 1), placements.map { it.laneCount })
    }
}
