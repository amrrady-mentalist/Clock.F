package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.alarm.AlarmForegroundService
import com.example.alarm.AlarmNotificationHelper
import com.example.alarm.AlarmScheduler
import com.example.alarm.AlarmSoundController
import com.example.alarm.AlarmTimeCalculator
import com.example.alarm.TimerPrefs
import com.example.data.local.AlarmEntity
import com.example.data.local.AppDatabase
import com.example.data.local.SecretConfigEntity
import com.example.data.local.WorldCityEntity
import com.example.data.repository.ClockRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class LapItem(
    val lapNumber: Int,
    val lapTimeMs: Long,
    val totalTimeMs: Long
)

class ClockViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: ClockRepository

    // Database Flows
    val alarms: StateFlow<List<AlarmEntity>>
    val worldCities: StateFlow<List<WorldCityEntity>>
    private val _secretConfig = MutableStateFlow<SecretConfigEntity?>(SecretConfigEntity())
    val secretConfig: StateFlow<SecretConfigEntity?> = _secretConfig.asStateFlow()

    // Current Time Flow (updates every 50ms for smooth analog sweep)
    private val _currentTime = MutableStateFlow(System.currentTimeMillis())
    val currentTime = _currentTime.asStateFlow()

    // Active Navigation Tab: 0 = Clock, 1 = Alarm, 2 = Stopwatch, 3 = Timer
    private val _selectedTab = MutableStateFlow(0)
    val selectedTab = _selectedTab.asStateFlow()

    // Hidden Secret Settings Dialog State
    private val _showSecretSettings = MutableStateFlow(false)
    val showSecretSettings = _showSecretSettings.asStateFlow()

    private val _showPinPrompt = MutableStateFlow(false)
    val showPinPrompt = _showPinPrompt.asStateFlow()

    // Alarm creation / edit dialog state
    private val _editingAlarm = MutableStateFlow<AlarmEntity?>(null)
    val editingAlarm = _editingAlarm.asStateFlow()

    private val _showAlarmDialog = MutableStateFlow(false)
    val showAlarmDialog = _showAlarmDialog.asStateFlow()

    // Simulated Alarm Ringing popup state
    private val _ringingAlarm = MutableStateFlow<AlarmEntity?>(null)
    val ringingAlarm = _ringingAlarm.asStateFlow()

    // World Clock Add Dialog
    private val _showAddCityDialog = MutableStateFlow(false)
    val showAddCityDialog = _showAddCityDialog.asStateFlow()

    // Stopwatch State
    private val _stopwatchTimeMs = MutableStateFlow(0L)
    val stopwatchTimeMs = _stopwatchTimeMs.asStateFlow()

    private val _isStopwatchRunning = MutableStateFlow(false)
    val isStopwatchRunning = _isStopwatchRunning.asStateFlow()

    private val _laps = MutableStateFlow<List<LapItem>>(emptyList())
    val laps = _laps.asStateFlow()

    private var stopwatchJob: Job? = null
    private var stopwatchStartTime = 0L
    private var stopwatchAccumulated = 0L
    private var stopwatchStopCount = 0
    private val _currentStopwatchStopCount = MutableStateFlow(0)
    val currentStopwatchStopCount = _currentStopwatchStopCount.asStateFlow()

    // Timer State
    private val _timerTotalSeconds = MutableStateFlow(300) // Default 5 mins
    val timerTotalSeconds = _timerTotalSeconds.asStateFlow()

    private val _timerRemainingSeconds = MutableStateFlow(300)
    val timerRemainingSeconds = _timerRemainingSeconds.asStateFlow()

    private val _isTimerRunning = MutableStateFlow(false)
    val isTimerRunning = _isTimerRunning.asStateFlow()

    private val _isTimerFinished = MutableStateFlow(false)
    val isTimerFinished = _isTimerFinished.asStateFlow()

    private val _timerEndWallTimeMs = MutableStateFlow(0L)
    val timerEndWallTimeMs = _timerEndWallTimeMs.asStateFlow()

    private var timerJob: Job? = null
    private var timerEndElapsedMs = 0L

    // Discreet feedback message toast/banner
    private val _discreetNotice = MutableStateFlow<String?>(null)
    val discreetNotice = _discreetNotice.asStateFlow()

    // Alarm force dynamic arm state (for PROXIMITY_WAVE and VOLUME_BUTTON triggers)
    private val _isAlarmForceArmed = MutableStateFlow(false)
    val isAlarmForceArmed = _isAlarmForceArmed.asStateFlow()

    // Stopwatch force dynamic arm state (for PROXIMITY_WAVE, VOLUME_BUTTON, WAVE_OR_VOLUME triggers)
    private val _isStopwatchForceArmed = MutableStateFlow(false)
    val isStopwatchForceArmed = _isStopwatchForceArmed.asStateFlow()

    // Timer force dynamic arm state (for PROXIMITY_WAVE, VOLUME_BUTTON, WAVE_OR_VOLUME triggers)
    private val _isTimerForceArmed = MutableStateFlow(false)
    val isTimerForceArmed = _isTimerForceArmed.asStateFlow()

    init {
        val database = AppDatabase.getDatabase(application, viewModelScope)
        repository = ClockRepository(database.clockDao())

        AlarmNotificationHelper.ensureChannels(application)

        alarms = repository.allAlarms
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        worldCities = repository.allWorldCities
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        // Ensure all enabled alarms are actually registered with AlarmManager on startup
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val enabled = repository.getEnabledAlarmsOnce()
                AlarmScheduler.rescheduleAll(application, enabled)
            } catch (_: Exception) {}
        }

        // Restore any active or paused countdown timer
        restoreTimerState()

        // Mirror active foreground-service alarm/timer ring events into UI state
        viewModelScope.launch {
            AlarmForegroundService.activeRing.collect { event ->
                if (event != null) {
                    if (event.isTimer) {
                        _isTimerRunning.value = false
                        _isTimerFinished.value = true
                        _timerRemainingSeconds.value = 0
                        _timerEndWallTimeMs.value = 0L
                    } else if (event.alarm != null) {
                        _ringingAlarm.value = event.alarm
                    }
                }
            }
        }

        viewModelScope.launch {
            repository.secretConfig.collect { config ->
                if (config != null) {
                    _secretConfig.value = config
                }
            }
        }

        // Start clock ticker
        viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                _currentTime.value = System.currentTimeMillis()
                delay(50)
            }
        }
    }

    fun selectTab(tab: Int) {
        _selectedTab.value = tab
    }

    // ==========================================
    // ALARMS OPERATIONS
    // ==========================================
    fun openAddAlarm() {
        val cal = Calendar.getInstance()
        val currentHour = cal.get(Calendar.HOUR)
        val currentIsPm = cal.get(Calendar.AM_PM) == Calendar.PM
        val h = if (currentHour == 0) 12 else currentHour
        val m = (cal.get(Calendar.MINUTE) + 5) % 60

        _editingAlarm.value = AlarmEntity(
            hour = h,
            minute = m,
            isPm = currentIsPm,
            label = "Alarm",
            daysOfWeek = "1,2,3,4,5",
            isEnabled = true
        )
        _showAlarmDialog.value = true
    }

    fun openEditAlarm(alarm: AlarmEntity) {
        _editingAlarm.value = alarm
        _showAlarmDialog.value = true
    }

    fun dismissAlarmDialog() {
        _showAlarmDialog.value = false
        _editingAlarm.value = null
    }

    fun saveAlarm(alarm: AlarmEntity) {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val savedAlarm = if (alarm.id == 0L) {
                val newId = repository.insertAlarm(alarm)
                alarm.copy(id = newId)
            } else {
                repository.updateAlarm(alarm)
                alarm
            }
            if (savedAlarm.isEnabled) {
                AlarmScheduler.scheduleAlarm(app, savedAlarm)
            } else {
                AlarmScheduler.cancelAlarm(app, savedAlarm.id)
            }
        }
        _showAlarmDialog.value = false
        _editingAlarm.value = null
    }

    fun deleteAlarm(alarm: AlarmEntity) {
        val app = getApplication<Application>()
        AlarmScheduler.cancelAlarm(app, alarm.id)
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteAlarm(alarm)
        }
    }

    fun toggleAlarm(alarm: AlarmEntity) {
        val app = getApplication<Application>()
        val newEnabled = !alarm.isEnabled
        viewModelScope.launch(Dispatchers.IO) {
            repository.toggleAlarm(alarm.id, newEnabled)
            if (newEnabled) {
                AlarmScheduler.scheduleAlarm(app, alarm.copy(isEnabled = true))
            } else {
                AlarmScheduler.cancelAlarm(app, alarm.id)
            }
        }
    }

    fun testRingAlarm(alarm: AlarmEntity) {
        _ringingAlarm.value = alarm
        AlarmSoundController.start(
            context = getApplication<Application>(),
            ringtoneName = alarm.ringtone,
            vibrate = alarm.vibrate,
            isTimer = false
        )
    }

    fun snoozeRingingAlarm(alarm: AlarmEntity) {
        val app = getApplication<Application>()
        _ringingAlarm.value = null
        AlarmSoundController.stop()
        if (AlarmForegroundService.activeRing.value != null) {
            AlarmForegroundService.snoozeAlarm(app, alarm)
        } else if (alarm.id > 0L) {
            AlarmScheduler.scheduleSnooze(app, alarm)
        }
    }

    fun dismissRingingAlarm() {
        val app = getApplication<Application>()
        val currentAlarm = _ringingAlarm.value
        val activeServiceRing = AlarmForegroundService.activeRing.value
        _ringingAlarm.value = null
        AlarmSoundController.stop()
        if (activeServiceRing != null && !activeServiceRing.isTimer) {
            AlarmForegroundService.dismissAlarm(
                app,
                currentAlarm?.id ?: activeServiceRing.alarm?.id ?: -1L,
                currentAlarm?.daysOfWeek ?: activeServiceRing.alarm?.daysOfWeek ?: ""
            )
        }
    }

    // ==========================================
    // WORLD CLOCK OPERATIONS
    // ==========================================
    fun openAddCity() {
        _showAddCityDialog.value = true
    }

    fun dismissAddCityDialog() {
        _showAddCityDialog.value = false
    }

    fun addWorldCity(cityName: String, country: String, timeZoneId: String) {
        val alreadyExists = worldCities.value.any {
            it.timeZoneId.equals(timeZoneId, ignoreCase = true) &&
                it.cityName.equals(cityName, ignoreCase = true)
        }
        if (!alreadyExists) {
            viewModelScope.launch(Dispatchers.IO) {
                repository.insertWorldCity(
                    WorldCityEntity(
                        cityName = cityName,
                        country = country,
                        timeZoneId = timeZoneId
                    )
                )
            }
        }
        _showAddCityDialog.value = false
    }

    fun deleteWorldCity(city: WorldCityEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteWorldCity(city)
        }
    }

    // ==========================================
    // STOPWATCH OPERATIONS
    // ==========================================
    fun startStopwatch() {
        if (_isStopwatchRunning.value) return
        _isStopwatchRunning.value = true
        stopwatchStartTime = SystemClock.elapsedRealtime() - stopwatchAccumulated

        stopwatchJob = viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                _stopwatchTimeMs.value = SystemClock.elapsedRealtime() - stopwatchStartTime
                delay(10)
            }
        }
    }

    fun pauseStopwatch() {
        if (!_isStopwatchRunning.value) return
        stopwatchJob?.cancel()
        _isStopwatchRunning.value = false
        stopwatchStopCount++
        _currentStopwatchStopCount.value = stopwatchStopCount
        val currentMs = _stopwatchTimeMs.value
        val config = secretConfig.value ?: SecretConfigEntity()

        val triggerType = config.stopwatchForceTriggerType
        val isHardwareTrigger = triggerType in listOf("PROXIMITY_WAVE", "VOLUME_BUTTON", "WAVE_OR_VOLUME")

        val shouldForce = if (isHardwareTrigger) {
            // Standalone hardware/gesture trigger: forces immediately on the next stop when armed, independent of stop count
            _isStopwatchForceArmed.value
        } else {
            // ALWAYS mode: forces if enabled and matches stop count target (0 = Every Stop)
            val isEnabled = config.isStopwatchForceEnabled
            val targetTriggerStop = config.stopwatchForceTriggerStopCount
            isEnabled && (targetTriggerStop == 0 || stopwatchStopCount == targetTriggerStop)
        }

        if (shouldForce) {
            val forcedCentis = config.forcedStopwatchCentiseconds.coerceIn(0, 99)
            val fullSeconds = currentMs / 1000
            // Seamlessly lock the 1/100s to the forced target
            val forcedMs = (fullSeconds * 1000) + (forcedCentis * 10)
            _stopwatchTimeMs.value = forcedMs
            stopwatchAccumulated = forcedMs
            performHaptic(pattern = longArrayOf(0, 40))

            // Disarm after forcing the stop so subsequent stops are natural until re-armed
            if (isHardwareTrigger) {
                _isStopwatchForceArmed.value = false
            }
        } else {
            stopwatchAccumulated = currentMs
        }
    }

    fun toggleStopwatchForceSecretly() {
        val current = secretConfig.value ?: SecretConfigEntity()
        val newState = !current.isStopwatchForceEnabled
        val updated = current.copy(isStopwatchForceEnabled = newState)
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveSecretConfig(updated)
        }
        if (newState) {
            performHaptic(pattern = longArrayOf(0, 50, 60, 50))
        } else {
            performHaptic(pattern = longArrayOf(0, 80))
        }
    }

    fun resetStopwatch() {
        stopwatchJob?.cancel()
        _isStopwatchRunning.value = false
        stopwatchAccumulated = 0L
        _stopwatchTimeMs.value = 0L
        _laps.value = emptyList()
        stopwatchStopCount = 0
        _currentStopwatchStopCount.value = 0
    }

    fun recordLap() {
        val totalMs = _stopwatchTimeMs.value
        val currentLaps = _laps.value
        val prevTotal = currentLaps.firstOrNull()?.totalTimeMs ?: 0L
        val lapTime = totalMs - prevTotal

        val newLap = LapItem(
            lapNumber = currentLaps.size + 1,
            lapTimeMs = lapTime,
            totalTimeMs = totalMs
        )
        _laps.value = listOf(newLap) + currentLaps
        performHaptic(pattern = longArrayOf(0, 40))
    }

    // ==========================================
    // TIMER OPERATIONS
    // ==========================================
    private fun restoreTimerState() {
        val app = getApplication<Application>()
        val saved = TimerPrefs.load(app)
        _timerTotalSeconds.value = saved.totalSeconds

        if (saved.isRunning && saved.endWallTimeMs > 0L) {
            val remainingMs = saved.endWallTimeMs - System.currentTimeMillis()
            if (remainingMs > 0L) {
                val remainingSecs = ((remainingMs + 999L) / 1000L).toInt()
                _timerRemainingSeconds.value = remainingSecs
                _timerEndWallTimeMs.value = saved.endWallTimeMs
                timerEndElapsedMs = SystemClock.elapsedRealtime() + remainingMs
                _isTimerRunning.value = true
                _isTimerFinished.value = false
                AlarmScheduler.scheduleTimer(app, remainingMs)
                launchTimerTicker()
            } else {
                // Timer expired while app was closed
                TimerPrefs.clearRunningTimer(app)
                _timerRemainingSeconds.value = 0
                _timerEndWallTimeMs.value = 0L
                _isTimerRunning.value = false
                _isTimerFinished.value = true
            }
        } else {
            _timerRemainingSeconds.value = saved.remainingSeconds
            _timerEndWallTimeMs.value = 0L
            _isTimerRunning.value = false
            _isTimerFinished.value = false
        }
    }

    private fun launchTimerTicker() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                val remainingMs = timerEndElapsedMs - SystemClock.elapsedRealtime()
                if (remainingMs <= 0L) {
                    val app = getApplication<Application>()
                    _timerRemainingSeconds.value = 0
                    _timerEndWallTimeMs.value = 0L
                    _isTimerRunning.value = false
                    _isTimerFinished.value = true
                    TimerPrefs.clearRunningTimer(app)
                    AlarmScheduler.cancelTimer(app)
                    AlarmSoundController.start(
                        context = app,
                        ringtoneName = "Default Alarm",
                        vibrate = true,
                        isTimer = true
                    )
                    break
                }
                val secs = ((remainingMs + 999L) / 1000L).toInt()
                _timerRemainingSeconds.value = secs
                delay(200)
            }
        }
    }

    fun setTimerDuration(hours: Int, minutes: Int, seconds: Int) {
        val total = (hours * 3600) + (minutes * 60) + seconds
        if (total > 0) {
            val app = getApplication<Application>()
            timerJob?.cancel()
            AlarmScheduler.cancelTimer(app)
            _isTimerRunning.value = false
            _timerTotalSeconds.value = total
            _timerRemainingSeconds.value = total
            _timerEndWallTimeMs.value = 0L
            _isTimerFinished.value = false
            TimerPrefs.savePausedTimer(app, total, total)
        }
    }

    fun startTimer() {
        if (_timerRemainingSeconds.value <= 0) return
        val app = getApplication<Application>()
        val remainingMs = _timerRemainingSeconds.value * 1000L
        val endWallMs = System.currentTimeMillis() + remainingMs
        timerEndElapsedMs = SystemClock.elapsedRealtime() + remainingMs

        _timerEndWallTimeMs.value = endWallMs
        _isTimerRunning.value = true
        _isTimerFinished.value = false

        TimerPrefs.saveRunningTimer(app, _timerTotalSeconds.value, endWallMs)
        AlarmScheduler.scheduleTimer(app, remainingMs)
        launchTimerTicker()
    }

    fun pauseTimer() {
        val app = getApplication<Application>()
        timerJob?.cancel()
        if (_isTimerRunning.value) {
            val remainingMs = (timerEndElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            val remainingSecs = ((remainingMs + 999L) / 1000L).toInt()
            _timerRemainingSeconds.value = remainingSecs
        }
        _timerEndWallTimeMs.value = 0L
        _isTimerRunning.value = false
        AlarmScheduler.cancelTimer(app)
        TimerPrefs.savePausedTimer(app, _timerTotalSeconds.value, _timerRemainingSeconds.value)
    }

    fun resetTimer() {
        val app = getApplication<Application>()
        timerJob?.cancel()
        AlarmScheduler.cancelTimer(app)
        if (AlarmForegroundService.activeRing.value?.isTimer == true) {
            AlarmForegroundService.dismissTimer(app)
        } else {
            AlarmSoundController.stop()
        }
        _isTimerRunning.value = false
        _isTimerFinished.value = false
        _timerEndWallTimeMs.value = 0L
        _timerRemainingSeconds.value = _timerTotalSeconds.value
        TimerPrefs.savePausedTimer(app, _timerTotalSeconds.value, _timerTotalSeconds.value)
    }

    fun addTimerSeconds(seconds: Int) {
        val app = getApplication<Application>()
        _timerRemainingSeconds.update { it + seconds }
        _timerTotalSeconds.update { it + seconds }
        if (_isTimerRunning.value) {
            timerEndElapsedMs += seconds * 1000L
            val newEndWallMs = _timerEndWallTimeMs.value + (seconds * 1000L)
            _timerEndWallTimeMs.value = newEndWallMs
            val remainingMs = (timerEndElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(1000L)
            TimerPrefs.saveRunningTimer(app, _timerTotalSeconds.value, newEndWallMs)
            AlarmScheduler.scheduleTimer(app, remainingMs)
        } else {
            TimerPrefs.savePausedTimer(app, _timerTotalSeconds.value, _timerRemainingSeconds.value)
        }
    }

    fun dismissTimerFinished() {
        val app = getApplication<Application>()
        _isTimerFinished.value = false
        _timerEndWallTimeMs.value = 0L
        _timerRemainingSeconds.value = _timerTotalSeconds.value
        TimerPrefs.savePausedTimer(app, _timerTotalSeconds.value, _timerTotalSeconds.value)
        AlarmScheduler.cancelTimer(app)
        if (AlarmForegroundService.activeRing.value?.isTimer == true) {
            AlarmForegroundService.dismissTimer(app)
        } else {
            AlarmSoundController.stop()
        }
    }

    // ==========================================
    // SECRET HIDDEN SETTINGS & MAGIC FORCE ENGINE
    // ==========================================
    fun onSecretTriggerAttempt() {
        val config = secretConfig.value ?: SecretConfigEntity()
        performHaptic(pattern = longArrayOf(0, 50, 50, 80))

        if (config.isPinRequired) {
            _showPinPrompt.value = true
        } else {
            _showSecretSettings.value = true
        }
    }

    fun verifySecretPin(pin: String): Boolean {
        val config = secretConfig.value ?: SecretConfigEntity()
        return if (pin == config.secretPin) {
            _showPinPrompt.value = false
            _showSecretSettings.value = true
            true
        } else {
            false
        }
    }

    fun dismissPinPrompt() {
        _showPinPrompt.value = false
    }

    fun dismissSecretSettings() {
        _showSecretSettings.value = false
    }

    fun updateSecretConfig(updated: SecretConfigEntity) {
        _secretConfig.value = updated
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveSecretConfig(updated)
        }
    }

    fun isAlarmForceEffectivelyActive(): Boolean {
        val config = secretConfig.value ?: return false
        return when (config.alarmForceTriggerType) {
            "PROXIMITY_WAVE", "VOLUME_BUTTON", "WAVE_OR_VOLUME" -> _isAlarmForceArmed.value
            else -> config.isForceEnabled
        }
    }

    fun isStopwatchForceEffectivelyActive(): Boolean {
        val config = secretConfig.value ?: return false
        return when (config.stopwatchForceTriggerType) {
            "PROXIMITY_WAVE", "VOLUME_BUTTON", "WAVE_OR_VOLUME" -> _isStopwatchForceArmed.value
            else -> config.isStopwatchForceEnabled
        }
    }

    fun isTimerForceEffectivelyActive(): Boolean {
        val config = secretConfig.value ?: return false
        return when (config.timerForceTriggerType) {
            "PROXIMITY_WAVE", "VOLUME_BUTTON", "WAVE_OR_VOLUME" -> _isTimerForceArmed.value
            else -> config.isTimerForceEnabled
        }
    }

    /**
     * Triggered when a hand wave over the proximity sensor is detected.
     */
    fun onProximityWaveDetected() {
        val config = secretConfig.value ?: SecretConfigEntity()
        var stateChanged = false
        var isArmedNow = false

        if (config.alarmForceTriggerType in listOf("PROXIMITY_WAVE", "WAVE_OR_VOLUME")) {
            val newAlarmArmed = !_isAlarmForceArmed.value
            _isAlarmForceArmed.value = newAlarmArmed
            stateChanged = true
            isArmedNow = newAlarmArmed
            if (!config.isForceEnabled) {
                viewModelScope.launch(Dispatchers.IO) {
                    repository.saveSecretConfig(config.copy(isForceEnabled = true))
                }
            }
        }

        if (config.stopwatchForceTriggerType in listOf("PROXIMITY_WAVE", "WAVE_OR_VOLUME")) {
            val newStopwatchArmed = !_isStopwatchForceArmed.value
            _isStopwatchForceArmed.value = newStopwatchArmed
            stateChanged = true
            isArmedNow = isArmedNow || newStopwatchArmed
            if (!config.isStopwatchForceEnabled) {
                viewModelScope.launch(Dispatchers.IO) {
                    repository.saveSecretConfig(config.copy(isStopwatchForceEnabled = true))
                }
            }
        }

        if (config.timerForceTriggerType in listOf("PROXIMITY_WAVE", "WAVE_OR_VOLUME")) {
            val newTimerArmed = !_isTimerForceArmed.value
            _isTimerForceArmed.value = newTimerArmed
            stateChanged = true
            isArmedNow = isArmedNow || newTimerArmed
            if (!config.isTimerForceEnabled) {
                viewModelScope.launch(Dispatchers.IO) {
                    repository.saveSecretConfig(config.copy(isTimerForceEnabled = true))
                }
            }
        }

        if (stateChanged) {
            if (isArmedNow) {
                // Subtle crisp double haptic pulse indicating force armed
                performHaptic(pattern = longArrayOf(0, 45, 60, 45))
            } else {
                // Single short haptic pulse indicating force disarmed
                performHaptic(pattern = longArrayOf(0, 80))
            }
        }
    }

    /**
     * Triggered when a volume button is clicked without changing volume.
     */
    fun onVolumeButtonTriggered() {
        val config = secretConfig.value ?: SecretConfigEntity()
        var stateChanged = false
        var isArmedNow = false

        if (config.alarmForceTriggerType in listOf("VOLUME_BUTTON", "WAVE_OR_VOLUME")) {
            val newAlarmArmed = !_isAlarmForceArmed.value
            _isAlarmForceArmed.value = newAlarmArmed
            stateChanged = true
            isArmedNow = newAlarmArmed
            if (!config.isForceEnabled) {
                viewModelScope.launch(Dispatchers.IO) {
                    repository.saveSecretConfig(config.copy(isForceEnabled = true))
                }
            }
        }

        if (config.stopwatchForceTriggerType in listOf("VOLUME_BUTTON", "WAVE_OR_VOLUME")) {
            val newStopwatchArmed = !_isStopwatchForceArmed.value
            _isStopwatchForceArmed.value = newStopwatchArmed
            stateChanged = true
            isArmedNow = isArmedNow || newStopwatchArmed
            if (!config.isStopwatchForceEnabled) {
                viewModelScope.launch(Dispatchers.IO) {
                    repository.saveSecretConfig(config.copy(isStopwatchForceEnabled = true))
                }
            }
        }

        if (config.timerForceTriggerType in listOf("VOLUME_BUTTON", "WAVE_OR_VOLUME")) {
            val newTimerArmed = !_isTimerForceArmed.value
            _isTimerForceArmed.value = newTimerArmed
            stateChanged = true
            isArmedNow = isArmedNow || newTimerArmed
            if (!config.isTimerForceEnabled) {
                viewModelScope.launch(Dispatchers.IO) {
                    repository.saveSecretConfig(config.copy(isTimerForceEnabled = true))
                }
            }
        }

        if (stateChanged) {
            if (isArmedNow) {
                // Subtle crisp double haptic pulse indicating force armed
                performHaptic(pattern = longArrayOf(0, 45, 60, 45))
            } else {
                // Single short haptic pulse indicating force disarmed
                performHaptic(pattern = longArrayOf(0, 80))
            }
        }
    }

    fun resetAlarmForceArmed() {
        _isAlarmForceArmed.value = false
    }

    fun resetStopwatchForceArmed() {
        _isStopwatchForceArmed.value = false
    }

    fun resetTimerForceArmed() {
        _isTimerForceArmed.value = false
    }

    /**
     * Stealth Toggle: allows magician to secretly enable/disable force without opening UI
     */
    fun toggleForceSecretly() {
        val current = secretConfig.value ?: SecretConfigEntity()
        val newState = !current.isForceEnabled
        val updated = current.copy(isForceEnabled = newState)
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveSecretConfig(updated)
        }
        // Discreet double buzz for ON, single buzz for OFF
        if (newState) {
            performHaptic(pattern = longArrayOf(0, 60, 80, 60))
        } else {
            performHaptic(pattern = longArrayOf(0, 100))
        }
    }

    fun rescheduleAllAlarms() {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                AlarmScheduler.rescheduleAll(app, repository.getEnabledAlarmsOnce())
            } catch (_: Exception) {}
        }
    }

    override fun onCleared() {
        if (AlarmForegroundService.activeRing.value == null) {
            AlarmSoundController.stop()
        }
        super.onCleared()
    }

    private fun performHaptic(pattern: LongArray) {
        try {
            val vibrator = getApplication<Application>().getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            vibrator?.let {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    it.vibrate(VibrationEffect.createWaveform(pattern, -1))
                } else {
                    @Suppress("DEPRECATION")
                    it.vibrate(pattern, -1)
                }
            }
        } catch (_: Exception) {}
    }
}
