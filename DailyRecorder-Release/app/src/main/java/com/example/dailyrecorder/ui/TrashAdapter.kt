package com.example.dailyrecorder.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.TrashRow
import com.example.dailyrecorder.data.TrashStore
import com.example.dailyrecorder.databinding.ItemTrashBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Adapter of the recently-deleted list. Only restore is offered. */
class TrashAdapter(
    private val onRestore: (TrashRow) -> Unit
) : ListAdapter<TrashRow, TrashAdapter.TrashViewHolder>(TrashDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TrashViewHolder {
        val binding = ItemTrashBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return TrashViewHolder(binding, onRestore)
    }

    override fun onBindViewHolder(holder: TrashViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class TrashViewHolder(
        private val binding: ItemTrashBinding,
        private val onRestore: (TrashRow) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private var row: TrashRow? = null
        private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

        init {
            binding.restoreButton.setOnClickListener {
                row?.let(onRestore)
            }
        }

        fun bind(item: TrashRow) {
            row = item
            val context = binding.root.context
            binding.card.setCardBackgroundColor(
                ColorStateList.valueOf(AppearanceCards.cardColor(context))
            )
            binding.card.setStrokeColor(AppearanceCards.borderColor(context))
            binding.titleText.setTextColor(AppearanceCards.contentColor(context))
            val secondary = AppearanceCards.mutedContentColor(context)
            binding.subtitleText.setTextColor(secondary)
            binding.remainingText.setTextColor(secondary)
            binding.titleText.text = item.title
            val deletedAt = dateFormat.format(Date(item.deletedAt))
            val type = context.getString(
                if (item.diary) R.string.diary_title else R.string.long_note_title
            )
            binding.subtitleText.text = context.getString(
                R.string.trash_deleted_at,
                type,
                deletedAt
            )
            val remaining = ((item.deletedAt + TrashStore.RETENTION_MILLIS -
                System.currentTimeMillis() + 86_400_000L - 1L) / 86_400_000L)
                .coerceAtLeast(0L)
            binding.remainingText.text = context.getString(
                if (item.diary) {
                    R.string.trash_remaining_days_diary
                } else {
                    R.string.trash_remaining_days_note
                },
                TrashStore.RETENTION_DAYS,
                remaining
            )
            binding.lockIcon.isVisible = item.protected
            val theme = AppearanceColors.themeColor(context)
            binding.restoreButton.backgroundTintList = ColorStateList.valueOf(theme)
            binding.restoreButton.setTextColor(ThemePalette.contrastOn(theme))
            binding.root.contentDescription = "${item.title}, ${binding.subtitleText.text}"
        }
    }

    private object TrashDiff : DiffUtil.ItemCallback<TrashRow>() {
        override fun areItemsTheSame(oldItem: TrashRow, newItem: TrashRow): Boolean =
            oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: TrashRow, newItem: TrashRow): Boolean =
            oldItem == newItem
    }
}
