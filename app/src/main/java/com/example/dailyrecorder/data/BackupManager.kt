package com.example.dailyrecorder.data

import android.content.Context
import com.example.dailyrecorder.R
import com.example.dailyrecorder.markdown.MarkdownParser
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.security.Vault
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Exports and restores the user data.
 *
 * The zip mirrors the app-specific files directory:
 *
 * ```
 * diaries/...            diary txt/title/tags/mood/fortune files and images
 * longnotes/...          long-note txt/title files and images
 * accounting/...         one Markdown table txt per month
 * schedule/...           events.json and custom alarm sounds
 * checkins/...           check-in and route files
 * important_events/...   important-event classes and filled occurrences
 * remember/remember.txt  remember entries, their data and recite counts
 * documents/fortune/...  fortune prompts and the custom draw rules
 * security/vault.key     PIN-wrapped portable DEK (older backups)
 * security/backup-meta.json  PIN verifier, lock flags and portable DEK
 * ```
 *
 * Older archives may miss the fortune or important-events entry; those
 * categories are then left untouched instead of being cleared.
 */
object BackupManager {

    private const val IMPORTANT_EVENT_ROOT = "important_events"
    private const val REMEMBER_ROOT = "remember"

    /** Folders copied as a whole; paths are relative to the files directory. */
    private val FOLDER_ROOTS = listOf(
        "diaries",
        "longnotes",
        "accounting",
        "schedule",
        "checkins",
        IMPORTANT_EVENT_ROOT,
        REMEMBER_ROOT,
        "documents/fortune",
        "security"
    )

    /** The user-data folders, used by "clear all data". */
    private val DATA_ROOTS = listOf(
        "diaries",
        "longnotes",
        "accounting",
        "schedule",
        "checkins",
        IMPORTANT_EVENT_ROOT,
        REMEMBER_ROOT
    )

    private const val FORTUNE_ROOT = "documents/fortune"
    private const val SECURITY_ROOT = "security"
    private const val RECOVERY_FILE = "vault.key"
    private const val IMPORTED_RECOVERY_FILE = "imported-vault.key"
    private const val BACKUP_META_FILE = "backup-meta.json"

    private const val META_VERSION = 1

    /** How an existing install is combined with the archive. */
    enum class ImportMode {
        /** The archive replaces everything it contains. */
        OVERWRITE,

        /**
         * Everything except the diaries is imported; diaries are merged as
         * described in [importMerge].
         */
        MERGE
    }

    enum class ImportResult {
        SUCCESS,
        EMPTY,
        FAILED
    }

    fun defaultFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return "daily-recorder-backup-$stamp.zip"
    }

    /**
     * True when the archive contains files under either module's
     * ".recently_deleted" folder. Used to warn before a coexist import,
     * which deliberately does not import recently-deleted items.
     */
    fun containsRecentlyDeleted(input: InputStream): Boolean = runCatching {
        var found = false
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val path = entry.name
                    .replace('\\', '/')
                    .removePrefix("./")
                    .trimStart('/')
                if (isRecentlyDeletedPath(path)) {
                    found = true
                    zip.closeEntry()
                    break
                }
                zip.closeEntry()
            }
        }
        found
    }.getOrDefault(false)

    private fun isRecentlyDeletedPath(path: String): Boolean {
        val parts = path.split('/')
        return parts.size >= 3 &&
            (parts[0] == NoteCategoryStore.DIARY_ROOT ||
                parts[0] == NoteCategoryStore.LONG_NOTE_ROOT) &&
            parts[1] == TrashStore.FOLDER_NAME
    }

    // ---------------------------------------------------------------------
    // Export
    // ---------------------------------------------------------------------

    fun export(context: Context, output: OutputStream): Boolean = runCatching {
        val base = baseDirectory(context)
        ZipOutputStream(output.buffered()).use { zip ->
            FOLDER_ROOTS.forEach { rootName ->
                val root = File(base, rootName)
                if (!root.isDirectory) return@forEach

                root.walkTopDown()
                    .filter { file -> file.isFile }
                    .forEach { file ->
                        val relative = file.relativeTo(base).invariantSeparatorsPath
                        if (relative == "$SECURITY_ROOT/$BACKUP_META_FILE") return@forEach
                        val entry = ZipEntry(relative)
                        entry.time = file.lastModified()
                        zip.putNextEntry(entry)
                        file.inputStream().use { input -> input.copyTo(zip) }
                        zip.closeEntry()
                    }
            }

            writeBackupMetadata(context, zip)
        }
        true
    }.getOrDefault(false)

    /**
     * Adds the PIN verifier, app/module lock flags and a portable copy of the
     * DEK to the archive.  The raw PIN is never written; the portable DEK wrap
     * uses a key derived from the stored PIN verifier so an import can migrate
     * keys without asking for the old PIN.  A backup is therefore sensitive
     * data and must be protected like the app data itself.
     */
    private fun writeBackupMetadata(context: Context, zip: ZipOutputStream) {
        val pinConfig = SecurityStore.pinConfig(context)
        val metadata = JSONObject().apply {
            put("version", META_VERSION)
            put("hasPin", pinConfig != null)
        }
        if (pinConfig != null) {
            metadata.put("appLock", pinConfig.appLock)
            metadata.put("modules", JSONObject().apply {
                pinConfig.modules.forEach { (key, locked) -> put(key, locked) }
            })
            metadata.put("trash", JSONObject().apply {
                pinConfig.trash.forEach { (key, encrypted) -> put(key, encrypted) }
            })
            metadata.put("pin", JSONObject().apply {
                put("salt", pinConfig.salt)
                put("hash", pinConfig.hash)
                put("algorithm", pinConfig.algorithm)
                put("iterations", pinConfig.iterations)
            })
            Vault.createBackupDek(pinConfig)?.let { dek ->
                metadata.put("dek", dek)
            }
        }
        val entry = ZipEntry("$SECURITY_ROOT/$BACKUP_META_FILE")
        entry.time = System.currentTimeMillis()
        zip.putNextEntry(entry)
        zip.write(metadata.toString().toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private data class BackupSecurityPlan(
        val pinConfig: SecurityStore.PinConfig?,
        val backupDek: ByteArray?
    )

    private fun readBackupSecurity(staging: File): BackupSecurityPlan? {
        val file = File(File(staging, SECURITY_ROOT), BACKUP_META_FILE)
        if (!file.isFile) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            if (root.optInt("version", 0) != META_VERSION) return null
            if (!root.optBoolean("hasPin", false)) {
                return BackupSecurityPlan(null, null)
            }
            val pin = root.optJSONObject("pin") ?: return null
            val modules = mutableMapOf<String, Boolean>()
            root.optJSONObject("modules")?.let { objectValue ->
                objectValue.keys().forEach { key -> modules[key] = objectValue.optBoolean(key) }
            }
            val trash = mutableMapOf<String, Boolean>()
            root.optJSONObject("trash")?.let { objectValue ->
                objectValue.keys().forEach { key -> trash[key] = objectValue.optBoolean(key) }
            }
            val config = SecurityStore.PinConfig(
                salt = pin.optString("salt"),
                hash = pin.optString("hash"),
                algorithm = pin.optString("algorithm", SecurityStore.defaultAlgorithm()),
                iterations = pin.optInt("iterations", 210_000),
                appLock = root.optBoolean("appLock", true),
                modules = modules,
                trash = trash
            )
            if (config.salt.isBlank() || config.hash.isBlank()) return null
            val backupDek = root.optJSONObject("dek")?.let { dek ->
                Vault.readBackupDek(config, dek)
            }
            BackupSecurityPlan(config, backupDek)
        }.getOrNull()
    }

    private fun deleteStagedRecoveryKey(staging: File) {
        File(File(staging, SECURITY_ROOT), RECOVERY_FILE).delete()
    }

    /**
     * Re-encrypts every encrypted diary/long-note file in the staging folder
     * from the backup DEK to the current DEK.  AAD is the path relative to the
     * data root, matching DiaryRepository/LongNoteRepository.
     */
    private fun migrateStagedKeys(
        staging: File,
        oldDek: ByteArray,
        newDek: ByteArray
    ): Boolean {
        if (oldDek.contentEquals(newDek)) return true
        for (rootName in listOf("diaries", "longnotes")) {
            val root = File(staging, rootName)
            if (!root.isDirectory) continue
            val files = root.walkTopDown().filter { it.isFile }.toList()
            for (file in files) {
                val relative = file.relativeTo(staging).invariantSeparatorsPath
                // A file in "最近删除" still uses the AAD of its original
                // location, so it keeps working when restored later.
                val aad = TrashStore.originalAadPath(relative)
                val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
                // Text and binary payloads both start with "DRV1"; the text
                // form has the extra colon and must be recognized first.
                val text = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull()
                if (text != null && Vault.isEncryptedText(text)) {
                    val plain = Vault.decryptTextWithDek(text, aad, oldDek)
                    if (plain != null) {
                        val migrated = Vault.encryptTextWithDek(plain, aad, newDek) ?: return false
                        if (!writeTextAtomically(file, migrated)) return false
                        continue
                    }
                }
                if (Vault.isEncryptedBytes(bytes)) {
                    val plain = Vault.decryptBytesWithDek(bytes, aad, oldDek) ?: return false
                    val migrated = Vault.encryptBytesWithDek(plain, aad, newDek) ?: return false
                    if (!writeBytesAtomically(file, migrated)) return false
                }
            }
        }
        return true
    }

    private fun writeTextAtomically(file: File, text: String): Boolean = runCatching {
        val parent = file.parentFile ?: return false
        parent.mkdirs()
        val temp = File(parent, "${file.name}.tmp")
        temp.writeText(text, Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
        true
    }.getOrDefault(false)

    private fun writeBytesAtomically(file: File, bytes: ByteArray): Boolean = runCatching {
        val parent = file.parentFile ?: return false
        parent.mkdirs()
        val temp = File(parent, "${file.name}.tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
        true
    }.getOrDefault(false)

    /**
     * Prepares the imported encrypted files before the live data is touched:
     * existing PIN keeps its password and the imported files are re-wrapped
     * with its DEK; no PIN adopts the backup password and its DEK.
     */
    private fun prepareImportedSecurity(context: Context, staging: File): Boolean {
        val plan = readBackupSecurity(staging) ?: return true
        val currentHasPin = SecurityStore.hasPin(context)
        if (!currentHasPin) {
            plan.pinConfig?.let { config ->
                if (!SecurityStore.applyPinConfig(context, config)) return false
                SecuritySession.markAppUnlocked()
                SecuritySession.markPasswordSettingsUnlocked()
            }
            plan.backupDek?.let { dek ->
                if (!Vault.installDek(dek, force = true)) return false
                deleteStagedRecoveryKey(staging)
                Vault.clearImportedRecoveryFile(context)
            }
            return true
        }

        val currentDek = Vault.currentDekCopy()
            ?: if (Vault.ensureKeyMaterial()) Vault.currentDekCopy() else null
        if (currentDek == null) {
            // A PIN exists but this install has no usable Keystore DEK.  Adopt
            // the backup DEK while leaving the current PIN untouched.
            val backupDek = plan.backupDek ?: return true
            val installed = Vault.installDek(backupDek)
            if (installed) {
                deleteStagedRecoveryKey(staging)
                Vault.clearImportedRecoveryFile(context)
            }
            return installed
        }
        val backupDek = plan.backupDek ?: return true
        if (backupDek.contentEquals(currentDek)) {
            deleteStagedRecoveryKey(staging)
            Vault.clearImportedRecoveryFile(context)
            return true
        }
        val migrated = migrateStagedKeys(staging, backupDek, currentDek)
        if (migrated) {
            deleteStagedRecoveryKey(staging)
            Vault.clearImportedRecoveryFile(context)
        }
        return migrated
    }

    // ---------------------------------------------------------------------
    // Import
    // ---------------------------------------------------------------------

    /**
     * Extracts into a staging folder first. The live data is touched only after
     * the whole archive has been validated successfully.
     */
    fun importBackup(
        context: Context,
        input: InputStream,
        mode: ImportMode = ImportMode.OVERWRITE
    ): ImportResult {
        val base = baseDirectory(context)
        val staging = File(
            context.cacheDir,
            "backup-import-${System.currentTimeMillis()}"
        )
        if (!staging.mkdirs()) return ImportResult.FAILED

        var extractedFiles = 0

        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val normalized = entry.name
                        .replace('\\', '/')
                        .removePrefix("./")
                    val path = normalized.trimEnd('/')
                    if (path.isBlank()) {
                        zip.closeEntry()
                        continue
                    }

                    if (!isBackupPath(path)) {
                        zip.closeEntry()
                        continue
                    }

                    val target = safeStagingFile(staging, path)
                    if (target == null) {
                        zip.closeEntry()
                        return ImportResult.FAILED
                    }

                    if (entry.isDirectory || normalized.endsWith('/')) {
                        target.mkdirs()
                        zip.closeEntry()
                        continue
                    }

                    // A bare root name must not be a file (for example a
                    // malformed or malicious "diaries" entry).
                    if (!path.contains('/')) {
                        zip.closeEntry()
                        return ImportResult.FAILED
                    }

                    target.parentFile?.mkdirs()
                    target.outputStream().use { output -> zip.copyTo(output) }
                    if (entry.time > 0L) {
                        target.setLastModified(entry.time)
                    }
                    extractedFiles++
                    zip.closeEntry()
                }
            }

            if (extractedFiles == 0) return ImportResult.EMPTY
            if (!prepareImportedSecurity(context, staging)) {
                return ImportResult.FAILED
            }

            val result = when (mode) {
                ImportMode.OVERWRITE -> importOverwrite(context, base, staging)
                ImportMode.MERGE -> importMerge(context, base, staging)
            }
            if (result == ImportResult.SUCCESS) {
                DiaryRepository.invalidateStateCaches()
                LongNoteRepository.invalidateStateCaches()
                NoteCategoryStore.invalidateCaches()
            }
            return result
        } catch (_: Exception) {
            return ImportResult.FAILED
        } finally {
            staging.deleteRecursively()
            cleanupImportingDirectories(base)
        }
    }

    /**
     * The archive replaces the user-data folders and the fortune prompt folder.
     * Categories that older archives never contained (fortune prompts and
     * important events) are left untouched when the staging folder is missing.
     */
    private fun importOverwrite(context: Context, base: File, staging: File): ImportResult {
        DATA_ROOTS.forEach { rootName ->
            val stagedRoot = File(staging, rootName)
            val targetRoot = File(base, rootName)

            if (!stagedRoot.isDirectory) {
                // Older archives predate important events / remember, so keep
                // the current data instead of clearing a category the archive
                // never had.
                if (rootName == IMPORTANT_EVENT_ROOT || rootName == REMEMBER_ROOT) {
                    return@forEach
                }
                // The category was empty in the backup; clear the old one.
                targetRoot.deleteRecursively()
                return@forEach
            }
            if (!replaceFolder(stagedRoot, targetRoot)) {
                return ImportResult.FAILED
            }
        }

        val stagedFortune = File(staging, FORTUNE_ROOT)
        if (stagedFortune.isDirectory &&
            !replaceFolder(stagedFortune, File(base, FORTUNE_ROOT))
        ) {
            return ImportResult.FAILED
        }

        if (!importRecoveryKey(staging, base)) return ImportResult.FAILED
        return ImportResult.SUCCESS
    }

    /**
     * "共存" import.
     *
     * - Active long notes are imported like an overwrite, but the app's
     *   recently-deleted items are kept and the backup's are not imported.
     * - Accounting, schedule, check-ins/routes, remember and fortune merge
     *   their contents instead of replacing the app's data. Identical items
     *   are skipped; differing ones are both kept. An incoming alarm that
     *   collides with a local alarm at the same date/time is dropped.
     * - Important events are merged, not replaced: classes/occurrences
     *   already in the app are kept, so an existing diary's cards still
     *   resolve when the archive does not contain that occurrence.
     * - Imported important-event links are merged into the kept diary of the
     *   same date, so links from both diaries survive even though the
     *   conflicting imported text is stored as a long note.
     * - A diary date missing in the app is copied with its fortune. A diary
     *   whose content is identical keeps the app copy and merges the imported
     *   important-event links. A conflicting diary (and its fortune, and its
     *   pictures) is saved as a new long note instead of replacing the
     *   existing diary; the existing text is kept and its important-event links
     *   are merged with the imported ones.
     */
    private fun importMerge(context: Context, base: File, staging: File): ImportResult {
        // Active long notes are still replaced by the backup's active notes.
        // The app's own recently-deleted folder is kept, and the backup's is
        // not imported.
        val stagedLongNotes = File(staging, NoteCategoryStore.LONG_NOTE_ROOT)
        if (stagedLongNotes.isDirectory &&
            !replaceFolderKeepingTrash(
                stagedLongNotes,
                File(base, NoteCategoryStore.LONG_NOTE_ROOT)
            )
        ) {
            return ImportResult.FAILED
        }

        // These stores merge entries instead of replacing the app's data.
        val stagedAccounting = File(staging, "accounting")
        if (stagedAccounting.isDirectory &&
            !AccountingRepository(File(base, "accounting")).mergeFromFolder(stagedAccounting)
        ) {
            return ImportResult.FAILED
        }

        val stagedSchedule = File(staging, "schedule")
        if (stagedSchedule.isDirectory &&
            !EventRepository(File(base, "schedule")).mergeFromFolder(stagedSchedule)
        ) {
            return ImportResult.FAILED
        }

        val stagedCheckins = File(staging, "checkins")
        if (stagedCheckins.isDirectory &&
            !CheckInRepository(File(base, "checkins")).mergeFromFolder(stagedCheckins)
        ) {
            return ImportResult.FAILED
        }

        val stagedRemember = File(staging, REMEMBER_ROOT)
        if (stagedRemember.isDirectory &&
            !RememberRepository.from(context).mergeFromFolder(stagedRemember)
        ) {
            return ImportResult.FAILED
        }

        // Never replace the live important-event store in coexist mode: an
        // existing diary may reference an occurrence the archive lacks.
        val stagedImportantEvents = File(staging, IMPORTANT_EVENT_ROOT)
        if (stagedImportantEvents.isDirectory) {
            val appImportantEvents = ImportantEventRepository.from(context)
            if (!appImportantEvents.mergeFromFolder(stagedImportantEvents)) {
                return ImportResult.FAILED
            }
        }

        // Diary categories are kept apart from the long-note ones (whose
        // folder was replaced above together with its registry).  Coexist
        // mode keeps this app's diary registry, so the imported categories
        // are added first; otherwise the copied <date>.category files would
        // reference categories the registry does not know.
        val stagedDiaries = File(staging, NoteCategoryStore.DIARY_ROOT)
        if (stagedDiaries.isDirectory) {
            val diaryCategories = NoteCategoryStore(
                File(base, NoteCategoryStore.DIARY_ROOT)
            )
            if (!diaryCategories.mergeFrom(stagedDiaries)) {
                return ImportResult.FAILED
            }
            // Coexist import never brings the backup's recently-deleted
            // items; the app's own folder is left untouched by mergeDiaries.
            val stagedTrash = File(stagedDiaries, TrashStore.FOLDER_NAME)
            if (stagedTrash.exists()) stagedTrash.deleteRecursively()
        }

        val stagedFortune = File(staging, FORTUNE_ROOT)
        if (stagedFortune.isDirectory &&
            !FortuneLogicStore.from(context).mergeFromFolder(stagedFortune)
        ) {
            return ImportResult.FAILED
        }

        if (!importRecoveryKey(staging, base)) return ImportResult.FAILED

        if (!mergeDiaries(context, staging)) {
            return ImportResult.FAILED
        }

        // Merge mode merges diaries and important events; the remaining
        // categories were imported above.
        return ImportResult.SUCCESS
    }

    /**
     * Copies a backup's portable DEK wrap to `security/imported-vault.key`
     * instead of the live `vault.key`, so importing a backup never breaks the
     * current install's own key.  The password screen offers recovery from it.
     */
    private fun importRecoveryKey(staging: File, base: File): Boolean {
        val staged = File(File(staging, SECURITY_ROOT), RECOVERY_FILE)
        if (!staged.isFile) return true
        val target = File(File(base, SECURITY_ROOT), IMPORTED_RECOVERY_FILE)
        return runCatching {
            target.parentFile?.mkdirs()
            staged.copyTo(target, overwrite = true)
            true
        }.getOrDefault(false)
    }

    // ---------------------------------------------------------------------
    // Diary merge
    // ---------------------------------------------------------------------

    private fun mergeDiaries(context: Context, staging: File): Boolean {
        val stagedRoot = File(staging, "diaries")
        if (!stagedRoot.isDirectory) return true

        val stagedRepository = DiaryRepository(stagedRoot)
        val appRepository = DiaryRepository.from(context)
        val longNotes = LongNoteRepository.from(context)

        for (date in stagedDiaryDates(stagedRoot).sorted()) {
            val stagedMonth = File(stagedRoot, DiaryDates.monthOf(date))
            if (!appRepository.exists(date)) {
                copyDateFiles(stagedMonth, appRepository.monthDirectory(date), date)
                continue
            }

            val stagedContent = stagedRepository.readContent(date) ?: continue
            val appContent = appRepository.readContent(date)
            val identical = appContent != null &&
                appContent.title == stagedContent.title &&
                appContent.body == stagedContent.body
            if (identical) {
                // The text is the same; only the imported important-event links
                // may be missing from this app's copy.
                if (!mergeImportantEventTags(stagedRepository, appRepository, date)) {
                    return false
                }
                // A category is only adopted when this app's diary has none, so
                // a coexist import never overwrites a local assignment.
                if (appRepository.readCategory(date) == null) {
                    stagedRepository.readCategory(date)?.let { imported ->
                        appRepository.writeCategory(date, imported)
                    }
                }
                continue
            }

            saveDiaryConflictNote(
                context = context,
                stagedRepository = stagedRepository,
                longNotes = longNotes,
                date = date,
                content = stagedContent
            )
            // The imported text becomes a long note, but its important-event
            // links stay usable on the kept diary of the same date.
            if (!mergeImportantEventTags(stagedRepository, appRepository, date)) {
                return false
            }
        }
        return true
    }

    /**
     * Adds the imported diary's important-event links to the app's diary of
     * the same date. Both sides' links are kept; identical links collapse.
     */
    private fun mergeImportantEventTags(
        stagedRepository: DiaryRepository,
        appRepository: DiaryRepository,
        date: String
    ): Boolean {
        val imported = stagedRepository.readTags(date)
            .filterIsInstance<DiaryTag.ImportantEvent>()
        if (imported.isEmpty()) return true

        val existing = appRepository.readTags(date)
        val merged = (existing + imported).distinct()
        if (merged == existing) return true
        return appRepository.saveTags(date, merged)
    }

    /** Dates that have a diary body or title in the staged archive. */
    private fun stagedDiaryDates(stagedRoot: File): Set<String> {
        val dates = sortedSetOf<String>()
        stagedRoot.listFiles()?.forEach { month ->
            if (!month.isDirectory) return@forEach
            month.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                val extension = file.extension.lowercase(Locale.US)
                if (extension != "txt" && extension != "title") return@forEach
                val date = file.nameWithoutExtension
                if (DiaryDates.isValid(date)) dates += date
            }
        }
        return dates
    }

    /** Copies every file that belongs to [date] into the app's diary folder. */
    private fun copyDateFiles(stagedMonth: File, targetMonth: File, date: String) {
        if (!targetMonth.exists() && !targetMonth.mkdirs()) return
        stagedMonth.listFiles()?.forEach { file ->
            if (!file.isFile || !belongsToDate(file.name, date)) return@forEach
            runCatching {
                file.copyTo(File(targetMonth, file.name), overwrite = true)
            }
        }
    }

    private fun belongsToDate(fileName: String, date: String): Boolean =
        fileName == date ||
            fileName.startsWith("$date.") ||
            fileName.startsWith("$date-")

    /**
     * Stores an imported diary that conflicts with the app's own diary of the
     * same date as a new long note. Its pictures are copied into the long-note
     * folder and the Markdown targets are rewritten, so the note keeps them.
     */
    private fun saveDiaryConflictNote(
        context: Context,
        stagedRepository: DiaryRepository,
        longNotes: LongNoteRepository,
        date: String,
        content: DiaryContent
    ) {
        val noteId = longNotes.createEmpty() ?: return

        var body = content.body
        MarkdownParser.imageTargets(body).forEach { name ->
            val source = File(stagedRepository.monthDirectory(date), name)
            if (!source.isFile) return@forEach
            val saved = runCatching {
                source.inputStream().use { input ->
                    longNotes.saveImage(noteId, source.extension, input)
                }
            }.getOrNull() ?: return@forEach
            body = body.replace("]($name)", "](${saved.name})")
        }

        val fortune = stagedRepository.readFortune(date)
        val noteBody = buildString {
            append("> ")
            append(context.getString(R.string.backup_conflict_note_source, DiaryDates.display(date)))
            append("\n> ")
            append(context.getString(R.string.backup_conflict_note_hint))
            append("\n\n")
            if (content.title.isNotBlank()) {
                val heading = content.title
                    .replace("\r", " ")
                    .replace("\n", " ")
                    .trim()
                append("### ").append(heading).append("\n\n")
            }
            append(body)
            if (!fortune.isNullOrBlank()) {
                append("\n\n---\n\n**")
                append(context.getString(R.string.backup_conflict_note_fortune))
                append("**\n\n")
                append(fortune)
            }
        }

        val title = context.getString(
            R.string.backup_conflict_note_title,
            DiaryDates.display(date)
        )
        longNotes.save(noteId, title, noteBody)
        // The imported diary's category is mapped by name: diary and long-note
        // categories are two separate sets, so the id is not reused.
        stagedRepository.readCategory(date)?.let { imported ->
            val category = NoteCategoryStore
                .from(context, NoteCategoryStore.LONG_NOTE_ROOT)
                .findByName(imported.name)
            if (category != null) {
                longNotes.writeCategory(
                    noteId,
                    NoteCategoryRef(category.id, category.name)
                )
            }
        }
    }

    // ---------------------------------------------------------------------
    // Clear all data
    // ---------------------------------------------------------------------

    /** Deletes the user-data folders; preferences remain. */
    fun clearData(context: Context): Boolean = runCatching {
        val base = baseDirectory(context)
        var cleared = true
        DATA_ROOTS.forEach { rootName ->
            val root = File(base, rootName)
            if (root.exists() && !root.deleteRecursively()) {
                cleared = false
            }
        }
        // Keep the live portable key, but drop a key imported by a previous
        // restore attempt: the data it belonged to is gone.
        File(File(base, SECURITY_ROOT), IMPORTED_RECOVERY_FILE).delete()
        cleanupImportingDirectories(base)
        if (cleared) {
            DiaryRepository.invalidateStateCaches()
            LongNoteRepository.invalidateStateCaches()
            NoteCategoryStore.invalidateCaches()
        }
        cleared
    }.getOrDefault(false)

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    /** True for archive paths this app knows how to restore. */
    private fun isBackupPath(path: String): Boolean =
        FOLDER_ROOTS.any { root -> path == root || path.startsWith("$root/") }

    /**
     * Replaces the active part of [targetRoot] while keeping the app's own
     * recently-deleted folder. The backup's recently-deleted folder is dropped
     * because coexist import does not import those items.
     */
    private fun replaceFolderKeepingTrash(stagedRoot: File, targetRoot: File): Boolean {
        val stagedTrash = File(stagedRoot, TrashStore.FOLDER_NAME)
        if (stagedTrash.exists() && !stagedTrash.deleteRecursively()) return false

        val parent = targetRoot.parentFile ?: return false
        val currentTrash = File(targetRoot, TrashStore.FOLDER_NAME)
        val savedTrash = File(
            parent,
            ".${targetRoot.name}.trash-keep-${System.currentTimeMillis()}"
        )
        val hadTrash = currentTrash.exists()
        if (hadTrash) {
            if (savedTrash.exists()) savedTrash.deleteRecursively()
            if (!currentTrash.renameTo(savedTrash)) {
                if (!currentTrash.copyRecursively(savedTrash, overwrite = true)) return false
                currentTrash.deleteRecursively()
            }
        }

        if (!replaceFolder(stagedRoot, targetRoot)) {
            // Put the untouched trash back after a failed swap.
            if (hadTrash) {
                if (!targetRoot.exists()) targetRoot.mkdirs()
                currentTrash.deleteRecursively()
                if (!savedTrash.renameTo(currentTrash)) {
                    savedTrash.copyRecursively(currentTrash, overwrite = true)
                    savedTrash.deleteRecursively()
                }
            }
            return false
        }

        if (hadTrash) {
            if (!targetRoot.exists()) targetRoot.mkdirs()
            if (!savedTrash.renameTo(currentTrash)) {
                if (!savedTrash.copyRecursively(currentTrash, overwrite = true)) return false
                savedTrash.deleteRecursively()
            }
        }
        return true
    }

    /**
     * Copies [stagedRoot] next to [targetRoot] first and only then swaps it in,
     * so a failed copy never destroys the current files.
     */
    private fun replaceFolder(stagedRoot: File, targetRoot: File): Boolean {
        val parent = targetRoot.parentFile ?: return false
        if (!parent.exists() && !parent.mkdirs()) return false

        val incoming = File(
            parent,
            ".${targetRoot.name}.importing-${System.currentTimeMillis()}"
        )
        if (incoming.exists()) incoming.deleteRecursively()
        if (!stagedRoot.copyRecursively(incoming, overwrite = true)) {
            incoming.deleteRecursively()
            return false
        }

        if (targetRoot.exists()) {
            targetRoot.deleteRecursively()
        }
        if (!incoming.renameTo(targetRoot)) {
            if (!incoming.copyRecursively(targetRoot, overwrite = true)) {
                incoming.deleteRecursively()
                return false
            }
            incoming.deleteRecursively()
        }
        return true
    }

    private fun cleanupImportingDirectories(base: File) {
        listOf(base, File(base, "documents")).forEach { directory ->
            directory.listFiles()
                ?.filter { file ->
                    file.name.startsWith(".") && file.name.contains(".importing-")
                }
                ?.forEach { file -> file.deleteRecursively() }
        }
    }

    private fun safeStagingFile(staging: File, name: String): File? {
        if (name.startsWith('/')) return null
        val segments = name.split('/')
        if (segments.any { segment -> segment.isEmpty() || segment == ".." }) {
            return null
        }

        val stagingRoot = runCatching { staging.canonicalFile }.getOrNull() ?: return null
        val target = runCatching { File(stagingRoot, name).canonicalFile }.getOrNull()
            ?: return null
        if (!target.path.startsWith(stagingRoot.path + File.separator)) {
            return null
        }
        return target
    }

    private fun baseDirectory(context: Context): File =
        context.getExternalFilesDir(null) ?: context.filesDir
}
