package com.example.alarm

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.example.data.local.AlarmEntity
import com.example.data.local.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ActiveRingEvent(
    val isTimer: Boolean,
    val alarm: AlarmEntity? = null,
    val isSnooze: Boolean = false
)

/**
 * Foreground service that reliably plays alarm/timer audio and vibration, holds a bounded wake lock,
 * posts the full-screen notification, and handles Snooze / Dismiss actions even when the app is closed.
 */
class AlarmForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeLock: PowerManager.WakeLock? = null
    private var autoStopJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_ALARM -> {
                val alarm = extractAlarm(intent)
                val isSnooze = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_SNOOZE, false)
                startAlarmRinging(alarm, isSnooze)
            }
            ACTION_START_TIMER -> {
                startTimerRinging()
            }
            ACTION_SNOOZE -> {
                val alarm = extractAlarm(intent)
                handleSnooze(alarm)
            }
            ACTION_DISMISS -> {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
                val daysCsv = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_DAYS_CSV) ?: ""
                handleDismissAlarm(alarmId, daysCsv)
            }
            ACTION_DISMISS_TIMER -> {
                handleDismissTimer()
            }
            ACTION_STOP -> {
                stopRingingAndSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startAlarmRinging(alarm: AlarmEntity, isSnooze: Boolean) {
        acquireWakeLock()
        val notification = AlarmNotificationHelper.buildAlarmNotification(this, alarm, isSnooze)
        promoteToForeground(AlarmNotificationHelper.ALARM_NOTIFICATION_ID, notification)

        _activeRing.value = ActiveRingEvent(isTimer = false, alarm = alarm, isSnooze = isSnooze)
        AlarmSoundController.start(
            context = this,
            ringtoneName = alarm.ringtone,
            vibrate = alarm.vibrate,
            isTimer = false
        )

        // Schedule next repeating occurrence (or leave one-time to be disabled on dismiss/auto-stop)
        if (!isSnooze && alarm.id > 0L) {
            serviceScope.launch {
                val dao = AppDatabase.getDatabase(applicationContext, serviceScope).clockDao()
                val dbAlarm = dao.getAlarmById(alarm.id)
                if (dbAlarm != null && dbAlarm.isEnabled && dbAlarm.daysOfWeek.isNotBlank()) {
                    AlarmScheduler.scheduleAlarm(applicationContext, dbAlarm)
                }
            }
        }

        // Launch full-screen ringing screen directly when permitted
        launchRingingActivity(alarm = alarm, isTimer = false, isSnooze = isSnooze)

        // Safety auto-stop after 10 minutes
        scheduleAutoStop(alarmId = alarm.id, isTimer = false)
    }

    private fun startTimerRinging() {
        acquireWakeLock()
        val notification = AlarmNotificationHelper.buildTimerNotification(this)
        promoteToForeground(AlarmNotificationHelper.TIMER_NOTIFICATION_ID, notification)

        _activeRing.value = ActiveRingEvent(isTimer = true, alarm = null)
        AlarmSoundController.start(
            context = this,
            ringtoneName = "Default Alarm",
            vibrate = true,
            isTimer = true
        )

        // Mark timer completed in preferences
        TimerPrefs.clearRunningTimer(this)

        launchRingingActivity(alarm = null, isTimer = true, isSnooze = false)
        scheduleAutoStop(alarmId = -1L, isTimer = true)
    }

    private fun handleSnooze(alarm: AlarmEntity) {
        if (alarm.id > 0L) {
            AlarmScheduler.scheduleSnooze(applicationContext, alarm)
        }
        stopRingingAndSelf()
    }

    private fun handleDismissAlarm(alarmId: Long, daysCsv: String) {
        if (alarmId > 0L) {
            serviceScope.launch {
                val dao = AppDatabase.getDatabase(applicationContext, serviceScope).clockDao()
                val dbAlarm = dao.getAlarmById(alarmId)
                if (dbAlarm != null) {
                    val activeDays = AlarmTimeCalculator.parseDaysOfWeek(
                        if (daysCsv.isNotBlank()) daysCsv else dbAlarm.daysOfWeek
                    )
                    if (activeDays.isEmpty()) {
                        // One-time alarm: disable after dismissal
                        dao.toggleAlarm(alarmId, false)
                        AlarmScheduler.cancelAlarm(applicationContext, alarmId)
                    } else if (dbAlarm.isEnabled) {
                        // Repeating alarm: ensure next occurrence is scheduled
                        AlarmScheduler.scheduleAlarm(applicationContext, dbAlarm)
                    }
                }
            }
        }
        stopRingingAndSelf()
    }

    private fun handleDismissTimer() {
        TimerPrefs.clearRunningTimer(this)
        AlarmScheduler.cancelTimer(this)
        stopRingingAndSelf()
    }

    private fun scheduleAutoStop(alarmId: Long, isTimer: Boolean) {
        autoStopJob?.cancel()
        autoStopJob = serviceScope.launch {
            delay(AUTO_STOP_TIMEOUT_MS)
            if (isTimer) {
                handleDismissTimer()
            } else {
                handleDismissAlarm(alarmId, "")
            }
        }
    }

    private fun launchRingingActivity(alarm: AlarmEntity?, isTimer: Boolean, isSnooze: Boolean) {
        try {
            val intent = Intent(this, AlarmRingingActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(AlarmScheduler.EXTRA_IS_TIMER, isTimer)
                putExtra(AlarmScheduler.EXTRA_IS_SNOOZE, isSnooze)
                if (alarm != null) {
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
                    putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, alarm.label)
                    putExtra(AlarmScheduler.EXTRA_ALARM_HOUR, alarm.hour)
                    putExtra(AlarmScheduler.EXTRA_ALARM_MINUTE, alarm.minute)
                    putExtra(AlarmScheduler.EXTRA_ALARM_IS_PM, alarm.isPm)
                    putExtra(AlarmScheduler.EXTRA_ALARM_IS_24H, alarm.is24Hour)
                    putExtra(AlarmScheduler.EXTRA_ALARM_RINGTONE, alarm.ringtone)
                    putExtra(AlarmScheduler.EXTRA_ALARM_VIBRATE, alarm.vibrate)
                    putExtra(AlarmScheduler.EXTRA_ALARM_SNOOZE_MINUTES, alarm.snoozeMinutes)
                    putExtra(AlarmScheduler.EXTRA_ALARM_DAYS_CSV, alarm.daysOfWeek)
                }
            }
            startActivity(intent)
        } catch (_: Exception) {
            // Full-screen notification intent serves as the fallback on restricted background launches
        }
    }

    private fun promoteToForeground(notificationId: Int, notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(notificationId, notification)
        }
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "ClockApp::AlarmWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            wakeLock?.acquire(AUTO_STOP_TIMEOUT_MS + 30_000L)
        } catch (_: Exception) {}
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let {
                if (it.isHeld) it.release()
            }
        } catch (_: Exception) {}
        wakeLock = null
    }

    private fun stopRingingAndSelf() {
        autoStopJob?.cancel()
        AlarmSoundController.stop()
        _activeRing.value = null
        AlarmNotificationHelper.cancelNotification(this, AlarmNotificationHelper.ALARM_NOTIFICATION_ID)
        AlarmNotificationHelper.cancelNotification(this, AlarmNotificationHelper.TIMER_NOTIFICATION_ID)
        releaseWakeLock()
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {}
        stopSelf()
    }

    override fun onDestroy() {
        autoStopJob?.cancel()
        AlarmSoundController.stop()
        _activeRing.value = null
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_ALARM = "com.example.alarm.service.START_ALARM"
        const val ACTION_START_TIMER = "com.example.alarm.service.START_TIMER"
        const val ACTION_SNOOZE = "com.example.alarm.service.SNOOZE"
        const val ACTION_DISMISS = "com.example.alarm.service.DISMISS"
        const val ACTION_DISMISS_TIMER = "com.example.alarm.service.DISMISS_TIMER"
        const val ACTION_STOP = "com.example.alarm.service.STOP"

        private const val AUTO_STOP_TIMEOUT_MS = 10 * 60 * 1000L

        private val _activeRing = MutableStateFlow<ActiveRingEvent?>(null)
        val activeRing: StateFlow<ActiveRingEvent?> = _activeRing.asStateFlow()

        fun startAlarm(context: Context, intent: Intent) {
            val svcIntent = Intent(context, AlarmForegroundService::class.java).apply {
                action = ACTION_START_ALARM
                intent.extras?.let { putExtras(it) }
            }
            ContextCompat.startForegroundService(context, svcIntent)
        }

        fun startTimer(context: Context) {
            val svcIntent = Intent(context, AlarmForegroundService::class.java).apply {
                action = ACTION_START_TIMER
            }
            ContextCompat.startForegroundService(context, svcIntent)
        }

        fun snoozeAlarm(context: Context, alarm: AlarmEntity) {
            val svcIntent = Intent(context, AlarmForegroundService::class.java).apply {
                action = ACTION_SNOOZE
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
                putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, alarm.label)
                putExtra(AlarmScheduler.EXTRA_ALARM_HOUR, alarm.hour)
                putExtra(AlarmScheduler.EXTRA_ALARM_MINUTE, alarm.minute)
                putExtra(AlarmScheduler.EXTRA_ALARM_IS_PM, alarm.isPm)
                putExtra(AlarmScheduler.EXTRA_ALARM_IS_24H, alarm.is24Hour)
                putExtra(AlarmScheduler.EXTRA_ALARM_RINGTONE, alarm.ringtone)
                putExtra(AlarmScheduler.EXTRA_ALARM_VIBRATE, alarm.vibrate)
                putExtra(AlarmScheduler.EXTRA_ALARM_SNOOZE_MINUTES, alarm.snoozeMinutes)
                putExtra(AlarmScheduler.EXTRA_ALARM_DAYS_CSV, alarm.daysOfWeek)
            }
            context.startService(svcIntent)
        }

        fun dismissAlarm(context: Context, alarmId: Long, daysCsv: String) {
            val svcIntent = Intent(context, AlarmForegroundService::class.java).apply {
                action = ACTION_DISMISS
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                putExtra(AlarmScheduler.EXTRA_ALARM_DAYS_CSV, daysCsv)
            }
            context.startService(svcIntent)
        }

        fun dismissTimer(context: Context) {
            val svcIntent = Intent(context, AlarmForegroundService::class.java).apply {
                action = ACTION_DISMISS_TIMER
            }
            context.startService(svcIntent)
        }

        fun extractAlarm(intent: Intent): AlarmEntity {
            return AlarmEntity(
                id = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L),
                hour = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_HOUR, 7),
                minute = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_MINUTE, 0),
                isPm = intent.getBooleanExtra(AlarmScheduler.EXTRA_ALARM_IS_PM, false),
                is24Hour = intent.getBooleanExtra(AlarmScheduler.EXTRA_ALARM_IS_24H, false),
                label = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_LABEL) ?: "Alarm",
                daysOfWeek = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_DAYS_CSV) ?: "",
                isEnabled = true,
                ringtone = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_RINGTONE) ?: "Default Alarm",
                vibrate = intent.getBooleanExtra(AlarmScheduler.EXTRA_ALARM_VIBRATE, true),
                snoozeMinutes = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_SNOOZE_MINUTES, 10)
            )
        }
    }
}
