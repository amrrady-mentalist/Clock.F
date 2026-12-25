package com.example.alarm

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

/**
 * Accurate timezone offset and relative day helpers for the World Clock.
 */
object WorldClockUtils {

    /**
     * Formats the exact offset difference between [targetTz] and [localTz] at [nowMs],
     * accurately handling 30-minute and 45-minute zones (e.g., "+5h 30m", "-3h 30m", "Same time").
     */
    fun formatOffsetDifference(
        targetTz: TimeZone,
        localTz: TimeZone,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val diffMs = targetTz.getOffset(nowMs) - localTz.getOffset(nowMs)
        val totalMinutes = diffMs / 60_000
        if (totalMinutes == 0) return "Same time"

        val sign = if (totalMinutes > 0) "+" else "-"
        val absMinutes = abs(totalMinutes)
        val hours = absMinutes / 60
        val minutes = absMinutes % 60

        return when {
            minutes == 0 -> "$sign$hours ${if (hours == 1) "hr" else "hrs"}"
            hours == 0 -> "$sign${minutes}m"
            else -> "$sign${hours}h ${minutes}m"
        }
    }

    /**
     * Returns "Today", "Tomorrow", or "Yesterday" for [targetTz] relative to [localTz] at [nowMs].
     */
    fun formatRelativeDay(
        targetTz: TimeZone,
        localTz: TimeZone,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val targetCal = Calendar.getInstance(targetTz).apply { timeInMillis = nowMs }
        val localCal = Calendar.getInstance(localTz).apply { timeInMillis = nowMs }

        val targetDayKey = targetCal.get(Calendar.YEAR) * 1000 + targetCal.get(Calendar.DAY_OF_YEAR)
        val localDayKey = localCal.get(Calendar.YEAR) * 1000 + localCal.get(Calendar.DAY_OF_YEAR)

        return when {
            targetDayKey == localDayKey -> "Today"
            targetCal.get(Calendar.YEAR) > localCal.get(Calendar.YEAR) ||
                (targetCal.get(Calendar.YEAR) == localCal.get(Calendar.YEAR) &&
                    targetCal.get(Calendar.DAY_OF_YEAR) > localCal.get(Calendar.DAY_OF_YEAR)) -> "Tomorrow"
            else -> "Yesterday"
        }
    }
}
