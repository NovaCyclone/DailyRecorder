package com.example.dailyrecorder.ui

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.AccountingEntry
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.databinding.ItemAccountingCategoryBinding
import com.example.dailyrecorder.databinding.ItemAccountingCategoryEntryBinding

/**
 * One category of the selected month: its color, total and the bills in it.
 */
data class CategoryGroup(
    val name: String,
    val color: Int,
    val totalLabel: String,
    val entries: List<AccountingEntry>
)

/**
 * Category cards of the 类别 screen. The header opens the editor; the chevron
 * folds the bill list away.
 */
class AccountingCategoryAdapter(
    private val onEdit: (CategoryGroup) -> Unit
) : ListAdapter<CategoryGroup, AccountingCategoryAdapter.GroupViewHolder>(GroupDiff) {

    /** Categories whose bill list is folded away, by name. */
    private val collapsed = mutableSetOf<String>()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GroupViewHolder {
        val binding = ItemAccountingCategoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return GroupViewHolder(binding, onEdit) { name -> toggle(name) }
    }

    override fun onBindViewHolder(holder: GroupViewHolder, position: Int) {
        holder.bind(getItem(position), isCollapsed(getItem(position).name))
    }

    private fun isCollapsed(name: String): Boolean =
        collapsed.any { entry -> entry.equals(name, ignoreCase = true) }

    private fun toggle(name: String) {
        val index = currentList.indexOfFirst { group -> group.name.equals(name, ignoreCase = true) }
        if (index < 0) return
        if (isCollapsed(name)) {
            collapsed.removeAll { entry -> entry.equals(name, ignoreCase = true) }
        } else {
            collapsed += name
        }
        notifyItemChanged(index)
    }

    class GroupViewHolder(
        private val binding: ItemAccountingCategoryBinding,
        private val onEdit: (CategoryGroup) -> Unit,
        private val onToggle: (String) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(group: CategoryGroup, collapsed: Boolean) {
            val context = binding.root.context
            val content = AppearanceCards.contentColor(context)
            val muted = AppearanceCards.mutedContentColor(context)

            // Card color and transparency follow 设置 → 卡片不透明.
            binding.root.setCardBackgroundColor(AppearanceCards.cardColor(context))
            binding.root.setStrokeColor(AppearanceCards.borderColor(context))

            binding.colorSwatch.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(group.color)
            }
            binding.nameText.text = group.name
            binding.nameText.setTextColor(content)
            binding.totalText.text = group.totalLabel
            binding.totalText.setTextColor(content)
            binding.divider.setBackgroundColor(AppearanceCards.borderColor(context))

            val accent = ColorStateList.valueOf(AppearanceCards.subtitleColor(context))
            binding.editIcon.imageTintList = accent
            binding.expandIcon.imageTintList = accent
            binding.expandIcon.setImageResource(
                if (collapsed) R.drawable.ic_chevron_down else R.drawable.ic_chevron_up
            )
            binding.expandIcon.contentDescription = context.getString(
                if (collapsed) {
                    R.string.accounting_category_expand
                } else {
                    R.string.accounting_category_collapse
                }
            )
            binding.expandIcon.setOnClickListener { onToggle(group.name) }

            binding.headerRow.setOnClickListener { onEdit(group) }
            binding.headerRow.isClickable = true
            binding.headerRow.isFocusable = true
            binding.headerRow.contentDescription = context.getString(
                R.string.accounting_category_edit_description,
                group.name
            )

            if (collapsed) {
                binding.entryContainer.removeAllViews()
                binding.entryContainer.visibility = View.GONE
                binding.divider.visibility = View.GONE
                return
            }

            binding.entryContainer.visibility = View.VISIBLE
            val container = binding.entryContainer
            container.removeAllViews()
            group.entries.forEach { entry ->
                val row = ItemAccountingCategoryEntryBinding.inflate(
                    LayoutInflater.from(context),
                    container,
                    false
                )
                row.dateText.text = DiaryDates.shortDate(entry.date)
                row.nameText.text = entry.name
                row.amountText.text = entry.amount
                row.dateText.setTextColor(muted)
                row.nameText.setTextColor(content)
                row.amountText.setTextColor(content)
                container.addView(row.root)
            }
            binding.divider.visibility =
                if (group.entries.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    private object GroupDiff : DiffUtil.ItemCallback<CategoryGroup>() {
        override fun areItemsTheSame(oldItem: CategoryGroup, newItem: CategoryGroup): Boolean =
            oldItem.name == newItem.name

        override fun areContentsTheSame(oldItem: CategoryGroup, newItem: CategoryGroup): Boolean =
            oldItem == newItem
    }
}
