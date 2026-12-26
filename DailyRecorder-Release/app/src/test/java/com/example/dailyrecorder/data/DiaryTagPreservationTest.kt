package com.example.dailyrecorder.data

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The release edition does not show check-in or route tags, but an imported
 * `.tags` file must keep those lines byte-for-byte when the diary is saved
 * again.
 */
class DiaryTagPreservationTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun routeAndCheckInTagsSurviveReadAndSave() {
        val date = "2026-10-24"
        val repository = DiaryRepository(temporaryFolder.newFolder("diaries"))
        val originalLines = listOf(
            "route:$date",
            "checkin:$date-1761312345678",
            "event:event-1"
        )

        repository.saveTags(date, originalLines.mapNotNull(DiaryTag::decode))
        assertEquals(originalLines, repository.tagsFile(date).readLines())

        // Opening and saving the diary goes through readTags/saveTags.
        val loaded = repository.readTags(date)
        repository.saveTags(date, loaded)

        assertEquals(originalLines, repository.tagsFile(date).readLines())
        assertEquals(
            listOf(
                DiaryTag.Raw("route:$date"),
                DiaryTag.Raw("checkin:$date-1761312345678"),
                DiaryTag.Event("event-1")
            ),
            loaded
        )
    }
}
