package com.example

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.example.data.local.SecretConfigEntity
import com.example.ui.screens.TimerDurationPickerCard
import com.example.ui.theme.ClockTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TimerForceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `timer force dot shows when ALWAYS mode is enabled`() {
        composeTestRule.setContent {
            ClockTheme {
                TimerDurationPickerCard(
                    pickerHours = 0,
                    pickerMinutes = 5,
                    pickerSeconds = 0,
                    secretConfig = SecretConfigEntity(
                        isTimerForceEnabled = true,
                        forcedTimerHours = 1,
                        forcedTimerMinutes = 23,
                        forcedTimerSeconds = 45,
                        timerForceTriggerType = "ALWAYS"
                    ),
                    isTimerForceArmed = false,
                    primaryColor = Color.White,
                    onHoursSelected = {},
                    onMinutesSelected = {},
                    onSecondsSelected = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("timer_force_dot").assertIsDisplayed()
    }

    @Test
    fun `timer force dot hides when ALWAYS mode is disabled`() {
        composeTestRule.setContent {
            ClockTheme {
                TimerDurationPickerCard(
                    pickerHours = 0,
                    pickerMinutes = 5,
                    pickerSeconds = 0,
                    secretConfig = SecretConfigEntity(
                        isTimerForceEnabled = false,
                        timerForceTriggerType = "ALWAYS"
                    ),
                    isTimerForceArmed = true,
                    primaryColor = Color.White,
                    onHoursSelected = {},
                    onMinutesSelected = {},
                    onSecondsSelected = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("timer_force_dot").assertDoesNotExist()
    }

    @Test
    fun `timer force dot hides when hardware trigger mode is unarmed`() {
        composeTestRule.setContent {
            ClockTheme {
                TimerDurationPickerCard(
                    pickerHours = 0,
                    pickerMinutes = 5,
                    pickerSeconds = 0,
                    secretConfig = SecretConfigEntity(
                        isTimerForceEnabled = true,
                        forcedTimerHours = 0,
                        forcedTimerMinutes = 12,
                        forcedTimerSeconds = 34,
                        timerForceTriggerType = "VOLUME_BUTTON"
                    ),
                    isTimerForceArmed = false,
                    primaryColor = Color.White,
                    onHoursSelected = {},
                    onMinutesSelected = {},
                    onSecondsSelected = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("timer_force_dot").assertDoesNotExist()
    }

    @Test
    fun `timer force dot shows when hardware trigger mode is armed`() {
        composeTestRule.setContent {
            ClockTheme {
                TimerDurationPickerCard(
                    pickerHours = 0,
                    pickerMinutes = 5,
                    pickerSeconds = 0,
                    secretConfig = SecretConfigEntity(
                        isTimerForceEnabled = true,
                        forcedTimerHours = 0,
                        forcedTimerMinutes = 12,
                        forcedTimerSeconds = 34,
                        timerForceTriggerType = "VOLUME_BUTTON"
                    ),
                    isTimerForceArmed = true,
                    primaryColor = Color.White,
                    onHoursSelected = {},
                    onMinutesSelected = {},
                    onSecondsSelected = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("timer_force_dot").assertIsDisplayed()
    }
}
