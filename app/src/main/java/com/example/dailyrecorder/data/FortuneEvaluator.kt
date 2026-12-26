package com.example.dailyrecorder.data

/**
 * The measured values of one day, used by every custom draw rule.
 *
 * Counts follow "modified on the drawing day, including newly created
 * records": diary / check-in / route files and long notes use their last-saved
 * time and accounting uses the entry's date. The schedule count is the number
 * of events dated on the drawing day. [checkIns] and [events] are that day's
 * own records, used by the coordinate and schedule controls. [diaryMood] is the
 * diary mood (1..7) of that day, or null when the day has no mood recorded.
 * [date] is the day being evaluated and [drawMinute] the clock time of the
 * draw, both used by the date and draw-time categories.
 */
data class FortuneContext(
    val diaryWordCount: Int,
    val diaryCount: Int,
    val longNoteCount: Int,
    val longNoteWordCount: Int,
    val checkInCount: Int,
    val checkIns: List<CheckInEntry>,
    val routeCount: Int,
    val events: List<ScheduleEvent>,
    val accountingCount: Int,
    val accountingAmount: Double,
    val diaryMood: Int? = null,
    val date: String = "",
    val drawMinute: Int = 0
)

/**
 * Evaluates one [FortuneLogic] against a [FortuneContext].
 *
 * Coordinate controls match when at least one of the day's check-ins satisfies
 * them; the schedule count uses the number of events dated that day. All other
 * controls use one aggregate number for the day.
 */
object FortuneEvaluator {

    fun matches(logic: FortuneLogic, context: FortuneContext): Boolean {
        if (!FortuneRules.isSupported(logic.category, logic.control)) return false

        return when (logic.control) {
            FortuneControl.LATITUDE -> context.checkIns.any { entry ->
                compare(entry.location.latitude, logic)
            }

            FortuneControl.LONGITUDE -> context.checkIns.any { entry ->
                compare(entry.location.longitude, logic)
            }

            // Date and draw-time rules read the drawing day itself.
            FortuneControl.DATE -> compare(monthDay(context.date).toDouble(), logic)
            FortuneControl.DRAW_TIME -> compare(context.drawMinute.toDouble(), logic)

            else -> metric(logic, context)?.let { value -> compare(value, logic) } ?: false
        }
    }

    /** `yyyy-MM-dd` becomes `月 * 100 + 日`, or -1 for an unusable date. */
    private fun monthDay(date: String): Int =
        date.takeLast(5).replace("-", "").toIntOrNull() ?: -1

    private fun metric(logic: FortuneLogic, context: FortuneContext): Double? =
        when (logic.category) {
            FortuneCategory.DIARY -> when (logic.control) {
                FortuneControl.WORD_COUNT -> context.diaryWordCount.toDouble()
                FortuneControl.RECORD_COUNT -> context.diaryCount.toDouble()
                // A day without a mood cannot satisfy a mood condition.
                FortuneControl.MOOD -> context.diaryMood?.toDouble()
                else -> null
            }

            FortuneCategory.LONG_NOTE -> when (logic.control) {
                FortuneControl.WORD_COUNT -> context.longNoteWordCount.toDouble()
                FortuneControl.RECORD_COUNT -> context.longNoteCount.toDouble()
                else -> null
            }

            FortuneCategory.CHECK_IN -> if (logic.control == FortuneControl.RECORD_COUNT) {
                context.checkInCount.toDouble()
            } else {
                null
            }

            FortuneCategory.ROUTE -> if (logic.control == FortuneControl.RECORD_COUNT) {
                context.routeCount.toDouble()
            } else {
                null
            }

            FortuneCategory.SCHEDULE -> if (logic.control == FortuneControl.SCHEDULE_COUNT) {
                context.events.size.toDouble()
            } else {
                null
            }

            FortuneCategory.ACCOUNTING -> when (logic.control) {
                FortuneControl.RECORD_COUNT -> context.accountingCount.toDouble()
                FortuneControl.AMOUNT -> context.accountingAmount
                else -> null
            }

            FortuneCategory.DATE,
            FortuneCategory.TIME -> null
        }

    private fun compare(value: Double, logic: FortuneLogic): Boolean {
        val low = minOf(logic.value1, logic.value2)
        val high = maxOf(logic.value1, logic.value2)
        return when (logic.comparator) {
            FortuneComparator.GREATER -> value > logic.value1
            FortuneComparator.LESS -> value < logic.value1
            FortuneComparator.BETWEEN -> value in low..high
            FortuneComparator.EQUAL -> value == logic.value1
        }
    }
}
