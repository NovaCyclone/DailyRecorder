package com.example.dailyrecorder

import android.Manifest
import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.NumberPicker
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.example.dailyrecorder.alarm.AlarmSound
import com.example.dailyrecorder.alarm.AlarmSoundPlayer
import com.example.dailyrecorder.alarm.ReminderPermissions
import com.example.dailyrecorder.alarm.ScheduleAlarmScheduler
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.EventRepository
import com.example.dailyrecorder.data.RepeatFrequency
import com.example.dailyrecorder.data.RepeatPreset
import com.example.dailyrecorder.data.RepeatSchedule
import com.example.dailyrecorder.data.RingtoneStore
import com.example.dailyrecorder.data.ScheduleEvent
import com.example.dailyrecorder.data.ScheduleEventType
import com.example.dailyrecorder.data.ScheduleRingtone
import com.example.dailyrecorder.databinding.ActivityEventEditBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearancePalette
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ColorPickerDialog
import com.example.dailyrecorder.ui.MutedTextStyler
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.example.dailyrecorder.widget.ScheduleWidgetUpdater
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Calendar
import java.util.Locale
import java.util.UUID

/**
 * Creates or edits one schedule event, optionally repeating it, with a normal,
 * alarm or all-day shape.
 */
class EventEditActivity : BaseActivity() {

    companion object {
        private const val EXTRA_DATE = "extra_date"
        private const val EXTRA_EVENT_ID = "extra_event_id"
        private const val STATE_DATE = "state_date"
        private const val STATE_NAME = "state_name"
        private const val STATE_NAME_AUTO = "state_name_auto"
        private const val STATE_NOTE = "state_note"
        private const val STATE_EVENT_TYPE = "state_event_type"
        private const val STATE_EVENT_COLOR = "state_event_color"
        private const val STATE_REPEAT_PRESET = "state_repeat_preset"
        private const val STATE_CUSTOM_COUNT = "state_custom_count"
        private const val STATE_CUSTOM_FREQUENCY = "state_custom_frequency"
        private const val STATE_START_HOUR = "state_start_hour"
        private const val STATE_START_MINUTE = "state_start_minute"
        private const val STATE_END_HOUR = "state_end_hour"
        private const val STATE_END_MINUTE = "state_end_minute"
        private const val STATE_START_INPUT = "state_start_input"
        private const val STATE_END_INPUT = "state_end_input"
        private const val STATE_RINGTONE = "state_ringtone"
        private const val STATE_RINGTONE_NAME = "state_ringtone_name"

        private const val CUSTOM_RINGTONE_ACTION = "custom_ringtone_action"
        private const val PREVIEW_DURATION_MS = 5_000L

        /** The minute wheels only offer 00, 05, ... 55. */
        private const val MINUTE_STEP = 5

        fun createNew(context: Context, date: String) {
            val intent = Intent(context, EventEditActivity::class.java).apply {
                putExtra(EXTRA_DATE, date)
            }
            context.startActivity(intent)
        }

        fun edit(context: Context, eventId: String) {
            val intent = Intent(context, EventEditActivity::class.java).apply {
                putExtra(EXTRA_EVENT_ID, eventId)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityEventEditBinding
    private lateinit var repository: EventRepository
    private lateinit var date: String

    private var eventId: String? = null
    private var originalEvent: ScheduleEvent? = null

    private var eventType = ScheduleEventType.TIMED
    private var eventColor = ScheduleEvent.DEFAULT_COLOR
    private var repeatPreset = RepeatPreset.NONE
    private var customRepeatCountText = ""
    private var customFrequency = RepeatFrequency.DAILY
    private var ringtone = ScheduleRingtone.DEFAULT
    private var ringtoneName = ""

    private var syncingStart = false
    private var syncingEnd = false
    private var nameAutoFilled = false
    private var updatingName = false

    private val nameWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

        override fun afterTextChanged(s: Editable?) {
            if (!updatingName) {
                nameAutoFilled = false
            }
        }
    }

    private var pendingFinishAfterPermission = false
    private var pendingFinishAfterSettings = false
    private var fullScreenPromptShown = false
    private var overlayPromptShown = false

    private val previewPlayer: AlarmSoundPlayer by lazy { AlarmSoundPlayer(this) }
    private val previewHandler = Handler(Looper.getMainLooper())
    private val stopPreview = Runnable { previewPlayer.stop() }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (pendingFinishAfterPermission) {
            pendingFinishAfterPermission = false
            if (!granted) {
                Toast.makeText(
                    this,
                    R.string.alarm_permission_notification_denied,
                    Toast.LENGTH_LONG
                ).show()
            }
            afterSave()
        } else if (eventType == ScheduleEventType.ALARM) {
            showFullScreenPromptIfNeeded()
        }
    }

    private val ringtonePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) importCustomRingtone(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityEventEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar, handleIme = true)

        repository = EventRepository.from(this)

        val editingId = intent.getStringExtra(EXTRA_EVENT_ID)
        originalEvent = editingId?.let { id -> repository.eventById(id) }
        eventId = originalEvent?.id
        date = savedInstanceState?.getString(STATE_DATE)?.takeIf(DiaryDates::isValid)
            ?: originalEvent?.date
            ?: intent.getStringExtra(EXTRA_DATE)?.takeIf(DiaryDates::isValid)
            ?: DiaryDates.today()
        eventColor = originalEvent?.color
            ?: ContextCompat.getColor(this, R.color.event_label_default)

        binding.titleText.setText(
            if (eventId != null) R.string.event_edit_title else R.string.event_new_title
        )
        binding.deleteButton.isVisible = eventId != null
        binding.deleteButton.setOnClickListener { confirmDeleteEvent() }
        binding.cancelButton.setOnClickListener { finish() }
        binding.saveButton.setOnClickListener { save() }
        binding.dateValue.text = DiaryDates.displayWithWeekday(date)
        binding.dateValue.setOnClickListener { showDatePicker() }

        setupTimePickers()
        setupTimeInputs()
        setupTypeSection()
        setupRingtoneSection()
        setupRepeatSection()
        setupColorSection()
        restoreInput(savedInstanceState)
        binding.nameInput.addTextChangedListener(nameWatcher)
        updateTypeUi()
        updateRingtoneUi()
        updateRepeatUi()
        updateColorUi()
        applyAppearance()
    }

    override fun onResume() {
        super.onResume()
        if (pendingFinishAfterSettings) {
            pendingFinishAfterSettings = false
            if (eventType == ScheduleEventType.ALARM) {
                showOverlayPromptIfNeeded(finishAfterReturn = true)
            } else {
                finish()
            }
            return
        }
        applyAppearance()
        // The common event colors may have been replaced by 一键莫奈取色.
        updateColorUi()
    }

    override fun onStop() {
        previewHandler.removeCallbacks(stopPreview)
        previewPlayer.stop()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_DATE, date)
        outState.putString(STATE_NAME, binding.nameInput.text?.toString().orEmpty())
        outState.putBoolean(STATE_NAME_AUTO, nameAutoFilled)
        outState.putString(STATE_NOTE, binding.noteInput.text?.toString().orEmpty())
        outState.putString(STATE_EVENT_TYPE, eventType.name)
        outState.putInt(STATE_EVENT_COLOR, eventColor)
        outState.putString(STATE_REPEAT_PRESET, repeatPreset.name)
        outState.putString(STATE_CUSTOM_COUNT, customRepeatCountText)
        outState.putString(STATE_CUSTOM_FREQUENCY, customFrequency.name)
        outState.putString(STATE_RINGTONE, ringtone)
        outState.putString(STATE_RINGTONE_NAME, ringtoneName)
        outState.putInt(STATE_START_HOUR, binding.startHourPicker.value)
        outState.putInt(STATE_START_MINUTE, minutePickerMinutes(binding.startMinutePicker))
        outState.putInt(STATE_END_HOUR, binding.endHourPicker.value)
        outState.putInt(STATE_END_MINUTE, minutePickerMinutes(binding.endMinutePicker))
        outState.putString(STATE_START_INPUT, binding.startTimeInput.text?.toString().orEmpty())
        outState.putString(STATE_END_INPUT, binding.endTimeInput.text?.toString().orEmpty())
        super.onSaveInstanceState(outState)
    }

    private fun restoreInput(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) {
            val event = originalEvent
            if (event != null) {
                binding.nameInput.setText(event.name)
                binding.noteInput.setText(event.note)
                eventType = event.type
                eventColor = event.color
                ringtone = event.ringtone
                ringtoneName = event.ringtoneName
                setTimeState(event.startMinute, event.endMinute)
            } else {
                setTimeState(0, 0)
                // New events start with a type-based default name.
                applyDefaultName(force = true)
            }
            return
        }

        binding.nameInput.setText(savedInstanceState.getString(STATE_NAME).orEmpty())
        nameAutoFilled = savedInstanceState.getBoolean(STATE_NAME_AUTO, false)
        binding.noteInput.setText(savedInstanceState.getString(STATE_NOTE).orEmpty())
        eventType = savedInstanceState.getString(STATE_EVENT_TYPE)
            ?.let { stored -> runCatching { ScheduleEventType.valueOf(stored) }.getOrNull() }
            ?: ScheduleEventType.TIMED
        eventColor = savedInstanceState.getInt(STATE_EVENT_COLOR, eventColor)
        ringtone = savedInstanceState.getString(STATE_RINGTONE) ?: ScheduleRingtone.DEFAULT
        ringtoneName = savedInstanceState.getString(STATE_RINGTONE_NAME).orEmpty()
        repeatPreset = savedInstanceState.getString(STATE_REPEAT_PRESET)
            ?.let { stored -> runCatching { RepeatPreset.valueOf(stored) }.getOrNull() }
            ?: RepeatPreset.NONE
        customRepeatCountText = savedInstanceState.getString(STATE_CUSTOM_COUNT).orEmpty()
        customFrequency = savedInstanceState.getString(STATE_CUSTOM_FREQUENCY)
            ?.let { stored -> runCatching { RepeatFrequency.valueOf(stored) }.getOrNull() }
            ?: RepeatFrequency.DAILY

        syncingStart = true
        syncingEnd = true
        binding.startTimeInput.setText(savedInstanceState.getString(STATE_START_INPUT) ?: "00:00")
        binding.endTimeInput.setText(savedInstanceState.getString(STATE_END_INPUT) ?: "00:00")
        binding.startHourPicker.value = savedInstanceState.getInt(STATE_START_HOUR, 0)
        showMinutesOnPicker(
            binding.startMinutePicker,
            savedInstanceState.getInt(STATE_START_MINUTE, 0)
        )
        binding.endHourPicker.value = savedInstanceState.getInt(STATE_END_HOUR, 0)
        showMinutesOnPicker(
            binding.endMinutePicker,
            savedInstanceState.getInt(STATE_END_MINUTE, 0)
        )
        syncingStart = false
        syncingEnd = false
    }

    private fun setTimeState(startMinutes: Int, endMinutes: Int) {
        val startHour = (startMinutes / 60).coerceIn(0, 23)
        val startMinute = (startMinutes % 60).coerceIn(0, 59)
        val endHour = (endMinutes / 60).coerceIn(0, 23)
        val endMinute = (endMinutes % 60).coerceIn(0, 59)

        syncingStart = true
        syncingEnd = true
        binding.startHourPicker.value = startHour
        showMinutesOnPicker(binding.startMinutePicker, startMinute)
        binding.endHourPicker.value = endHour
        showMinutesOnPicker(binding.endMinutePicker, endMinute)
        binding.startTimeInput.setText(formatTime(startHour, startMinute))
        binding.endTimeInput.setText(formatTime(endHour, endMinute))
        syncingStart = false
        syncingEnd = false
    }

    private fun applyAppearance() {
        ThemeUi.applyTextAppBar(
            this,
            binding.appBar,
            binding.cancelButton,
            binding.titleText,
            binding.deleteButton,
            binding.saveButton
        )

        val subtitle = AppearanceCards.subtitleColor(this)
        listOf(
            binding.nameLabel,
            binding.dateLabel,
            binding.typeLabel,
            binding.ringtoneLabel,
            binding.repeatLabel,
            binding.colorLabel,
            binding.startLabel,
            binding.endLabel,
            binding.noteLabel
        ).forEach { label -> label.setTextColor(subtitle) }
    }

    // ---------------------------------------------------------------------
    // Event type
    // ---------------------------------------------------------------------

    private fun setupTypeSection() {
        binding.typeButton.setOnClickListener { showTypeDialog() }
    }

    private fun showTypeDialog() {
        val labels = arrayOf(
            getString(R.string.event_type_timed),
            getString(R.string.event_type_alarm),
            getString(R.string.event_type_deadline),
            getString(R.string.event_type_all_day)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.event_type_label)
            .setSingleChoiceItems(labels, eventType.ordinal) { dialog, which ->
                dialog.dismiss()
                val updateDefaultName = nameAutoFilled ||
                    binding.nameInput.text?.toString().isNullOrBlank()
                eventType = ScheduleEventType.values()[which]
                if (updateDefaultName) {
                    applyDefaultName(force = true)
                }
                updateTypeUi()
                if (eventType == ScheduleEventType.ALARM) {
                    ensureAlarmPermissions()
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    /** Gives new events a sensible name; only replaces an untouched default. */
    private fun applyDefaultName(force: Boolean = false) {
        if (!force && !nameAutoFilled) return
        val value = getString(
            if (eventType == ScheduleEventType.ALARM) {
                R.string.event_default_alarm_name
            } else {
                R.string.event_default_name
            }
        )
        updatingName = true
        binding.nameInput.setText(value)
        binding.nameInput.setSelection(value.length)
        updatingName = false
        nameAutoFilled = true
    }

    private fun updateTypeUi() {
        binding.typeButton.setText(
            when (eventType) {
                ScheduleEventType.TIMED -> R.string.event_type_timed
                ScheduleEventType.ALARM -> R.string.event_type_alarm
                ScheduleEventType.DEADLINE -> R.string.event_type_deadline
                ScheduleEventType.ALL_DAY -> R.string.event_type_all_day
            }
        )
        binding.startTimeSection.isVisible = eventType != ScheduleEventType.ALL_DAY
        binding.endTimeSection.isVisible = eventType == ScheduleEventType.TIMED
        binding.ringtoneSection.isVisible = eventType == ScheduleEventType.ALARM
        // Alarm and deadline events have a single point in time, not a range.
        binding.startLabel.setText(
            if (eventType == ScheduleEventType.ALARM ||
                eventType == ScheduleEventType.DEADLINE
            ) {
                R.string.event_time_label
            } else {
                R.string.event_start_label
            }
        )
    }

    // ---------------------------------------------------------------------
    // Date
    // ---------------------------------------------------------------------

    private fun showDatePicker() {
        val initial = Calendar.getInstance().apply {
            set(
                DiaryDates.yearOf(date).coerceIn(DiaryDates.MIN_YEAR, DiaryDates.MAX_YEAR),
                DiaryDates.monthNumber(date).coerceIn(1, 12) - 1,
                DiaryDates.dayOf(date).coerceIn(1, 31),
                0,
                0,
                0
            )
            set(Calendar.MILLISECOND, 0)
        }
        val dialog = DatePickerDialog(
            this,
            { _, year, month, day ->
                date = DiaryDates.dateOf(year, month + 1, day)
                binding.dateValue.text = DiaryDates.displayWithWeekday(date)
            },
            initial.get(Calendar.YEAR),
            initial.get(Calendar.MONTH),
            initial.get(Calendar.DAY_OF_MONTH)
        )
        dialog.setTitle(R.string.event_date_label)
        dialog.datePicker.minDate = Calendar.getInstance().apply {
            set(DiaryDates.MIN_YEAR, 0, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        dialog.datePicker.maxDate = Calendar.getInstance().apply {
            set(DiaryDates.MAX_YEAR, 11, 31, 23, 59, 59)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        dialog.show()
    }

    // ---------------------------------------------------------------------
    // Ringtone
    // ---------------------------------------------------------------------

    private fun setupRingtoneSection() {
        binding.ringtoneRow.setOnClickListener { showRingtoneDialog() }
    }

    private fun updateRingtoneUi() {
        binding.ringtoneValue.text = AlarmSound.displayName(this, ringtone, ringtoneName)
    }

    private fun showRingtoneDialog() {
        val options = mutableListOf<RingtoneOption>()
        options += RingtoneOption(
            ScheduleRingtone.DEFAULT,
            getString(R.string.event_ringtone_default)
        )
        options += RingtoneOption(
            ScheduleRingtone.SILENT,
            getString(R.string.event_ringtone_silent)
        )
        systemAlarmTones().forEach { (uri, title) ->
            options += RingtoneOption(ScheduleRingtone.system(uri), title)
        }
        val customActionIndex = options.size
        options += RingtoneOption(
            CUSTOM_RINGTONE_ACTION,
            getString(R.string.event_ringtone_custom),
            isCustomAction = true
        )

        val checked = if (ScheduleRingtone.isCustom(ringtone)) {
            customActionIndex
        } else {
            options.indexOfFirst { option -> option.value == ringtone }
                .takeIf { index -> index >= 0 }
                ?: 0
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.event_ringtone_picker_title)
            .setSingleChoiceItems(
                options.map { option -> option.label }.toTypedArray(),
                checked
            ) { dialog, which ->
                dialog.dismiss()
                val option = options[which]
                if (option.isCustomAction) {
                    pickCustomRingtone()
                } else {
                    ringtone = option.value
                    ringtoneName = option.label
                    updateRingtoneUi()
                    previewRingtone(ringtone)
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun systemAlarmTones(): List<Pair<String, String>> {
        val manager = RingtoneManager(this).apply { setType(RingtoneManager.TYPE_ALARM) }
        return runCatching {
            val cursor = manager.cursor
            (0 until cursor.count).mapNotNull { index ->
                val uri = manager.getRingtoneUri(index) ?: return@mapNotNull null
                val title = AlarmSound.systemToneTitle(this, uri.toString())
                    ?: return@mapNotNull null
                uri.toString() to title
            }.distinctBy { (uri, _) -> uri }
        }.getOrDefault(emptyList())
    }

    private fun pickCustomRingtone() {
        runCatching {
            ringtonePickerLauncher.launch(arrayOf("audio/*"))
        }.onFailure {
            Toast.makeText(
                this,
                R.string.event_ringtone_import_failed,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun importCustomRingtone(uri: Uri) {
        Toast.makeText(this, R.string.event_ringtone_importing, Toast.LENGTH_SHORT).show()
        Thread {
            val stored = RingtoneStore.from(this).importFrom(this, uri)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (stored == null) {
                    Toast.makeText(
                        this,
                        R.string.event_ringtone_import_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                    return@runOnUiThread
                }
                ringtone = ScheduleRingtone.custom(stored.fileName)
                ringtoneName = stored.displayName
                updateRingtoneUi()
                previewRingtone(ringtone)
            }
        }.start()
    }

    private fun previewRingtone(value: String) {
        previewHandler.removeCallbacks(stopPreview)
        previewPlayer.stop()
        if (ScheduleRingtone.isSilent(value)) return

        val started = previewPlayer.start(value, loop = false, vibrate = false)
        if (!started) {
            Toast.makeText(
                this,
                R.string.event_ringtone_preview_failed,
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        previewHandler.postDelayed(stopPreview, PREVIEW_DURATION_MS)
    }

    // ---------------------------------------------------------------------
    // Alarm reminder permissions
    // ---------------------------------------------------------------------

    private fun ensureAlarmPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !ReminderPermissions.notificationPermissionGranted(this)
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            showFullScreenPromptIfNeeded()
        }
    }

    private fun afterSaveWithPermissions() {
        if (eventType == ScheduleEventType.ALARM &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !ReminderPermissions.notificationPermissionGranted(this)
        ) {
            pendingFinishAfterPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            afterSave()
        }
    }

    private fun afterSave() {
        if (eventType == ScheduleEventType.ALARM) {
            showFullScreenPromptIfNeeded(finishAfterReturn = true)
        } else {
            finish()
        }
    }

    private fun showFullScreenPromptIfNeeded(finishAfterReturn: Boolean = false) {
        if (ReminderPermissions.canUseFullScreenIntent(this) || fullScreenPromptShown) {
            showOverlayPromptIfNeeded(finishAfterReturn)
            return
        }
        fullScreenPromptShown = true

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.alarm_permission_fullscreen_title)
            .setMessage(R.string.alarm_permission_fullscreen_message)
            .setPositiveButton(R.string.alarm_permission_open_settings) { _, _ ->
                val target = ReminderPermissions.fullScreenIntentSettingsIntent(this)
                val opened = target != null && runCatching {
                    startActivity(target)
                    true
                }.getOrDefault(false)
                if (opened) {
                    if (finishAfterReturn) pendingFinishAfterSettings = true
                } else {
                    showOverlayPromptIfNeeded(finishAfterReturn)
                }
            }
            .setNegativeButton(R.string.alarm_permission_later) { _, _ ->
                showOverlayPromptIfNeeded(finishAfterReturn)
            }
            .setOnCancelListener {
                showOverlayPromptIfNeeded(finishAfterReturn)
            }
            .show()
    }

    /**
     * Asks for "display over other apps". The alarm receiver can only open the
     * ringing screen from the background on Android 10+ with this permission, so
     * the alarm also shows up while the device is unlocked.
     */
    private fun showOverlayPromptIfNeeded(finishAfterReturn: Boolean = false) {
        if (ReminderPermissions.canDrawOverlays(this) || overlayPromptShown) {
            showXiaomiPromptIfNeeded(finishAfterReturn)
            return
        }
        overlayPromptShown = true

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.alarm_permission_overlay_title)
            .setMessage(R.string.alarm_permission_overlay_message)
            .setPositiveButton(R.string.alarm_permission_open_settings) { _, _ ->
                val target = ReminderPermissions.overlaySettingsIntent(this)
                val opened = target != null && runCatching {
                    startActivity(target)
                    true
                }.getOrDefault(false)
                if (opened) {
                    if (finishAfterReturn) pendingFinishAfterSettings = true
                } else {
                    showXiaomiPromptIfNeeded(finishAfterReturn)
                }
            }
            .setNegativeButton(R.string.alarm_permission_later) { _, _ ->
                showXiaomiPromptIfNeeded(finishAfterReturn)
            }
            .setOnCancelListener {
                showXiaomiPromptIfNeeded(finishAfterReturn)
            }
            .show()
    }

    /**
     * MIUI and HyperOS block a background alarm screen until "后台弹出界面" is
     * allowed. There is no public API to read that switch, so the hint opens the
     * MIUI permission editor once and is not repeated after the user saw it.
     */
    private fun showXiaomiPromptIfNeeded(finishAfterReturn: Boolean = false) {
        if (!ReminderPermissions.needsXiaomiPopupPrompt(this)) {
            if (finishAfterReturn) finish()
            return
        }
        ReminderPermissions.markXiaomiPopupPromptShown(this)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.alarm_permission_background_title)
            .setMessage(R.string.alarm_permission_background_message)
            .setPositiveButton(R.string.alarm_permission_open_settings) { _, _ ->
                val opened = openXiaomiPermissionEditor()
                if (opened) {
                    if (finishAfterReturn) pendingFinishAfterSettings = true
                } else if (finishAfterReturn) {
                    finish()
                }
            }
            .setNegativeButton(R.string.alarm_permission_later) { _, _ ->
                if (finishAfterReturn) finish()
            }
            .setOnCancelListener {
                if (finishAfterReturn) finish()
            }
            .show()
    }

    /** Opens MIUI's permission editor, falling back to the app detail page. */
    private fun openXiaomiPermissionEditor(): Boolean {
        val editor = ReminderPermissions.xiaomiPermissionSettingsIntent(this)
        if (editor != null && runCatching {
                startActivity(editor)
                true
            }.getOrDefault(false)
        ) {
            return true
        }
        return runCatching {
            startActivity(ReminderPermissions.appDetailsSettingsIntent(this))
            true
        }.getOrDefault(false)
    }

    // ---------------------------------------------------------------------
    // Repeat
    // ---------------------------------------------------------------------

    private fun setupRepeatSection() {
        binding.repeatButton.setOnClickListener { showRepeatDialog() }
        binding.customCountButton.setOnClickListener { showCustomCountDialog() }
        binding.customFrequencyButton.setOnClickListener { showFrequencyDialog() }
    }

    private fun showRepeatDialog() {
        val labels = arrayOf(
            getString(R.string.event_repeat_none),
            getString(R.string.event_repeat_daily_week),
            getString(R.string.event_repeat_weekly_month),
            getString(R.string.event_repeat_monthly_year),
            getString(R.string.event_repeat_weekly_year),
            getString(R.string.event_repeat_custom)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.event_repeat_label)
            .setSingleChoiceItems(labels, repeatPreset.ordinal) { dialog, which ->
                dialog.dismiss()
                repeatPreset = RepeatPreset.values()[which]
                updateRepeatUi()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun updateRepeatUi() {
        binding.repeatButton.setText(
            when (repeatPreset) {
                RepeatPreset.NONE -> R.string.event_repeat_none
                RepeatPreset.DAILY_WEEK -> R.string.event_repeat_daily_week
                RepeatPreset.WEEKLY_MONTH -> R.string.event_repeat_weekly_month
                RepeatPreset.MONTHLY_YEAR -> R.string.event_repeat_monthly_year
                RepeatPreset.WEEKLY_YEAR -> R.string.event_repeat_weekly_year
                RepeatPreset.CUSTOM -> R.string.event_repeat_custom
            }
        )
        binding.customRepeatContainer.isVisible = repeatPreset == RepeatPreset.CUSTOM
        binding.customCountButton.text = if (customRepeatCountText.isBlank()) {
            getString(R.string.event_repeat_count_unset)
        } else {
            getString(R.string.event_repeat_count_value, customRepeatCountText)
        }
        binding.customFrequencyButton.text = getString(
            R.string.event_repeat_frequency_value,
            frequencyLabel(customFrequency)
        )
    }

    private fun showCustomCountDialog() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(customRepeatCountText)
            setSelection(customRepeatCountText.length)
            hint = getString(R.string.event_repeat_count_input_hint)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = ContextCompat.getDrawable(
                this@EventEditActivity,
                R.drawable.bg_form_field
            )
            setTextColor(
                ContextCompat.getColor(this@EventEditActivity, R.color.diary_text)
            )
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        }
        MutedTextStyler.applyMutedHint(input, this)
        val container = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
        }
        container.addView(
            input,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.event_repeat_count_title)
            .setView(container)
            .setPositiveButton(R.string.dialog_confirm) { _, _ ->
                customRepeatCountText = input.text?.toString().orEmpty().trim()
                updateRepeatUi()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun showFrequencyDialog() {
        val labels = arrayOf(
            getString(R.string.event_repeat_frequency_daily),
            getString(R.string.event_repeat_frequency_weekly),
            getString(R.string.event_repeat_frequency_monthly)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.event_repeat_frequency)
            .setSingleChoiceItems(labels, customFrequency.ordinal) { dialog, which ->
                dialog.dismiss()
                customFrequency = RepeatFrequency.values()[which]
                updateRepeatUi()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun frequencyLabel(frequency: RepeatFrequency): String = getString(
        when (frequency) {
            RepeatFrequency.DAILY -> R.string.event_repeat_frequency_daily
            RepeatFrequency.WEEKLY -> R.string.event_repeat_frequency_weekly
            RepeatFrequency.MONTHLY -> R.string.event_repeat_frequency_monthly
        }
    )

    // ---------------------------------------------------------------------
    // Color
    // ---------------------------------------------------------------------

    private fun setupColorSection() {
        binding.colorRow.setOnClickListener {
            ColorPickerDialog.show(
                this,
                eventColor,
                R.string.event_color_picker_title
            ) { color ->
                eventColor = color
                updateColorUi()
            }
        }
    }

    private fun updateColorUi() {
        binding.eventColorSwatch.background = circleDrawable(eventColor)
        binding.eventColorValue.text = ThemePalette.hex(eventColor)
        binding.eventColorSwatch.contentDescription = getString(
            R.string.event_color_swatch,
            ThemePalette.hex(eventColor)
        )
        rebuildColorSwatches()
    }

    private fun rebuildColorSwatches() {
        binding.eventColorGrid.removeAllViews()
        AppearancePalette.eventColors(this).forEach { color ->
            binding.eventColorGrid.addView(
                createColorSwatch(color, color == eventColor) {
                    eventColor = color
                    updateColorUi()
                }
            )
        }
    }

    private fun createColorSwatch(
        color: Int,
        selected: Boolean,
        onSelected: (Int) -> Unit
    ): FrameLayout {
        val size = dp(40)
        val cell = FrameLayout(this).apply {
            layoutParams = GridLayout.LayoutParams().apply {
                width = size
                height = size
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }
            isClickable = true
            isFocusable = true
            contentDescription = getString(
                R.string.event_color_swatch,
                ThemePalette.hex(color)
            )
            setOnClickListener { onSelected(color) }
        }

        val circle = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER)
            background = circleDrawable(color)
        }
        cell.addView(circle)

        if (selected) {
            val check = TextView(this).apply {
                text = "✓"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ThemePalette.contrastOn(color))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            }
            cell.addView(check)
        }
        return cell
    }

    private fun circleDrawable(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setStroke(
            dp(1),
            ContextCompat.getColor(this@EventEditActivity, R.color.card_stroke)
        )
    }

    // ---------------------------------------------------------------------
    // Time pickers and text inputs
    // ---------------------------------------------------------------------

    private fun setupTimePickers() {
        configureHourPicker(binding.startHourPicker)
        configureMinutePicker(binding.startMinutePicker)
        configureHourPicker(binding.endHourPicker)
        configureMinutePicker(binding.endMinutePicker)

        setPickerListeners(true)
        setPickerListeners(false)
    }

    private fun configureHourPicker(picker: NumberPicker) {
        picker.minValue = 0
        picker.maxValue = 23
        picker.displayedValues = (0..23)
            .map { hour -> String.format(Locale.US, "%02d", hour) }
            .toTypedArray()
        picker.value = 0
        picker.wrapSelectorWheel = true
        picker.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    /**
     * Minute wheels step in five minutes (00, 05, ... 55). The value held by the
     * picker is the step index, not the minute; [minutePickerMinutes] converts
     * it back. The text input next to the wheels still accepts any minute.
     */
    private fun configureMinutePicker(picker: NumberPicker) {
        picker.minValue = 0
        picker.maxValue = 59 / MINUTE_STEP
        picker.displayedValues = (0..59 / MINUTE_STEP)
            .map { index -> String.format(Locale.US, "%02d", index * MINUTE_STEP) }
            .toTypedArray()
        picker.value = 0
        picker.wrapSelectorWheel = true
        picker.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    /** The minute currently shown by a stepped wheel. */
    private fun minutePickerMinutes(picker: NumberPicker): Int = picker.value * MINUTE_STEP

    /** Shows [minutes] on a stepped wheel, rounded to the nearest step. */
    private fun showMinutesOnPicker(picker: NumberPicker, minutes: Int) {
        picker.value = ((minutes + MINUTE_STEP / 2) / MINUTE_STEP)
            .coerceIn(0, 59 / MINUTE_STEP)
    }

    private fun setPickerListeners(isStart: Boolean) {
        val hourPicker = if (isStart) binding.startHourPicker else binding.endHourPicker
        val minutePicker = if (isStart) binding.startMinutePicker else binding.endMinutePicker
        hourPicker.setOnValueChangedListener { _, _, _ -> syncInputFromPicker(isStart) }
        minutePicker.setOnValueChangedListener { _, _, _ -> syncInputFromPicker(isStart) }
    }

    private fun setupTimeInputs() {
        binding.startTimeInput.addTextChangedListener(timeWatcher(true))
        binding.endTimeInput.addTextChangedListener(timeWatcher(false))
    }

    private fun timeWatcher(isStart: Boolean): TextWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

        override fun afterTextChanged(s: Editable?) {
            if (isStart && syncingStart) return
            if (!isStart && syncingEnd) return
            val minutes = parseTime(s?.toString().orEmpty()) ?: return

            if (isStart) syncingStart = true else syncingEnd = true
            if (isStart) {
                binding.startHourPicker.value = minutes / 60
                showMinutesOnPicker(binding.startMinutePicker, minutes % 60)
            } else {
                binding.endHourPicker.value = minutes / 60
                showMinutesOnPicker(binding.endMinutePicker, minutes % 60)
            }
            if (isStart) syncingStart = false else syncingEnd = false
        }
    }

    private fun syncInputFromPicker(isStart: Boolean) {
        if (isStart && syncingStart) return
        if (!isStart && syncingEnd) return

        val hour = if (isStart) binding.startHourPicker.value else binding.endHourPicker.value
        val minute = if (isStart) {
            minutePickerMinutes(binding.startMinutePicker)
        } else {
            minutePickerMinutes(binding.endMinutePicker)
        }
        val input = if (isStart) binding.startTimeInput else binding.endTimeInput

        if (isStart) syncingStart = true else syncingEnd = true
        input.setText(formatTime(hour, minute))
        input.setSelection(input.length())
        if (isStart) syncingStart = false else syncingEnd = false
    }

    private fun parseTime(text: String): Int? {
        val normalized = text.trim().replace('：', ':')
        if (normalized.isEmpty()) return null
        val parts = normalized.split(':')
        if (parts.size > 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = if (parts.size == 2) {
            parts[1].toIntOrNull() ?: return null
        } else {
            0
        }
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    private fun timeFromInput(
        input: EditText,
        hourPicker: NumberPicker,
        minutePicker: NumberPicker
    ): Int? {
        val text = input.text?.toString().orEmpty().trim()
        if (text.isEmpty()) {
            return hourPicker.value * 60 + minutePickerMinutes(minutePicker)
        }
        return parseTime(text)
    }

    private fun parseInputOrShowError(
        input: EditText,
        hourPicker: NumberPicker,
        minutePicker: NumberPicker
    ): Int? {
        val minutes = timeFromInput(input, hourPicker, minutePicker)
        if (minutes == null) {
            Toast.makeText(this, R.string.event_time_format_invalid, Toast.LENGTH_SHORT).show()
        }
        return minutes
    }

    private fun formatTime(hour: Int, minute: Int): String =
        String.format(Locale.US, "%02d:%02d", hour, minute)

    // ---------------------------------------------------------------------
    // Delete / save
    // ---------------------------------------------------------------------

    private fun confirmDeleteEvent() {
        val id = eventId ?: return
        val name = binding.nameInput.text?.toString()?.trim().orEmpty()
            .ifBlank { originalEvent?.name.orEmpty() }
            .ifBlank { getString(R.string.event_delete_unnamed) }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.event_delete_title)
            .setMessage(getString(R.string.event_delete_message, name))
            .setPositiveButton(R.string.event_delete_confirm) { _, _ ->
                if (repository.delete(id)) {
                    ScheduleAlarmScheduler.sync(this)
                    pruneUnusedRingtones()
                    ScheduleWidgetUpdater.updateAll(this)
                    finish()
                } else {
                    Toast.makeText(
                        this,
                        R.string.event_delete_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun save(confirmedPast: Boolean = false) {
        val name = binding.nameInput.text?.toString().orEmpty().trim()
        if (name.isEmpty()) {
            Toast.makeText(this, R.string.event_incomplete, Toast.LENGTH_SHORT).show()
            return
        }

        val (start, end) = when (eventType) {
            ScheduleEventType.TIMED -> {
                val parsedStart = parseInputOrShowError(
                    binding.startTimeInput,
                    binding.startHourPicker,
                    binding.startMinutePicker
                ) ?: return
                val parsedEnd = parseInputOrShowError(
                    binding.endTimeInput,
                    binding.endHourPicker,
                    binding.endMinutePicker
                ) ?: return
                if (parsedEnd <= parsedStart) {
                    Toast.makeText(this, R.string.event_time_invalid, Toast.LENGTH_SHORT).show()
                    return
                }
                parsedStart to parsedEnd
            }

            ScheduleEventType.ALARM -> {
                val parsedStart = parseInputOrShowError(
                    binding.startTimeInput,
                    binding.startHourPicker,
                    binding.startMinutePicker
                ) ?: return
                parsedStart to parsedStart
            }

            ScheduleEventType.DEADLINE -> {
                val parsedStart = parseInputOrShowError(
                    binding.startTimeInput,
                    binding.startHourPicker,
                    binding.startMinutePicker
                ) ?: return
                parsedStart to parsedStart
            }

            ScheduleEventType.ALL_DAY -> 0 to 0
        }

        val customCount = if (repeatPreset == RepeatPreset.CUSTOM) {
            val count = customRepeatCountText.trim().toIntOrNull()
            if (count == null || count !in 1..RepeatSchedule.MAX_CUSTOM_COUNT) {
                Toast.makeText(
                    this,
                    R.string.event_repeat_invalid,
                    Toast.LENGTH_SHORT
                ).show()
                return
            }
            count
        } else {
            0
        }

        val dates = RepeatSchedule.dates(
            baseDate = date,
            preset = repeatPreset,
            customCount = customCount,
            frequency = customFrequency
        )
        if (dates.isEmpty()) {
            Toast.makeText(this, R.string.event_repeat_invalid, Toast.LENGTH_SHORT).show()
            return
        }

        if (!confirmedPast && isPastSchedule(start, end)) {
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.event_past_confirm_message)
                .setPositiveButton(R.string.dialog_confirm) { _, _ ->
                    save(confirmedPast = true)
                }
                .setNegativeButton(R.string.dialog_cancel, null)
                .show()
            return
        }

        val note = binding.noteInput.text?.toString().orEmpty().trim()
        val editingId = eventId
        val isAlarm = eventType == ScheduleEventType.ALARM
        val events = dates.mapIndexed { index, eventDate ->
            ScheduleEvent(
                id = if (index == 0 && editingId != null) {
                    editingId
                } else {
                    UUID.randomUUID().toString()
                },
                name = name,
                date = eventDate,
                startMinute = start,
                endMinute = end,
                note = note,
                type = eventType,
                color = eventColor,
                ringtone = if (isAlarm) ringtone else ScheduleRingtone.DEFAULT,
                ringtoneName = if (isAlarm) ringtoneName else ""
            )
        }

        if (repository.saveAll(events)) {
            ScheduleAlarmScheduler.sync(this)
            pruneUnusedRingtones()
            ScheduleWidgetUpdater.updateAll(this)
            afterSaveWithPermissions()
        } else {
            Toast.makeText(this, R.string.save_failed, Toast.LENGTH_SHORT).show()
        }
    }

    /** Whether the event would be placed entirely in the past. */
    private fun isPastSchedule(startMinute: Int, endMinute: Int): Boolean {
        val today = DiaryDates.today()
        if (eventType == ScheduleEventType.ALL_DAY) {
            return date < today
        }
        if (date < today) return true
        if (date > today) return false

        val minute = if (eventType == ScheduleEventType.TIMED) endMinute else startMinute
        val calendar = Calendar.getInstance()
        val nowMinute = calendar.get(Calendar.HOUR_OF_DAY) * 60 +
            calendar.get(Calendar.MINUTE)
        return minute < nowMinute
    }

    private fun pruneUnusedRingtones() {
        runCatching {
            RingtoneStore.from(this).pruneUnused(repository.customRingtoneFileNames())
        }
    }

    private data class RingtoneOption(
        val value: String,
        val label: String,
        val isCustomAction: Boolean = false
    )

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
