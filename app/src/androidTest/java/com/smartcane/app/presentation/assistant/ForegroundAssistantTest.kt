package com.smartcane.app.presentation.assistant

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smartcane.app.CameraPermissionRule
import com.smartcane.app.MainActivity
import com.smartcane.app.domain.model.ModuleState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ForegroundAssistantTest {
    @get:Rule(order = 0) val permissions = CameraPermissionRule()
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    @Test fun cameraProcessesFramesAcrossTabsAndReleasesOnBackground() {
        val detection = ui.activity.detection
        ui.waitUntil(60_000) { detection.uiState.value.latestResult != null }
        assertEquals(ModuleState.Active, detection.uiState.value.cameraState)
        ui.onAllNodes(hasText("Geçmiş") and hasClickAction()).onFirst().performClick()
        val frame = detection.uiState.value.latestResultNanos!!
        ui.waitUntil(20_000) { (detection.uiState.value.latestResultNanos ?: 0L) > frame }
        ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertEquals(ModuleState.Inactive, detection.uiState.value.cameraState)
        assertNull(detection.uiState.value.latestResult)
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        ui.waitUntil(60_000) { detection.uiState.value.latestResult != null }
    }

    @Test fun recognizedTextProducesGlobalCaptionAndPlaybackPausesMicrophone() {
        val activity = ui.activity
        val previous = activity.audio.captions.state.value.preferences
        try {
            ui.runOnIdle {
                activity.audio.updatePreferences { it.copy(automatic = false, visible = true) }
                activity.closeCamera()
                activity.acceptCommand("Yardım et.")
            }
            ui.onNodeWithText("Hedef seçmek için", substring = true).assertIsDisplayed()
            ui.runOnIdle { activity.audio.onPlayback?.invoke(true) }
            ui.onNodeWithText("Yanıt veriliyor · Mikrofon beklemede.", substring = true).assertIsDisplayed()
            ui.runOnIdle { activity.audio.onPlayback?.invoke(false) }
            ui.waitUntil(15_000) {
                ui.onAllNodes(hasText("Yanıt veriliyor · Mikrofon beklemede.", substring = true))
                    .fetchSemanticsNodes().isEmpty()
            }
        } finally {
            ui.runOnIdle { activity.audio.updatePreferences { previous } }
        }
    }
}
