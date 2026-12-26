package com.example.dailyrecorder.ui

import android.graphics.Color
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.databinding.ItemAccountingCalendarDayBinding
import java.util.Locale

/**
 * One cell of the accounting month grid. [date] is null for the blank cells
 * before the first and after the last day of the month, and [amountLabel] is
 * empty when nothing was spent that day.
 */
data class AccountingCalendarDay(
    val date: String?,
    val dayOfMonth: Int,
    val amountLabel: String = "",
    val isToday: Boolean = false,
    val isSelected: Boolean = false
) {
    val hasSpending: Boolean
        get() = amountLabel.isNotEmpty()
}

/** Day cells with the day's total spending printed under the date. */
class AccountingCalendarDayAdapter(
    private val onDayClick: (String) -> Unit
) : ListAdapter<AccountingCalendarDay, AccountingCalendarDayAdapter.DayViewHolder>(DayDiff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayViewHolder {
        val binding = ItemAccountingCalendarDayBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return DayViewHolder(binding, onDayClick)
    }

    override fun onBindViewHolder(holder: DayViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class DayViewHolder(
        private val binding: ItemAccountingCalendarDayBinding,
        private val onDayClick: (String) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: AccountingCalendarDay) {
            val date = item.date
            if (date == null) {
                binding.dayText.text = null
                binding.dayText.background = null
                binding.dayText.typeface = Typeface.DEFAULT
                binding.dayAmount.text = null
                binding.dayAmount.visibility = View.INVISIBLE
                binding.root.isClickable = false
                binding.root.isFocusable = false
                binding.root.contentDescription = null
                binding.root.setOnClickListener(null)
                return
            }

            val context = binding.root.context
            binding.dayText.text = String.format(Locale.getDefault(), "%d", item.dayOfMonth)
            binding.dayText.typeface = if (item.isToday || item.isSelected) {
                Typeface.DEFAULT_BOLD
            } else {
                Typeface.DEFAULT
            }
            // Same ring language as the diary calendar: today is a thick white
            // ring, the selected day a thinner one in the border color.
            val strokeWidth = when {
                item.isToday -> 5f
                item.isSelected -> 2.5f
                else -> 1f
            }
            val strokeColor = if (item.isToday) {
                Color.WHITE
            } else {
                AppearanceCards.borderColor(context)
            }
            binding.dayText.background = AppearanceCards.calendarCircle(
                context,
                strokeWidth,
                AppearanceCards.cardColor(context),
                strokeColor
            )
            binding.dayText.setTextColor(AppearanceCards.contentColor(context))

            binding.dayAmount.text = item.amountLabel
            binding.dayAmount.visibility = if (item.hasSpending) View.VISIBLE else View.INVISIBLE
            binding.dayAmount.setTextColor(
                if (item.isSelected) {
                    AppearanceCards.contentColor(context)
                } else {
                    AppearanceCards.mutedContentColor(context)
                }
            )

            binding.root.isClickable = true
            binding.root.isFocusable = true
            binding.root.contentDescription = context.getString(
                R.string.accounting_calendar_day_description,
                DiaryDates.displayWithWeekday(date),
                if (item.hasSpending) {
                    context.getString(R.string.accounting_calendar_day_spending, item.amountLabel)
                } else {
                    context.getString(R.string.accounting_calendar_no_spending)
                }
            )
            binding.root.setOnClickListener { onDayClick(date) }
        }
    }

    private object DayDiff : DiffUtil.ItemCallback<AccountingCalendarDay>() {
        override fun areItemsTheSame(oldItem: AccountingCalendarDay, newItem: AccountingCalendarDay): Boolean =
            oldItem.date == newItem.date

        override fun areContentsTheSame(oldItem: AccountingCalendarDay, newItem: AccountingCalendarDay): Boolean =
            oldItem == newItem
    }
}
