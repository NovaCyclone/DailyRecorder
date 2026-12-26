package com.example.dailyrecorder.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.DiaryEntry
import com.example.dailyrecorder.databinding.ItemDiaryBinding

class DiaryAdapter(
    private val onOpen: (DiaryEntry) -> Unit
) : ListAdapter<DiaryEntry, DiaryAdapter.DiaryViewHolder>(DiaryDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DiaryViewHolder {
        val binding = ItemDiaryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return DiaryViewHolder(binding, onOpen)
    }

    override fun onBindViewHolder(holder: DiaryViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class DiaryViewHolder(
        private val binding: ItemDiaryBinding,
        private val onOpen: (DiaryEntry) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private var entry: DiaryEntry? = null

        init {
            binding.root.setOnClickListener {
                entry?.let(onOpen)
            }
        }

        fun bind(item: DiaryEntry) {
            entry = item
            val context = binding.root.context
            val isToday = item.date == DiaryDates.today()
            binding.date.text = if (isToday) {
                context.getString(R.string.list_date_today, item.displayDate)
            } else {
                item.displayDate
            }
            binding.root.setCardBackgroundColor(ColorStateList.valueOf(AppearanceCards.cardColor(context)))
            binding.root.setStrokeColor(AppearanceCards.borderColor(context))
            binding.date.setTextColor(AppearanceCards.subtitleColor(context))
            binding.title.setTextColor(AppearanceCards.contentColor(context))
            binding.wordCount.setTextColor(AppearanceCards.mutedContentColor(context))
            binding.title.text = item.title
            binding.title.isVisible = item.hasTitle
            binding.wordCount.text = context.resources.getQuantityString(
                R.plurals.word_count,
                item.wordCount,
                item.wordCount
            )
            binding.root.contentDescription = if (item.hasTitle) {
                context.resources.getQuantityString(
                    R.plurals.diary_item_content_description,
                    item.wordCount,
                    item.displayDate,
                    item.title,
                    item.wordCount
                )
            } else {
                context.resources.getQuantityString(
                    R.plurals.diary_item_content_description_date,
                    item.wordCount,
                    item.displayDate,
                    item.wordCount
                )
            }
        }
    }

    private object DiaryDiff : DiffUtil.ItemCallback<DiaryEntry>() {
        override fun areItemsTheSame(oldItem: DiaryEntry, newItem: DiaryEntry): Boolean =
            oldItem.date == newItem.date

        override fun areContentsTheSame(oldItem: DiaryEntry, newItem: DiaryEntry): Boolean =
            oldItem == newItem
    }
}
