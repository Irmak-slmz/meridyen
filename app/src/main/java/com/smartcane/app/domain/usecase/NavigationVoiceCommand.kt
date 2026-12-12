package com.smartcane.app.domain.usecase

import com.akillibaston.domain.nav.TurkishNormalizer

sealed interface NavigationVoiceCommand {
    data object ShowLocation : NavigationVoiceCommand
    data object ListSavedRoutes : NavigationVoiceCommand
    data object SaveCurrentRoute : NavigationVoiceCommand
    data object StartNavigation : NavigationVoiceCommand
    data object StopNavigation : NavigationVoiceCommand
    data object RecalculateRoute : NavigationVoiceCommand
    data object RepeatGuidance : NavigationVoiceCommand
    data object RemainingDistance : NavigationVoiceCommand
    data object NearbyHistorical : NavigationVoiceCommand
    data object NarrationDetail : NavigationVoiceCommand
    data class StartSavedRoute(val name: String) : NavigationVoiceCommand
    data class DeleteSavedRoute(val name: String) : NavigationVoiceCommand
    data class SetVoiceGuidance(val enabled: Boolean) : NavigationVoiceCommand
    data class SetDestination(val query: String) : NavigationVoiceCommand
    data object Unknown : NavigationVoiceCommand
}

/** Resolves a spoken intent. The map screen handles destination disambiguation. */
object NavigationVoiceCommandParser {
    private val inflectedDestination = Regex(
        """^(.+?)[’'][a-zA-ZçğıöşüÇĞİÖŞÜ]+\s+(?:git|rota oluştur)[.!?]*$""", RegexOption.IGNORE_CASE,
    )

    fun parse(raw: String): NavigationVoiceCommand {
        val text = normalizeForMatching(raw.replace("’", "").replace("'", ""))
        return when {
            text == "yakinimdaki tarihi yerleri goster" -> NavigationVoiceCommand.NearbyHistorical
            text in listOf("bu yer hakkinda daha fazla bilgi ver", "daha fazla") -> NavigationVoiceCommand.NarrationDetail
            text.contains("konumumu goster") || text == "neredeyim" -> NavigationVoiceCommand.ShowLocation
            text.contains("kayitli rotalar") && (text.contains("goster") || text.contains("listele")) -> NavigationVoiceCommand.ListSavedRoutes
            text.contains("rotayi kaydet") || text == "yeni rota kaydet" -> NavigationVoiceCommand.SaveCurrentRoute
            text.contains("navigasyonu durdur") || text == "dur" -> NavigationVoiceCommand.StopNavigation
            text.contains("rotayi yeniden hesapla") || text.contains("yeniden rota hesapla") -> NavigationVoiceCommand.RecalculateRoute
            text.contains("kalan mesafe") || text.contains("ne kadar kaldi") -> NavigationVoiceCommand.RemainingDistance
            text.contains("yonlendirmeyi tekrar") || text.contains("talimati tekrar") || text == "sonraki yonu soyle" -> NavigationVoiceCommand.RepeatGuidance
            text.contains("sesli yonlendirmeyi kapat") -> NavigationVoiceCommand.SetVoiceGuidance(false)
            text.contains("sesli yonlendirmeyi ac") -> NavigationVoiceCommand.SetVoiceGuidance(true)
            text.endsWith(" rotasini baslat") -> NavigationVoiceCommand.StartSavedRoute(text.removeSuffix(" rotasini baslat"))
            text.endsWith(" rotasini sil") -> NavigationVoiceCommand.DeleteSavedRoute(text.removeSuffix(" rotasini sil"))
            text == "universiteye git" -> NavigationVoiceCommand.StartSavedRoute("universite")
            text == "eve git" -> NavigationVoiceCommand.StartSavedRoute("ev")
            text in listOf("ise git", "is yerine git") -> NavigationVoiceCommand.StartSavedRoute("is")
            text == "rotayi baslat" -> NavigationVoiceCommand.StartNavigation
            text.startsWith("hedef ") || text.startsWith("git ") -> NavigationVoiceCommand.SetDestination(raw.substringAfter(' ').trim())
            text.endsWith(" rota olustur") || text.endsWith(" git") -> NavigationVoiceCommand.SetDestination(
                inflectedDestination.find(raw.trim())?.groupValues?.get(1) ?: text.removeSuffix(" rota olustur").removeSuffix(" git"),
            )
            text.startsWith("sil ") -> NavigationVoiceCommand.DeleteSavedRoute(text.removePrefix("sil ").trim())
            else -> NavigationVoiceCommand.Unknown
        }
    }

    fun normalizeForMatching(value: String): String = TurkishNormalizer.normalize(value)
}
