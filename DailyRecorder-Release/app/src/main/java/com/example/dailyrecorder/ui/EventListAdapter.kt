package com.example.dailyrecorder.ui

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.ScheduleEvent
import com.example.dailyrecorder.databinding.ItemEventBinding

/** Vertical list used by the schedule "事件视图". */
class EventListAdapter(
    private val onClick: (ScheduleEvent) -> Unit
) : ListAdapter<ScheduleEvent, EventListAdapter.EventViewHolder>(EventDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EventViewHolder {
        val binding = ItemEventBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return EventViewHolder(binding, onClick)
    }

    override fun onBindViewHolder(holder: EventViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class EventViewHolder(
        private val binding: ItemEventBinding,
        private val onClick: (ScheduleEvent) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(event: ScheduleEvent) {
            val context = binding.root.context
            binding.root.setCardBackgroundColor(
                ColorStateList.valueOf(AppearanceCards.cardColor(context))
            )
            binding.root.setStrokeColor(AppearanceCards.borderColor(context))
            binding.eventDate.setTextColor(AppearanceCards.subtitleColor(context))
            binding.eventName.setTextColor(AppearanceCards.contentColor(context))
            binding.eventTime.setTextColor(AppearanceCards.mutedContentColor(context))
            binding.eventDate.text = DiaryDates.displayWithWeekday(event.date)
            binding.eventName.text = event.name
            binding.eventTime.text = if (event.isAllDay) {
                context.getString(R.string.event_all_day)
            } else {
                event.timeLabel
            }

            val density = binding.root.resources.displayMetrics.density
            binding.eventColorBar.background = GradientDrawable().apply {
                cornerRadius = 2 * density
                setColor(ColorUtils.setAlphaComponent(event.color, 0xB3))
            }
            binding.root.setOnClickListener { onClick(event) }
            binding.root.setOnLongClickListener(null)
        }
    }

    private object EventDiff : DiffUtil.ItemCallback<ScheduleEvent>() {
        override fun areItemsTheSame(oldItem: ScheduleEvent, newItem: ScheduleEvent): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: ScheduleEvent, newItem: ScheduleEvent): Boolean =
            oldItem == newItem
    }
}
