package com.example.dailyrecorder.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Stores the custom draw rules in `documents/fortune/logics.json` and gives
 * every rule its own prompt txt.
 *
 * The first run seeds the rule the app used to hard-code: diaries over 500
 * words join `wordcount1.txt` with weight 5 against the weight 1 of `main.txt`.
 * Configs written by the previous flat-condition format are migrated while
 * loading.
 */
class FortuneLogicStore(private val fortuneStore: FortuneStore) {

    companion object {
        const val CONFIG_FILE_NAME = "logics.json"
        const val DEFAULT_FILE_NAME = "wordcount1.txt"
        const val DEFAULT_WORD_COUNT = 500.0
        const val DEFAULT_WEIGHT = 5
        const val MAX_WEIGHT = 100000

        private const val DEFAULT_PROMPTS = "字数1\n字数2\n字数3"

        fun from(context: Context): FortuneLogicStore =
            FortuneLogicStore(FortuneStore.from(context))
    }

    val store: FortuneStore
        get() = fortuneStore

    fun configFile(): File = fortuneStore.fileFor(CONFIG_FILE_NAME)

    /** All saved rules, in creation order. */
    fun load(): List<FortuneLogic> {
        val file = configFile()
        if (!file.isFile) return emptyList()
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            ?: return emptyList()
        if (text.isBlank()) return emptyList()
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            decode(obj)
        }
    }

    /** Writes the whole rule list; an empty list is stored as `[]`. */
    fun save(logics: List<FortuneLogic>): Boolean {
        val array = JSONArray()
        logics.forEach { logic -> array.put(encode(logic)) }
        return runCatching {
            val directory = configFile().parentFile
            if (directory != null && !directory.exists() && !directory.mkdirs()) {
                return false
            }
            configFile().writeText(array.toString(), Charsets.UTF_8)
            true
        }.getOrDefault(false)
    }

    /**
     * Merges another fortune folder into this one. Prompt files keep their
     * local lines and append backup lines that are not already present.
     * Custom rules are added without replacing local rules: identical rules
     * are skipped and an id collision with different content gets a new id.
     */
    fun mergeFromFolder(folder: File): Boolean {
        if (!folder.isDirectory) return true
        val sourceStore = FortuneStore(folder)
        val sourceLogics = FortuneLogicStore(sourceStore)

        val targetFiles = fortuneStore.existingFileNames().toMutableSet()
        for (name in sourceStore.existingFileNames()) {
            if (name == CONFIG_FILE_NAME || !fortuneStore.isSafeFileName(name)) continue
            val incoming = sourceStore.readPrompts(name)
            val existing = fortuneStore.readPrompts(name)
            val merged = existing + incoming.filterNot { line -> existing.contains(line) }
            val missingTargetFile = name !in targetFiles
            if (merged != existing || (missingTargetFile && incoming.isNotEmpty())) {
                if (!fortuneStore.writePrompts(name, merged)) return false
                targetFiles += name
            } else if (missingTargetFile) {
                if (!fortuneStore.writePrompts(name, emptyList())) return false
                targetFiles += name
            }
        }

        val incomingLogics = sourceLogics.load()
        if (incomingLogics.isEmpty()) return true
        val merged = load().toMutableList()
        var changed = false
        for (logic in incomingLogics) {
            if (merged.any { existing -> sameLogic(existing, logic) }) continue
            val imported = if (merged.any { existing -> existing.id == logic.id }) {
                logic.copy(id = uniqueId(logic.id, merged))
            } else {
                logic
            }
            merged += imported
            changed = true
        }
        return if (changed) save(merged) else true
    }

    private fun uniqueId(base: String, existing: List<FortuneLogic>): String {
        var candidate = base
        while (existing.any { logic -> logic.id == candidate }) {
            candidate = newId()
        }
        return candidate
    }

    private fun sameLogic(a: FortuneLogic, b: FortuneLogic): Boolean =
        a.category == b.category &&
            a.control == b.control &&
            a.comparator == b.comparator &&
            a.weight == b.weight &&
            a.fileName == b.fileName &&
            a.value1 == b.value1 &&
            a.value2 == b.value2 &&
            a.durationComparator == b.durationComparator &&
            a.durationValue1 == b.durationValue1 &&
            a.durationValue2 == b.durationValue2

    /** Creates the default rule once, when no config file exists yet. */
    fun ensureSeeded() {
        val file = configFile()
        // A zero-length file means an interrupted first write; seed again.
        if (file.isFile && file.length() > 0L) return
        val promptFile = fortuneStore.ensureFile(DEFAULT_FILE_NAME, DEFAULT_PROMPTS) ?: return
        val logic = FortuneLogic(
            id = newId(),
            category = FortuneCategory.DIARY,
            control = FortuneControl.WORD_COUNT,
            comparator = FortuneComparator.GREATER,
            weight = DEFAULT_WEIGHT,
            fileName = promptFile.name,
            value1 = DEFAULT_WORD_COUNT
        )
        save(listOf(logic))
    }

    /** Smallest unused `<prefix><n>.txt` for the category / control pair. */
    fun nextFileName(
        category: FortuneCategory,
        control: FortuneControl,
        logics: List<FortuneLogic>
    ): String {
        val prefix = FortuneRules.filePrefix(category, control)
        val used = HashSet<String>()
        used += logics.map { logic -> logic.fileName }
        used += fortuneStore.existingFileNames()
        var index = 1
        while (used.contains("$prefix$index.txt")) {
            index++
        }
        return "$prefix$index.txt"
    }

    fun newId(): String = UUID.randomUUID().toString()

    private fun encode(logic: FortuneLogic): JSONObject = JSONObject().apply {
        put("id", logic.id)
        put("category", logic.category.name)
        put("control", logic.control.name)
        put("comparator", logic.comparator.name)
        put("weight", logic.weight)
        put("file", logic.fileName)
        put("value1", logic.value1)
        put("value2", logic.value2)
        put("duration", logic.durationComparator.name)
        put("duration1", logic.durationValue1)
        put("duration2", logic.durationValue2)
    }

    private fun decode(obj: JSONObject): FortuneLogic? =
        if (obj.optString("category").isNotBlank()) decodeCurrent(obj) else decodeLegacy(obj)

    private fun decodeCurrent(obj: JSONObject): FortuneLogic? {
        val category = runCatching {
            FortuneCategory.valueOf(obj.optString("category"))
        }.getOrNull() ?: return null
        val control = runCatching {
            FortuneControl.valueOf(obj.optString("control"))
        }.getOrNull() ?: return null
        val comparator = runCatching {
            FortuneComparator.valueOf(obj.optString("comparator"))
        }.getOrNull() ?: return null
        if (!FortuneRules.isSupported(category, control)) return null

        val fileName = obj.optString("file").trim()
        if (!fortuneStore.isSafeFileName(fileName)) return null

        return FortuneLogic(
            id = obj.optString("id").trim().ifEmpty { newId() },
            category = category,
            control = control,
            comparator = comparator,
            weight = obj.optInt("weight", 1).coerceIn(1, MAX_WEIGHT),
            fileName = fileName,
            value1 = finiteDouble(obj, "value1"),
            value2 = finiteDouble(obj, "value2"),
            durationComparator = runCatching {
                FortuneDurationComparator.valueOf(obj.optString("duration"))
            }.getOrDefault(FortuneDurationComparator.NONE),
            durationValue1 = obj.optInt("duration1", 0)
                .coerceIn(0, FortuneStreak.MAX_INPUT_DAYS),
            durationValue2 = obj.optInt("duration2", 0)
                .coerceIn(0, FortuneStreak.MAX_INPUT_DAYS)
        )
    }

    /**
     * Rules written before the category/control model are converted when their
     * condition still exists. Check-in name, combined coordinates and
     * whole-event rules have no equivalent and are skipped.
     */
    private fun decodeLegacy(obj: JSONObject): FortuneLogic? {
        val parts = legacyParts(obj.optString("condition")) ?: return null
        val fileName = obj.optString("file").trim()
        if (!fortuneStore.isSafeFileName(fileName)) return null

        val value1 = if (obj.optString("condition") == "HAS_LONG_NOTE") {
            0.0
        } else {
            obj.optInt("value1", 0).toDouble()
        }
        return FortuneLogic(
            id = obj.optString("id").trim().ifEmpty { newId() },
            category = parts.category,
            control = parts.control,
            comparator = parts.comparator,
            weight = obj.optInt("weight", 1).coerceIn(1, MAX_WEIGHT),
            fileName = fileName,
            value1 = value1,
            value2 = obj.optInt("value2", 0).toDouble()
        )
    }

    private fun legacyParts(condition: String): LegacyParts? = when (condition) {
        "WORD_COUNT_GT" -> LegacyParts(
            FortuneCategory.DIARY, FortuneControl.WORD_COUNT, FortuneComparator.GREATER
        )

        "WORD_COUNT_LT" -> LegacyParts(
            FortuneCategory.DIARY, FortuneControl.WORD_COUNT, FortuneComparator.LESS
        )

        "WORD_COUNT_BETWEEN" -> LegacyParts(
            FortuneCategory.DIARY, FortuneControl.WORD_COUNT, FortuneComparator.BETWEEN
        )

        "LONG_NOTE_WORDS_GT" -> LegacyParts(
            FortuneCategory.LONG_NOTE, FortuneControl.WORD_COUNT, FortuneComparator.GREATER
        )

        "LONG_NOTE_WORDS_LT" -> LegacyParts(
            FortuneCategory.LONG_NOTE, FortuneControl.WORD_COUNT, FortuneComparator.LESS
        )

        "LONG_NOTE_WORDS_BETWEEN" -> LegacyParts(
            FortuneCategory.LONG_NOTE, FortuneControl.WORD_COUNT, FortuneComparator.BETWEEN
        )

        "HAS_LONG_NOTE" -> LegacyParts(
            FortuneCategory.LONG_NOTE, FortuneControl.RECORD_COUNT, FortuneComparator.GREATER
        )

        "CHECK_IN_COUNT_GT" -> LegacyParts(
            FortuneCategory.CHECK_IN, FortuneControl.RECORD_COUNT, FortuneComparator.GREATER
        )

        "CHECK_IN_COUNT_LT" -> LegacyParts(
            FortuneCategory.CHECK_IN, FortuneControl.RECORD_COUNT, FortuneComparator.LESS
        )

        "CHECK_IN_COUNT_BETWEEN" -> LegacyParts(
            FortuneCategory.CHECK_IN, FortuneControl.RECORD_COUNT, FortuneComparator.BETWEEN
        )

        "EVENT_COUNT_GT" -> LegacyParts(
            FortuneCategory.SCHEDULE, FortuneControl.SCHEDULE_COUNT, FortuneComparator.GREATER
        )

        "EVENT_COUNT_LT" -> LegacyParts(
            FortuneCategory.SCHEDULE, FortuneControl.SCHEDULE_COUNT, FortuneComparator.LESS
        )

        "EVENT_COUNT_BETWEEN" -> LegacyParts(
            FortuneCategory.SCHEDULE, FortuneControl.SCHEDULE_COUNT, FortuneComparator.BETWEEN
        )

        else -> null
    }

    private fun finiteDouble(obj: JSONObject, key: String): Double {
        val value = obj.optDouble(key, 0.0)
        return if (value.isFinite()) value else 0.0
    }

    private data class LegacyParts(
        val category: FortuneCategory,
        val control: FortuneControl,
        val comparator: FortuneComparator
    )
}
