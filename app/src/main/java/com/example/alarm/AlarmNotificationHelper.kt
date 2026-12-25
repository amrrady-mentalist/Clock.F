package com.example.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.data.local.AlarmEntity
import java.util.Locale

/**
 * Manages notification channels and high-priority full-screen alarm/timer notifications.
 */
object AlarmNotificationHelper {

    const val ALARM_CHANNEL_ID = "clock_alarm_ringing_channel"
    const val TIMER_CHANNEL_ID = "clock_timer_finished_channel"

    const val ALARM_NOTIFICATION_ID = 4101
    const val TIMER_NOTIFICATION_ID = 4102

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        // Silent channel because AlarmSoundController plays looping USAGE_ALARM audio directly
        val alarmChannel = NotificationChannel(
            ALARM_CHANNEL_ID,
            "Alarms",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Full-screen ringing alarm alerts"
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
        }

        val timerChannel = NotificationChannel(
            TIMER_CHANNEL_ID,
            "Timers",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Countdown timer completion alerts"
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
        }

        nm.createNotificationChannel(alarmChannel)
        nm.createNotificationChannel(timerChannel)
    }

    fun buildAlarmNotification(
        context: Context,
        alarm: AlarmEntity,
        isSnooze: Boolean = false
    ): Notification {
        ensureChannels(context)

        val fullScreenIntent = Intent(context, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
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
            putExtra(AlarmScheduler.EXTRA_IS_SNOOZE, isSnooze)
            putExtra(AlarmScheduler.EXTRA_IS_TIMER, false)
        }
        val fullScreenPi = PendingIntent.getActivity(
            context,
            101,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmScheduler.ACTION_DISMISS_ALARM
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
            putExtra(AlarmScheduler.EXTRA_ALARM_DAYS_CSV, alarm.daysOfWeek)
        }
        val dismissPi = PendingIntent.getBroadcast(
            context,
            102,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmScheduler.ACTION_SNOOZE_ALARM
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
        val snoozePi = PendingIntent.getBroadcast(
            context,
            103,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val formattedTime = String.format(
            Locale.US,
            "%d:%02d %s",
            if (alarm.hour == 0) 12 else alarm.hour,
            alarm.minute,
            if (alarm.isPm) "PM" else "AM"
        )
        val contentText = if (alarm.label.isBlank()) formattedTime else "$formattedTime • ${alarm.label}"

        return NotificationCompat.Builder(context, ALARM_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm_notification)
            .setContentTitle(if (isSnooze) "Snoozed Alarm" else "Alarm")
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .setContentIntent(fullScreenPi)
            .setFullScreenIntent(fullScreenPi, true)
            .addAction(0, "Snooze (${alarm.snoozeMinutes}m)", snoozePi)
            .addAction(0, "Dismiss", dismissPi)
            .build()
    }

    fun buildTimerNotification(context: Context): Notification {
        ensureChannels(context)

        val fullScreenIntent = Intent(context, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(AlarmScheduler.EXTRA_IS_TIMER, true)
            putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, "Time's Up!")
        }
        val fullScreenPi = PendingIntent.getActivity(
            context,
            201,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmScheduler.ACTION_DISMISS_TIMER
        }
        val dismissPi = PendingIntent.getBroadcast(
            context,
            202,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, TIMER_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm_notification)
            .setContentTitle("Timer Finished")
            .setContentText("Time's Up!")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .setContentIntent(fullScreenPi)
            .setFullScreenIntent(fullScreenPi, true)
            .addAction(0, "Dismiss", dismissPi)
            .build()
    }

    fun cancelNotification(context: Context, notificationId: Int) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(notificationId)
    }
}
