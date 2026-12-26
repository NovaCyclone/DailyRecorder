package com.example.dailyrecorder.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckInSavePolicyTest {

    private val autoPlace = "南京市·鼓楼区·汉口路"

    @Test
    fun `an explicit save keeps a point that only has the resolved place name`() {
        assertTrue(
            CheckInSavePolicy.shouldPersist(
                isNew = true,
                placeName = autoPlace,
                body = "",
                autoPlaceName = autoPlace,
                reason = CheckInSaveReason.EXPLICIT
            )
        )
    }

    @Test
    fun `leaving the editor keeps a point that only has the resolved place name`() {
        assertTrue(
            CheckInSavePolicy.shouldPersist(
                isNew = true,
                placeName = autoPlace,
                body = "",
                autoPlaceName = autoPlace,
                reason = CheckInSaveReason.EXIT
            )
        )
    }

    @Test
    fun `an automatic save does not create a point from the resolved place name alone`() {
        assertFalse(
            CheckInSavePolicy.shouldPersist(
                isNew = true,
                placeName = autoPlace,
                body = "",
                autoPlaceName = autoPlace,
                reason = CheckInSaveReason.AUTO
            )
        )
    }

    @Test
    fun `an explicit save keeps a new point without a name or a note`() {
        assertTrue(
            CheckInSavePolicy.shouldPersist(
                isNew = true,
                placeName = "",
                body = "",
                autoPlaceName = null,
                reason = CheckInSaveReason.EXPLICIT
            )
        )
    }

    @Test
    fun `leaving the editor keeps a new point without a name or a note`() {
        assertTrue(
            CheckInSavePolicy.shouldPersist(
                isNew = true,
                placeName = "",
                body = "",
                autoPlaceName = null,
                reason = CheckInSaveReason.EXIT
            )
        )
    }

    @Test
    fun `an automatic save discards an untouched new check-in`() {
        assertFalse(
            CheckInSavePolicy.shouldPersist(
                isNew = true,
                placeName = "",
                body = "",
                autoPlaceName = null,
                reason = CheckInSaveReason.AUTO
            )
        )
    }

    @Test
    fun `an automatic save keeps a note the user typed`() {
        assertTrue(
            CheckInSavePolicy.shouldPersist(
                isNew = true,
                placeName = autoPlace,
                body = "记录此刻",
                autoPlaceName = autoPlace,
                reason = CheckInSaveReason.AUTO
            )
        )
    }

    @Test
    fun `an explicit save keeps a point whose name the user typed and has no note`() {
        assertTrue(
            CheckInSavePolicy.shouldPersist(
                isNew = true,
                placeName = "太湖1",
                body = "",
                autoPlaceName = null,
                reason = CheckInSaveReason.EXPLICIT
            )
        )
    }

    @Test
    fun `clearing an existing point still deletes it on save`() {
        assertFalse(
            CheckInSavePolicy.shouldPersist(
                isNew = false,
                placeName = "",
                body = "",
                autoPlaceName = autoPlace,
                reason = CheckInSaveReason.EXPLICIT
            )
        )
    }

    @Test
    fun `clearing an existing point still deletes it on exit`() {
        assertFalse(
            CheckInSavePolicy.shouldPersist(
                isNew = false,
                placeName = "",
                body = "",
                autoPlaceName = null,
                reason = CheckInSaveReason.EXIT
            )
        )
    }

    @Test
    fun `an existing named point is written on every save`() {
        assertTrue(
            CheckInSavePolicy.shouldPersist(
                isNew = false,
                placeName = autoPlace,
                body = "",
                autoPlaceName = autoPlace,
                reason = CheckInSaveReason.AUTO
            )
        )
    }
}
