package com.example.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.local.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives scheduled alarm and timer triggers plus Snooze/Dismiss notification actions.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appContext = context.applicationContext

        when (action) {
            AlarmScheduler.ACTION_ALARM_TRIGGER -> {
                AlarmForegroundService.startAlarm(appContext, intent)
            }
            AlarmScheduler.ACTION_TIMER_TRIGGER -> {
                AlarmForegroundService.startTimer(appContext)
            }
            AlarmScheduler.ACTION_SNOOZE_ALARM -> {
                val alarm = AlarmForegroundService.extractAlarm(intent)
                if (alarm.id > 0L) {
                    AlarmScheduler.scheduleSnooze(appContext, alarm)
                }
                stopServiceOrCleanup(appContext)
            }
            AlarmScheduler.ACTION_DISMISS_ALARM -> {
                val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
                val daysCsv = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_DAYS_CSV) ?: ""
                stopServiceOrCleanup(appContext)

                if (alarmId > 0L) {
                    val pendingResult = goAsync()
                    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                    scope.launch {
                        try {
                            val dao = AppDatabase.getDatabase(appContext, scope).clockDao()
                            val dbAlarm = dao.getAlarmById(alarmId)
                            if (dbAlarm != null) {
                                val activeDays = AlarmTimeCalculator.parseDaysOfWeek(
                                    if (daysCsv.isNotBlank()) daysCsv else dbAlarm.daysOfWeek
                                )
                                if (activeDays.isEmpty()) {
                                    dao.toggleAlarm(alarmId, false)
                                    AlarmScheduler.cancelAlarm(appContext, alarmId)
                                } else if (dbAlarm.isEnabled) {
                                    AlarmScheduler.scheduleAlarm(appContext, dbAlarm)
                                }
                            }
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
            }
            AlarmScheduler.ACTION_DISMISS_TIMER -> {
                TimerPrefs.clearRunningTimer(appContext)
                AlarmScheduler.cancelTimer(appContext)
                stopServiceOrCleanup(appContext)
            }
        }
    }

    private fun stopServiceOrCleanup(context: Context) {
        AlarmSoundController.stop()
        AlarmNotificationHelper.cancelNotification(context, AlarmNotificationHelper.ALARM_NOTIFICATION_ID)
        AlarmNotificationHelper.cancelNotification(context, AlarmNotificationHelper.TIMER_NOTIFICATION_ID)
        try {
            context.stopService(Intent(context, AlarmForegroundService::class.java))
        } catch (_: Exception) {}
    }
}
