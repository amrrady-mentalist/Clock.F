package com.example

import android.view.KeyEvent
import com.example.data.local.SecretConfigEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TimerForceTriggerTest {

    @Test
    fun `MainActivity volume key event arms and disarms Timer force`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val viewModel = activity.viewModel

        viewModel.updateSecretConfig(
            SecretConfigEntity(
                isTimerForceEnabled = true,
                forcedTimerHours = 2,
                forcedTimerMinutes = 15,
                forcedTimerSeconds = 30,
                timerForceTriggerType = "VOLUME_BUTTON"
            )
        )

        assertFalse(viewModel.isTimerForceArmed.value)
        assertFalse(viewModel.isTimerForceEffectivelyActive())

        val volDown = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN)
        assertTrue(activity.dispatchKeyEvent(volDown))
        assertTrue(viewModel.isTimerForceArmed.value)
        assertTrue(viewModel.isTimerForceEffectivelyActive())

        assertTrue(activity.dispatchKeyEvent(volDown))
        assertFalse(viewModel.isTimerForceArmed.value)
        assertFalse(viewModel.isTimerForceEffectivelyActive())

        controller.destroy()
    }

    @Test
    fun `proximity wave and volume toggle stay synced in WAVE_OR_VOLUME mode for Timer`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val viewModel = activity.viewModel

        viewModel.updateSecretConfig(
            SecretConfigEntity(
                isTimerForceEnabled = true,
                forcedTimerHours = 0,
                forcedTimerMinutes = 7,
                forcedTimerSeconds = 42,
                timerForceTriggerType = "WAVE_OR_VOLUME"
            )
        )

        viewModel.onProximityWaveDetected()
        assertTrue(viewModel.isTimerForceArmed.value)
        assertTrue(viewModel.isTimerForceEffectivelyActive())

        viewModel.onVolumeButtonTriggered()
        assertFalse(viewModel.isTimerForceArmed.value)
        assertFalse(viewModel.isTimerForceEffectivelyActive())

        controller.destroy()
    }

    @Test
    fun `ALWAYS mode reflects isTimerForceEnabled regardless of armed flag`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val viewModel = activity.viewModel

        viewModel.updateSecretConfig(
            SecretConfigEntity(
                isTimerForceEnabled = true,
                timerForceTriggerType = "ALWAYS"
            )
        )
        assertTrue(viewModel.isTimerForceEffectivelyActive())

        viewModel.updateSecretConfig(
            SecretConfigEntity(
                isTimerForceEnabled = false,
                timerForceTriggerType = "ALWAYS"
            )
        )
        assertFalse(viewModel.isTimerForceEffectivelyActive())

        controller.destroy()
    }
}
