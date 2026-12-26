package com.example.dailyrecorder.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Stores schedule events as a small JSON array:
 *
 * ```
 * <external-files>/schedule/events.json
 * ```
 *
 * App-specific external storage keeps the file easy to inspect and needs no
 * storage permission.
 */
class EventRepository(private val rootDirectory: File) {

    companion object {
        private const val FOLDER_NAME = "schedule"
        private const val FILE_NAME = "events.json"

        fun from(context: Context): EventRepository {
            val baseDirectory = context.getExternalFilesDir(null) ?: context.filesDir
            return EventRepository(File(baseDirectory, FOLDER_NAME))
        }
    }

    private val eventOrder = compareBy<ScheduleEvent>(
        { event -> event.date },
        { event -> event.startMinute },
        { event -> event.endMinute }
    )

    val storageDirectory: File
        get() = rootDirectory

    fun eventsFile(): File = File(rootDirectory, FILE_NAME)

    @Synchronized
    fun events(): List<ScheduleEvent> = readAll().sortedWith(eventOrder)

    @Synchronized
    fun eventById(id: String): ScheduleEvent? =
        readAll().firstOrNull { event -> event.id == id }

    @Synchronized
    fun allEvents(): List<ScheduleEvent> = readAll().sortedWith(eventOrder)

    @Synchronized
    fun eventsForDate(date: String): List<ScheduleEvent> =
        readAll().filter { event -> event.date == date }.sortedWith(eventOrder)

    /** File names of the custom ringtones still referenced by an event. */
    @Synchronized
    fun customRingtoneFileNames(): Set<String> = readAll()
        .mapNotNull { event -> ScheduleRingtone.customFileName(event.ringtone) }
        .toSet()

    @Synchronized
    fun eventsInMonth(year: Int, month: Int): List<ScheduleEvent> {
        val prefix = String.format(Locale.US, "%04d-%02d-", year, month)
        return readAll()
            .filter { event -> event.date.startsWith(prefix) }
            .sortedWith(eventOrder)
    }

    /** Adds or replaces an event with the same id. */
    @Synchronized
    fun save(event: ScheduleEvent): Boolean = saveAll(listOf(event))

    /**
     * Adds or replaces several events in one write. Used when a repeating event
     * expands into a series of occurrences.
     */
    @Synchronized
    fun saveAll(events: List<ScheduleEvent>): Boolean {
        if (events.isEmpty()) return false
        val cleaned = events.map { event ->
            event.copy(
                name = event.name.trim(),
                note = event.note.trim(),
                color = event.color or 0xFF000000.toInt(),
                updatedAt = System.currentTimeMillis()
            )
        }
        if (cleaned.any { event -> !isValid(event) }) return false

        val all = readAll().toMutableList()
        cleaned.forEach { event ->
            val index = all.indexOfFirst { existing -> existing.id == event.id }
            if (index >= 0) {
                all[index] = event
            } else {
                all += event
            }
        }
        return writeAll(all)
    }

    @Synchronized
    fun delete(id: String): Boolean {
        val all = readAll().toMutableList()
        return if (all.removeAll { event -> event.id == id }) {
            writeAll(all)
        } else {
            true
        }
    }

    private fun isValid(event: ScheduleEvent): Boolean {
        if (event.id.isBlank() || event.name.isBlank() || !DiaryDates.isValid(event.date)) {
            return false
        }
        return when (event.type) {
            ScheduleEventType.TIMED ->
                event.startMinute in 0..1439 &&
                    event.endMinute in (event.startMinute + 1)..1440

            ScheduleEventType.ALARM ->
                event.startMinute in 0..1439 && event.endMinute == event.startMinute

            ScheduleEventType.DEADLINE ->
                event.startMinute in 0..1439 && event.endMinute == event.startMinute

            ScheduleEventType.ALL_DAY ->
                event.startMinute == 0 && event.endMinute == 0
        }
    }

    private fun readAll(): List<ScheduleEvent> {
        val file = eventsFile()
        if (!file.isFile) return emptyList()
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            ?: return emptyList()
        if (text.isBlank()) return emptyList()

        val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            val id = obj.optString("id").trim()
            val name = obj.optString("name").trim()
            val date = obj.optString("date").trim()
            val start = obj.optInt("start", -1)
            val end = obj.optInt("end", -1)
            val type = runCatching {
                ScheduleEventType.valueOf(
                    obj.optString("type", ScheduleEventType.TIMED.name)
                )
            }.getOrDefault(ScheduleEventType.TIMED)

            val event = ScheduleEvent(
                id = id,
                name = name,
                date = date,
                startMinute = start,
                endMinute = end,
                note = obj.optString("note").trim(),
                type = type,
                color = obj.optInt("color", ScheduleEvent.DEFAULT_COLOR) or 0xFF000000.toInt(),
                ringtone = obj.optString("ringtone").trim(),
                ringtoneName = obj.optString("ringtoneName").trim(),
                updatedAt = obj.optLong("updatedAt", 0L)
            )
            if (isValid(event)) event else null
        }
    }

    private fun writeAll(events: List<ScheduleEvent>): Boolean = runCatching {
        rootDirectory.mkdirs()

        val array = JSONArray()
        events.sortedWith(eventOrder).forEach { event ->
            array.put(JSONObject().apply {
                put("id", event.id)
                put("name", event.name)
                put("date", event.date)
                put("start", event.startMinute)
                put("end", event.endMinute)
                put("note", event.note)
                put("type", event.type.name)
                put("color", event.color)
                put("ringtone", event.ringtone)
                put("ringtoneName", event.ringtoneName)
                put("updatedAt", event.updatedAt)
            })
        }

        val target = eventsFile()
        val temp = File(rootDirectory, "$FILE_NAME.tmp")
        temp.writeText(array.toString(2), Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        true
    }.getOrDefault(false)
}
