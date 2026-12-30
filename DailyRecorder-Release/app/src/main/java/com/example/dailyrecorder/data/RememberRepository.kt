package com.example.dailyrecorder.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

/** One content (field) of a remember entry. */
data class RememberContent(
    val id: String,
    val name: String,
    val visible: Boolean = true
)

/** A remember entry: a name plus up to five content fields. */
data class RememberEntry(
    val id: String,
    val name: String,
    val contents: List<RememberContent>,
    val createdAt: Long,
    val updatedAt: Long
)

/** One content value of a remember data row. */
data class RememberDataValue(
    val contentId: String,
    val value: String
)

/**
 * One filled set of values for a remember entry. [reciteCount] counts how many
 * times this data row has been shown on the recite page.
 */
data class RememberData(
    val id: String,
    val entryId: String,
    val values: List<RememberDataValue>,
    val reciteCount: Int,
    val createdAt: Long,
    val remembered: Boolean = false,
    val starred: Boolean = false
)

/** Result of importing spreadsheet rows into one remember entry. */
enum class RememberImportStatus {
    SUCCESS,
    ENTRY_MISSING,
    TOO_MANY_CONTENTS,
    FAILED
}

data class RememberImportOutcome(
    val status: RememberImportStatus,
    val importedData: Int = 0,
    val addedContents: Int = 0
)

/**
 * Stores remember entries and their data in one readable UTF-8 text file:
 *
 * ```
 * <root>/remember.txt
 *
 * [ENTRY]
 * id=...
 * name=...
 * createdAt=...
 * updatedAt=...
 * [CONTENT]
 * id=...
 * name=...
 * visible=true
 * [END_ENTRY]
 *
 * [DATA]
 * id=...
 * entryId=...
 * reciteCount=0
 * createdAt=...
 * [VALUE]
 * contentId=...
 * value=...
 * [END_DATA]
 * ```
 *
 * Newlines in a value are written as `\n`, so every record stays on one line.
 * Older installations used `remember.json`; it is migrated to `remember.txt`
 * on the first read and then removed.
 *
 * Saving an existing entry also applies the content rules to its data:
 * removed contents lose their values in every data row; added contents simply
 * have no value yet, so they show as empty.
 */
class RememberRepository private constructor(private val rootDirectory: File) {

    companion object {
        private const val FOLDER_NAME = "remember"
        private const val FILE_NAME = "remember.txt"
        private const val LEGACY_FILE_NAME = "remember.json"

        const val MAX_CONTENTS = 5
        const val MAX_CONTENT_NAME_LENGTH = 20
        const val MAX_ENTRY_NAME_LENGTH = 60
        const val MAX_VALUE_LENGTH = 500

        fun from(context: Context): RememberRepository {
            val baseDirectory = context.getExternalFilesDir(null) ?: context.filesDir
            return RememberRepository(File(baseDirectory, FOLDER_NAME))
        }

        /** Opens the store at an explicit folder (backup staging / tests). */
        fun fromDirectory(directory: File): RememberRepository =
            RememberRepository(directory)

        fun newId(): String = UUID.randomUUID().toString()
    }

    private val entryOrder = compareByDescending<RememberEntry> { entry -> entry.updatedAt }
        .thenByDescending { entry -> entry.createdAt }
        .thenByDescending { entry -> entry.id }

    private val dataOrder = compareByDescending<RememberData> { data -> data.createdAt }
        .thenByDescending { data -> data.id }

    val storageDirectory: File
        get() = rootDirectory

    fun storageFile(): File = File(rootDirectory, FILE_NAME)

    private fun legacyFile(): File = File(rootDirectory, LEGACY_FILE_NAME)

    @Synchronized
    fun entries(): List<RememberEntry> = readStore().entries.sortedWith(entryOrder)

    @Synchronized
    fun entryById(id: String): RememberEntry? {
        if (id.isBlank()) return null
        return readStore().entries.firstOrNull { entry -> entry.id == id }
    }

    /**
     * Adds or replaces an entry. Removing a content also removes its stored
     * value from every data row of this entry.
     */
    @Synchronized
    fun saveEntry(entry: RememberEntry): Boolean {
        val name = entry.name.trim().take(MAX_ENTRY_NAME_LENGTH)
        if (name.isEmpty()) return false

        val contents = entry.contents
            .take(MAX_CONTENTS)
            .map { content ->
                content.copy(name = content.name.trim().take(MAX_CONTENT_NAME_LENGTH))
            }
            .filter { content -> content.name.isNotEmpty() }
            .distinctBy { content -> content.name.lowercase(Locale.getDefault()) }

        val now = System.currentTimeMillis()
        val cleaned = entry.copy(
            name = name,
            contents = contents,
            createdAt = if (entry.createdAt > 0L) entry.createdAt else now,
            updatedAt = now
        )

        val store = readStore()
        val previous = store.entries.firstOrNull { existing -> existing.id == cleaned.id }
        val keptIds = cleaned.contents.mapTo(mutableSetOf()) { content -> content.id }
        val removedIds = previous?.contents
            ?.filterNot { content -> content.id in keptIds }
            ?.mapTo(mutableSetOf()) { content -> content.id }
            .orEmpty()
        val datas = if (removedIds.isEmpty()) {
            store.datas
        } else {
            store.datas.map { data ->
                if (data.entryId == cleaned.id) {
                    data.copy(
                        values = data.values.filterNot { value ->
                            value.contentId in removedIds
                        }
                    )
                } else {
                    data
                }
            }
        }
        val updated = store.entries.filterNot { existing -> existing.id == cleaned.id } + cleaned
        return writeStore(store.copy(entries = updated, datas = datas))
    }

    /** Deletes an entry together with all of its data rows. */
    @Synchronized
    fun deleteEntry(id: String): Boolean {
        if (id.isBlank()) return false
        val store = readStore()
        if (store.entries.none { entry -> entry.id == id }) return true
        return writeStore(
            store.copy(
                entries = store.entries.filterNot { entry -> entry.id == id },
                datas = store.datas.filterNot { data -> data.entryId == id }
            )
        )
    }

    /** All data rows of one entry, newest first. */
    @Synchronized
    fun datasForEntry(entryId: String): List<RememberData> {
        if (entryId.isBlank()) return emptyList()
        return readStore().datas
            .filter { data -> data.entryId == entryId }
            .sortedWith(dataOrder)
    }

    @Synchronized
    fun dataById(id: String): RememberData? {
        if (id.isBlank()) return null
        return readStore().datas.firstOrNull { data -> data.id == id }
    }

    @Synchronized
    fun addData(entryId: String, values: List<RememberDataValue>): RememberData? {
        if (entryId.isBlank()) return null
        val store = readStore()
        if (store.entries.none { entry -> entry.id == entryId }) return null
        val cleanedValues = values
            .take(MAX_CONTENTS)
            .map { value ->
                value.copy(value = value.value.trim().take(MAX_VALUE_LENGTH))
            }
        val created = RememberData(
            id = newId(),
            entryId = entryId,
            values = cleanedValues,
            reciteCount = 0,
            createdAt = System.currentTimeMillis()
        )
        if (!writeStore(store.copy(datas = store.datas + created))) return null
        return created
    }

    /** Increases the recitation count of [dataId] by one. */
    @Synchronized
    fun incrementReciteCount(dataId: String): Boolean {
        if (dataId.isBlank()) return false
        val store = readStore()
        if (store.datas.none { data -> data.id == dataId }) return false
        val updated = store.datas.map { data ->
            if (data.id == dataId) {
                data.copy(reciteCount = data.reciteCount + 1)
            } else {
                data
            }
        }
        return writeStore(store.copy(datas = updated))
    }

    /** Marks or unmarks a data row as remembered. */
    @Synchronized
    fun setRemembered(dataId: String, remembered: Boolean): Boolean {
        if (dataId.isBlank()) return false
        val store = readStore()
        if (store.datas.none { data -> data.id == dataId }) return false
        val datas = store.datas.map { data ->
            if (data.id == dataId) data.copy(remembered = remembered) else data
        }
        return writeStore(store.copy(datas = datas))
    }

    /** Marks or unmarks a data row as highlighted (yellow star). */
    @Synchronized
    fun setStarred(dataId: String, starred: Boolean): Boolean {
        if (dataId.isBlank()) return false
        val store = readStore()
        if (store.datas.none { data -> data.id == dataId }) return false
        val datas = store.datas.map { data ->
            if (data.id == dataId) data.copy(starred = starred) else data
        }
        return writeStore(store.copy(datas = datas))
    }

    /** Replaces the values of an existing data row, keeping its count and flags. */
    @Synchronized
    fun updateData(dataId: String, values: List<RememberDataValue>): Boolean {
        if (dataId.isBlank()) return false
        val store = readStore()
        val index = store.datas.indexOfFirst { data -> data.id == dataId }
        if (index < 0) return false
        val cleanedValues = values
            .take(MAX_CONTENTS)
            .map { value ->
                value.copy(value = value.value.trim().take(MAX_VALUE_LENGTH))
            }
        val datas = store.datas.toMutableList()
        datas[index] = datas[index].copy(values = cleanedValues)
        return writeStore(store.copy(datas = datas))
    }

    @Synchronized
    fun deleteData(dataId: String): Boolean {
        if (dataId.isBlank()) return false
        val store = readStore()
        if (store.datas.none { data -> data.id == dataId }) return true
        return writeStore(
            store.copy(datas = store.datas.filterNot { data -> data.id == dataId })
        )
    }

    /**
     * Imports spreadsheet rows: [headers] become contents (matched by name to
     * existing contents, new ones are added, existing unmatched contents are
     * kept) and every row becomes a new data row. Existing data is untouched.
     */
    @Synchronized
    fun importRows(
        entryId: String,
        headers: List<String>,
        rows: List<List<String>>
    ): RememberImportOutcome {
        if (entryId.isBlank()) {
            return RememberImportOutcome(RememberImportStatus.ENTRY_MISSING)
        }
        val store = readStore()
        val entry = store.entries.firstOrNull { item -> item.id == entryId }
            ?: return RememberImportOutcome(RememberImportStatus.ENTRY_MISSING)
        val cleanedHeaders = headers.map { header ->
            header.trim().take(MAX_CONTENT_NAME_LENGTH)
        }
        if (cleanedHeaders.isEmpty() || cleanedHeaders.any { header -> header.isEmpty() }) {
            return RememberImportOutcome(RememberImportStatus.FAILED)
        }
        if (cleanedHeaders.map { header -> header.lowercase(Locale.getDefault()) }
                .distinct().size != cleanedHeaders.size
        ) {
            return RememberImportOutcome(RememberImportStatus.FAILED)
        }

        val existingByName = entry.contents.associateBy { content ->
            content.name.lowercase(Locale.getDefault())
        }
        val usedIds = mutableSetOf<String>()
        val updatedContents = mutableListOf<RememberContent>()
        val headerContentIds = mutableListOf<String>()
        var addedContents = 0
        cleanedHeaders.forEach { header ->
            val existing = existingByName[header.lowercase(Locale.getDefault())]
            if (existing != null) {
                if (usedIds.add(existing.id)) updatedContents += existing
                headerContentIds += existing.id
            } else {
                val created = RememberContent(
                    id = newId(),
                    name = header,
                    visible = true
                )
                usedIds += created.id
                updatedContents += created
                headerContentIds += created.id
                addedContents++
            }
        }
        // Contents that are not columns of this file stay in the entry.
        entry.contents.forEach { content ->
            if (usedIds.add(content.id)) updatedContents += content
        }
        if (updatedContents.size > MAX_CONTENTS) {
            return RememberImportOutcome(RememberImportStatus.TOO_MANY_CONTENTS)
        }

        val now = System.currentTimeMillis()
        val updatedEntry = entry.copy(contents = updatedContents, updatedAt = now)
        val newDatas = rows.mapIndexedNotNull { index, row ->
            if (row.all { value -> value.isBlank() }) return@mapIndexedNotNull null
            val values = headerContentIds.mapIndexed { column, contentId ->
                RememberDataValue(
                    contentId = contentId,
                    value = (row.getOrNull(column).orEmpty())
                        .trim()
                        .take(MAX_VALUE_LENGTH)
                )
            }
            RememberData(
                id = newId(),
                entryId = entryId,
                values = values,
                reciteCount = 0,
                createdAt = now - index
            )
        }
        val updatedStore = store.copy(
            entries = store.entries.filterNot { item -> item.id == entryId } + updatedEntry,
            datas = store.datas + newDatas
        )
        if (!writeStore(updatedStore)) {
            return RememberImportOutcome(RememberImportStatus.FAILED)
        }
        return RememberImportOutcome(
            status = RememberImportStatus.SUCCESS,
            importedData = newDatas.size,
            addedContents = addedContents
        )
    }

    /**
     * Merges another remember folder into this one without replacing local
     * entries or data rows. Entries are matched by id first and then by name.
     * Missing content fields are added to the matched entry, and all source
     * rows whose values/counts/flags differ from a local row are appended.
     * If the combined content fields would exceed [MAX_CONTENTS], the source
     * entry is imported as a separate entry instead.
     */
    @Synchronized
    fun mergeFromFolder(folder: File): Boolean {
        if (!folder.isDirectory) return true
        val source = RememberRepository(folder).readStore()
        if (source.entries.isEmpty()) return true

        val current = readStore()
        val entries = current.entries.toMutableList()
        val datas = current.datas.toMutableList()
        val usedEntryIds = entries.mapTo(mutableSetOf()) { entry -> entry.id }
        val usedDataIds = datas.mapTo(mutableSetOf()) { data -> data.id }
        val usedContentIds = entries
            .flatMap { entry -> entry.contents }
            .mapTo(mutableSetOf()) { content -> content.id }
        var changed = false

        for (sourceEntry in source.entries) {
            val sourceDatas = source.datas.filter { data -> data.entryId == sourceEntry.id }
            val matchIndex = entries.indexOfFirst { entry -> entry.id == sourceEntry.id }
                .takeIf { index -> index >= 0 }
                ?: entries.indexOfFirst { entry ->
                    entry.name.equals(sourceEntry.name.trim(), ignoreCase = true)
                }.takeIf { index -> index >= 0 }

            if (matchIndex == null) {
                appendSourceEntry(
                    sourceEntry,
                    sourceDatas,
                    entries,
                    datas,
                    usedEntryIds,
                    usedDataIds,
                    usedContentIds
                )
                changed = true
                continue
            }

            val existing = entries[matchIndex]
            val mergedContents = existing.contents.toMutableList()
            val contentMap = mutableMapOf<String, String>()
            var overflow = false
            for (content in sourceEntry.contents) {
                val matched = mergedContents.firstOrNull { current -> current.id == content.id }
                    ?: mergedContents.firstOrNull { current ->
                        current.name.equals(content.name.trim(), ignoreCase = true)
                    }
                if (matched != null) {
                    contentMap[content.id] = matched.id
                } else if (mergedContents.size < MAX_CONTENTS) {
                    val newId = uniqueId(content.id, usedContentIds)
                    usedContentIds += newId
                    mergedContents += content.copy(id = newId)
                    contentMap[content.id] = newId
                } else {
                    overflow = true
                    break
                }
            }

            if (overflow) {
                appendSourceEntry(
                    sourceEntry,
                    sourceDatas,
                    entries,
                    datas,
                    usedEntryIds,
                    usedDataIds,
                    usedContentIds
                )
                changed = true
                continue
            }

            if (mergedContents != existing.contents) {
                entries[matchIndex] = existing.copy(contents = mergedContents)
                changed = true
            }

            for (data in sourceDatas) {
                val mappedValues = data.values.mapNotNull { value ->
                    val targetContentId = contentMap[value.contentId]
                        ?: return@mapNotNull null
                    RememberDataValue(contentId = targetContentId, value = value.value)
                }
                val candidate = data.copy(
                    id = uniqueId(data.id, usedDataIds),
                    entryId = existing.id,
                    values = mappedValues
                )
                if (datas.none { currentData -> sameData(currentData, candidate) }) {
                    usedDataIds += candidate.id
                    datas += candidate
                    changed = true
                }
            }
        }

        if (!changed) return true
        return writeStore(Store(entries, datas))
    }

    private fun appendSourceEntry(
        sourceEntry: RememberEntry,
        sourceDatas: List<RememberData>,
        entries: MutableList<RememberEntry>,
        datas: MutableList<RememberData>,
        usedEntryIds: MutableSet<String>,
        usedDataIds: MutableSet<String>,
        usedContentIds: MutableSet<String>
    ) {
        val newEntryId = uniqueId(sourceEntry.id, usedEntryIds)
        usedEntryIds += newEntryId
        val contentMap = mutableMapOf<String, String>()
        val contents = sourceEntry.contents.map { content ->
            val newContentId = uniqueId(content.id, usedContentIds)
            usedContentIds += newContentId
            contentMap[content.id] = newContentId
            content.copy(id = newContentId)
        }
        entries += sourceEntry.copy(id = newEntryId, contents = contents)
        sourceDatas.forEach { data ->
            val mappedValues = data.values.mapNotNull { value ->
                val targetContentId = contentMap[value.contentId]
                    ?: return@mapNotNull null
                RememberDataValue(contentId = targetContentId, value = value.value)
            }
            val imported = data.copy(
                id = uniqueId(data.id, usedDataIds),
                entryId = newEntryId,
                values = mappedValues
            )
            usedDataIds += imported.id
            datas += imported
        }
    }

    private fun sameData(a: RememberData, b: RememberData): Boolean {
        if (a.entryId != b.entryId) return false
        if (a.reciteCount != b.reciteCount ||
            a.remembered != b.remembered ||
            a.starred != b.starred
        ) {
            return false
        }
        val aValues = a.values.associate { value -> value.contentId to value.value }
        val bValues = b.values.associate { value -> value.contentId to value.value }
        return aValues == bValues
    }

    private fun uniqueId(base: String, used: MutableSet<String>): String {
        var candidate = base.trim().ifEmpty { newId() }
        if (candidate !in used) return candidate
        do {
            candidate = newId()
        } while (candidate in used)
        return candidate
    }

    // ---------------------------------------------------------------------
    // Text store
    // ---------------------------------------------------------------------

    private data class Store(
        val entries: List<RememberEntry>,
        val datas: List<RememberData>
    )

    private fun readStore(): Store {
        val file = storageFile()
        if (file.isFile) {
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
                ?: return Store(emptyList(), emptyList())
            return parseText(text)
        }

        // Older versions kept everything in remember.json. Convert it once and
        // drop the JSON so the folder contains only the txt store afterwards.
        val legacy = legacyFile()
        if (legacy.isFile) {
            val migrated = readLegacyJson(legacy)
            if (migrated != null && writeStore(migrated)) {
                legacy.delete()
            }
            return migrated ?: Store(emptyList(), emptyList())
        }
        return Store(emptyList(), emptyList())
    }

    private class EntryBuilder {
        var id: String = ""
        var name: String = ""
        var createdAt: Long = 0L
        var updatedAt: Long = 0L
        val contents = mutableListOf<RememberContent>()
    }

    private class ContentBuilder {
        var id: String = ""
        var name: String = ""
        var visible: Boolean = true
    }

    private class DataBuilder {
        var id: String = ""
        var entryId: String = ""
        var reciteCount: Int = 0
        var createdAt: Long = 0L
        var remembered: Boolean = false
        var starred: Boolean = false
        val values = mutableListOf<RememberDataValue>()
    }

    private class ValueBuilder {
        var contentId: String = ""
        var value: String = ""
    }

    private fun parseText(text: String): Store {
        val entries = mutableListOf<RememberEntry>()
        val datas = mutableListOf<RememberData>()
        var entry: EntryBuilder? = null
        var content: ContentBuilder? = null
        var data: DataBuilder? = null
        var value: ValueBuilder? = null

        fun flushContent() {
            val current = content ?: return
            val owner = entry
            val name = current.name.trim().take(MAX_CONTENT_NAME_LENGTH)
            if (owner != null && name.isNotEmpty() && owner.contents.size < MAX_CONTENTS) {
                owner.contents += RememberContent(
                    id = current.id.trim().ifEmpty { "content-${owner.contents.size}" },
                    name = name,
                    visible = current.visible
                )
            }
            content = null
        }

        fun flushValue() {
            val current = value ?: return
            val owner = data
            if (owner != null && current.contentId.isNotBlank()) {
                owner.values += RememberDataValue(
                    contentId = current.contentId.trim(),
                    value = current.value.trim().take(MAX_VALUE_LENGTH)
                )
            }
            value = null
        }

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            if (line.isBlank()) continue
            when (line) {
                "[ENTRY]" -> {
                    entry = EntryBuilder()
                    content = null
                }

                "[CONTENT]" -> {
                    flushContent()
                    content = ContentBuilder()
                }

                "[END_ENTRY]" -> {
                    flushContent()
                    val current = entry
                    val name = current?.name?.trim()?.take(MAX_ENTRY_NAME_LENGTH).orEmpty()
                    if (current != null && name.isNotEmpty()) {
                        val created = current.createdAt
                        entries += RememberEntry(
                            id = current.id.trim().ifEmpty { "entry-${entries.size}" },
                            name = name,
                            contents = current.contents.take(MAX_CONTENTS),
                            createdAt = created,
                            updatedAt = if (current.updatedAt > 0L) {
                                current.updatedAt
                            } else {
                                created
                            }
                        )
                    }
                    entry = null
                }

                "[DATA]" -> {
                    data = DataBuilder()
                    value = null
                }

                "[VALUE]" -> {
                    flushValue()
                    value = ValueBuilder()
                }

                "[END_DATA]" -> {
                    flushValue()
                    val current = data
                    if (current != null &&
                        current.entryId.isNotBlank() &&
                        current.values.size <= MAX_CONTENTS
                    ) {
                        datas += RememberData(
                            id = current.id.trim().ifEmpty { "data-${datas.size}" },
                            entryId = current.entryId.trim(),
                            values = current.values.take(MAX_CONTENTS),
                            reciteCount = current.reciteCount.coerceAtLeast(0),
                            createdAt = current.createdAt,
                            remembered = current.remembered,
                            starred = current.starred
                        )
                    }
                    data = null
                }

                else -> {
                    val separator = line.indexOf('=')
                    if (separator <= 0) continue
                    val key = line.substring(0, separator).trim()
                    val rawValue = line.substring(separator + 1)
                    val parsed = unescapeText(rawValue)
                    when {
                        content != null -> when (key) {
                            "id" -> content?.id = parsed
                            "name" -> content?.name = parsed
                            "visible" -> content?.visible =
                                parsed.trim().toBooleanStrictOrNull() ?: true
                        }

                        value != null -> when (key) {
                            "contentId" -> value?.contentId = parsed
                            "value" -> value?.value = parsed
                        }

                        data != null -> when (key) {
                            "id" -> data?.id = parsed
                            "entryId" -> data?.entryId = parsed
                            "reciteCount" -> data?.reciteCount =
                                parsed.trim().toIntOrNull() ?: 0
                            "createdAt" -> data?.createdAt =
                                parsed.trim().toLongOrNull() ?: 0L
                            "remembered" -> data?.remembered =
                                parsed.trim().toBooleanStrictOrNull() ?: false
                            "starred" -> data?.starred =
                                parsed.trim().toBooleanStrictOrNull() ?: false
                        }

                        entry != null -> when (key) {
                            "id" -> entry?.id = parsed
                            "name" -> entry?.name = parsed
                            "createdAt" -> entry?.createdAt =
                                parsed.trim().toLongOrNull() ?: 0L
                            "updatedAt" -> entry?.updatedAt =
                                parsed.trim().toLongOrNull() ?: 0L
                        }
                    }
                }
            }
        }
        flushContent()
        flushValue()
        return Store(entries, datas)
    }

    private fun writeStore(store: Store): Boolean = runCatching {
        if (!rootDirectory.exists() && !rootDirectory.mkdirs()) return false

        val text = buildString {
            appendLine("version=1")
            store.entries.sortedWith(entryOrder).forEach { entry ->
                appendLine()
                appendLine("[ENTRY]")
                appendLine("id=${escapeText(entry.id)}")
                appendLine("name=${escapeText(entry.name)}")
                appendLine("createdAt=${entry.createdAt}")
                appendLine("updatedAt=${entry.updatedAt}")
                entry.contents.take(MAX_CONTENTS).forEach { content ->
                    appendLine("[CONTENT]")
                    appendLine("id=${escapeText(content.id)}")
                    appendLine("name=${escapeText(content.name)}")
                    appendLine("visible=${content.visible}")
                }
                appendLine("[END_ENTRY]")
            }
            store.datas.sortedWith(dataOrder).forEach { data ->
                appendLine()
                appendLine("[DATA]")
                appendLine("id=${escapeText(data.id)}")
                appendLine("entryId=${escapeText(data.entryId)}")
                appendLine("reciteCount=${data.reciteCount}")
                appendLine("createdAt=${data.createdAt}")
                appendLine("remembered=${data.remembered}")
                appendLine("starred=${data.starred}")
                data.values.take(MAX_CONTENTS).forEach { value ->
                    appendLine("[VALUE]")
                    appendLine("contentId=${escapeText(value.contentId)}")
                    appendLine("value=${escapeText(value.value)}")
                }
                appendLine("[END_DATA]")
            }
        }

        val target = storageFile()
        val temp = File(rootDirectory, "$FILE_NAME.tmp")
        temp.writeText(text, Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        true
    }.getOrDefault(false)

    private fun escapeText(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(ch)
            }
        }
    }

    private fun unescapeText(value: String): String {
        if (!value.contains('\\')) return value
        val result = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val ch = value[index]
            if (ch == '\\' && index + 1 < value.length) {
                when (val next = value[index + 1]) {
                    'n' -> {
                        result.append('\n')
                        index += 2
                        continue
                    }

                    'r' -> {
                        result.append('\r')
                        index += 2
                        continue
                    }

                    '\\' -> {
                        result.append('\\')
                        index += 2
                        continue
                    }

                    else -> {
                        result.append(next)
                        index += 2
                        continue
                    }
                }
            }
            result.append(ch)
            index++
        }
        return result.toString()
    }

    // ---------------------------------------------------------------------
    // Legacy remember.json
    // ---------------------------------------------------------------------

    private fun readLegacyJson(file: File): Store? {
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        if (text.isBlank()) return Store(emptyList(), emptyList())
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val entries = root.optJSONArray("entries")?.let(::parseLegacyEntries).orEmpty()
        val datas = root.optJSONArray("datas")?.let(::parseLegacyDatas).orEmpty()
        return Store(entries, datas)
    }

    private fun parseLegacyEntries(array: JSONArray): List<RememberEntry> =
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id").trim().ifEmpty { "entry-$index" }
            val name = item.optString("name").trim().take(MAX_ENTRY_NAME_LENGTH)
            if (name.isEmpty()) return@mapNotNull null
            val contents = item.optJSONArray("contents")
                ?.let(::parseLegacyContents)
                .orEmpty()
                .take(MAX_CONTENTS)
            RememberEntry(
                id = id,
                name = name,
                contents = contents,
                createdAt = item.optLong("createdAt", 0L),
                updatedAt = item.optLong("updatedAt", item.optLong("createdAt", 0L))
            )
        }

    private fun parseLegacyContents(array: JSONArray): List<RememberContent> =
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val name = item.optString("name").trim().take(MAX_CONTENT_NAME_LENGTH)
            if (name.isEmpty()) return@mapNotNull null
            val id = item.optString("id").trim().ifEmpty { "content-$index" }
            RememberContent(
                id = id,
                name = name,
                visible = item.optBoolean("visible", true)
            )
        }.distinctBy { content -> content.id }

    private fun parseLegacyDatas(array: JSONArray): List<RememberData> =
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id").trim().ifEmpty { "data-$index" }
            val entryId = item.optString("entryId").trim()
            if (entryId.isEmpty()) return@mapNotNull null
            val values = item.optJSONArray("values")?.let { valueArray ->
                (0 until valueArray.length()).mapNotNull { valueIndex ->
                    val valueItem = valueArray.optJSONObject(valueIndex)
                        ?: return@mapNotNull null
                    val contentId = valueItem.optString("contentId").trim()
                    if (contentId.isEmpty()) return@mapNotNull null
                    RememberDataValue(
                        contentId = contentId,
                        value = valueItem.optString("value")
                            .trim()
                            .take(MAX_VALUE_LENGTH)
                    )
                }.take(MAX_CONTENTS)
            }.orEmpty()
            RememberData(
                id = id,
                entryId = entryId,
                values = values,
                reciteCount = item.optInt("reciteCount", 0).coerceAtLeast(0),
                createdAt = item.optLong("createdAt", 0L),
                remembered = item.optBoolean("remembered", false),
                starred = item.optBoolean("starred", false)
            )
        }
}
