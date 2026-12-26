package com.example.dailyrecorder.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.ImportantEvent
import com.example.dailyrecorder.databinding.ItemImportantEventBinding
import java.text.DateFormat
import java.util.Date

/**
 * Important-event class list. A card shows the class name and its element
 * (variable) names; the values are filled in only when the class is inserted
 * into a diary.
 */
class ImportantEventAdapter(
    private val onOpen: (ImportantEvent) -> Unit
) : ListAdapter<ImportantEvent, ImportantEventAdapter.Holder>(Diff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemImportantEventBinding.inflate(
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
        private val binding: ItemImportantEventBinding,
        private val onOpen: (ImportantEvent) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private var event: ImportantEvent? = null
        private val dateFormat: DateFormat =
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)

        init {
            binding.root.setOnClickListener {
                event?.let(onOpen)
            }
        }

        fun bind(item: ImportantEvent) {
            event = item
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
                context.getString(R.string.important_event_untitled)
            }
            val elementNames = item.elements
                .filter { element -> element.visible }
                .map { element -> element.name }
            binding.summary.text = when {
                item.elements.isEmpty() -> context.getString(R.string.important_event_no_elements)
                elementNames.isEmpty() ->
                    context.getString(R.string.important_event_no_visible_elements)
                else -> context.getString(
                    R.string.important_event_elements_summary,
                    elementNames.joinToString(" · ")
                )
            }
            binding.date.text = context.getString(
                R.string.important_event_updated_at,
                dateFormat.format(Date(item.updatedAt))
            )
            binding.root.contentDescription = binding.name.text
        }
    }

    private object Diff : DiffUtil.ItemCallback<ImportantEvent>() {
        override fun areItemsTheSame(oldItem: ImportantEvent, newItem: ImportantEvent): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: ImportantEvent, newItem: ImportantEvent): Boolean =
            oldItem == newItem
    }
}
