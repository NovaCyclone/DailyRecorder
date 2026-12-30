package com.example.dailyrecorder.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.dailyrecorder.AccountingActivity
import com.example.dailyrecorder.AccountingCalendarActivity
import com.example.dailyrecorder.AccountingCategoryActivity
import com.example.dailyrecorder.AccountingChartActivity
import com.example.dailyrecorder.AccountingEditActivity
import com.example.dailyrecorder.AlarmRingingActivity
import com.example.dailyrecorder.CalendarActivity
import com.example.dailyrecorder.CategoryDiariesActivity
import com.example.dailyrecorder.CategoryNotesActivity
import com.example.dailyrecorder.CheckInActivity
import com.example.dailyrecorder.CheckInLocationActivity
import com.example.dailyrecorder.DiaryActivity
import com.example.dailyrecorder.EditCategoryActivity
import com.example.dailyrecorder.EditTrashActivity
import com.example.dailyrecorder.EventEditActivity
import com.example.dailyrecorder.ForgotPasswordActivity
import com.example.dailyrecorder.FortuneActivity
import com.example.dailyrecorder.ImportantEventEditActivity
import com.example.dailyrecorder.ImportantEventOccurrenceEditActivity
import com.example.dailyrecorder.ImportantEventSearchActivity
import com.example.dailyrecorder.ImportantEventsActivity
import com.example.dailyrecorder.LongNoteActivity
import com.example.dailyrecorder.LongNotesActivity
import com.example.dailyrecorder.MainActivity
import com.example.dailyrecorder.MapActivity
import com.example.dailyrecorder.MoodChartActivity
import com.example.dailyrecorder.PinActivity
import com.example.dailyrecorder.R
import com.example.dailyrecorder.RouteDetailActivity
import com.example.dailyrecorder.ScheduleActivity
import com.example.dailyrecorder.TrashActivity
import com.example.dailyrecorder.data.NoteCategoryStore
import com.example.dailyrecorder.security.SecurityModule
import com.example.dailyrecorder.security.SecurityPurpose
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.security.SecurityStore

/**
 * Applies the app lock and the per-module lock to every screen that inherits
 * [BaseActivity].  An opaque overlay is installed before the first frame so
 * the real content never flashes; the PIN page sits on top of it.
 */
object SecurityGate {

    private const val OVERLAY_TAG = "daily_recorder_security_overlay"

    private data class Requirement(
        val purpose: SecurityPurpose,
        val module: SecurityModule?,
        val titleRes: Int,
        val key: String = ""
    )

    fun attach(activity: BaseActivity) {
        if (activity is AlarmRingingActivity || activity is ForgotPasswordActivity) return
        refresh(activity)
    }

    fun refresh(activity: BaseActivity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val requirement = requirementFor(activity)
        if (requirement == null) {
            removeOverlay(activity)
            return
        }

        installOverlay(activity)
        if (activity.isSecurityPinPending()) return

        val intent = PinActivity.createIntent(
            context = activity,
            purpose = requirement.purpose,
            module = requirement.module,
            date = requirement.key,
            titleRes = requirement.titleRes
        )
        activity.launchSecurityPin(intent)
    }

    fun onPinResult(activity: BaseActivity, resultCode: Int) {
        val requirement = requirementFor(activity)
        if (resultCode != Activity.RESULT_OK) {
            // Cancelling a module/diary prompt returns to the previous screen.
            // Cancelling the app lock leaves the task in the background; do not
            // relaunch the PIN page immediately (the next onResume will).
            if (requirement != null && requirement.purpose in setOf(
                    SecurityPurpose.MODULE,
                    SecurityPurpose.CATEGORY,
                    SecurityPurpose.TRASH
                )
            ) {
                activity.finish()
            }
            return
        }
        refresh(activity)
    }

    private fun requirementFor(activity: BaseActivity): Requirement? {
        if (activity is AlarmRingingActivity || activity is ForgotPasswordActivity) return null

        if (SecurityStore.hasPin(activity) &&
            SecurityStore.isAppLockEnabled(activity) &&
            !SecuritySession.isAppUnlocked()
        ) {
            return Requirement(
                purpose = SecurityPurpose.APP,
                module = null,
                titleRes = R.string.security_app_locked_title
            )
        }

        // Module flags are meaningless without a PIN; ignoring them prevents a
        // corrupted preference from locking the user out with no way to unlock.
        if (!SecurityStore.hasPin(activity)) return null

        val module = moduleFor(activity)
        if (module != null &&
            SecurityStore.isModuleLocked(activity, module) &&
            !SecuritySession.isModuleUnlocked(module)
        ) {
            return Requirement(
                purpose = SecurityPurpose.MODULE,
                module = module,
                titleRes = module.titleRes
            )
        }

        // A category hidden from the normal list still has its row on the
        // category page, but opening it asks for the PIN first.
        if (activity is CategoryDiariesActivity && activity.isCategoryHiddenAndLocked()) {
            return Requirement(
                purpose = SecurityPurpose.CATEGORY,
                module = SecurityModule.DIARY,
                titleRes = 0,
                key = activity.categoryKey()
            )
        }
        if (activity is CategoryNotesActivity && activity.isCategoryHiddenAndLocked()) {
            return Requirement(
                purpose = SecurityPurpose.CATEGORY,
                module = SecurityModule.LONG_NOTE,
                titleRes = 0,
                key = activity.categoryKey()
            )
        }

        // The "最近删除" folder is optional-encrypted. A protected item also
        // keeps the PIN requirement even when encryption for ordinary items
        // was turned off later.
        if (activity is TrashActivity &&
            activity.requiresTrashPin() &&
            !SecuritySession.isTrashRevealed(activity.trashSecurityModule)
        ) {
            return Requirement(
                purpose = SecurityPurpose.TRASH,
                module = activity.trashSecurityModule,
                titleRes = 0
            )
        }
        if (activity is EditTrashActivity &&
            activity.requiresTrashPin() &&
            !SecuritySession.isTrashRevealed(activity.trashSecurityModule)
        ) {
            return Requirement(
                purpose = SecurityPurpose.TRASH,
                module = activity.trashSecurityModule,
                titleRes = 0
            )
        }
        return null
    }

    private fun moduleFor(activity: Activity): SecurityModule? = when (activity) {
        is MainActivity,
        is DiaryActivity,
        is CalendarActivity,
        is CategoryDiariesActivity,
        is MoodChartActivity,
        is FortuneActivity -> SecurityModule.DIARY

        is ScheduleActivity,
        is EventEditActivity -> SecurityModule.SCHEDULE

        is MapActivity,
        is RouteDetailActivity,
        is CheckInActivity,
        is CheckInLocationActivity -> SecurityModule.MAP

        is AccountingActivity,
        is AccountingEditActivity,
        is AccountingCategoryActivity,
        is AccountingCalendarActivity,
        is AccountingChartActivity -> SecurityModule.ACCOUNTING

        is LongNotesActivity,
        is LongNoteActivity,
        is CategoryNotesActivity -> SecurityModule.LONG_NOTE

        is TrashActivity -> activity.trashSecurityModule

        is EditTrashActivity -> activity.trashSecurityModule

        is EditCategoryActivity -> if (activity.categoryRoot() == NoteCategoryStore.LONG_NOTE_ROOT) {
            SecurityModule.LONG_NOTE
        } else {
            SecurityModule.DIARY
        }

        is ImportantEventsActivity,
        is ImportantEventSearchActivity,
        is ImportantEventEditActivity,
        is ImportantEventOccurrenceEditActivity -> SecurityModule.IMPORTANT_EVENT

        else -> null
    }

    private fun installOverlay(activity: BaseActivity) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (content.findViewWithTag<View>(OVERLAY_TAG) != null) return

        val overlay = FrameLayout(activity).apply {
            tag = OVERLAY_TAG
            isClickable = true
            isFocusable = true
            setBackgroundColor(themeBackgroundColor(activity))
        }

        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(activity, 32), dp(activity, 32), dp(activity, 32), dp(activity, 32))
        }
        val icon = ImageView(activity).apply {
            setImageResource(R.drawable.ic_lock)
            imageTintList = android.content.res.ColorStateList.valueOf(
                AppearanceColors.subtitleColor(activity)
            )
            contentDescription = null
        }
        column.addView(icon, LinearLayout.LayoutParams(dp(activity, 52), dp(activity, 52)))
        val label = TextView(activity).apply {
            text = activity.getString(R.string.security_locked_overlay)
            setTextColor(AppearanceCards.contentColor(activity))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
        }
        column.addView(
            label,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(activity, 14) }
        )
        overlay.addView(
            column,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        content.addView(
            overlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun removeOverlay(activity: BaseActivity) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        content.findViewWithTag<View>(OVERLAY_TAG)?.let { overlay ->
            content.removeView(overlay)
        }
    }

    private fun themeBackgroundColor(activity: Activity): Int {
        val value = TypedValue()
        return if (activity.theme.resolveAttribute(android.R.attr.colorBackground, value, true)) {
            value.data
        } else {
            Color.BLACK
        }
    }

    private fun dp(activity: Activity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()
}
