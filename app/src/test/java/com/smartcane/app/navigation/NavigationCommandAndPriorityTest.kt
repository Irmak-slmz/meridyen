package com.smartcane.app.navigation

import com.akillibaston.domain.nav.Clock
import com.akillibaston.domain.nav.FeedbackArbiter
import com.akillibaston.domain.nav.NavPriority
import com.akillibaston.domain.nav.PrioritizedAlert
import com.akillibaston.domain.nav.SpokenMessage
import com.smartcane.app.domain.usecase.NavigationVoiceCommand
import com.smartcane.app.domain.usecase.NavigationVoiceCommandParser
import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationCommandAndPriorityTest {
    @Test fun parsesTurkishCommands() {
        assertEquals(NavigationVoiceCommand.SetDestination("Çifte Minareli Medrese"), NavigationVoiceCommandParser.parse("Çifte Minareli Medrese'ye git."))
        assertEquals(NavigationVoiceCommand.SetDestination("Ulu Camii"), NavigationVoiceCommandParser.parse("Ulu Camii'ne rota oluştur."))
        assertEquals(NavigationVoiceCommand.StartSavedRoute("universite"), NavigationVoiceCommandParser.parse("Üniversite rotasını başlat."))
        assertEquals(NavigationVoiceCommand.StartSavedRoute("ev"), NavigationVoiceCommandParser.parse("Eve git."))
        assertEquals(NavigationVoiceCommand.StartSavedRoute("is"), NavigationVoiceCommandParser.parse("İş yerine git."))
        assertEquals(NavigationVoiceCommand.NearbyHistorical, NavigationVoiceCommandParser.parse("Yakınımdaki tarihî yerleri göster."))
        assertEquals(NavigationVoiceCommand.RemainingDistance, NavigationVoiceCommandParser.parse("Hedefe ne kadar kaldı?"))
        assertEquals(NavigationVoiceCommand.Unknown, NavigationVoiceCommandParser.parse("bunu aç"))
    }

    @Test fun safetyAndNavigationInterruptLowerPriorities() {
        val arbiter = FeedbackArbiter(object : Clock { override fun nowNs() = 100L })
        fun alert(priority: NavPriority) = PrioritizedAlert(priority.name, priority,
            SpokenMessage.System("test", priority.name), 100L, priority.defaultTtlMs)
        val poi = alert(NavPriority.P4_ASSISTANT_POI)
        val route = alert(NavPriority.P3_NAVIGATION)
        val camera = alert(NavPriority.P2_CAMERA_OBJECT)
        val safety = alert(NavPriority.P0_ESP32_CRITICAL)
        assertEquals(FeedbackArbiter.ArbiterAction.SpeakNow(poi), arbiter.submit(poi))
        assertEquals(FeedbackArbiter.ArbiterAction.SpeakNow(camera), arbiter.submit(camera))
        assertEquals(FeedbackArbiter.ArbiterAction.SpeakNow(route), arbiter.submit(route))
        assertEquals(FeedbackArbiter.ArbiterAction.Idle, arbiter.submit(camera))
        assertEquals(FeedbackArbiter.ArbiterAction.SpeakNow(safety), arbiter.submit(safety))
        assertEquals(FeedbackArbiter.ArbiterAction.SpeakNow(poi, isResume = true), arbiter.onFinishedSpeaking())
    }
}

