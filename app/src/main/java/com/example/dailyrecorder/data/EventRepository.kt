package com.example.dailyrecorder.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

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

    /**
     * Merges another schedule folder (events and custom ringtones) into this
     * one. The local events are never overwritten: identical events are
     * skipped, an id collision with different content gets a fresh id, and an
     * incoming alarm that collides with a local alarm at the same date/time is
     * dropped because two different alarms must not ring at that time.
     */
    @Synchronized
    fun mergeFromFolder(folder: File): Boolean {
        if (!folder.isDirectory) return true
        val sourceFile = File(folder, FILE_NAME)
        if (!sourceFile.isFile) return true
        val incoming = readEvents(sourceFile)
        if (incoming.isEmpty()) return true

        val current = readAll()
        val merged = current.toMutableList()
        val appAlarmSlots = current
            .filter { event -> event.type == ScheduleEventType.ALARM }
            .mapTo(mutableSetOf()) { event -> event.date to event.startMinute }
        val ringtoneNames = mutableMapOf<String, String>()

        for (source in incoming) {
            val duplicate = merged.firstOrNull { existing ->
                sameEventContent(existing, source) &&
                    !ringtoneDiffers(folder, source, existing)
            }
            if (duplicate != null) {
                copyMissingRingtone(folder, source)
                continue
            }
            if (source.type == ScheduleEventType.ALARM &&
                (source.date to source.startMinute) in appAlarmSlots
            ) {
                continue
            }
            var imported = source
            if (merged.any { existing -> existing.id == imported.id }) {
                imported = imported.copy(id = newEventId(merged))
            }
            imported = importRingtone(folder, imported, ringtoneNames)
            merged += imported
        }

        if (merged.size == current.size) return true
        return writeAll(merged)
    }

    private fun sameEventContent(a: ScheduleEvent, b: ScheduleEvent): Boolean =
        a.name == b.name &&
            a.date == b.date &&
            a.startMinute == b.startMinute &&
            a.endMinute == b.endMinute &&
            a.note == b.note &&
            a.type == b.type &&
            a.color == b.color &&
            a.ringtone == b.ringtone &&
            a.ringtoneName == b.ringtoneName

    private fun ringtoneDiffers(
        sourceFolder: File,
        source: ScheduleEvent,
        target: ScheduleEvent
    ): Boolean {
        val sourceName = ScheduleRingtone.customFileName(source.ringtone) ?: return false
        val targetName = ScheduleRingtone.customFileName(target.ringtone) ?: return true
        if (sourceName != targetName) return true
        val sourceFile = File(File(sourceFolder, "ringtones"), sourceName)
        if (!sourceFile.isFile) return false
        val targetFile = File(File(rootDirectory, "ringtones"), targetName)
        if (!targetFile.isFile) return false
        return !runCatching {
            targetFile.readBytes().contentEquals(sourceFile.readBytes())
        }.getOrDefault(true)
    }

    private fun copyMissingRingtone(sourceFolder: File, event: ScheduleEvent) {
        val name = ScheduleRingtone.customFileName(event.ringtone) ?: return
        if (!isSafeFileName(name)) return
        val source = File(File(sourceFolder, "ringtones"), name)
        val target = File(File(rootDirectory, "ringtones"), name)
        if (!source.isFile || target.exists()) return
        val parent = target.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs()) return
        runCatching { source.copyTo(target, overwrite = false) }
    }

    private fun newEventId(existing: List<ScheduleEvent>): String {
        while (true) {
            val candidate = UUID.randomUUID().toString()
            if (existing.none { event -> event.id == candidate }) return candidate
        }
    }

    private fun importRingtone(
        sourceFolder: File,
        event: ScheduleEvent,
        importedNames: MutableMap<String, String>
    ): ScheduleEvent {
        val sourceName = ScheduleRingtone.customFileName(event.ringtone) ?: return event
        val targetName = importedNames.getOrPut(sourceName) {
            copyRingtone(sourceFolder, sourceName)
        }
        return if (targetName == sourceName) {
            event
        } else {
            event.copy(ringtone = ScheduleRingtone.custom(targetName))
        }
    }

    private fun copyRingtone(sourceFolder: File, sourceName: String): String {
        if (!isSafeFileName(sourceName)) return sourceName
        val source = File(File(sourceFolder, "ringtones"), sourceName)
        if (!source.isFile) return sourceName
        val targetDir = File(rootDirectory, "ringtones")
        var targetName = sourceName
        var target = File(targetDir, targetName)
        if (target.isFile) {
            val same = runCatching {
                target.readBytes().contentEquals(source.readBytes())
            }.getOrDefault(false)
            if (same) return sourceName
            val extension = sourceName.substringAfterLast('.', "")
            do {
                targetName = "ringtone-import-${UUID.randomUUID()}" +
                    if (extension.isEmpty()) "" else ".$extension"
                target = File(targetDir, targetName)
            } while (target.exists())
        }
        if (!targetDir.exists() && !targetDir.mkdirs()) return sourceName
        val copied = runCatching {
            source.copyTo(target, overwrite = false)
            true
        }.getOrDefault(false)
        return if (copied) targetName else sourceName
    }

    private fun isSafeFileName(name: String): Boolean =
        name.isNotBlank() &&
            name == File(name).name &&
            !name.contains('\\') &&
            !name.startsWith(".")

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

    private fun readAll(): List<ScheduleEvent> = readEvents(eventsFile())

    private fun readEvents(file: File): List<ScheduleEvent> {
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
