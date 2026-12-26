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
import com.example.dailyrecorder.data.DiaryLockState
import com.example.dailyrecorder.data.NoteCategoryRef
import com.example.dailyrecorder.databinding.ItemDiaryBinding

class DiaryAdapter(
    private val categoryResolver: (NoteCategoryRef?) -> CategoryBadge? = { null },
    private val onOpen: (DiaryEntry) -> Unit
) : ListAdapter<DiaryEntry, DiaryAdapter.DiaryViewHolder>(DiaryDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DiaryViewHolder {
        val binding = ItemDiaryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return DiaryViewHolder(binding, onOpen, categoryResolver)
    }

    override fun onBindViewHolder(holder: DiaryViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class DiaryViewHolder(
        private val binding: ItemDiaryBinding,
        private val onOpen: (DiaryEntry) -> Unit,
        private val categoryResolver: (NoteCategoryRef?) -> CategoryBadge?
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
            binding.lockIcon.isVisible = item.security != DiaryLockState.NORMAL
            binding.lockIcon.setImageResource(
                if (item.security == DiaryLockState.HIDDEN) {
                    R.drawable.ic_eye_off
                } else {
                    R.drawable.ic_lock
                }
            )
            binding.lockIcon.contentDescription = if (item.security == DiaryLockState.HIDDEN) {
                context.getString(R.string.diary_hidden_content_description)
            } else {
                context.getString(R.string.diary_locked_content_description)
            }
            binding.wordCount.text = when (item.security) {
                DiaryLockState.LOCKED -> context.getString(R.string.diary_locked_word_count)
                DiaryLockState.HIDDEN -> context.getString(R.string.diary_hidden_word_count)
                DiaryLockState.NORMAL -> context.resources.getQuantityString(
                    R.plurals.word_count,
                    item.wordCount,
                    item.wordCount
                )
            }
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
            val category = categoryResolver(item.category)
            binding.categoryRow.isVisible = category != null
            if (category != null) {
                binding.categoryName.setTextColor(AppearanceCards.mutedContentColor(context))
                binding.categoryName.text = category.name
                binding.categoryDot.backgroundTintList =
                    ColorStateList.valueOf(category.color)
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
