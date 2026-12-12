package com.smartcane.app.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smartcane.app.CameraPermissionRule
import com.smartcane.app.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineMapScreenTest {
    @get:Rule(order = 0)
    val cameraPermission = CameraPermissionRule()

    @get:Rule(order = 1)
    val ui = createAndroidComposeRule<MainActivity>()

    @Test fun bundledMapAndSearchWorkWithoutLocationPermission() {
        ui.onNodeWithText("Harita").performClick()
        ui.waitUntil(30_000) {
            ui.onAllNodesWithText("Konum takibi kapalı.").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("Konum takibi kapalı.").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Hedef ara").performScrollTo().performTextInput("Çifte Minareli")
        ui.waitUntil(10_000) {
            ui.onAllNodesWithText("Çifte Minareli Medrese").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("Çifte Minareli Medrese").performScrollTo().performClick()
        ui.onNodeWithText("Rotayı başlat").performScrollTo().performClick()
        ui.onNodeWithText("Rota için güncel ve yeterince doğru GPS konumu bekleniyor.").performScrollTo().assertIsDisplayed()
    }
}
