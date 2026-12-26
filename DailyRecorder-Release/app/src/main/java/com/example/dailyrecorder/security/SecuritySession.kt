package com.example.dailyrecorder.security

/**
 * In-memory unlock state for one process.  Nothing here is persisted: a
 * process restart or [lockAll] returns the app to the locked state.
 */
object SecuritySession {

    @Volatile
    private var appUnlocked = false

    private val unlockedModules = mutableSetOf<SecurityModule>()
    private val unlockedDiaries = mutableSetOf<String>()
    private val unlockedLongNotes = mutableSetOf<Int>()

    @Volatile
    private var diaryHiddenRevealed = false

    @Volatile
    private var longNoteHiddenRevealed = false

    @Volatile
    private var passwordSettingsUnlocked = false

    @Volatile
    private var backgroundAt = 0L

    fun isAppUnlocked(): Boolean = appUnlocked

    fun markAppUnlocked() {
        appUnlocked = true
    }

    fun isModuleUnlocked(module: SecurityModule): Boolean =
        unlockedModules.contains(module)

    fun markModuleUnlocked(module: SecurityModule) {
        unlockedModules += module
    }

    fun isDiaryUnlocked(date: String): Boolean = unlockedDiaries.contains(date)

    fun markDiaryUnlocked(date: String) {
        unlockedDiaries += date
    }

    fun isLongNoteUnlocked(id: Int): Boolean = unlockedLongNotes.contains(id)

    fun markLongNoteUnlocked(id: Int) {
        unlockedLongNotes += id
    }

    fun isDiaryHiddenRevealed(): Boolean = diaryHiddenRevealed

    fun revealDiaryHidden() {
        diaryHiddenRevealed = true
    }

    fun isLongNoteHiddenRevealed(): Boolean = longNoteHiddenRevealed

    fun revealLongNoteHidden() {
        longNoteHiddenRevealed = true
    }

    fun isPasswordSettingsUnlocked(): Boolean = passwordSettingsUnlocked

    fun markPasswordSettingsUnlocked() {
        passwordSettingsUnlocked = true
    }

    fun clearPasswordSettingsUnlocked() {
        passwordSettingsUnlocked = false
    }

    fun lockAll() {
        appUnlocked = false
        unlockedModules.clear()
        unlockedDiaries.clear()
        unlockedLongNotes.clear()
        diaryHiddenRevealed = false
        longNoteHiddenRevealed = false
        passwordSettingsUnlocked = false
    }

    fun onBackground() {
        backgroundAt = android.os.SystemClock.elapsedRealtime()
    }

    /** True when the app was in the background for at least [graceMillis]. */
    fun wasBackgroundLongEnough(graceMillis: Long): Boolean {
        if (backgroundAt <= 0L) return true
        return android.os.SystemClock.elapsedRealtime() - backgroundAt >= graceMillis
    }

    fun resetBackgroundTimer() {
        backgroundAt = 0L
    }
}
