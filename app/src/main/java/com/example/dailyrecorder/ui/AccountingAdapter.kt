package com.example.dailyrecorder.ui

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.AccountingEntry
import com.example.dailyrecorder.databinding.ItemAccountingBinding
import java.util.Locale

/** Rows of the monthly accounting table. */
class AccountingAdapter(
    private val onOpen: (AccountingEntry, Int) -> Unit
) : ListAdapter<AccountingAdapter.Row, AccountingAdapter.EntryViewHolder>(RowDiff) {

    /**
     * One table row: the entry, the 1-based number shown in the 序号 column and
     * the color of its category.
     *
     * Both the number and the category color are derived data, so they belong to
     * the list item: keeping them out of [DiffUtil]'s comparison left renumbered
     * rows and recolored categories showing their old values.
     */
    data class Row(
        val number: Int,
        val entry: AccountingEntry,
        val categoryColor: Int
    )

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EntryViewHolder {
        val binding = ItemAccountingBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return EntryViewHolder(binding, onOpen)
    }

    override fun onBindViewHolder(holder: EntryViewHolder, position: Int) {
        holder.bind(getItem(position), position)
    }

    class EntryViewHolder(
        private val binding: ItemAccountingBinding,
        private val onOpen: (AccountingEntry, Int) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(row: Row, position: Int) {
            val context = binding.root.context
            val item = row.entry
            binding.numberText.text = String.format(Locale.getDefault(), "%d", row.number)
            binding.nameText.text = item.name
            binding.amountText.text = item.amount
            binding.categoryText.text = item.category
            binding.timeText.text = item.date

            binding.numberText.setTextColor(AppearanceCards.mutedContentColor(context))
            binding.nameText.setTextColor(AppearanceCards.contentColor(context))
            binding.amountText.setTextColor(AppearanceCards.contentColor(context))
            binding.categoryText.setTextColor(AppearanceCards.contentColor(context))
            binding.categoryDot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(row.categoryColor)
            }
            binding.timeText.setTextColor(AppearanceCards.mutedContentColor(context))
            binding.divider.setBackgroundColor(AppearanceCards.borderColor(context))

            binding.root.setOnClickListener { onOpen(item, position) }
            binding.root.isClickable = true
            binding.root.isFocusable = true
            binding.root.contentDescription = context.getString(
                R.string.accounting_row_content_description,
                row.number,
                item.name,
                item.amount,
                item.category,
                item.date
            )
        }
    }

    private object RowDiff : DiffUtil.ItemCallback<Row>() {
        override fun areItemsTheSame(oldItem: Row, newItem: Row): Boolean =
            oldItem.number == newItem.number && oldItem.entry == newItem.entry

        override fun areContentsTheSame(oldItem: Row, newItem: Row): Boolean =
            oldItem == newItem
    }
}
