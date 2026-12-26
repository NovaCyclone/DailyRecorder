package com.example.dailyrecorder

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import com.example.dailyrecorder.alarm.AlarmSound
import com.example.dailyrecorder.alarm.AlarmSoundPlayer
import com.example.dailyrecorder.alarm.ScheduleAlarmNotifier
import com.example.dailyrecorder.alarm.ScheduleAlarmScheduler
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.data.EventRepository
import com.example.dailyrecorder.data.ScheduleEvent
import com.example.dailyrecorder.databinding.ActivityAlarmRingBinding
import com.example.dailyrecorder.ui.BaseActivity

/**
 * Full-screen reminder shown when an alarm event is due. It loops the chosen
 * ringtone (system alarm, a system tone, or a copied custom audio file) and
 * offers dismiss / snooze actions.
 */
class AlarmRingingActivity : BaseActivity() {

    companion object {
        private const val EXTRA_EVENT_ID = "extra_event_id"

        fun createIntent(context: Context, eventId: String): Intent =
            Intent(context, AlarmRingingActivity::class.java).apply {
                putExtra(EXTRA_EVENT_ID, eventId)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }
    }

    private lateinit var binding: ActivityAlarmRingBinding
    private val player: AlarmSoundPlayer by lazy { AlarmSoundPlayer(this) }

    private var event: ScheduleEvent? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()

        binding = ActivityAlarmRingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.root, binding.root)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        binding.dismissButton.setOnClickListener { dismiss() }
        binding.snoozeButton.setOnClickListener { snooze() }
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = dismiss()
            }
        )

        val eventId = intent.getStringExtra(EXTRA_EVENT_ID)
        if (eventId == null) {
            finish()
        } else {
            bind(eventId)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_EVENT_ID)?.let { eventId -> bind(eventId) }
    }

    override fun onDestroy() {
        player.stop()
        super.onDestroy()
    }

    private fun bind(eventId: String) {
        val loaded = EventRepository.from(this).eventById(eventId)
        if (loaded == null || !loaded.isAlarm) {
            finish()
            return
        }
        event = loaded

        val ringtoneLabel = AlarmSound.displayName(this, loaded)
        binding.alarmTime.text = loaded.startLabel
        binding.alarmName.text = loaded.name
        binding.alarmDate.text = DiaryDates.displayWithWeekday(loaded.date)
        binding.alarmRingtone.text = getString(R.string.alarm_ringtone_label, ringtoneLabel)
        binding.alarmNote.isVisible = loaded.note.isNotBlank()
        binding.alarmNote.text = loaded.note

        player.start(loaded.ringtone)
    }

    private fun dismiss() {
        val current = event
        player.stop()
        if (current != null) ScheduleAlarmNotifier.cancel(this, current.id)
        finish()
    }

    private fun snooze() {
        val current = event ?: return
        val minutes = 5
        ScheduleAlarmScheduler.snooze(this, current.id, minutes)
        Toast.makeText(
            this,
            resources.getQuantityString(R.plurals.alarm_snoozed, minutes, minutes),
            Toast.LENGTH_SHORT
        ).show()
        dismiss()
    }

    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            getSystemService(KeyguardManager::class.java)
                ?.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}
