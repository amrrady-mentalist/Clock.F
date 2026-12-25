package com.example.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import com.example.MainActivity
import com.example.data.local.AlarmEntity

/**
 * Schedules and cancels real system alarms and background timers via Android AlarmManager.
 */
object AlarmScheduler {

    const val ACTION_ALARM_TRIGGER = "com.example.alarm.ACTION_ALARM_TRIGGER"
    const val ACTION_TIMER_TRIGGER = "com.example.alarm.ACTION_TIMER_TRIGGER"
    const val ACTION_DISMISS_ALARM = "com.example.alarm.ACTION_DISMISS_ALARM"
    const val ACTION_SNOOZE_ALARM = "com.example.alarm.ACTION_SNOOZE_ALARM"
    const val ACTION_DISMISS_TIMER = "com.example.alarm.ACTION_DISMISS_TIMER"

    const val EXTRA_ALARM_ID = "extra_alarm_id"
    const val EXTRA_ALARM_LABEL = "extra_alarm_label"
    const val EXTRA_ALARM_HOUR = "extra_alarm_hour"
    const val EXTRA_ALARM_MINUTE = "extra_alarm_minute"
    const val EXTRA_ALARM_IS_PM = "extra_alarm_is_pm"
    const val EXTRA_ALARM_IS_24H = "extra_alarm_is_24h"
    const val EXTRA_ALARM_RINGTONE = "extra_alarm_ringtone"
    const val EXTRA_ALARM_VIBRATE = "extra_alarm_vibrate"
    const val EXTRA_ALARM_SNOOZE_MINUTES = "extra_alarm_snooze_minutes"
    const val EXTRA_ALARM_DAYS_CSV = "extra_alarm_days_csv"
    const val EXTRA_IS_SNOOZE = "extra_is_snooze"
    const val EXTRA_IS_TIMER = "extra_is_timer"

    private const val TIMER_REQUEST_CODE = 900_001
    private const val SNOOZE_REQUEST_CODE_OFFSET = 500_000

    /**
     * Checks whether exact alarms can be scheduled on this device.
     */
    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return alarmManager.canScheduleExactAlarms()
    }

    /**
     * Schedules an alarm's next occurrence with AlarmManager.setAlarmClock (or safe fallback).
     * Returns the scheduled epoch millis, or null if the alarm is disabled.
     */
    fun scheduleAlarm(
        context: Context,
        alarm: AlarmEntity,
        nowMs: Long = System.currentTimeMillis()
    ): Long? {
        if (!alarm.isEnabled || alarm.id <= 0L) {
            cancelAlarm(context, alarm.id)
            return null
        }

        val triggerAtMs = AlarmTimeCalculator.computeNextTriggerTimeMillis(alarm, nowMs)
        val pendingIntent = buildAlarmPendingIntent(
            context = context,
            alarm = alarm,
            requestCode = alarmRequestCode(alarm.id),
            isSnooze = false
        )
        scheduleExactClock(context, triggerAtMs, pendingIntent)
        return triggerAtMs
    }

    /**
     * Schedules a snoozed alarm to fire after [alarm.snoozeMinutes] minutes.
     */
    fun scheduleSnooze(
        context: Context,
        alarm: AlarmEntity,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val snoozeMins = alarm.snoozeMinutes.coerceAtLeast(1)
        val triggerAtMs = nowMs + (snoozeMins * 60_000L)
        val pendingIntent = buildAlarmPendingIntent(
            context = context,
            alarm = alarm,
            requestCode = snoozeRequestCode(alarm.id),
            isSnooze = true
        )
        scheduleExactClock(context, triggerAtMs, pendingIntent)
        return triggerAtMs
    }

    /**
     * Cancels both normal and any pending snooze PendingIntents for the given alarm ID.
     */
    fun cancelAlarm(context: Context, alarmId: Long) {
        if (alarmId <= 0L) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return

        listOf(alarmRequestCode(alarmId), snoozeRequestCode(alarmId)).forEach { reqCode ->
            val intent = Intent(context, AlarmReceiver::class.java).apply {
                action = ACTION_ALARM_TRIGGER
            }
            val pi = PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                alarmManager.cancel(pi)
                pi.cancel()
            }
        }
    }

    /**
     * Reschedules all enabled alarms (e.g. after boot, timezone change, or app update).
     */
    fun rescheduleAll(context: Context, alarms: List<AlarmEntity>) {
        alarms.forEach { alarm ->
            if (alarm.isEnabled) {
                scheduleAlarm(context, alarm)
            } else {
                cancelAlarm(context, alarm.id)
            }
        }
    }

    /**
     * Schedules a background countdown timer end notification/alarm.
     * [remainingMs] is milliseconds from now until completion.
     */
    fun scheduleTimer(context: Context, remainingMs: Long) {
        if (remainingMs <= 0L) {
            cancelTimer(context)
            return
        }
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_TIMER_TRIGGER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            TIMER_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAtElapsed = SystemClock.elapsedRealtime() + remainingMs
        try {
            if (canScheduleExactAlarms(context)) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAtElapsed,
                    pi
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAtElapsed,
                    pi
                )
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAtElapsed,
                pi
            )
        }
    }

    fun cancelTimer(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_TIMER_TRIGGER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            TIMER_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    private fun scheduleExactClock(
        context: Context,
        triggerAtMs: Long,
        operation: PendingIntent
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val showAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val showPi = PendingIntent.getActivity(
            context,
            0,
            showAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (canScheduleExactAlarms(context)) {
                val info = AlarmManager.AlarmClockInfo(triggerAtMs, showPi)
                alarmManager.setAlarmClock(info, operation)
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMs,
                    operation
                )
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMs,
                operation
            )
        }
    }

    private fun buildAlarmPendingIntent(
        context: Context,
        alarm: AlarmEntity,
        requestCode: Int,
        isSnooze: Boolean
    ): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_ALARM_TRIGGER
            putExtra(EXTRA_ALARM_ID, alarm.id)
            putExtra(EXTRA_ALARM_LABEL, alarm.label)
            putExtra(EXTRA_ALARM_HOUR, alarm.hour)
            putExtra(EXTRA_ALARM_MINUTE, alarm.minute)
            putExtra(EXTRA_ALARM_IS_PM, alarm.isPm)
            putExtra(EXTRA_ALARM_IS_24H, alarm.is24Hour)
            putExtra(EXTRA_ALARM_RINGTONE, alarm.ringtone)
            putExtra(EXTRA_ALARM_VIBRATE, alarm.vibrate)
            putExtra(EXTRA_ALARM_SNOOZE_MINUTES, alarm.snoozeMinutes)
            putExtra(EXTRA_ALARM_DAYS_CSV, alarm.daysOfWeek)
            putExtra(EXTRA_IS_SNOOZE, isSnooze)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun alarmRequestCode(alarmId: Long): Int = (alarmId and 0x0007_FFFFL).toInt().coerceAtLeast(1)

    fun snoozeRequestCode(alarmId: Long): Int = SNOOZE_REQUEST_CODE_OFFSET + alarmRequestCode(alarmId)
}
