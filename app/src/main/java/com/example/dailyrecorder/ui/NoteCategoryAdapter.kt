package com.example.dailyrecorder.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.NoteCategory
import com.example.dailyrecorder.databinding.ItemNoteCategoryBinding

/**
 * One category row on the category page. [category] is null for the virtual
 * "uncategorized" row, which is always the last row. [color] is already
 * resolved (custom color or the Monet spectrum color).
 */
data class CategoryRow(
    val category: NoteCategory?,
    val count: Int,
    val color: Int,
    val trash: Boolean = false,
    val locked: Boolean = false
) {
    val isUncategorized: Boolean
        get() = category == null && !trash
}

class NoteCategoryAdapter(
    private val countRes: Int,
    private val trashCountRes: Int = R.plurals.recently_deleted_count,
    private val onClick: (CategoryRow) -> Unit
) : ListAdapter<CategoryRow, NoteCategoryAdapter.CategoryViewHolder>(CategoryDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CategoryViewHolder {
        val binding = ItemNoteCategoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return CategoryViewHolder(binding, countRes, trashCountRes, onClick)
    }

    override fun onBindViewHolder(holder: CategoryViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class CategoryViewHolder(
        private val binding: ItemNoteCategoryBinding,
        private val countRes: Int,
        private val trashCountRes: Int,
        private val onClick: (CategoryRow) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private var row: CategoryRow? = null

        init {
            binding.root.setOnClickListener {
                row?.let(onClick)
            }
        }

        fun bind(item: CategoryRow) {
            row = item
            val context = binding.root.context
            binding.root.setCardBackgroundColor(
                ColorStateList.valueOf(AppearanceCards.cardColor(context))
            )
            binding.root.setStrokeColor(AppearanceCards.borderColor(context))
            binding.nameText.setTextColor(AppearanceCards.contentColor(context))
            binding.countText.setTextColor(AppearanceCards.mutedContentColor(context))
            val name = if (item.trash) {
                context.getString(R.string.recently_deleted)
            } else {
                item.category?.name
                    ?: context.getString(R.string.note_category_uncategorized)
            }
            binding.nameText.text = name
            binding.colorDot.backgroundTintList = ColorStateList.valueOf(item.color)
            binding.countText.text = context.resources.getQuantityString(
                if (item.trash) trashCountRes else countRes,
                item.count,
                item.count
            )
            when {
                item.trash && item.locked -> {
                    binding.stateIcon.setImageResource(R.drawable.ic_lock)
                    binding.stateIcon.isVisible = true
                }

                item.category?.hidden == true -> {
                    binding.stateIcon.setImageResource(R.drawable.ic_eye_off)
                    binding.stateIcon.isVisible = true
                }

                else -> binding.stateIcon.isVisible = false
            }
            binding.root.contentDescription = "$name，${binding.countText.text}"
        }
    }

    private object CategoryDiff : DiffUtil.ItemCallback<CategoryRow>() {
        override fun areItemsTheSame(oldItem: CategoryRow, newItem: CategoryRow): Boolean {
            if (oldItem.trash || newItem.trash) return oldItem.trash == newItem.trash
            return oldItem.category?.id == newItem.category?.id
        }

        override fun areContentsTheSame(oldItem: CategoryRow, newItem: CategoryRow): Boolean =
            oldItem == newItem
    }
}
