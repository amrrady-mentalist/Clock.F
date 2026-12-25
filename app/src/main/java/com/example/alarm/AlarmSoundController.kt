package com.example.alarm

import android.content.Context
import android.database.Cursor
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Handles real looping alarm/timer audio playback (USAGE_ALARM) and looping vibration.
 */
object AlarmSoundController {

    val PRESET_RINGTONES = listOf(
        "Default Alarm",
        "Cosmic Bell",
        "Gentle Chime",
        "Classic Alarm",
        "Digital Beep"
    )

    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var isPlaying = false

    fun resolveRingtoneUri(context: Context, ringtoneName: String): Uri? {
        val defaultAlarm = try {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        } catch (_: Exception) {
            null
        }

        if (ringtoneName.isBlank() || ringtoneName.equals("Default Alarm", ignoreCase = true)) {
            return defaultAlarm
        }

        // If a content URI was stored directly, honor it.
        if (ringtoneName.startsWith("content://") || ringtoneName.startsWith("android.resource://")) {
            return Uri.parse(ringtoneName)
        }

        // Try matching a system alarm ringtone title, otherwise pick deterministically across available alarm tones.
        val available = querySystemAlarmUris(context)
        if (available.isNotEmpty()) {
            val matched = available.firstOrNull { (title, _) ->
                title.contains(ringtoneName, ignoreCase = true)
            }?.second
            if (matched != null) return matched

            val presetIndex = PRESET_RINGTONES.indexOfFirst { it.equals(ringtoneName, ignoreCase = true) }
            if (presetIndex >= 0) {
                return available[presetIndex % available.size].second
            }
        }

        return defaultAlarm
    }

    private fun querySystemAlarmUris(context: Context): List<Pair<String, Uri>> {
        val results = mutableListOf<Pair<String, Uri>>()
        var cursor: Cursor? = null
        try {
            val manager = RingtoneManager(context).apply {
                setType(RingtoneManager.TYPE_ALARM)
            }
            cursor = manager.cursor
            if (cursor != null && cursor.moveToFirst()) {
                do {
                    val title = cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX) ?: continue
                    val uri = manager.getRingtoneUri(cursor.position) ?: continue
                    results.add(title to uri)
                } while (cursor.moveToNext())
            }
        } catch (_: Exception) {
            // Silently fall back to default URI if system ringtone query fails
        } finally {
            try {
                cursor?.close()
            } catch (_: Exception) {}
        }
        return results
    }

    @Synchronized
    fun start(
        context: Context,
        ringtoneName: String = "Default Alarm",
        vibrate: Boolean = true,
        isTimer: Boolean = false
    ) {
        stop()
        val appContext = context.applicationContext
        isPlaying = true

        // Start looping alarm audio
        val uri = resolveRingtoneUri(appContext, ringtoneName)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        if (uri != null) {
            try {
                val player = MediaPlayer()
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                player.setDataSource(appContext, uri)
                player.isLooping = true
                player.prepare()
                player.start()
                mediaPlayer = player
            } catch (_: Exception) {
                // Retry once with default notification sound in case selected URI is unavailable
                try {
                    val fallbackUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    if (fallbackUri != null && fallbackUri != uri) {
                        val fallbackPlayer = MediaPlayer()
                        fallbackPlayer.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        fallbackPlayer.setDataSource(appContext, fallbackUri)
                        fallbackPlayer.isLooping = true
                        fallbackPlayer.prepare()
                        fallbackPlayer.start()
                        mediaPlayer = fallbackPlayer
                    }
                } catch (_: Exception) {}
            }
        }

        // Start looping vibration
        if (vibrate) {
            try {
                val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    vm?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                if (vib != null && vib.hasVibrator()) {
                    val pattern = if (isTimer) {
                        longArrayOf(0, 400, 250, 400, 600)
                    } else {
                        longArrayOf(0, 500, 400, 500, 400)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val effect = VibrationEffect.createWaveform(pattern, 0)
                        val attrs = VibrationAttributes.Builder()
                            .setUsage(VibrationAttributes.USAGE_ALARM)
                            .build()
                        vib.vibrate(effect, attrs)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val effect = VibrationEffect.createWaveform(pattern, 0)
                        val attrs = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .build()
                        @Suppress("DEPRECATION")
                        vib.vibrate(effect, attrs)
                    } else {
                        @Suppress("DEPRECATION")
                        vib.vibrate(pattern, 0)
                    }
                    vibrator = vib
                }
            } catch (_: Exception) {}
        }
    }

    @Synchronized
    fun stop() {
        isPlaying = false
        try {
            mediaPlayer?.let { player ->
                if (player.isPlaying) {
                    player.stop()
                }
                player.release()
            }
        } catch (_: Exception) {}
        mediaPlayer = null

        try {
            vibrator?.cancel()
        } catch (_: Exception) {}
        vibrator = null
    }

    fun isCurrentlyPlaying(): Boolean = isPlaying
}
