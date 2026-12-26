package com.example.dailyrecorder.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.LongNoteEntry
import com.example.dailyrecorder.databinding.ItemLongNoteBinding

/** List version of the long-note screen. Cards match the diary list styling. */
class LongNoteAdapter(
    private val onOpen: (LongNoteEntry) -> Unit
) : ListAdapter<LongNoteEntry, LongNoteAdapter.LongNoteViewHolder>(LongNoteDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LongNoteViewHolder {
        val binding = ItemLongNoteBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return LongNoteViewHolder(binding, onOpen)
    }

    override fun onBindViewHolder(holder: LongNoteViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class LongNoteViewHolder(
        private val binding: ItemLongNoteBinding,
        private val onOpen: (LongNoteEntry) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private var entry: LongNoteEntry? = null

        init {
            binding.root.setOnClickListener {
                entry?.let(onOpen)
            }
        }

        fun bind(item: LongNoteEntry) {
            entry = item
            val context = binding.root.context
            binding.root.setCardBackgroundColor(
                ColorStateList.valueOf(AppearanceCards.cardColor(context))
            )
            binding.root.setStrokeColor(AppearanceCards.borderColor(context))
            binding.title.setTextColor(AppearanceCards.contentColor(context))
            binding.wordCount.setTextColor(AppearanceCards.mutedContentColor(context))
            binding.title.text = if (item.hasTitle) {
                item.title
            } else {
                context.getString(R.string.long_note_untitled)
            }
            binding.wordCount.text = context.resources.getQuantityString(
                R.plurals.word_count,
                item.wordCount,
                item.wordCount
            )
            binding.root.contentDescription = if (item.hasTitle) {
                context.resources.getQuantityString(
                    R.plurals.long_note_item_content_description,
                    item.wordCount,
                    item.title,
                    item.wordCount
                )
            } else {
                context.resources.getQuantityString(
                    R.plurals.long_note_item_content_description_untitled,
                    item.wordCount,
                    item.wordCount
                )
            }
        }
    }

    private object LongNoteDiff : DiffUtil.ItemCallback<LongNoteEntry>() {
        override fun areItemsTheSame(oldItem: LongNoteEntry, newItem: LongNoteEntry): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: LongNoteEntry, newItem: LongNoteEntry): Boolean =
            oldItem == newItem
    }
}
