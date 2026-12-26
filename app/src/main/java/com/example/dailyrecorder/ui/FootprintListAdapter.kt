package com.example.dailyrecorder.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.CheckInEntry
import com.example.dailyrecorder.data.CheckInRepository
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.databinding.ItemCheckInBinding
import com.example.dailyrecorder.databinding.ItemRouteBinding
import java.util.Locale

/** Summary of one saved route. */
data class CheckInRouteSummary(
    val date: String,
    val checkInCount: Int
)

/** Row of the footprints list: either a saved route or a standalone check-in. */
sealed interface FootprintItem {
    val time: Long

    data class Route(
        val summary: CheckInRouteSummary,
        override val time: Long
    ) : FootprintItem

    data class CheckIn(
        val entry: CheckInEntry
    ) : FootprintItem {
        override val time: Long
            get() = entry.createdAt
    }
}

/**
 * Footprints list that merges route cards and standalone check-in cards in one
 * time-ordered list. Check-ins that belong to a route are not shown separately.
 */
class FootprintListAdapter(
    private val onOpenRoute: (CheckInRouteSummary) -> Unit,
    private val onOpenCheckIn: (CheckInEntry) -> Unit
) : ListAdapter<FootprintItem, RecyclerView.ViewHolder>(FootprintDiff) {

    private companion object {
        const val TYPE_ROUTE = 0
        const val TYPE_CHECK_IN = 1
    }

    override fun getItemViewType(position: Int): Int = when (getItem(position)) {
        is FootprintItem.Route -> TYPE_ROUTE
        is FootprintItem.CheckIn -> TYPE_CHECK_IN
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_ROUTE -> RouteViewHolder(
                ItemRouteBinding.inflate(inflater, parent, false),
                onOpenRoute
            )

            else -> CheckInViewHolder(
                ItemCheckInBinding.inflate(inflater, parent, false),
                onOpenCheckIn
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is FootprintItem.Route -> (holder as RouteViewHolder).bind(item.summary)
            is FootprintItem.CheckIn -> (holder as CheckInViewHolder).bind(item.entry)
        }
    }

    class RouteViewHolder(
        private val binding: ItemRouteBinding,
        private val onOpen: (CheckInRouteSummary) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private var route: CheckInRouteSummary? = null

        init {
            binding.root.setOnClickListener { route?.let(onOpen) }
        }

        fun bind(item: CheckInRouteSummary) {
            route = item
            val context = binding.root.context
            val content = AppearanceCards.contentColor(context)
            val subtitle = AppearanceCards.subtitleColor(context)
            val muted = AppearanceCards.mutedContentColor(context)

            binding.root.setCardBackgroundColor(
                ColorStateList.valueOf(AppearanceCards.cardColor(context))
            )
            binding.root.setStrokeColor(AppearanceCards.borderColor(context))
            binding.routeIcon.imageTintList = ColorStateList.valueOf(subtitle)
            binding.routeName.setTextColor(content)
            binding.routeDate.setTextColor(subtitle)
            binding.routeCount.setTextColor(muted)

            binding.routeName.setText(R.string.route_title)
            binding.routeDate.text = DiaryDates.displayWithWeekday(item.date)
            binding.routeCount.text = context.resources.getQuantityString(
                R.plurals.route_check_in_count,
                item.checkInCount,
                item.checkInCount
            )
            binding.root.contentDescription = context.resources.getQuantityString(
                R.plurals.route_card_content_description,
                item.checkInCount,
                DiaryDates.displayWithWeekday(item.date),
                item.checkInCount
            )
        }
    }

    class CheckInViewHolder(
        private val binding: ItemCheckInBinding,
        private val onOpen: (CheckInEntry) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private var entry: CheckInEntry? = null

        init {
            binding.root.setOnClickListener { entry?.let(onOpen) }
        }

        fun bind(item: CheckInEntry) {
            entry = item
            val context = binding.root.context
            val contrast = AppearanceCards.contentColor(context)
            val mutedText = AppearanceCards.mutedContentColor(context)

            binding.root.setCardBackgroundColor(
                ColorStateList.valueOf(AppearanceCards.cardColor(context))
            )
            binding.root.setStrokeColor(AppearanceCards.borderColor(context))
            binding.time.setTextColor(AppearanceCards.subtitleColor(context))
            binding.place.setTextColor(contrast)
            binding.coordinates.setTextColor(mutedText)

            val time = CheckInRepository.displayTime(item.createdAt)
            val title = item.placeName.ifBlank {
                context.getString(R.string.check_in_untitled)
            }
            binding.time.text = time
            binding.place.text = title
            binding.coordinates.text = String.format(
                Locale.US,
                "%.6f, %.6f",
                item.location.latitude,
                item.location.longitude
            )
            binding.root.contentDescription = context.getString(
                R.string.map_check_in_item_content_description,
                title,
                time
            )
        }
    }

    private object FootprintDiff : DiffUtil.ItemCallback<FootprintItem>() {
        override fun areItemsTheSame(oldItem: FootprintItem, newItem: FootprintItem): Boolean =
            when {
                oldItem is FootprintItem.Route && newItem is FootprintItem.Route ->
                    oldItem.summary.date == newItem.summary.date

                oldItem is FootprintItem.CheckIn && newItem is FootprintItem.CheckIn ->
                    oldItem.entry.id == newItem.entry.id

                else -> false
            }

        override fun areContentsTheSame(oldItem: FootprintItem, newItem: FootprintItem): Boolean =
            oldItem == newItem
    }
}
