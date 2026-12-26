package com.example.dailyrecorder.ui

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.ScheduleEvent
import com.example.dailyrecorder.databinding.ItemScheduleDayBinding
import java.util.Locale
import kotlin.math.roundToInt

/**
 * One cell of the schedule month grid. [date] is null for the blank cells
 * before the first day and after the last day of the month.
 */
data class ScheduleDay(
    val date: String?,
    val dayOfMonth: Int,
    val isToday: Boolean,
    val isSelected: Boolean = false,
    val events: List<ScheduleEvent> = emptyList()
)

class ScheduleDayAdapter(
    private val onDayClick: (String) -> Unit
) : ListAdapter<ScheduleDay, ScheduleDayAdapter.DayViewHolder>(DayDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayViewHolder {
        val binding = ItemScheduleDayBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return DayViewHolder(binding, onDayClick)
    }

    override fun onBindViewHolder(holder: DayViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class DayViewHolder(
        private val binding: ItemScheduleDayBinding,
        private val onDayClick: (String) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ScheduleDay) {
            val date = item.date
            if (date == null) {
                binding.dayText.text = null
                binding.dayText.background = null
                binding.dayText.typeface = Typeface.DEFAULT
                binding.eventContainer.removeAllViews()
                binding.root.contentDescription = null
                binding.root.isClickable = false
                binding.root.isFocusable = false
                binding.root.setOnClickListener(null)
                return
            }

            val context = binding.root.context
            binding.dayText.text =
                String.format(Locale.getDefault(), "%d", item.dayOfMonth)
            binding.dayText.typeface = if (item.isToday || item.isSelected) {
                Typeface.DEFAULT_BOLD
            } else {
                Typeface.DEFAULT
            }

            // Today is always marked with a thick white ring, even when it is
            // also the selected day.
            val strokeWidth = when {
                item.isToday -> 5f
                item.isSelected -> 2.5f
                else -> 1f
            }
            val strokeColor = if (item.isToday) {
                Color.WHITE
            } else {
                AppearanceCards.borderColor(context)
            }
            binding.dayText.background = AppearanceCards.calendarCircle(
                context,
                strokeWidth,
                strokeColor = strokeColor
            )
            binding.dayText.setTextColor(AppearanceCards.contentColor(context))

            bindEventLabels(item.events)

            val dateDescription = DiaryDates.displayWithWeekday(date)
            binding.root.contentDescription = if (item.events.isEmpty()) {
                dateDescription
            } else {
                dateDescription + "，" + item.events.joinToString("，") { event -> event.name }
            }
            binding.root.isClickable = true
            binding.root.isFocusable = true
            binding.root.setOnClickListener { onDayClick(date) }
        }

        private fun bindEventLabels(events: List<ScheduleEvent>) {
            binding.eventContainer.removeAllViews()
            if (events.isEmpty()) return

            val context = binding.root.context
            val density = context.resources.displayMetrics.density
            events.take(2).forEach { event ->
                val label = TextView(context).apply {
                    text = event.name
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setTextColor(ThemePalette.contrastOn(event.color))
                    background = GradientDrawable().apply {
                        cornerRadius = 4 * density
                        setColor(AppearanceCards.alphaOrOpaque(context, event.color, 0xB3))
                    }
                    setPadding(
                        (3 * density).roundToInt(),
                        (1 * density).roundToInt(),
                        (3 * density).roundToInt(),
                        (1 * density).roundToInt()
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                binding.eventContainer.addView(label)
            }

            if (events.size > 2) {
                val more = TextView(context).apply {
                    text = context.getString(R.string.event_more, events.size - 2)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                }
                MutedTextStyler.applyMuted(more, context)
                binding.eventContainer.addView(more)
            }
        }
    }

    private object DayDiff : DiffUtil.ItemCallback<ScheduleDay>() {
        override fun areItemsTheSame(oldItem: ScheduleDay, newItem: ScheduleDay): Boolean =
            oldItem.date == newItem.date && oldItem.dayOfMonth == newItem.dayOfMonth

        override fun areContentsTheSame(oldItem: ScheduleDay, newItem: ScheduleDay): Boolean =
            oldItem == newItem
    }
}
