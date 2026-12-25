package com.example

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.alarm.AlarmReceiver
import com.example.alarm.AlarmScheduler
import com.example.alarm.TimerPrefs
import com.example.data.local.AlarmEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AlarmSchedulerRobolectricTest {

    private lateinit var context: Application
    private lateinit var alarmManager: AlarmManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @Test
    fun `scheduleAlarm registers AlarmClock with AlarmManager and cancelAlarm removes it`() {
        val alarm = AlarmEntity(
            id = 42L,
            hour = 7,
            minute = 30,
            isPm = false,
            label = "Morning Run",
            daysOfWeek = "1,2,3,4,5",
            isEnabled = true
        )

        val scheduledAt = AlarmScheduler.scheduleAlarm(context, alarm)
        assertNotNull("Expected scheduled trigger timestamp", scheduledAt)

        val nextClock = shadowOf(alarmManager).nextScheduledAlarm
        assertNotNull("Expected AlarmManager to have scheduled alarm", nextClock)
        assertEquals(scheduledAt, nextClock!!.triggerAtTime)

        AlarmScheduler.cancelAlarm(context, alarm.id)
        assertNull("Expected AlarmManager alarm to be cleared after cancel", shadowOf(alarmManager).nextScheduledAlarm)
    }

    @Test
    fun `scheduleSnooze schedules alarm for snoozeMinutes in the future`() {
        val now = 1_778_493_600_000L
        val alarm = AlarmEntity(
            id = 7L,
            hour = 8,
            minute = 0,
            isPm = false,
            snoozeMinutes = 15,
            isEnabled = true
        )

        val triggerAt = AlarmScheduler.scheduleSnooze(context, alarm, now)
        assertEquals(now + 15 * 60_000L, triggerAt)

        val scheduled = shadowOf(alarmManager).nextScheduledAlarm
        assertNotNull(scheduled)
        assertEquals(triggerAt, scheduled!!.triggerAtTime)
    }

    @Test
    fun `scheduleTimer and cancelTimer manage AlarmManager wakeup alarm`() {
        AlarmScheduler.scheduleTimer(context, 120_000L)
        assertNotNull(shadowOf(alarmManager).nextScheduledAlarm)

        AlarmScheduler.cancelTimer(context)
        assertNull(shadowOf(alarmManager).nextScheduledAlarm)
    }

    @Test
    fun `AlarmReceiver handles ACTION_SNOOZE_ALARM by scheduling snooze`() {
        val receiver = AlarmReceiver()
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmScheduler.ACTION_SNOOZE_ALARM
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, 9L)
            putExtra(AlarmScheduler.EXTRA_ALARM_HOUR, 6)
            putExtra(AlarmScheduler.EXTRA_ALARM_MINUTE, 45)
            putExtra(AlarmScheduler.EXTRA_ALARM_IS_PM, false)
            putExtra(AlarmScheduler.EXTRA_ALARM_SNOOZE_MINUTES, 10)
            putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, "Coffee")
        }

        receiver.onReceive(context, intent)
        val scheduled = shadowOf(alarmManager).nextScheduledAlarm
        assertNotNull("Expected snooze alarm to be scheduled by receiver", scheduled)
    }

    @Test
    fun `TimerPrefs persists and clears running and paused timer state`() {
        val endMs = System.currentTimeMillis() + 300_000L
        TimerPrefs.saveRunningTimer(context, totalSeconds = 300, endWallTimeMs = endMs)
        val running = TimerPrefs.load(context)
        assertTrue(running.isRunning)
        assertEquals(300, running.totalSeconds)
        assertEquals(endMs, running.endWallTimeMs)

        TimerPrefs.savePausedTimer(context, totalSeconds = 300, remainingSeconds = 123)
        val paused = TimerPrefs.load(context)
        assertFalse(paused.isRunning)
        assertEquals(123, paused.remainingSeconds)
        assertEquals(0L, paused.endWallTimeMs)
    }
}
