package com.smartcane.app.presentation.caption

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smartcane.app.CameraPermissionRule
import com.akillibaston.domain.nav.NavPriority
import com.smartcane.app.MainActivity
import com.smartcane.app.data.caption.Caption
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GlobalCaptionNavigationTest {
    @get:Rule(order = 0)
    val cameraPermission = CameraPermissionRule()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    @Test fun urgentCaptionRemainsVisibleBeforeQueuedGuidanceWhenSpeechIsOff() {
        val audio = rule.activity.audio
        val previous = audio.captions.state.value.preferences
        val urgent = "Acil öncelik testi."
        val guidance = "Sıralanan yönlendirme testi."
        try {
            rule.runOnIdle {
                rule.activity.closeCamera() // canlı nesne duyurusu test altyazısını değiştirmesin
                audio.updatePreferences { it.copy(visible = true, automatic = false) }
                audio.submit(Caption(urgent, priority = NavPriority.P0_ESP32_CRITICAL))
                audio.submit(Caption(guidance, priority = NavPriority.P3_NAVIGATION))
            }
            rule.onNodeWithText(urgent).assertIsDisplayed()
            rule.waitUntil(7_000) { audio.captions.state.value.current?.shortText == guidance }
            rule.onNodeWithText(guidance).assertIsDisplayed()
        } finally {
            rule.runOnIdle { audio.updatePreferences { previous } }
        }
    }

    @Test fun latestCaptionRemainsVisibleAcrossTabsAndSettingsCanHideIt() {
        val message = "Altyazı gezinme testi."
        val audio = rule.activity.audio
        val previous = audio.captions.state.value.preferences
        try {
            rule.runOnIdle {
                rule.activity.closeCamera() // canlı nesne duyurusu test altyazısını değiştirmesin
                audio.updatePreferences { it.copy(visible = true, automatic = false) }
                audio.submit(Caption(message, automatic = false))
            }
            rule.onNodeWithText(message).assertIsDisplayed()
            for (tab in listOf("Harita", "Geçmiş", "Ayarlar")) {
                val item = rule.onAllNodes(hasText(tab) and hasClickAction()).onFirst()
                item.performClick()
                item.assertIsSelected()
                rule.onNodeWithText(message).assertIsDisplayed()
            }
            rule.onNode(hasText("Altyazı gösterimi") and hasClickAction()).performClick()
            rule.onNodeWithText(message).assertDoesNotExist()
            rule.onNode(hasText("Altyazı gösterimi") and hasClickAction()).performClick()
            rule.onNodeWithText(message).assertIsDisplayed()
        } finally {
            rule.runOnIdle { audio.updatePreferences { previous } }
        }
    }
}
