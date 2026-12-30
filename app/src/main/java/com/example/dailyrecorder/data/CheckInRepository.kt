package com.example.dailyrecorder.data

import android.content.Context
import java.io.File
import java.io.InputStream
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Stores check-ins in a folder that is independent from `diaries`, `schedule`
 * and `documents`:
 *
 * ```
 * <root>/2026-10/2026-10-24-1761312345678.txt       Markdown body
 * <root>/2026-10/2026-10-24-1761312345678.place     place name
 * <root>/2026-10/2026-10-24-1761312345678.location  "latitude,longitude"
 * <root>/2026-10/2026-10-24.route                  ordered ids of that day's route
 * <root>/2026-10/2026-10-24-1761312345678-001.jpg   inserted image
 * ```
 *
 * The older `<id>.title` sidecar is still read as a fallback for place names.
 * The id contains the creation date followed by milliseconds, which keeps the
 * files sortable and lets the map rebuild every point without a database.
 */
class CheckInRepository(private val rootDirectory: File) {

    companion object {
        private const val ROOT_FOLDER_NAME = "checkins"
        private val ID_PATTERN = Regex("""^\d{4}-\d{2}-\d{2}-\d+$""")

        fun from(context: Context): CheckInRepository {
            val baseDirectory = context.getExternalFilesDir(null) ?: context.filesDir
            return CheckInRepository(File(baseDirectory, ROOT_FOLDER_NAME))
        }

        /** Human-readable creation time used by the editor, viewer and map list. */
        fun displayTime(millis: Long): String {
            val locale = Locale.getDefault()
            val formatter = DateFormat.getDateTimeInstance(
                DateFormat.MEDIUM,
                DateFormat.SHORT,
                locale
            )
            return formatter.format(Date(millis))
        }
    }

    val storageDirectory: File
        get() = rootDirectory

    /** Generates a unique id without creating any file yet. */
    @Synchronized
    fun newEntryId(): String {
        val date = DiaryDates.today()
        var millis = System.currentTimeMillis()
        var candidate = "$date-$millis"
        while (fileFor(candidate).exists() ||
            placeFile(candidate).exists() ||
            titleFile(candidate).exists() ||
            locationFile(candidate).exists()
        ) {
            millis++
            candidate = "$date-$millis"
        }
        return candidate
    }

    fun isValidId(id: String): Boolean {
        if (!ID_PATTERN.matches(id)) return false
        return DiaryDates.isValid(dateOf(id))
    }

    fun dateOf(id: String): String = id.take(10)

    fun createdAtOf(id: String): Long =
        id.substringAfterLast('-').toLongOrNull() ?: System.currentTimeMillis()

    fun monthDirectory(id: String): File = File(rootDirectory, dateOf(id))

    fun fileFor(id: String): File = File(monthDirectory(id), "$id.txt")

    fun placeFile(id: String): File = File(monthDirectory(id), "$id.place")

    /** Legacy sidecar from the first check-in implementation. */
    fun titleFile(id: String): File = File(monthDirectory(id), "$id.title")

    fun locationFile(id: String): File = File(monthDirectory(id), "$id.location")

    @Synchronized
    fun ensureMonthDirectory(id: String): File {
        val directory = monthDirectory(id)
        if (!directory.exists()) {
            directory.mkdirs()
        }
        return directory
    }

    /**
     * Writes a check-in. Blank entries are deleted instead of leaving empty
     * files behind. The location is written last so a half-written entry is
     * never shown on the map.
     */
    @Synchronized
    fun saveEntry(
        id: String,
        placeName: String,
        body: String,
        location: CheckInLocation
    ): Boolean {
        if (!isValidId(id) || !location.isValid) return false
        if (placeName.isBlank() && body.isBlank()) return deleteEntry(id)

        return runCatching {
            ensureMonthDirectory(id)
            placeFile(id).writeText(normalizePlace(placeName), Charsets.UTF_8)
            fileFor(id).writeText(normalizeNewlines(body), Charsets.UTF_8)
            locationFile(id).writeText(formatLocation(location), Charsets.UTF_8)
            // Migrate the old title sidecar away once the place file is written.
            titleFile(id).takeIf { file -> file.isFile }?.delete()
            true
        }.getOrDefault(false)
    }

    /**
     * Moves an existing check-in without touching its place name, note or
     * images: only the `<id>.location` sidecar is rewritten, so changing the
     * position can never lose the rest of the entry.
     */
    @Synchronized
    fun updateLocation(id: String, location: CheckInLocation): Boolean {
        if (!isValidId(id) || !location.isValid) return false
        if (!fileFor(id).isFile) return false
        return runCatching {
            ensureMonthDirectory(id)
            val target = locationFile(id)
            // Write the new coordinate next to the old one and swap it in, so a
            // process death mid-write can never leave an unreadable location.
            // The `$id-` prefix also lets deleteEntry() clean a stale temp file.
            val temporary = File(target.parentFile, "$id-location.tmp")
            temporary.writeText(formatLocation(location), Charsets.UTF_8)
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun readEntry(id: String): CheckInEntry? {
        if (!isValidId(id)) return null
        val file = fileFor(id)
        if (!file.isFile) return null

        val body = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        val placeName = runCatching {
            val place = placeFile(id).takeIf { it.isFile }
                ?.readText(Charsets.UTF_8)
                ?.trim()
            if (!place.isNullOrBlank()) {
                place
            } else {
                // Older check-ins stored the same value in a .title file.
                titleFile(id).takeIf { it.isFile }
                    ?.readText(Charsets.UTF_8)
                    ?.trim()
                    .orEmpty()
            }
        }.getOrNull().orEmpty()
        val location = readLocation(id) ?: return null
        if (placeName.isBlank() && body.isBlank()) return null

        return CheckInEntry(
            id = id,
            placeName = placeName,
            body = normalizeNewlines(body),
            location = location,
            createdAt = createdAtOf(id).takeIf { it > 0L } ?: file.lastModified(),
            txtFile = file
        )
    }

    @Synchronized
    fun listEntries(): List<CheckInEntry> {
        if (!rootDirectory.isDirectory) return emptyList()
        return rootDirectory.listFiles()
            ?.asSequence()
            ?.filter { directory -> directory.isDirectory }
            ?.flatMap { directory -> directory.listFiles()?.asSequence() ?: emptySequence() }
            ?.filter { file -> file.isFile && file.extension.equals("txt", true) }
            ?.mapNotNull { file -> readEntry(file.nameWithoutExtension) }
            ?.sortedByDescending { entry -> entry.createdAt }
            ?.toList()
            ?: emptyList()
    }

    /** Check-ins recorded on [date], oldest first. */
    @Synchronized
    fun entriesForDate(date: String): List<CheckInEntry> {
        if (!DiaryDates.isValid(date)) return emptyList()
        val directory = monthDirectory(date)
        if (!directory.isDirectory) return emptyList()
        return directory.listFiles()
            ?.asSequence()
            ?.filter { file -> file.isFile && file.extension.equals("txt", true) }
            ?.mapNotNull { file -> readEntry(file.nameWithoutExtension) }
            ?.filter { entry -> dateOf(entry.id) == date }
            ?.sortedBy { entry -> entry.createdAt }
            ?.toList()
            ?: emptyList()
    }

    /** Check-ins whose body file was last saved on [date]. */
    @Synchronized
    fun countModifiedOn(date: String): Int {
        if (!rootDirectory.isDirectory) return 0
        return rootDirectory.listFiles()
            ?.asSequence()
            ?.filter { directory -> directory.isDirectory }
            ?.flatMap { directory -> directory.listFiles()?.asSequence() ?: emptySequence() }
            ?.filter { file ->
                file.isFile &&
                    file.extension.equals("txt", true) &&
                    isValidId(file.nameWithoutExtension)
            }
            ?.count { file -> DiaryDates.dateOfMillis(file.lastModified()) == date }
            ?: 0
    }

    /** Route files last saved on [date], including routes of other days. */
    @Synchronized
    fun countRoutesModifiedOn(date: String): Int {
        if (!rootDirectory.isDirectory) return 0
        return rootDirectory.listFiles()
            ?.asSequence()
            ?.filter { directory -> directory.isDirectory }
            ?.flatMap { directory -> directory.listFiles()?.asSequence() ?: emptySequence() }
            ?.filter { file -> file.isFile && file.extension.equals("route", true) }
            ?.count { file -> DiaryDates.dateOfMillis(file.lastModified()) == date }
            ?: 0
    }

    /**
     * For every date, how many check-in body files were last saved on it. One
     * scan of the storage, used when a draw rule looks at a run of past days.
     */
    @Synchronized
    fun countsModifiedByDate(): Map<String, Int> =
        countsModifiedByDateFor { file -> file.extension.equals("txt", true) }

    /** Like [countsModifiedByDate], but for the `.route` files. */
    @Synchronized
    fun routeCountsModifiedByDate(): Map<String, Int> =
        countsModifiedByDateFor { file -> file.extension.equals("route", true) }

    private fun countsModifiedByDateFor(matches: (File) -> Boolean): Map<String, Int> {
        if (!rootDirectory.isDirectory) return emptyMap()
        val counts = HashMap<String, Int>()
        val months = rootDirectory.listFiles() ?: return counts
        for (month in months) {
            if (!month.isDirectory) continue
            val files = month.listFiles() ?: continue
            for (file in files) {
                if (!file.isFile || !matches(file)) continue
                val date = DiaryDates.dateOfMillis(file.lastModified())
                counts[date] = (counts[date] ?: 0) + 1
            }
        }
        return counts
    }

    @Synchronized
    fun deleteEntry(id: String): Boolean {
        if (!isValidId(id)) return false
        val directory = monthDirectory(id)
        val date = dateOf(id)
        // Read the route before deleting the files, otherwise readRoute()
        // already filters this id out.
        val route = readRoute(date)
        val deleted = runCatching {
            var success = true
            listOf(fileFor(id), placeFile(id), titleFile(id), locationFile(id)).forEach { file ->
                if (file.exists() && !file.delete()) success = false
            }
            directory.listFiles()?.forEach { file ->
                if (file.isFile && file.name.startsWith("$id-")) {
                    if (!file.delete()) success = false
                }
            }
            success
        }.getOrDefault(false)

        if (directory.isDirectory && directory.listFiles().isNullOrEmpty()) {
            directory.delete()
        }

        // A deleted check-in must not linger in that day's route.
        if (route.contains(id)) {
            val updated = route.filter { routeId -> routeId != id }
            if (updated.size >= 2) {
                saveRoute(date, updated)
            } else {
                deleteRoute(date)
            }
        }
        return deleted
    }

    // ---------------------------------------------------------------------
    // Routes (one ordered list of check-in ids per day)
    // ---------------------------------------------------------------------

    fun routeFile(date: String): File = File(monthDirectory(date), "$date.route")

    @Synchronized
    fun readRoute(date: String): List<String> {
        if (!DiaryDates.isValid(date)) return emptyList()
        val file = routeFile(date)
        if (!file.isFile) return emptyList()
        return runCatching {
            file.readLines(Charsets.UTF_8)
                .map { line -> line.trim() }
                .filter { id ->
                    id.isNotEmpty() &&
                        isValidId(id) &&
                        dateOf(id) == date &&
                        fileFor(id).isFile
                }
                .distinct()
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun saveRoute(date: String, ids: List<String>): Boolean {
        if (!DiaryDates.isValid(date)) return false
        val cleaned = ids
            .map { id -> id.trim() }
            .filter { id ->
                id.isNotEmpty() &&
                    isValidId(id) &&
                    dateOf(id) == date &&
                    fileFor(id).isFile
            }
            .distinct()
        if (cleaned.size < 2) return false

        return runCatching {
            ensureMonthDirectory(date)
            routeFile(date).writeText(cleaned.joinToString("\n"), Charsets.UTF_8)
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun deleteRoute(date: String): Boolean {
        if (!DiaryDates.isValid(date)) return false
        val file = routeFile(date)
        return !file.exists() || file.delete()
    }

    @Synchronized
    fun readAllRoutes(): Map<String, List<String>> {
        if (!rootDirectory.isDirectory) return emptyMap()
        val result = linkedMapOf<String, List<String>>()
        rootDirectory.listFiles()
            ?.asSequence()
            ?.filter { directory -> directory.isDirectory }
            ?.flatMap { directory -> directory.listFiles()?.asSequence() ?: emptySequence() }
            ?.filter { file -> file.isFile && file.extension.equals("route", true) }
            ?.forEach { file ->
                val date = file.nameWithoutExtension
                if (!DiaryDates.isValid(date)) return@forEach
                val route = readRoute(date)
                if (route.size >= 2) {
                    result[date] = route
                }
            }
        return result
    }

    /** Check-ins of [date]'s route, in the order they were connected. */
    @Synchronized
    fun readRouteEntries(date: String): List<CheckInEntry> =
        readRoute(date).mapNotNull { id -> readEntry(id) }

    /**
     * Merges another check-in folder into this one. Local entries are kept.
     * An identical local entry is skipped, while a different entry that uses
     * the same id is imported with a fresh id. Route files are merged as an
     * ordered union of their points.
     */
    @Synchronized
    fun mergeFromFolder(folder: File): Boolean {
        if (!folder.isDirectory) return true
        val source = CheckInRepository(folder)
        val idMap = mutableMapOf<String, String>()

        for (entry in source.listEntries()) {
            val targetId = when {
                !entryExists(entry.id) -> entry.id
                sameEntry(source, entry.id) -> entry.id
                else -> newIdForDate(dateOf(entry.id))
            }
            if (targetId == entry.id) {
                if (!entryExists(entry.id)) {
                    if (!copyEntryKeepingId(source, entry.id)) return false
                }
            } else {
                if (!copyEntryWithNewId(source, entry.id, targetId)) return false
            }
            idMap[entry.id] = targetId
        }

        for ((date, route) in source.readAllRoutes()) {
            val mapped = route.mapNotNull { id -> idMap[id] }
            if (mapped.isEmpty()) continue
            val current = readRoute(date)
            val merged = (current + mapped).distinct()
            if (merged.size < 2 || merged == current) continue
            if (!saveRoute(date, merged)) return false
        }
        return true
    }

    private fun entryExists(id: String): Boolean =
        fileFor(id).exists() ||
            placeFile(id).exists() ||
            locationFile(id).exists() ||
            titleFile(id).exists() ||
            imageFiles(id).isNotEmpty()

    private fun sameEntry(source: CheckInRepository, id: String): Boolean {
        val incoming = source.readEntry(id) ?: return true
        val current = readEntry(id) ?: return false
        if (incoming.placeName != current.placeName ||
            incoming.body != current.body ||
            incoming.location != current.location
        ) {
            return false
        }
        val sourceImages = source.imageFiles(id).associateBy { file -> file.name }
        val currentImages = imageFiles(id).associateBy { file -> file.name }
        if (sourceImages.keys != currentImages.keys) return false
        return sourceImages.all { (name, file) ->
            val other = currentImages[name] ?: return@all false
            runCatching { other.readBytes().contentEquals(file.readBytes()) }.getOrDefault(false)
        }
    }

    private fun imageFiles(id: String): List<File> {
        val directory = monthDirectory(id)
        return directory.listFiles()
            ?.filter { file ->
                file.isFile &&
                    file.name.startsWith("$id-") &&
                    !file.name.endsWith(".tmp")
            }
            .orEmpty()
    }

    private fun copyEntryKeepingId(source: CheckInRepository, id: String): Boolean {
        val sourceDirectory = source.monthDirectory(id)
        val targetDirectory = ensureMonthDirectory(id)
        val files = sourceDirectory.listFiles()
            ?.filter { file ->
                file.isFile &&
                    belongsToEntry(file.name, id) &&
                    !file.name.endsWith(".tmp")
            }
            .orEmpty()
        if (files.isEmpty()) return false
        return files.all { file ->
            runCatching {
                file.copyTo(File(targetDirectory, file.name), overwrite = false)
                true
            }.getOrDefault(false)
        }
    }

    private fun copyEntryWithNewId(
        source: CheckInRepository,
        sourceId: String,
        targetId: String
    ): Boolean {
        val entry = source.readEntry(sourceId) ?: return false
        val images = source.imageFiles(sourceId)
        val renamed = images.associateWith { file ->
            targetId + file.name.removePrefix(sourceId)
        }
        var body = entry.body
        renamed.forEach { (file, newName) ->
            body = body.replace("](${file.name})", "]($newName)")
        }
        if (!saveEntry(targetId, entry.placeName, body, entry.location)) return false
        val targetDirectory = ensureMonthDirectory(targetId)
        return renamed.all { (file, newName) ->
            runCatching {
                file.copyTo(File(targetDirectory, newName), overwrite = false)
                true
            }.getOrDefault(false)
        }
    }

    private fun belongsToEntry(name: String, id: String): Boolean =
        name == id ||
            name.startsWith("$id.") ||
            name.startsWith("$id-")

    private fun newIdForDate(date: String): String {
        var millis = System.currentTimeMillis()
        while (true) {
            val candidate = "$date-$millis"
            if (!entryExists(candidate)) return candidate
            millis++
        }
    }

    // ---------------------------------------------------------------------
    // Images
    // ---------------------------------------------------------------------

    fun imageFile(id: String, name: String): File? {
        if (!isValidId(id)) return null
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            return null
        }
        val directory = runCatching { monthDirectory(id).canonicalFile }.getOrNull()
            ?: return null
        val file = runCatching { File(directory, trimmed).canonicalFile }.getOrNull()
            ?: return null
        if (file.parentFile != directory || !file.isFile) return null
        return file
    }

    @Synchronized
    fun saveImage(id: String, extension: String, input: InputStream): File? {
        if (!isValidId(id)) return null
        var target: File? = null
        return try {
            val directory = ensureMonthDirectory(id)
            val file = nextImageFile(directory, id, safeExtension(extension))
            target = file
            file.outputStream().use { output -> input.copyTo(output) }
            if (file.length() <= 0L) {
                file.delete()
                null
            } else {
                file
            }
        } catch (_: Exception) {
            target?.delete()
            null
        }
    }

    @Synchronized
    fun deleteImage(id: String, name: String): Boolean {
        if (!isValidId(id)) return false
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            return false
        }
        val directory = runCatching { monthDirectory(id).canonicalFile }.getOrNull()
            ?: return false
        val file = runCatching { File(directory, trimmed).canonicalFile }.getOrNull()
            ?: return false
        if (file.parentFile != directory) return false
        return !file.exists() || file.delete()
    }

    private fun nextImageFile(directory: File, id: String, extension: String): File {
        val prefix = "$id-"
        val usedNumbers = directory.listFiles()
            ?.asSequence()
            ?.filter { file -> file.isFile && file.name.startsWith(prefix) }
            ?.mapNotNull { file ->
                file.name.removePrefix(prefix).substringBefore('.').toIntOrNull()
            }
            ?.toSet()
            ?: emptySet()

        var index = 1
        while (index in usedNumbers) {
            index++
        }
        val name = String.format(Locale.US, "%s-%03d.%s", id, index, extension)
        return File(directory, name)
    }

    private fun safeExtension(extension: String): String {
        val cleaned = extension
            .lowercase(Locale.US)
            .filter { character -> character.isLetterOrDigit() }
            .take(5)
        return cleaned.ifEmpty { "jpg" }
    }

    private fun readLocation(id: String): CheckInLocation? {
        val text = runCatching {
            locationFile(id).takeIf { it.isFile }?.readText(Charsets.UTF_8)
        }.getOrNull() ?: return null
        val parts = text.trim().split(',')
        if (parts.size != 2) return null
        val latitude = parts[0].trim().toDoubleOrNull() ?: return null
        val longitude = parts[1].trim().toDoubleOrNull() ?: return null
        return CheckInLocation(latitude, longitude).takeIf { location -> location.isValid }
    }

    private fun formatLocation(location: CheckInLocation): String =
        String.format(
            Locale.US,
            "%.6f,%.6f",
            location.latitude,
            location.longitude
        )

    private fun normalizeNewlines(text: String): String =
        text.replace("\r\n", "\n").replace('\r', '\n')

    private fun normalizePlace(placeName: String): String =
        normalizeNewlines(placeName).substringBefore('\n').trim()
}
