package com.example.dailyrecorder.ui

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.CardStyleStore
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.databinding.ItemCalendarDayBinding
import java.util.Locale

/**
 * One cell of the month grid. [date] is null for the blank cells before the
 * first day and after the last day of the month.
 */
data class CalendarDay(
    val date: String?,
    val dayOfMonth: Int,
    val hasDiary: Boolean,
    val isToday: Boolean,
    val isSelected: Boolean,
    val mood: Int? = null,
    /** Highlighted in the important-event calendar view. */
    val isHighlighted: Boolean = false,
    /** False in the event calendar for days without that important event. */
    val isSelectable: Boolean = true
)

class CalendarDayAdapter(
    private val onDayClick: (String) -> Unit
) : ListAdapter<CalendarDay, CalendarDayAdapter.DayViewHolder>(DayDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayViewHolder {
        val binding = ItemCalendarDayBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return DayViewHolder(binding, onDayClick)
    }

    override fun onBindViewHolder(holder: DayViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class DayViewHolder(
        private val binding: ItemCalendarDayBinding,
        private val onDayClick: (String) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: CalendarDay) {
            val date = item.date
            if (date == null) {
                binding.dayText.text = null
                binding.dayText.isSelected = false
                binding.dayText.isActivated = false
                binding.dayText.typeface = Typeface.DEFAULT
                binding.dayText.background = null
                binding.diaryDot.visibility = View.INVISIBLE
                binding.root.isClickable = false
                binding.root.isFocusable = false
                binding.root.contentDescription = null
                binding.root.setOnClickListener(null)
                return
            }

            val context = binding.root.context
            binding.dayText.text = String.format(Locale.getDefault(), "%d", item.dayOfMonth)
            binding.dayText.isSelected = item.isSelected
            binding.dayText.isActivated = item.isToday
            binding.dayText.typeface = if (item.isToday || item.isSelected || item.isHighlighted) {
                Typeface.DEFAULT_BOLD
            } else {
                Typeface.DEFAULT
            }

            // Today is always marked with a thick white ring, even when it is
            // also the selected day.
            val strokeWidth = when {
                item.isToday -> 5f
                item.isSelected -> 2.5f
                item.isHighlighted -> 2f
                else -> 1f
            }
            val strokeColor = if (item.isToday) {
                Color.WHITE
            } else {
                AppearanceCards.borderColor(context)
            }
            val mood = item.mood
            val moodFill = mood?.let { level ->
                AppearanceCards.alphaOrOpaque(context, MoodPalette.color(level), 0x4D)
            }
            // In the event calendar an event day uses its diary mood color;
            // days without the event arrive with mood == null and therefore
            // look exactly like the normal "no diary" day.
            val fill = moodFill ?: AppearanceCards.cardColor(context)
            binding.dayText.background = AppearanceCards.calendarCircle(
                context,
                strokeWidth,
                fill,
                strokeColor
            )
            binding.dayText.setTextColor(
                if (mood != null) {
                    if (CardStyleStore.isOpaque(context)) {
                        MoodPalette.textColor(mood)
                    } else if (isNightMode(context)) {
                        Color.WHITE
                    } else {
                        Color.BLACK
                    }
                } else {
                    AppearanceCards.contentColor(context)
                }
            )

            val fallbackDotColor = ContextCompat.getColor(context, R.color.brand_secondary)
            val moodColor = item.mood?.let { mood ->
                if (mood == 4) fallbackDotColor else MoodPalette.color(mood)
            } ?: fallbackDotColor
            binding.diaryDot.backgroundTintList = ColorStateList.valueOf(moodColor)
            binding.diaryDot.visibility = if (item.hasDiary) View.VISIBLE else View.INVISIBLE

            binding.root.isClickable = item.isSelectable
            binding.root.isFocusable = true
            val statusRes = when {
                item.isHighlighted -> R.string.calendar_event_included
                !item.isSelectable -> R.string.calendar_event_not_included
                item.hasDiary -> R.string.calendar_has_diary
                else -> R.string.calendar_no_diary
            }
            val dayDescription = context.getString(
                R.string.calendar_day_content_description,
                DiaryDates.displayWithWeekday(date),
                context.getString(statusRes)
            )
            val moodDescription = item.mood?.let { mood ->
                context.getString(
                    R.string.calendar_mood_description,
                    context.getString(MoodPalette.labelRes(mood))
                )
            }
            binding.root.contentDescription = if (moodDescription != null) {
                "$dayDescription，$moodDescription"
            } else {
                dayDescription
            }
            if (item.isSelectable) {
                binding.root.setOnClickListener { onDayClick(date) }
            } else {
                binding.root.setOnClickListener(null)
            }
        }
    }

    private object DayDiff : DiffUtil.ItemCallback<CalendarDay>() {
        override fun areItemsTheSame(oldItem: CalendarDay, newItem: CalendarDay): Boolean =
            oldItem.date == newItem.date

        override fun areContentsTheSame(oldItem: CalendarDay, newItem: CalendarDay): Boolean =
            oldItem == newItem
    }
}

private fun isNightMode(context: android.content.Context): Boolean {
    val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
    return uiMode == Configuration.UI_MODE_NIGHT_YES
}
