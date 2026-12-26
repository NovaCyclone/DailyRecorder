package com.example.dailyrecorder.data

import android.content.Context
import com.example.dailyrecorder.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Stores the important-event classes and the filled occurrences inserted into
 * diaries as one small JSON document:
 *
 * ```
 * <external-files>/important_events/events.json
 *
 * {
 *   "events":    [ { "id": "...", "name": "旅行", "elements": [...] }, ... ],
 *   "instances": [ { "id": "...", "eventId": "...", "values": [...] }, ... ]
 * }
 * ```
 *
 * "events" are the classes/templates; "instances" are the filled occurrences
 * referenced by diary cards. Both live in the same file so one atomic write
 * keeps them consistent.
 */
class ImportantEventRepository private constructor(
    private val rootDirectory: File,
    private val defaultElementNames: List<String>
) {

    companion object {
        private const val FOLDER_NAME = "important_events"
        private const val FILE_NAME = "events.json"

        /** A class can define at most five element variables. */
        const val MAX_ELEMENTS = 5

        const val MAX_ELEMENT_NAME_LENGTH = 20
        const val MAX_EVENT_NAME_LENGTH = 60
        const val MAX_VALUE_LENGTH = 500

        fun from(context: Context): ImportantEventRepository {
            val baseDirectory = context.getExternalFilesDir(null) ?: context.filesDir
            return ImportantEventRepository(
                rootDirectory = File(baseDirectory, FOLDER_NAME),
                defaultElementNames = listOf(
                    context.getString(R.string.important_event_element_time),
                    context.getString(R.string.important_event_element_place),
                    context.getString(R.string.important_event_element_person)
                )
            )
        }

        fun newId(): String = UUID.randomUUID().toString()
    }

    private val newestFirst = compareByDescending<ImportantEvent> { event -> event.updatedAt }
        .thenByDescending { event -> event.createdAt }
        .thenByDescending { event -> event.id }

    private val instanceOrder = compareByDescending<ImportantEventInstance> { instance ->
        instance.createdAt
    }

    val storageDirectory: File
        get() = rootDirectory

    fun eventsFile(): File = File(rootDirectory, FILE_NAME)

    /** Every important-event class, most recently edited first. */
    @Synchronized
    fun events(): List<ImportantEvent> =
        readStore().events.sortedWith(newestFirst)

    @Synchronized
    fun eventById(id: String): ImportantEvent? {
        if (id.isBlank()) return null
        return readStore().events.firstOrNull { event -> event.id == id }
    }

    /** The initial variable names offered for a brand-new class. */
    fun defaultElements(): List<ImportantEventElement> =
        defaultElementNames.map { name ->
            ImportantEventElement(id = newId(), name = name)
        }

    /** Adds or replaces a class with the same id, keeping its instances. */
    @Synchronized
    fun saveEvent(event: ImportantEvent): Boolean {
        val name = event.name.trim().take(MAX_EVENT_NAME_LENGTH)
        if (name.isEmpty()) return false

        val elements = event.elements
            .take(MAX_ELEMENTS)
            .map { element ->
                element.copy(
                    name = element.name.trim().take(MAX_ELEMENT_NAME_LENGTH)
                )
            }
            .filter { element -> element.name.isNotEmpty() }
            .distinctBy { element -> element.name.lowercase(Locale.getDefault()) }

        val now = System.currentTimeMillis()
        val cleaned = event.copy(
            name = name,
            elements = elements,
            createdAt = if (event.createdAt > 0L) event.createdAt else now,
            updatedAt = now
        )

        val store = readStore()
        val previous = store.events.firstOrNull { existing -> existing.id == cleaned.id }
        val keptIds = cleaned.elements.mapTo(mutableSetOf()) { element -> element.id }
        val removedIds = previous?.elements
            ?.filterNot { element -> element.id in keptIds }
            ?.mapTo(mutableSetOf()) { element -> element.id }
            .orEmpty()
        // A deleted element (content) is also removed from every saved
        // occurrence (data) of this class. New elements stay empty because no
        // occurrence has a value with their id yet.
        val instances = if (removedIds.isEmpty()) {
            store.instances
        } else {
            store.instances.map { instance ->
                if (instance.eventId == cleaned.id) {
                    instance.copy(
                        values = instance.values.filterNot { value ->
                            value.elementId in removedIds
                        }
                    )
                } else {
                    instance
                }
            }
        }
        val updated = store.events.filterNot { existing -> existing.id == cleaned.id } + cleaned
        return writeStore(store.copy(events = updated, instances = instances))
    }

    /**
     * Deletes the class definition. Occurrences already inserted in diaries are
     * kept, because they contain the user's filled-in values.
     */
    @Synchronized
    fun deleteEvent(id: String): Boolean {
        if (id.isBlank()) return false
        val store = readStore()
        if (store.events.none { event -> event.id == id }) return true
        return writeStore(
            store.copy(events = store.events.filterNot { event -> event.id == id })
        )
    }

    /**
     * Saves a filled occurrence of [event]. Blank values are dropped from the
     * snapshot; the class name and element names are copied into the instance.
     */
    @Synchronized
    fun createInstance(
        event: ImportantEvent,
        values: List<ImportantEventValue>
    ): ImportantEventInstance? {
        val instance = ImportantEventInstance(
            id = newId(),
            eventId = event.id,
            eventName = event.name.trim().take(MAX_EVENT_NAME_LENGTH),
            values = values,
            createdAt = System.currentTimeMillis()
        )
        return if (saveInstance(instance)) instance else null
    }

    /** Adds or replaces an occurrence; used when editing a diary card. */
    @Synchronized
    fun saveInstance(instance: ImportantEventInstance): Boolean {
        val id = instance.id.trim()
        if (id.isEmpty()) return false

        val cleanedValues = instance.values
            .take(MAX_ELEMENTS)
            .map { value ->
                value.copy(
                    elementName = value.elementName.trim(),
                    value = value.value.trim().take(MAX_VALUE_LENGTH)
                )
            }
            .filter { value -> value.value.isNotEmpty() }
        val cleaned = instance.copy(
            id = id,
            eventName = instance.eventName.trim().take(MAX_EVENT_NAME_LENGTH),
            values = cleanedValues
        )

        val store = readStore()
        val updated = store.instances
            .filterNot { existing -> existing.id == cleaned.id } + cleaned
        return writeStore(store.copy(instances = updated))
    }

    @Synchronized
    fun instanceById(id: String): ImportantEventInstance? {
        if (id.isBlank()) return null
        return readStore().instances.firstOrNull { instance -> instance.id == id }
    }

    /** Filled occurrences of one important-event class. */
    @Synchronized
    fun instancesForEvent(eventId: String): List<ImportantEventInstance> {
        if (eventId.isBlank()) return emptyList()
        return readStore().instances.filter { instance -> instance.eventId == eventId }
    }

    @Synchronized
    fun deleteInstance(id: String): Boolean {
        if (id.isBlank()) return false
        val store = readStore()
        if (store.instances.none { instance -> instance.id == id }) return true
        return writeStore(
            store.copy(
                instances = store.instances.filterNot { instance -> instance.id == id }
            )
        )
    }

    /**
     * Merge-imports another app's important_events folder without deleting the
     * classes or occurrences already in this app.
     *
     * This is used by the "共存" backup mode: an existing diary's card must
     * keep resolving even when the backup does not contain that occurrence.
     * On an id collision the local copy wins, matching the coexist rule of
     * not overwriting existing user data.
     */
    @Synchronized
    fun mergeFromFolder(folder: File): Boolean {
        val source = File(folder, FILE_NAME)
        if (!source.isFile) return true

        val staged = readStoreFile(source) ?: return false
        if (staged.events.isEmpty() && staged.instances.isEmpty()) return true

        val current = readStore()
        val eventIds = current.events.mapTo(mutableSetOf()) { event -> event.id }
        val instanceIds = current.instances.mapTo(mutableSetOf()) { instance -> instance.id }
        val merged = Store(
            events = current.events + staged.events.filterNot { event -> event.id in eventIds },
            instances = current.instances +
                staged.instances.filterNot { instance -> instance.id in instanceIds }
        )
        return writeStore(merged)
    }

    // ---------------------------------------------------------------------
    // JSON
    // ---------------------------------------------------------------------

    private data class Store(
        val events: List<ImportantEvent>,
        val instances: List<ImportantEventInstance>
    )

    private fun readStore(): Store =
        readStoreFile(eventsFile()) ?: Store(emptyList(), emptyList())

    /** Null means the file exists but could not be parsed. */
    private fun readStoreFile(file: File): Store? {
        if (!file.isFile) return Store(emptyList(), emptyList())
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        if (text.isBlank()) return Store(emptyList(), emptyList())

        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val events = root.optJSONArray("events")
            ?.let(::parseEvents)
            .orEmpty()
        val instances = root.optJSONArray("instances")
            ?.let(::parseInstances)
            .orEmpty()
        return Store(events, instances)
    }

    private fun parseEvents(array: JSONArray): List<ImportantEvent> =
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id").trim().ifEmpty { "event-$index" }
            val name = item.optString("name").trim().take(MAX_EVENT_NAME_LENGTH)
            if (name.isEmpty()) return@mapNotNull null
            // Layouts written by the earlier, instance-based format kept their
            // values in "values" and had no "elements"; ignore those entries.
            if (!item.has("elements") && item.has("values")) return@mapNotNull null

            val elements = item.optJSONArray("elements")
                ?.let(::parseElements)
                .orEmpty()
                .take(MAX_ELEMENTS)

            ImportantEvent(
                id = id,
                name = name,
                elements = elements,
                createdAt = item.optLong("createdAt", 0L),
                updatedAt = item.optLong("updatedAt", item.optLong("createdAt", 0L))
            )
        }

    private fun parseElements(array: JSONArray): List<ImportantEventElement> =
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val name = item.optString("name").trim().take(MAX_ELEMENT_NAME_LENGTH)
            if (name.isEmpty()) return@mapNotNull null
            val id = item.optString("id").trim().ifEmpty { "element-$index" }
            ImportantEventElement(
                id = id,
                name = name,
                visible = item.optBoolean("visible", true)
            )
        }.distinctBy { element -> element.id }

    private fun parseInstances(array: JSONArray): List<ImportantEventInstance> =
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id").trim().ifEmpty { "instance-$index" }
            val eventId = item.optString("eventId").trim()
            val eventName = item.optString("eventName").trim().take(MAX_EVENT_NAME_LENGTH)
            if (eventName.isEmpty() && eventId.isEmpty()) return@mapNotNull null

            val values = item.optJSONArray("values")?.let { valueArray ->
                (0 until valueArray.length()).mapNotNull { valueIndex ->
                    val valueItem = valueArray.optJSONObject(valueIndex)
                        ?: return@mapNotNull null
                    val elementId = valueItem.optString("elementId").trim()
                    if (elementId.isEmpty()) return@mapNotNull null
                    ImportantEventValue(
                        elementId = elementId,
                        elementName = valueItem.optString("elementName").trim(),
                        value = valueItem.optString("value")
                            .trim()
                            .take(MAX_VALUE_LENGTH)
                    )
                }.take(MAX_ELEMENTS)
            }.orEmpty()

            ImportantEventInstance(
                id = id,
                eventId = eventId,
                eventName = eventName,
                values = values,
                createdAt = item.optLong("createdAt", 0L)
            )
        }

    private fun writeStore(store: Store): Boolean = runCatching {
        if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return false

        val root = JSONObject().apply {
            put("version", 2)
            put(
                "events",
                JSONArray().apply {
                    store.events.sortedWith(newestFirst).forEach { event ->
                        put(JSONObject().apply {
                            put("id", event.id)
                            put("name", event.name)
                            put("createdAt", event.createdAt)
                            put("updatedAt", event.updatedAt)
                            put(
                                "elements",
                                JSONArray().apply {
                                    event.elements.take(MAX_ELEMENTS).forEach { element ->
                                        put(JSONObject().apply {
                                            put("id", element.id)
                                            put("name", element.name)
                                            put("visible", element.visible)
                                        })
                                    }
                                }
                            )
                        })
                    }
                }
            )
            put(
                "instances",
                JSONArray().apply {
                    store.instances.sortedWith(instanceOrder).forEach { instance ->
                        put(JSONObject().apply {
                            put("id", instance.id)
                            put("eventId", instance.eventId)
                            put("eventName", instance.eventName)
                            put("createdAt", instance.createdAt)
                            put(
                                "values",
                                JSONArray().apply {
                                    instance.values.take(MAX_ELEMENTS).forEach { value ->
                                        put(JSONObject().apply {
                                            put("elementId", value.elementId)
                                            put("elementName", value.elementName)
                                            put("value", value.value)
                                        })
                                    }
                                }
                            )
                        })
                    }
                }
            )
        }

        val target = eventsFile()
        val temp = File(rootDirectory, "$FILE_NAME.tmp")
        temp.writeText(root.toString(2), Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        true
    }.getOrDefault(false)
}
