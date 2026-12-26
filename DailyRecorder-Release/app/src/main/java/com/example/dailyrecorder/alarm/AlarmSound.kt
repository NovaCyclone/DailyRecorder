package com.example.dailyrecorder.alarm

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import androidx.core.net.toUri
import com.example.dailyrecorder.R
import com.example.dailyrecorder.data.RingtoneStore
import com.example.dailyrecorder.data.ScheduleEvent
import com.example.dailyrecorder.data.ScheduleRingtone
import java.io.File

/** Resolves an event's ringtone choice into a display name or a playable source. */
object AlarmSound {

    sealed interface Source {
        data class UriSource(val uri: Uri) : Source
        data class FileSource(val file: File) : Source
        data object Silent : Source
    }

    fun displayName(context: Context, event: ScheduleEvent): String =
        displayName(context, event.ringtone, event.ringtoneName)

    fun displayName(
        context: Context,
        ringtone: String,
        storedName: String
    ): String = when {
        ScheduleRingtone.isSilent(ringtone) ->
            context.getString(R.string.event_ringtone_silent)

        ScheduleRingtone.isCustom(ringtone) -> storedName.ifBlank {
            ScheduleRingtone.customFileName(ringtone).orEmpty()
        }.ifBlank {
            context.getString(R.string.event_ringtone_custom_short)
        }

        ScheduleRingtone.isSystem(ringtone) -> storedName.ifBlank {
            systemToneTitle(context, ScheduleRingtone.systemUri(ringtone))
                ?: context.getString(R.string.event_ringtone_system)
        }

        else -> context.getString(R.string.event_ringtone_default)
    }

    /**
     * The sound to play. A missing custom file or an unreadable system tone
     * degrades to the default alarm sound instead of failing.
     */
    fun source(context: Context, ringtone: String): Source {
        if (ScheduleRingtone.isSilent(ringtone)) return Source.Silent

        ScheduleRingtone.customFileName(ringtone)?.let { fileName ->
            val file = RingtoneStore.from(context).fileFor(fileName)
            if (file.isFile && file.length() > 0L) return Source.FileSource(file)
        }

        ScheduleRingtone.systemUri(ringtone)?.let { uri ->
            if (uri.isNotBlank()) return Source.UriSource(uri.toUri())
        }

        val defaultUri = defaultAlarmUri()
        return if (defaultUri != null) Source.UriSource(defaultUri) else Source.Silent
    }

    fun defaultAlarmUri(): Uri? =
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

    fun systemToneTitle(context: Context, uri: String?): String? {
        if (uri.isNullOrBlank()) return null
        return runCatching {
            RingtoneManager.getRingtone(context, uri.toUri())?.getTitle(context)
        }.getOrNull()?.takeIf { title -> title.isNotBlank() }
    }
}
