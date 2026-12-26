package com.example.dailyrecorder.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleRingtoneTest {

    @Test
    fun `empty value means the system default alarm`() {
        assertTrue(ScheduleRingtone.isDefault(""))
        assertTrue(ScheduleRingtone.isDefault("   "))
        assertFalse(ScheduleRingtone.isSilent(""))
        assertNull(ScheduleRingtone.systemUri(""))
        assertNull(ScheduleRingtone.customFileName(""))
    }

    @Test
    fun `silent value is recognised`() {
        assertTrue(ScheduleRingtone.isSilent(ScheduleRingtone.SILENT))
        assertFalse(ScheduleRingtone.isDefault(ScheduleRingtone.SILENT))
    }

    @Test
    fun `system encoding round trips`() {
        val value = ScheduleRingtone.system("content://settings/system/alarm_1")
        assertTrue(ScheduleRingtone.isSystem(value))
        assertFalse(ScheduleRingtone.isCustom(value))
        assertEquals(
            "content://settings/system/alarm_1",
            ScheduleRingtone.systemUri(value)
        )
    }

    @Test
    fun `custom encoding round trips`() {
        val value = ScheduleRingtone.custom("ringtone-123.mp3")
        assertTrue(ScheduleRingtone.isCustom(value))
        assertFalse(ScheduleRingtone.isSystem(value))
        assertEquals("ringtone-123.mp3", ScheduleRingtone.customFileName(value))
    }

    @Test
    fun `unknown values are treated as default`() {
        assertFalse(ScheduleRingtone.isSystem("content://settings/system/alarm_1"))
        assertFalse(ScheduleRingtone.isCustom("ringtone-123.mp3"))
        assertNull(ScheduleRingtone.customFileName("silent"))
        assertNull(ScheduleRingtone.systemUri("custom:ringtone.mp3"))
    }
}
