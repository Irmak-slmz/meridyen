package com.smartcane.app.navigation

import com.smartcane.app.domain.usecase.NavigationVoiceCommand
import com.smartcane.app.domain.usecase.NavigationVoiceCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NavigationVoiceCommandTest {
    @Test fun parsesTurkishSavedRouteStartAndDelete() {
        assertEquals(NavigationVoiceCommand.StartSavedRoute("universite"), NavigationVoiceCommandParser.parse("Üniversite rotasını başlat"))
        assertEquals(NavigationVoiceCommand.DeleteSavedRoute("ev"), NavigationVoiceCommandParser.parse("Ev rotasını sil"))
    }

    @Test fun parsesPrivacyControlledCommands() {
        assertEquals(NavigationVoiceCommand.SetVoiceGuidance(false), NavigationVoiceCommandParser.parse("Sesli yönlendirmeyi kapat"))
        assertEquals(NavigationVoiceCommand.SetVoiceGuidance(true), NavigationVoiceCommandParser.parse("Sesli yönlendirmeyi aç"))
        assertEquals(NavigationVoiceCommand.ShowLocation, NavigationVoiceCommandParser.parse("Konumumu göster"))
    }

    @Test fun unknownOrAmbiguousFreeFormIsNotTreatedAsAResolvedRoute() {
        assertEquals(NavigationVoiceCommand.Unknown, NavigationVoiceCommandParser.parse("blabla"))
        assertEquals(NavigationVoiceCommand.SetDestination("Çifte Minareli Medrese"), NavigationVoiceCommandParser.parse("Hedef Çifte Minareli Medrese"))
    }

    @Test fun rejectsInvalidCoordinates() {
        assertThrows(IllegalArgumentException::class.java) { com.smartcane.app.domain.model.GeoPoint(91.0, 0.0) }
        assertThrows(IllegalArgumentException::class.java) { com.smartcane.app.domain.model.GeoPoint(0.0, 181.0) }
    }
}
