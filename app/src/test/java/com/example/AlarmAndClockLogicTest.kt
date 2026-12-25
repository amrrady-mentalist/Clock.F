package com.example

import com.example.alarm.AlarmTimeCalculator
import com.example.alarm.WorldClockUtils
import com.example.data.local.AlarmEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AlarmAndClockLogicTest {

    @Test
    fun `to24Hour converts 12 AM, 12 PM, AM, PM, and 24h alarms accurately`() {
        assertEquals(0 to 0, AlarmTimeCalculator.to24Hour(AlarmEntity(hour = 12, minute = 0, isPm = false)))
        assertEquals(12 to 0, AlarmTimeCalculator.to24Hour(AlarmEntity(hour = 12, minute = 0, isPm = true)))
        assertEquals(7 to 30, AlarmTimeCalculator.to24Hour(AlarmEntity(hour = 7, minute = 30, isPm = false)))
        assertEquals(19 to 45, AlarmTimeCalculator.to24Hour(AlarmEntity(hour = 7, minute = 45, isPm = true)))
        assertEquals(0 to 15, AlarmTimeCalculator.to24Hour(AlarmEntity(hour = 0, minute = 15, isPm = false)))
        assertEquals(23 to 59, AlarmTimeCalculator.to24Hour(AlarmEntity(hour = 23, minute = 59, is24Hour = true)))
    }

    @Test
    fun `one-time alarm schedules today if future or tomorrow if already passed`() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.MAY, 11, 10, 0, 0) // Monday 10:00 AM
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val laterToday = AlarmEntity(id = 1, hour = 11, minute = 30, isPm = false, daysOfWeek = "", isEnabled = true)
        val triggerLater = AlarmTimeCalculator.computeNextTriggerTimeMillis(laterToday, now)
        val calLater = Calendar.getInstance().apply { timeInMillis = triggerLater }
        assertEquals(11, calLater.get(Calendar.DAY_OF_MONTH))
        assertEquals(11, calLater.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, calLater.get(Calendar.MINUTE))

        val earlierToday = AlarmEntity(id = 2, hour = 9, minute = 0, isPm = false, daysOfWeek = "", isEnabled = true)
        val triggerTomorrow = AlarmTimeCalculator.computeNextTriggerTimeMillis(earlierToday, now)
        val calTomorrow = Calendar.getInstance().apply { timeInMillis = triggerTomorrow }
        assertEquals(12, calTomorrow.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, calTomorrow.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, calTomorrow.get(Calendar.MINUTE))
    }

    @Test
    fun `exact same minute rolls over to next occurrence`() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.MAY, 11, 7, 0, 0) // Monday 7:00:00 AM
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val alarm = AlarmEntity(id = 1, hour = 7, minute = 0, isPm = false, daysOfWeek = "1,2,3,4,5", isEnabled = true)
        val trigger = AlarmTimeCalculator.computeNextTriggerTimeMillis(alarm, now)
        val cal = Calendar.getInstance().apply { timeInMillis = trigger }
        assertEquals(12, cal.get(Calendar.DAY_OF_MONTH)) // Tuesday
        assertEquals(7, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun `repeating weekend alarm skips weekdays`() {
        val mondayMorning = Calendar.getInstance().apply {
            set(2026, Calendar.MAY, 11, 8, 0, 0) // Monday
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val weekendAlarm = AlarmEntity(id = 1, hour = 9, minute = 0, isPm = false, daysOfWeek = "6,7", isEnabled = true)
        val trigger = AlarmTimeCalculator.computeNextTriggerTimeMillis(weekendAlarm, mondayMorning)
        val cal = Calendar.getInstance().apply { timeInMillis = trigger }
        assertEquals(Calendar.SATURDAY, cal.get(Calendar.DAY_OF_WEEK))
        assertEquals(16, cal.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `sortAlarmsChronologically sorts by 24h time including 12 AM and 12 PM`() {
        val a1 = AlarmEntity(id = 1, hour = 1, minute = 0, isPm = true)   // 13:00
        val a2 = AlarmEntity(id = 2, hour = 12, minute = 0, isPm = false) // 00:00
        val a3 = AlarmEntity(id = 3, hour = 12, minute = 30, isPm = true) // 12:30
        val a4 = AlarmEntity(id = 4, hour = 7, minute = 0, isPm = false)  // 07:00
        val a5 = AlarmEntity(id = 5, hour = 11, minute = 59, isPm = true) // 23:59

        val sorted = AlarmTimeCalculator.sortAlarmsChronologically(listOf(a1, a2, a3, a4, a5))
        assertEquals(listOf(2L, 4L, 3L, 1L, 5L), sorted.map { it.id })
    }

    @Test
    fun `findNextAlarm picks soonest enabled alarm and ignores disabled alarms`() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.MAY, 11, 10, 0, 0) // Monday 10:00 AM
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val disabledSoon = AlarmEntity(id = 1, hour = 10, minute = 5, isPm = false, isEnabled = false, daysOfWeek = "")
        val later = AlarmEntity(id = 2, hour = 3, minute = 0, isPm = true, isEnabled = true, daysOfWeek = "")
        val soon = AlarmEntity(id = 3, hour = 11, minute = 0, isPm = false, isEnabled = true, daysOfWeek = "")

        val next = AlarmTimeCalculator.findNextAlarm(listOf(disabledSoon, later, soon), now)
        assertNotNull(next)
        assertEquals(3L, next!!.first.id)
        assertTrue(next.second > now)

        assertNull(AlarmTimeCalculator.findNextAlarm(listOf(disabledSoon), now))
    }

    @Test
    fun `formatTimeUntil and formatRepeatSummary produce readable labels`() {
        val now = 1_000_000L
        assertEquals("In less than 1 min", AlarmTimeCalculator.formatTimeUntil(now + 10_000L, now))
        assertEquals("In 45 min", AlarmTimeCalculator.formatTimeUntil(now + 45 * 60_000L, now))
        assertEquals("In 2 hr 15 min", AlarmTimeCalculator.formatTimeUntil(now + (2 * 60 + 15) * 60_000L, now))

        assertEquals("Once", AlarmTimeCalculator.formatRepeatSummary(""))
        assertEquals("Weekdays", AlarmTimeCalculator.formatRepeatSummary("1,2,3,4,5"))
        assertEquals("Weekends", AlarmTimeCalculator.formatRepeatSummary("6,7"))
        assertEquals("Every day", AlarmTimeCalculator.formatRepeatSummary("1,2,3,4,5,6,7"))
        assertEquals("Mon, Wed, Fri", AlarmTimeCalculator.formatRepeatSummary("5,1,3"))
    }

    @Test
    fun `WorldClockUtils formats whole, half-hour, and 45-minute timezone offsets accurately`() {
        val utc = TimeZone.getTimeZone("UTC")
        val kolkata = TimeZone.getTimeZone("Asia/Kolkata") // UTC+5:30
        val kathmandu = TimeZone.getTimeZone("Asia/Kathmandu") // UTC+5:45
        val dubai = TimeZone.getTimeZone("Asia/Dubai") // UTC+4:00
        val fixedNow = 1_778_493_600_000L // May 11 2026 10:00 UTC

        assertEquals("Same time", WorldClockUtils.formatOffsetDifference(utc, utc, fixedNow))
        assertEquals("+5h 30m", WorldClockUtils.formatOffsetDifference(kolkata, utc, fixedNow))
        assertEquals("+5h 45m", WorldClockUtils.formatOffsetDifference(kathmandu, utc, fixedNow))
        assertEquals("+4 hrs", WorldClockUtils.formatOffsetDifference(dubai, utc, fixedNow))
        assertEquals("-5h 30m", WorldClockUtils.formatOffsetDifference(utc, kolkata, fixedNow))
    }

    @Test
    fun `WorldClockUtils detects Today, Tomorrow, and Yesterday across midnight`() {
        val utc = TimeZone.getTimeZone("UTC")
        val tokyo = TimeZone.getTimeZone("Asia/Tokyo") // UTC+9
        val honolulu = TimeZone.getTimeZone("Pacific/Honolulu") // UTC-10

        val lateNightUtc = Calendar.getInstance(utc).apply {
            set(2026, Calendar.MAY, 11, 20, 0, 0) // 20:00 UTC -> 05:00 next day in Tokyo
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val earlyMorningUtc = Calendar.getInstance(utc).apply {
            set(2026, Calendar.MAY, 11, 2, 0, 0) // 02:00 UTC -> 16:00 previous day in Honolulu
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        assertEquals("Today", WorldClockUtils.formatRelativeDay(utc, utc, lateNightUtc))
        assertEquals("Tomorrow", WorldClockUtils.formatRelativeDay(tokyo, utc, lateNightUtc))
        assertEquals("Yesterday", WorldClockUtils.formatRelativeDay(honolulu, utc, earlyMorningUtc))
    }
}
