package com.example

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.example.data.local.AlarmEntity
import com.example.data.local.SecretConfigEntity
import com.example.ui.screens.AlarmEditorDialog
import com.example.ui.theme.ClockTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AlarmEditorForceDotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `dot is visible when ALWAYS force is enabled and hidden when disabled`() {
        val alarm = AlarmEntity(id = 0L, hour = 7, minute = 30, isPm = false)

        composeTestRule.setContent {
            ClockTheme {
                AlarmEditorDialog(
                    alarm = alarm,
                    secretConfig = SecretConfigEntity(
                        isForceEnabled = true,
                        alarmForceTriggerType = "ALWAYS"
                    ),
                    isAlarmForceArmed = false,
                    primaryColor = Color.White,
                    onDismiss = {},
                    onSave = {},
                    onSecretColonTap = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("alarm_editor_force_dot").assertIsDisplayed()
    }

    @Test
    fun `dot is hidden when ALWAYS force is disabled`() {
        val alarm = AlarmEntity(id = 0L, hour = 7, minute = 30, isPm = false)

        composeTestRule.setContent {
            ClockTheme {
                AlarmEditorDialog(
                    alarm = alarm,
                    secretConfig = SecretConfigEntity(
                        isForceEnabled = false,
                        alarmForceTriggerType = "ALWAYS"
                    ),
                    isAlarmForceArmed = true,
                    primaryColor = Color.White,
                    onDismiss = {},
                    onSave = {},
                    onSecretColonTap = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("alarm_editor_force_dot").assertDoesNotExist()
    }

    @Test
    fun `dot reflects armed state for hardware trigger mode`() {
        val alarm = AlarmEntity(id = 0L, hour = 7, minute = 30, isPm = false)

        composeTestRule.setContent {
            ClockTheme {
                AlarmEditorDialog(
                    alarm = alarm,
                    secretConfig = SecretConfigEntity(
                        isForceEnabled = true,
                        alarmForceTriggerType = "VOLUME_BUTTON"
                    ),
                    isAlarmForceArmed = false,
                    primaryColor = Color.White,
                    onDismiss = {},
                    onSave = {},
                    onSecretColonTap = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("alarm_editor_force_dot").assertDoesNotExist()
    }

    @Test
    fun `dot is shown when hardware trigger mode is armed`() {
        val alarm = AlarmEntity(id = 0L, hour = 7, minute = 30, isPm = false)

        composeTestRule.setContent {
            ClockTheme {
                AlarmEditorDialog(
                    alarm = alarm,
                    secretConfig = SecretConfigEntity(
                        isForceEnabled = true,
                        alarmForceTriggerType = "VOLUME_BUTTON"
                    ),
                    isAlarmForceArmed = true,
                    primaryColor = Color.White,
                    onDismiss = {},
                    onSave = {},
                    onSecretColonTap = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("alarm_editor_force_dot").assertIsDisplayed()
    }
}
