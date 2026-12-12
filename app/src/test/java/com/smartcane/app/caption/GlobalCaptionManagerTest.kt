package com.smartcane.app.caption

import com.akillibaston.domain.nav.NavPriority
import com.smartcane.app.data.caption.Caption
import com.smartcane.app.data.caption.CaptionSpeech
import com.smartcane.app.data.caption.GlobalCaptionManager
import com.smartcane.app.data.caption.shouldSpeak
import com.smartcane.app.data.detection.VerifiedDetectionCaptionPolicy
import com.smartcane.app.data.detection.VoiceAlertStatus
import com.smartcane.app.domain.model.BoundingBox
import com.smartcane.app.domain.model.ObjectDetection
import org.junit.Assert.*
import org.junit.Test

class GlobalCaptionManagerTest {
    @Test fun latestDescriptionSurvivesScreenChanges() {
        val manager = GlobalCaptionManager()
        manager.showScreen("Ana sayfa")
        assertEquals("Ana sayfa", manager.state.value.current?.shortText)
        val navigation = Caption("Sola dönün.", priority = NavPriority.P3_NAVIGATION)
        manager.publish(navigation)
        manager.showScreen("Harita")
        manager.showScreen("Geçmiş")
        manager.showScreen("Ayarlar")
        assertEquals(navigation, manager.state.value.current)
    }

    @Test fun touchExplorationHandsVisibleAutomaticCaptionsToScreenReader() {
        val manager = GlobalCaptionManager()
        val caption = Caption("Sola dönün.")
        assertTrue(manager.state.value.shouldSpeak(caption, manual = false, sourceEnabled = true))
        manager.touchExploration(true)
        assertFalse(manager.state.value.shouldSpeak(caption, manual = false, sourceEnabled = true))
        assertTrue(manager.state.value.shouldSpeak(caption, manual = true, sourceEnabled = false))
        manager.preferences(manager.state.value.preferences.copy(visible = false))
        assertTrue(manager.state.value.shouldSpeak(caption, manual = false, sourceEnabled = true))
        manager.preferences(manager.state.value.preferences.copy(automatic = false))
        assertFalse(manager.state.value.shouldSpeak(caption, manual = false, sourceEnabled = true))
    }

    @Test fun speechDoesNotSubmitBeforeInitializationOrAfterInitFailure() {
        val speech = CaptionSpeech()
        assertEquals(VoiceAlertStatus.Initializing, speech.status.value)
        assertFalse(speech.submit { error("Called before initialization") })
        speech.initialize { error("Engine failed") }
        assertTrue(speech.status.value is VoiceAlertStatus.Unavailable)
        assertFalse(speech.submit { error("Called when unavailable") })
        speech.initialize { true }
        assertEquals(VoiceAlertStatus.Ready, speech.status.value)
        assertFalse(speech.submit { false })
        assertFalse(speech.submit { error("Synthesis failed") })
        assertTrue(speech.submit { true })
    }

    @Test fun verifiedDetectionDeduplicatesContinuousTracksAndReportsChanges() {
        val policy = VerifiedDetectionCaptionPolicy(minimumConfidence = .6f, cooldownMillis = 1_000)
        val box = BoundingBox(.05f, .25f, .35f, .75f)
        val raw = ObjectDetection(0, .99f, box, "class_0")
        assertNull(policy.captionFor(listOf(raw), 0))
        val tracked = raw.copy(displayName = "masa", trackId = "a", labelVerified = true)
        assertNull(policy.captionFor(listOf(tracked.copy(confidence = .59f)), 0))
        val first = policy.captionFor(listOf(tracked), 0)!!
        assertEquals("Görüntünün solunda masa var.", first.shortText)
        assertTrue(first.detailedText.contains("yüzde 99"))
        for (now in listOf(500L, 1_000L, 1_500L, 2_000L)) {
            assertNull(policy.captionFor(listOf(tracked), now))
        }
        val moved = tracked.copy(box = BoundingBox(.70f, .25f, .90f, .75f), distanceMeters = 3f)
        assertTrue(policy.captionFor(listOf(moved), 2_050)!!.shortText.contains("sağında yaklaşık 3 metre"))
        assertNull(policy.captionFor(listOf(moved.copy(distanceMeters = 3.2f)), 2_600))
        assertTrue(policy.captionFor(listOf(moved.copy(distanceMeters = 5f)), 3_060)!!.shortText.contains("5 metre"))
        assertNotNull(policy.captionFor(listOf(moved.copy(trackId = "b")), 3_090))
        policy.captionFor(emptyList(), 4_200)
        assertNotNull(policy.captionFor(listOf(moved), 4_220))
    }
}
