package com.example.dailyrecorder.ui

import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.RememberContent
import com.example.dailyrecorder.data.RememberData
import com.example.dailyrecorder.databinding.ItemRememberDataBinding

/** Rows of the data list shown inside a remember detail page. */
class RememberDataAdapter(
    private val contentsProvider: () -> List<RememberContent>,
    private val onOpen: (RememberData) -> Unit
) : ListAdapter<RememberData, RememberDataAdapter.Holder>(Diff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemRememberDataBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return Holder(binding, contentsProvider, onOpen)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    class Holder(
        private val binding: ItemRememberDataBinding,
        private val contentsProvider: () -> List<RememberContent>,
        private val onOpen: (RememberData) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(data: RememberData) {
            val context = binding.root.context
            val contents = contentsProvider()
            val values = data.values.associate { value -> value.contentId to value.value }
            val empty = context.getString(R.string.remember_empty_value)
            val first = contents.firstOrNull()
            val title = when {
                first == null -> context.getString(R.string.remember_no_contents)
                else -> values[first.id]?.takeIf { value -> value.isNotBlank() } ?: empty
            }
            val summary = contents.drop(1).joinToString("  ·  ") { content ->
                val value = values[content.id]?.takeIf { text -> text.isNotBlank() } ?: empty
                "${content.name}：$value"
            }
            val titleText = if (data.starred) "$title ★" else title
            val spannedTitle = SpannableString(titleText)
            if (data.starred) {
                spannedTitle.setSpan(
                    ForegroundColorSpan(
                        ContextCompat.getColor(context, R.color.star_yellow)
                    ),
                    titleText.length - 1,
                    titleText.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            binding.dataTitle.text = spannedTitle
            binding.dataSummary.text = summary
            binding.dataSummary.visibility =
                if (summary.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
            binding.dataTitle.setTextColor(AppearanceCards.contentColor(context))
            binding.dataSummary.setTextColor(AppearanceCards.mutedContentColor(context))
            binding.reciteCount.setTextColor(AppearanceCards.mutedContentColor(context))
            binding.reciteCount.text = context.getString(
                R.string.remember_recite_count_list,
                data.reciteCount
            )
            binding.divider.setBackgroundColor(AppearanceCards.borderColor(context))
            binding.root.setOnClickListener { onOpen(data) }
            binding.root.isClickable = true
            binding.root.isFocusable = true
            binding.root.contentDescription = "$titleText，$summary"
        }
    }

    private object Diff : DiffUtil.ItemCallback<RememberData>() {
        override fun areItemsTheSame(oldItem: RememberData, newItem: RememberData): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: RememberData, newItem: RememberData): Boolean =
            oldItem == newItem
    }
}
