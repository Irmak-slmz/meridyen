package com.smartcane.app.presentation.home

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.smartcane.app.domain.model.ModuleState
import com.smartcane.app.presentation.theme.SmartCaneTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Cihaz/emülatör gerektirir: ./gradlew connectedDebugAndroidTest */
@RunWith(AndroidJUnit4::class)
class HomeScreenTest {

    @get:Rule val rule = createComposeRule()
    private val nav = HomeNavigation({}, {}, {}, {}, {}, {})

    @Test
    fun homeShowsDetectionAndAccessibleVoiceStatus() {
        rule.setContent { SmartCaneTheme { HomeScreen(HomeUiState(cane = ModuleState.NotImplemented(2)), {}, nav, detectionContent = { Text("Algılama alanı") }) } }
        rule.onNodeWithTag(HomeTestTags.DETECTION_SECTION).performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag(HomeTestTags.VOICE_SECTION).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Uygulama açıkken Türkçe komutları dinler.", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun brandNameIsAnnouncedAccessibly() {
        rule.setContent { SmartCaneTheme { HomeScreen(HomeUiState(cane = ModuleState.NotImplemented(2)), {}, nav) } }
        rule.onNodeWithText("Meridyen", useUnmergedTree = true).assertIsDisplayed()
        rule.onNode(SemanticsMatcher("has heading") { it.config.contains(SemanticsProperties.Heading) }
            .and(SemanticsMatcher.expectValue(SemanticsProperties.Text, listOf(androidx.compose.ui.text.AnnotatedString("Meridyen")))))
            .assertIsDisplayed()
    }
}
