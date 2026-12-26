package com.example.dailyrecorder.data

/** The record family a custom draw rule looks at. */
enum class FortuneCategory(val filePrefix: String) {
    DIARY("diary"),
    LONG_NOTE("longnote"),
    CHECK_IN("checkin"),
    ROUTE("route"),
    SCHEDULE("schedule"),
    ACCOUNTING("accounting"),
    DATE("date"),
    TIME("time")
}

/** What is measured inside a category. */
enum class FortuneControl {
    WORD_COUNT,
    RECORD_COUNT,
    SCHEDULE_COUNT,
    LATITUDE,
    LONGITUDE,
    AMOUNT,
    MOOD,
    DATE,
    DRAW_TIME
}

/** How the measured value is compared with the rule's value(s). */
enum class FortuneComparator {
    GREATER,
    LESS,
    BETWEEN,
    EQUAL
}

/**
 * Optional streak condition: how many consecutive days the base rule has to
 * hold for, counting the drawing day itself. [NONE] ignores the condition, so
 * rules saved before it existed keep working unchanged.
 */
enum class FortuneDurationComparator {
    NONE,
    GREATER,
    LESS,
    BETWEEN
}

/**
 * A user-defined draw rule.
 *
 * [category] + [control] pick one measurable value for the day being drawn;
 * [comparator] compares it with [value1] (and [value2] for BETWEEN). When the
 * rule matches, [fileName] joins the weighted draw with [weight].
 *
 * [durationComparator] optionally requires the same base rule to hold for a
 * number of consecutive days ending on the drawing day: [durationValue1] (and
 * [durationValue2] for BETWEEN) are that many days.
 *
 * Times are stored as minutes from midnight, amounts and coordinates as
 * decimal numbers, counts as whole numbers.
 */
data class FortuneLogic(
    val id: String,
    val category: FortuneCategory,
    val control: FortuneControl,
    val comparator: FortuneComparator,
    val weight: Int,
    val fileName: String,
    val value1: Double = 0.0,
    val value2: Double = 0.0,
    val durationComparator: FortuneDurationComparator = FortuneDurationComparator.NONE,
    val durationValue1: Int = 0,
    val durationValue2: Int = 0
) {
    /** True when the rule also requires a streak of matching days. */
    val requiresDuration: Boolean
        get() = durationComparator != FortuneDurationComparator.NONE
}

/** Which controls exist per category and which txt file prefix they use. */
object FortuneRules {

    fun controlsFor(category: FortuneCategory): List<FortuneControl> = when (category) {
        FortuneCategory.DIARY -> listOf(
            FortuneControl.WORD_COUNT,
            FortuneControl.RECORD_COUNT,
            FortuneControl.MOOD
        )

        FortuneCategory.LONG_NOTE -> listOf(
            FortuneControl.WORD_COUNT,
            FortuneControl.RECORD_COUNT
        )

        FortuneCategory.CHECK_IN -> listOf(
            FortuneControl.RECORD_COUNT,
            FortuneControl.LONGITUDE,
            FortuneControl.LATITUDE
        )

        FortuneCategory.ROUTE -> listOf(FortuneControl.RECORD_COUNT)

        FortuneCategory.SCHEDULE -> listOf(FortuneControl.SCHEDULE_COUNT)

        FortuneCategory.ACCOUNTING -> listOf(
            FortuneControl.RECORD_COUNT,
            FortuneControl.AMOUNT
        )

        FortuneCategory.DATE -> listOf(FortuneControl.DATE)

        FortuneCategory.TIME -> listOf(FortuneControl.DRAW_TIME)
    }

    fun isSupported(category: FortuneCategory, control: FortuneControl): Boolean =
        control in controlsFor(category)

    /** Prompt file name prefix for a new rule. */
    fun filePrefix(category: FortuneCategory, control: FortuneControl): String = when (control) {
        FortuneControl.WORD_COUNT -> "wordcount"
        FortuneControl.RECORD_COUNT -> category.filePrefix
        FortuneControl.SCHEDULE_COUNT -> FortuneCategory.SCHEDULE.filePrefix
        FortuneControl.MOOD -> "mood"
        FortuneControl.LATITUDE,
        FortuneControl.LONGITUDE -> FortuneCategory.CHECK_IN.filePrefix

        FortuneControl.AMOUNT -> FortuneCategory.ACCOUNTING.filePrefix
        FortuneControl.DATE -> FortuneCategory.DATE.filePrefix
        FortuneControl.DRAW_TIME -> FortuneCategory.TIME.filePrefix
    }

    /** Comparators offered for a control: dates only use 是 / 介于. */
    fun comparatorsFor(control: FortuneControl): List<FortuneComparator> =
        if (control == FortuneControl.DATE) {
            listOf(FortuneComparator.EQUAL, FortuneComparator.BETWEEN)
        } else {
            listOf(
                FortuneComparator.GREATER,
                FortuneComparator.LESS,
                FortuneComparator.BETWEEN
            )
        }

    fun isInteger(control: FortuneControl): Boolean =
        control == FortuneControl.WORD_COUNT ||
            control == FortuneControl.RECORD_COUNT ||
            control == FortuneControl.SCHEDULE_COUNT ||
            control == FortuneControl.MOOD ||
            control == FortuneControl.DATE

    fun isDecimal(control: FortuneControl): Boolean =
        control == FortuneControl.LATITUDE ||
            control == FortuneControl.LONGITUDE ||
            control == FortuneControl.AMOUNT

    fun isTime(control: FortuneControl): Boolean = control == FortuneControl.DRAW_TIME

    /** Month-day controls store the value as `月 * 100 + 日`. */
    fun isDate(control: FortuneControl): Boolean = control == FortuneControl.DATE

    /** Moods use the 1..7 scale of the diary editor. */
    fun isMood(control: FortuneControl): Boolean = control == FortuneControl.MOOD

    const val MIN_MOOD = 1
    const val MAX_MOOD = 7
}
