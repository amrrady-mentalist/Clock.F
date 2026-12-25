package com.example.alarm

import com.example.data.local.AlarmEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Pure time calculation and formatting helpers for real alarm scheduling and display.
 * Days of week convention matches AlarmEntity: 1 = Monday, ..., 7 = Sunday.
 */
object AlarmTimeCalculator {

    /**
     * Converts an AlarmEntity's hour/minute/isPm/is24Hour into a 24-hour pair (0..23, 0..59).
     */
    fun to24Hour(alarm: AlarmEntity): Pair<Int, Int> {
        val minute = alarm.minute.coerceIn(0, 59)
        val hour24 = if (alarm.is24Hour && alarm.hour in 0..23) {
            alarm.hour
        } else {
            val h12 = when {
                alarm.hour == 0 -> 12
                alarm.hour > 12 -> return (alarm.hour.coerceIn(0, 23)) to minute
                else -> alarm.hour.coerceIn(1, 12)
            }
            when {
                alarm.isPm && h12 == 12 -> 12
                alarm.isPm -> h12 + 12
                !alarm.isPm && h12 == 12 -> 0
                else -> h12
            }
        }
        return hour24 to minute
    }

    /**
     * Converts AlarmEntity's CSV days string (1=Mon..7=Sun) into a sorted Set of ints.
     */
    fun parseDaysOfWeek(daysCsv: String): Set<Int> {
        if (daysCsv.isBlank()) return emptySet()
        return daysCsv.split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..7 }
            .toSortedSet()
    }

    /**
     * Converts Calendar.DAY_OF_WEEK (Sun=1, Mon=2..Sat=7) to app convention (Mon=1..Sun=7).
     */
    fun calendarDayToAppDay(calendarDayOfWeek: Int): Int {
        return when (calendarDayOfWeek) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            Calendar.SUNDAY -> 7
            else -> 1
        }
    }

    /**
     * Computes the next exact epoch millis when this alarm should trigger after [nowMs].
     * Works for both one-time alarms (empty daysOfWeek) and repeating alarms.
     */
    fun computeNextTriggerTimeMillis(
        alarm: AlarmEntity,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val (hour24, minute) = to24Hour(alarm)
        val activeDays = parseDaysOfWeek(alarm.daysOfWeek)

        val candidate = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, hour24)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        if (activeDays.isEmpty()) {
            // One-time alarm: today if strictly in the future, otherwise tomorrow.
            if (candidate.timeInMillis <= nowMs) {
                candidate.add(Calendar.DAY_OF_YEAR, 1)
            }
            return candidate.timeInMillis
        }

        // Repeating alarm: find the earliest matching day strictly after nowMs (up to 7 days ahead).
        for (dayOffset in 0..7) {
            val cal = Calendar.getInstance().apply {
                timeInMillis = candidate.timeInMillis
                add(Calendar.DAY_OF_YEAR, dayOffset)
                // Re-apply wall clock time after date shift to handle DST transitions accurately.
                set(Calendar.HOUR_OF_DAY, hour24)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val appDay = calendarDayToAppDay(cal.get(Calendar.DAY_OF_WEEK))
            if (activeDays.contains(appDay) && cal.timeInMillis > nowMs) {
                return cal.timeInMillis
            }
        }

        // Unreachable fallback: tomorrow
        candidate.add(Calendar.DAY_OF_YEAR, 1)
        return candidate.timeInMillis
    }

    /**
     * Returns the enabled alarm that will fire soonest, paired with its trigger timestamp.
     */
    fun findNextAlarm(
        alarms: List<AlarmEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<AlarmEntity, Long>? {
        return alarms
            .filter { it.isEnabled }
            .map { it to computeNextTriggerTimeMillis(it, nowMs) }
            .minByOrNull { it.second }
    }

    /**
     * Sorts alarms chronologically in 24-hour time (00:00 .. 23:59).
     */
    fun sortAlarmsChronologically(alarms: List<AlarmEntity>): List<AlarmEntity> {
        return alarms.sortedWith(
            compareBy<AlarmEntity> { to24Hour(it).first }
                .thenBy { to24Hour(it).second }
                .thenBy { it.id }
        )
    }

    /**
     * Formats a concise countdown string such as "In 6 hr 23 min", "In 45 min", or "In less than 1 min".
     */
    fun formatTimeUntil(triggerTimeMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diffMs = (triggerTimeMs - nowMs).coerceAtLeast(0L)
        if (diffMs < 60_000L) {
            return "In less than 1 min"
        }
        val totalMinutes = (diffMs + 59_999L) / 60_000L
        val days = totalMinutes / (24 * 60)
        val hours = (totalMinutes % (24 * 60)) / 60
        val minutes = totalMinutes % 60

        val parts = mutableListOf<String>()
        if (days > 0) parts.add("$days ${if (days == 1L) "day" else "days"}")
        if (hours > 0) parts.add("$hours hr")
        if (minutes > 0) parts.add("$minutes min")
        return "In " + parts.joinToString(" ")
    }

    /**
     * Formats a friendly label for the day of the next trigger ("Today", "Tomorrow", or weekday name).
     */
    fun formatTriggerDayLabel(triggerTimeMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val targetCal = Calendar.getInstance().apply { timeInMillis = triggerTimeMs }
        val sameYear = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR)
        val dayDiff = if (sameYear) {
            targetCal.get(Calendar.DAY_OF_YEAR) - nowCal.get(Calendar.DAY_OF_YEAR)
        } else {
            val startOfToday = Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val startOfTarget = Calendar.getInstance().apply {
                timeInMillis = triggerTimeMs
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            ((startOfTarget - startOfToday) / 86_400_000L).toInt()
        }

        return when (dayDiff) {
            0 -> "Today"
            1 -> "Tomorrow"
            else -> SimpleDateFormat("EEE", Locale.getDefault()).format(Date(triggerTimeMs))
        }
    }

    /**
     * Formats recurrence days for display.
     */
    fun formatRepeatSummary(daysCsv: String): String {
        val days = parseDaysOfWeek(daysCsv)
        return when {
            days.isEmpty() -> "Once"
            days.size == 7 -> "Every day"
            days == setOf(1, 2, 3, 4, 5) -> "Weekdays"
            days == setOf(6, 7) -> "Weekends"
            else -> {
                val labels = mapOf(
                    1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu",
                    5 to "Fri", 6 to "Sat", 7 to "Sun"
                )
                days.mapNotNull { labels[it] }.joinToString(", ")
            }
        }
    }
}
