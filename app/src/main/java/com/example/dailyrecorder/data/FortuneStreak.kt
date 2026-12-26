package com.example.dailyrecorder.data

/**
 * The optional "consecutive days" condition of a custom draw rule.
 *
 * The streak is counted from the drawing day backwards and includes that day,
 * so "diary over 100 words, duration greater than 5" only matches when today
 * and the five days before it all satisfy the base rule. A day whose base rule
 * does not hold (for example a day without a diary) ends the streak.
 */
object FortuneStreak {

    /** Largest day count the editor accepts. */
    const val MAX_INPUT_DAYS = 365

    /** Longest streak inspected; one day past [MAX_INPUT_DAYS] is enough. */
    const val MAX_STREAK = MAX_INPUT_DAYS + 1

    /** Whether a streak of [streak] matching days satisfies [logic]. */
    fun matches(logic: FortuneLogic, streak: Int): Boolean =
        when (logic.durationComparator) {
            FortuneDurationComparator.NONE -> true
            FortuneDurationComparator.GREATER -> streak > logic.durationValue1
            FortuneDurationComparator.LESS -> streak < logic.durationValue1

            FortuneDurationComparator.BETWEEN -> {
                val low = minOf(logic.durationValue1, logic.durationValue2)
                val high = maxOf(logic.durationValue1, logic.durationValue2)
                streak in low..high
            }
        }

    /**
     * How many consecutive days, including the drawing day, must be inspected
     * before [matches] is certain: one day past the boundary the comparison
     * uses. Returns 0 when the rule has no streak condition.
     */
    fun daysToInspect(logic: FortuneLogic): Int {
        val days = when (logic.durationComparator) {
            FortuneDurationComparator.NONE -> return 0
            FortuneDurationComparator.GREATER -> logic.durationValue1 + 1
            FortuneDurationComparator.LESS -> logic.durationValue1
            FortuneDurationComparator.BETWEEN ->
                maxOf(logic.durationValue1, logic.durationValue2) + 1
        }
        return days.coerceIn(1, MAX_STREAK)
    }
}
