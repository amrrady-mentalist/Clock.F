package com.example.alarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.local.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Reschedules all enabled alarms (and active timer) after reboot, time/timezone change,
 * app update, or exact alarm permission grant.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val allowedActions = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
        if (action !in allowedActions) return

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val dao = AppDatabase.getDatabase(appContext, scope).clockDao()
                val enabledAlarms = dao.getEnabledAlarmsOnce()
                AlarmScheduler.rescheduleAll(appContext, enabledAlarms)

                // Re-arm running timer if it hasn't expired yet
                val timerState = TimerPrefs.load(appContext)
                if (timerState.isRunning && timerState.endWallTimeMs > 0L) {
                    val remainingMs = timerState.endWallTimeMs - System.currentTimeMillis()
                    if (remainingMs > 0L) {
                        AlarmScheduler.scheduleTimer(appContext, remainingMs)
                    } else {
                        TimerPrefs.clearRunningTimer(appContext)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
