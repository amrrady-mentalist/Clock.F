package com.example.alarm

import android.content.Context

/**
 * Persists active countdown timer state so timers survive app backgrounding and process recreation.
 */
object TimerPrefs {
    private const val PREFS_NAME = "clock_timer_prefs"
    private const val KEY_TOTAL_SECONDS = "timer_total_seconds"
    private const val KEY_REMAINING_SECONDS = "timer_remaining_seconds"
    private const val KEY_IS_RUNNING = "timer_is_running"
    private const val KEY_END_WALL_TIME_MS = "timer_end_wall_time_ms"

    data class SavedTimerState(
        val totalSeconds: Int,
        val remainingSeconds: Int,
        val isRunning: Boolean,
        val endWallTimeMs: Long
    )

    fun saveRunningTimer(context: Context, totalSeconds: Int, endWallTimeMs: Long) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_TOTAL_SECONDS, totalSeconds)
            .putBoolean(KEY_IS_RUNNING, true)
            .putLong(KEY_END_WALL_TIME_MS, endWallTimeMs)
            .apply()
    }

    fun savePausedTimer(context: Context, totalSeconds: Int, remainingSeconds: Int) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_TOTAL_SECONDS, totalSeconds)
            .putInt(KEY_REMAINING_SECONDS, remainingSeconds)
            .putBoolean(KEY_IS_RUNNING, false)
            .putLong(KEY_END_WALL_TIME_MS, 0L)
            .apply()
    }

    fun clearRunningTimer(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_IS_RUNNING, false)
            .putLong(KEY_END_WALL_TIME_MS, 0L)
            .apply()
    }

    fun load(context: Context): SavedTimerState {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val total = prefs.getInt(KEY_TOTAL_SECONDS, 300).coerceAtLeast(1)
        val isRunning = prefs.getBoolean(KEY_IS_RUNNING, false)
        val endWallMs = prefs.getLong(KEY_END_WALL_TIME_MS, 0L)
        val savedRemaining = prefs.getInt(KEY_REMAINING_SECONDS, total).coerceIn(0, total)
        return SavedTimerState(
            totalSeconds = total,
            remainingSeconds = savedRemaining,
            isRunning = isRunning,
            endWallTimeMs = endWallMs
        )
    }
}
