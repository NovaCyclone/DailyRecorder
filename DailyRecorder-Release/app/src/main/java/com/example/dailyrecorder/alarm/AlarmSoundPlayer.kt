package com.example.dailyrecorder.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Plays the alarm sound on the alarm audio stream and keeps looping it until
 * [stop]. Vibration is enabled for the real reminder and disabled for previews.
 */
class AlarmSoundPlayer(private val context: Context) {

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { }

    /** Starts the sound and reports whether a player (or silence) was handled. */
    fun start(ringtone: String, loop: Boolean = true, vibrate: Boolean = true): Boolean {
        stop()
        runCatching { requestAudioFocus() }

        val source = AlarmSound.source(context, ringtone)
        if (source !is AlarmSound.Source.Silent) {
            player = createPlayer(source, loop)
                ?: AlarmSound.defaultAlarmUri()?.let { fallback ->
                    createPlayer(AlarmSound.Source.UriSource(fallback), loop)
                }
        }
        if (vibrate) runCatching { startVibration() }
        return source is AlarmSound.Source.Silent || player != null
    }

    fun stop() {
        player?.let { mediaPlayer ->
            runCatching { if (mediaPlayer.isPlaying) mediaPlayer.stop() }
            mediaPlayer.release()
        }
        player = null
        vibrator?.cancel()
        vibrator = null
        abandonAudioFocus()
    }

    private fun createPlayer(source: AlarmSound.Source, loop: Boolean): MediaPlayer? {
        val mediaPlayer = MediaPlayer()
        return try {
            mediaPlayer.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            when (source) {
                is AlarmSound.Source.FileSource ->
                    mediaPlayer.setDataSource(source.file.absolutePath)
                is AlarmSound.Source.UriSource ->
                    mediaPlayer.setDataSource(context, source.uri)
                AlarmSound.Source.Silent -> {
                    mediaPlayer.release()
                    return null
                }
            }
            mediaPlayer.isLooping = loop
            mediaPlayer.prepare()
            mediaPlayer.start()
            mediaPlayer
        } catch (_: Exception) {
            mediaPlayer.release()
            null
        }
    }

    private fun requestAudioFocus() {
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audioManager = manager
        hasAudioFocus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
            focusRequest = request
            manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(
                focusListener,
                AudioManager.STREAM_ALARM,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        if (!hasAudioFocus) return
        hasAudioFocus = false
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { request -> manager.abandonAudioFocusRequest(request) }
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(focusListener)
        }
        focusRequest = null
        audioManager = null
    }

    @Suppress("DEPRECATION")
    private fun startVibration() {
        val deviceVibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                ?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return

        if (!deviceVibrator.hasVibrator()) return
        vibrator = deviceVibrator

        val pattern = longArrayOf(0, 600, 500, 600, 500, 600)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            deviceVibrator.vibrate(
                VibrationEffect.createWaveform(pattern, 0)
            )
        } else {
            deviceVibrator.vibrate(pattern, 0)
        }
    }
}
