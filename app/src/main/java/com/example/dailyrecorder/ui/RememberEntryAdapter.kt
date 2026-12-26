package com.example.dailyrecorder.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.RememberEntry
import com.example.dailyrecorder.databinding.ItemRememberEntryBinding
import java.text.DateFormat
import java.util.Date

/** Card list of remember entries. */
class RememberEntryAdapter(
    private val onOpen: (RememberEntry) -> Unit
) : ListAdapter<RememberEntry, RememberEntryAdapter.Holder>(Diff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemRememberEntryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding, onOpen)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    class Holder(
        private val binding: ItemRememberEntryBinding,
        private val onOpen: (RememberEntry) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private var entry: RememberEntry? = null
        private val dateFormat: DateFormat =
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)

        init {
            binding.root.setOnClickListener { entry?.let(onOpen) }
        }

        fun bind(item: RememberEntry) {
            entry = item
            val context = binding.root.context
            binding.root.setCardBackgroundColor(
                ColorStateList.valueOf(AppearanceCards.cardColor(context))
            )
            binding.root.setStrokeColor(AppearanceCards.borderColor(context))
            binding.icon.imageTintList = ColorStateList.valueOf(
                AppearanceCards.subtitleColor(context)
            )
            binding.name.setTextColor(AppearanceCards.contentColor(context))
            binding.summary.setTextColor(AppearanceCards.mutedContentColor(context))
            binding.date.setTextColor(AppearanceCards.mutedContentColor(context))

            binding.name.text = item.name.ifBlank {
                context.getString(R.string.remember_untitled)
            }
            val names = item.contents
                .filter { content -> content.visible }
                .map { content -> content.name }
            binding.summary.text = when {
                item.contents.isEmpty() -> context.getString(R.string.remember_no_contents)
                names.isEmpty() -> context.getString(R.string.remember_no_visible_contents)
                else -> context.getString(
                    R.string.remember_contents_summary,
                    names.joinToString(" · ")
                )
            }
            binding.date.text = context.getString(
                R.string.remember_updated_at,
                dateFormat.format(Date(item.updatedAt))
            )
            binding.root.contentDescription = binding.name.text
        }
    }

    private object Diff : DiffUtil.ItemCallback<RememberEntry>() {
        override fun areItemsTheSame(oldItem: RememberEntry, newItem: RememberEntry): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: RememberEntry, newItem: RememberEntry): Boolean =
            oldItem == newItem
    }
}
