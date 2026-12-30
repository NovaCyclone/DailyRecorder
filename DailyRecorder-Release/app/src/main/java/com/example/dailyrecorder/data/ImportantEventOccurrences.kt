package com.example.dailyrecorder.data

/**
 * Finds the diaries that contain a filled occurrence of one important-event
 * class.
 *
 * A diary stores `important:<instanceId>` tags; instances know their class id.
 * The helper maps the class to its instance ids once and then scans the diary
 * tags, so callers never have to join the two files themselves.
 */
object ImportantEventOccurrences {

    /** Diaries containing [eventId], newest date first. */
    fun diaryEntries(
        eventId: String,
        diaryRepository: DiaryRepository,
        importantEventRepository: ImportantEventRepository,
        hiddenCategoryIds: Set<String> = emptySet()
    ): List<DiaryEntry> {
        val instanceIds = instanceIdsFor(eventId, importantEventRepository)
        if (instanceIds.isEmpty()) return emptyList()

        return diaryRepository.listEntries().filter { entry ->
            entry.category?.id !in hiddenCategoryIds &&
                diaryRepository.readTags(entry.date).any { tag ->
                    tag is DiaryTag.ImportantEvent && tag.instanceId in instanceIds
                }
        }
    }

    /** Dates of the diaries containing [eventId]. */
    fun diaryDates(
        eventId: String,
        diaryRepository: DiaryRepository,
        importantEventRepository: ImportantEventRepository,
        hiddenCategoryIds: Set<String> = emptySet()
    ): Set<String> {
        val instanceIds = instanceIdsFor(eventId, importantEventRepository)
        if (instanceIds.isEmpty()) return emptySet()

        return diaryRepository.listDates()
            .filterTo(mutableSetOf()) { date ->
                diaryRepository.readCategory(date)?.id !in hiddenCategoryIds &&
                    diaryRepository.readTags(date).any { tag ->
                        tag is DiaryTag.ImportantEvent && tag.instanceId in instanceIds
                    }
            }
    }

    private fun instanceIdsFor(
        eventId: String,
        importantEventRepository: ImportantEventRepository
    ): Set<String> {
        if (eventId.isBlank()) return emptySet()
        return importantEventRepository.instancesForEvent(eventId)
            .mapTo(mutableSetOf()) { instance -> instance.id }
    }
}
