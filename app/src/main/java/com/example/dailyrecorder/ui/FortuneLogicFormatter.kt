package com.example.dailyrecorder.ui

import android.content.Context
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.FortuneCategory
import com.example.dailyrecorder.data.FortuneComparator
import com.example.dailyrecorder.data.FortuneControl
import com.example.dailyrecorder.data.FortuneDurationComparator
import com.example.dailyrecorder.data.FortuneLogic
import com.example.dailyrecorder.data.FortuneRules
import com.example.dailyrecorder.data.ScheduleEvent
import java.util.Locale
import kotlin.math.roundToInt

/** User-facing labels for the category / control / comparator rule model. */
object FortuneLogicFormatter {

    fun categoryLabel(context: Context, category: FortuneCategory): String =
        context.getString(
            when (category) {
                FortuneCategory.DIARY -> R.string.fortune_category_diary
                FortuneCategory.LONG_NOTE -> R.string.fortune_category_long_note
                FortuneCategory.CHECK_IN -> R.string.fortune_category_check_in
                FortuneCategory.ROUTE -> R.string.fortune_category_route
                FortuneCategory.SCHEDULE -> R.string.fortune_category_schedule
                FortuneCategory.ACCOUNTING -> R.string.fortune_category_accounting
                FortuneCategory.DATE -> R.string.fortune_category_date
                FortuneCategory.TIME -> R.string.fortune_category_time
            }
        )

    fun controlLabel(
        context: Context,
        category: FortuneCategory,
        control: FortuneControl
    ): String = context.getString(
        when {
            category == FortuneCategory.LONG_NOTE && control == FortuneControl.RECORD_COUNT ->
                R.string.fortune_control_long_note_count

            control == FortuneControl.SCHEDULE_COUNT -> R.string.fortune_control_schedule_count
            control == FortuneControl.WORD_COUNT -> R.string.fortune_control_word_count
            control == FortuneControl.RECORD_COUNT -> R.string.fortune_control_record_count
            control == FortuneControl.MOOD -> R.string.fortune_control_mood
            control == FortuneControl.LATITUDE -> R.string.fortune_control_latitude
            control == FortuneControl.LONGITUDE -> R.string.fortune_control_longitude
            control == FortuneControl.AMOUNT -> R.string.fortune_control_amount
            control == FortuneControl.DATE -> R.string.fortune_control_date
            else -> R.string.fortune_control_draw_time
        }
    )

    fun comparatorLabel(context: Context, comparator: FortuneComparator): String =
        context.getString(
            when (comparator) {
                FortuneComparator.GREATER -> R.string.fortune_op_gt
                FortuneComparator.LESS -> R.string.fortune_op_lt
                FortuneComparator.BETWEEN -> R.string.fortune_op_between
                FortuneComparator.EQUAL -> R.string.fortune_op_is
            }
        )

    fun durationComparatorLabel(
        context: Context,
        comparator: FortuneDurationComparator
    ): String = context.getString(
        when (comparator) {
            FortuneDurationComparator.NONE -> R.string.fortune_duration_none
            FortuneDurationComparator.GREATER -> R.string.fortune_op_gt
            FortuneDurationComparator.LESS -> R.string.fortune_op_lt
            FortuneDurationComparator.BETWEEN -> R.string.fortune_op_between
        }
    )

    /** The day count(s) of a duration condition, for example `5 天`. */
    fun durationValuesText(context: Context, logic: FortuneLogic): String {
        val first = context.resources.getQuantityString(
            R.plurals.fortune_duration_day,
            logic.durationValue1,
            logic.durationValue1
        )
        return if (logic.durationComparator == FortuneDurationComparator.BETWEEN) {
            context.resources.getQuantityString(
                R.plurals.fortune_duration_range,
                logic.durationValue2,
                logic.durationValue1,
                logic.durationValue2
            )
        } else {
            first
        }
    }

    fun parameterLabel(context: Context, control: FortuneControl): String =
        context.getString(
            when (control) {
                FortuneControl.WORD_COUNT -> R.string.fortune_param_word_count
                FortuneControl.RECORD_COUNT -> R.string.fortune_param_count
                FortuneControl.SCHEDULE_COUNT -> R.string.fortune_param_count
                FortuneControl.MOOD -> R.string.fortune_logic_param_mood
                FortuneControl.LATITUDE -> R.string.fortune_param_latitude
                FortuneControl.LONGITUDE -> R.string.fortune_param_longitude
                FortuneControl.AMOUNT -> R.string.fortune_param_amount
                FortuneControl.DRAW_TIME -> R.string.fortune_param_time
                FortuneControl.DATE -> R.string.fortune_param_date
            }
        )

    fun help(context: Context, category: FortuneCategory, control: FortuneControl): String =
        context.getString(
            when {
                control == FortuneControl.MOOD -> R.string.fortune_help_mood

                control == FortuneControl.SCHEDULE_COUNT -> R.string.fortune_help_schedule_count

                control == FortuneControl.WORD_COUNT && category == FortuneCategory.DIARY ->
                    R.string.fortune_help_diary_word_count

                control == FortuneControl.WORD_COUNT ->
                    R.string.fortune_help_long_note_word_count

                control == FortuneControl.RECORD_COUNT && category == FortuneCategory.LONG_NOTE ->
                    R.string.fortune_help_long_note_count

                control == FortuneControl.RECORD_COUNT && category == FortuneCategory.ROUTE ->
                    R.string.fortune_help_route_count

                control == FortuneControl.RECORD_COUNT && category == FortuneCategory.ACCOUNTING ->
                    R.string.fortune_help_accounting_count

                control == FortuneControl.RECORD_COUNT -> R.string.fortune_help_count
                control == FortuneControl.LATITUDE -> R.string.fortune_help_latitude
                control == FortuneControl.LONGITUDE -> R.string.fortune_help_longitude
                control == FortuneControl.AMOUNT -> R.string.fortune_help_amount
                control == FortuneControl.DRAW_TIME -> R.string.fortune_help_draw_time
                else -> R.string.fortune_help_date
            }
        )

    /** Example: `日记 · 字数 大于 500 · 持续天数 大于 5 天`. */
    fun summary(context: Context, logic: FortuneLogic): String = buildString {
        append(categoryLabel(context, logic.category))
        append(" · ")
        append(controlLabel(context, logic.category, logic.control))
        append(' ')
        append(comparatorLabel(context, logic.comparator))
        append(' ')
        append(valuesText(context, logic))
        if (logic.requiresDuration) {
            append(" · ")
            append(
                context.getString(
                    R.string.fortune_duration_summary,
                    durationComparatorLabel(context, logic.durationComparator),
                    durationValuesText(context, logic)
                )
            )
        }
    }

    fun valuesText(context: Context, logic: FortuneLogic): String {
        val first = formatValue(logic.control, logic.value1)
        return if (logic.comparator == FortuneComparator.BETWEEN) {
            context.getString(
                R.string.fortune_range,
                first,
                formatValue(logic.control, logic.value2)
            )
        } else {
            first
        }
    }

    fun formatValue(control: FortuneControl, value: Double): String = when {
        FortuneRules.isDate(control) -> formatMonthDay(value.roundToInt())
        FortuneRules.isTime(control) -> ScheduleEvent.formatTime(value.roundToInt())
        FortuneRules.isInteger(control) -> value.roundToInt().toString()
        else -> formatDecimal(value)
    }

    /** `1225` becomes `12-25`. */
    fun formatMonthDay(value: Int): String =
        String.format(Locale.US, "%02d-%02d", value / 100, value % 100)

    fun formatDecimal(value: Double): String {
        val text = String.format(Locale.US, "%.6f", value)
        return text.trimEnd('0').trimEnd('.')
    }
}
