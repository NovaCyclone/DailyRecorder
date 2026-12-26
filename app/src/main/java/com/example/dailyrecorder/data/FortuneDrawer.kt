package com.example.dailyrecorder.data

import android.content.Context
import java.util.Calendar
import kotlin.random.Random

/**
 * Draws a prompt for one day:
 *
 * 1. every custom logic is evaluated against that day,
 * 2. `main.txt` (weight 1) and the prompt file of every matching logic join a
 *    weighted random draw,
 * 3. a random line of the picked file is returned.
 *
 * A logic with a streak condition ("持续天数") also requires its base rule to
 * hold for the days before the drawing day, so the day data is built per date
 * and cached for the whole draw.
 *
 * Prompt files without any usable line are skipped so an empty file can never
 * consume a draw.
 */
class FortuneDrawer(
    private val store: FortuneStore,
    private val logicStore: FortuneLogicStore,
    private val diaryRepository: DiaryRepository,
    private val longNoteRepository: LongNoteRepository,
    private val checkInRepository: CheckInRepository,
    private val eventRepository: EventRepository,
    private val accountingRepository: AccountingRepository
) {

    companion object {
        fun from(context: Context): FortuneDrawer = FortuneDrawer(
            store = FortuneStore.from(context),
            logicStore = FortuneLogicStore.from(context),
            diaryRepository = DiaryRepository.from(context),
            longNoteRepository = LongNoteRepository.from(context),
            checkInRepository = CheckInRepository.from(context),
            eventRepository = EventRepository.from(context),
            accountingRepository = AccountingRepository.from(context)
        )
    }

    fun draw(date: String, wordCount: Int, random: Random = Random.Default): String? {
        val logics = logicStore.load()
        // "抽签时间" compares the clock time of this draw.
        val clock = Calendar.getInstance()
        val drawMinute = clock.get(Calendar.HOUR_OF_DAY) * 60 + clock.get(Calendar.MINUTE)
        val days = DayContexts(date, wordCount, logics, drawMinute)
        val candidates = ArrayList<PromptFile>()

        addCandidate(candidates, FortuneStore.MAIN_FILE_NAME, FortuneStore.MAIN_WEIGHT)
        logics
            .filter { logic -> matches(logic, days) }
            .forEach { logic -> addCandidate(candidates, logic.fileName, logic.weight) }

        if (candidates.isEmpty()) return null
        var roll = random.nextLong(candidates.sumOf { candidate -> candidate.weight.toLong() })
        for (candidate in candidates) {
            if (roll < candidate.weight) {
                return candidate.prompts.randomOrNull(random)
            }
            roll -= candidate.weight
        }
        return null
    }

    private fun matches(logic: FortuneLogic, days: DayContexts): Boolean {
        if (!FortuneEvaluator.matches(logic, days.contextOf(days.drawingDate))) return false
        if (!logic.requiresDuration) return true
        return FortuneStreak.matches(logic, days.streakOf(logic))
    }

    private fun addCandidate(
        candidates: MutableList<PromptFile>,
        fileName: String,
        weight: Int
    ) {
        if (weight <= 0) return
        val prompts = store.readPrompts(fileName)
        if (prompts.isEmpty()) return
        candidates += PromptFile(fileName, weight, prompts)
    }

    /**
     * Builds [FortuneContext]s for the drawing day and the days before it, and
     * caches every source that would otherwise be re-read for each day.
     */
    private inner class DayContexts(
        val drawingDate: String,
        private val drawingWordCount: Int,
        logics: List<FortuneLogic>,
        private val drawMinute: Int
    ) {
        private val categories = logics.map { logic -> logic.category }.toSet()
        private val needsDiary = FortuneCategory.DIARY in categories
        private val needsLongNote = FortuneCategory.LONG_NOTE in categories
        private val needsCheckIn = FortuneCategory.CHECK_IN in categories
        private val needsRoute = FortuneCategory.ROUTE in categories
        private val needsSchedule = FortuneCategory.SCHEDULE in categories
        private val needsAccounting = FortuneCategory.ACCOUNTING in categories

        private val contexts = HashMap<String, FortuneContext>()
        private val checkInsByDate = HashMap<String, List<CheckInEntry>>()

        private val longNotes by lazy { longNoteRepository.listEntries() }
        private val allEvents by lazy { eventRepository.allEvents() }
        private val diaryCounts by lazy { diaryRepository.countsModifiedByDate() }
        private val checkInCounts by lazy { checkInRepository.countsModifiedByDate() }
        private val routeCounts by lazy { checkInRepository.routeCountsModifiedByDate() }
        private val accountingByMonth = HashMap<String, List<AccountingEntry>>()

        fun contextOf(date: String): FortuneContext =
            contexts.getOrPut(date) { build(date) }

        /**
         * Number of consecutive days ending on [drawingDate] that satisfy the
         * base rule, capped at the point where the streak condition is decided.
         */
        fun streakOf(logic: FortuneLogic): Int {
            val limit = FortuneStreak.daysToInspect(logic)
            if (limit <= 0) return 0
            var streak = 0
            var date = drawingDate
            while (true) {
                if (streak >= limit) break
                if (!FortuneEvaluator.matches(logic, contextOf(date))) break
                streak++
                date = DiaryDates.plusDays(date, -1) ?: break
            }
            return streak
        }

        private fun accountingEntriesOf(date: String): List<AccountingEntry> {
            val month = DiaryDates.monthOf(date)
            val entries = accountingByMonth.getOrPut(month) {
                accountingRepository.listEntries(month)
            }
            return entries.filter { entry -> entry.date == date }
        }

        private fun build(date: String): FortuneContext {
            val longNotesToday = if (needsLongNote) {
                longNotes.filter { note ->
                    DiaryDates.dateOfMillis(note.lastModified) == date
                }
            } else {
                emptyList()
            }
            val checkInsToday = if (needsCheckIn) {
                checkInsByDate.getOrPut(date) { checkInRepository.entriesForDate(date) }
            } else {
                emptyList()
            }
            val accountingToday = if (needsAccounting) {
                accountingEntriesOf(date)
            } else {
                emptyList()
            }

            return FortuneContext(
                diaryWordCount = when {
                    !needsDiary -> 0
                    date == drawingDate -> drawingWordCount
                    else -> diaryRepository.entryFor(date)?.wordCount ?: 0
                },
                diaryCount = if (needsDiary) diaryCounts[date] ?: 0 else 1,
                longNoteCount = longNotesToday.size,
                longNoteWordCount = longNotesToday.sumOf { note -> note.wordCount },
                checkInCount = if (needsCheckIn) checkInCounts[date] ?: 0 else 0,
                checkIns = checkInsToday,
                routeCount = if (needsRoute) routeCounts[date] ?: 0 else 0,
                events = if (needsSchedule) {
                    allEvents.filter { event -> event.date == date }
                } else {
                    emptyList()
                },
                accountingCount = accountingToday.size,
                accountingAmount = accountingToday.sumOf { entry ->
                    entry.amount.toDoubleOrNull() ?: 0.0
                },
                diaryMood = if (needsDiary) diaryRepository.readMood(date) else null,
                date = date,
                drawMinute = drawMinute
            )
        }
    }

    private class PromptFile(
        val fileName: String,
        val weight: Int,
        val prompts: List<String>
    )
}
