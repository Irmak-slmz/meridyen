package com.smartcane.app.domain.usecase

import com.akillibaston.domain.nav.TurkishNormalizer

enum class CaneAction { CONNECT, DISCONNECT, MUTE, UNMUTE, CLEAR_FALL, STATUS }

sealed interface VoiceCommand {
    data object Scan : VoiceCommand
    data object Replay : VoiceCommand
    data object Locate : VoiceCommand
    data object NextTurn : VoiceCommand
    data object Distance : VoiceCommand
    data object Start : VoiceCommand
    data object Stop : VoiceCommand
    data object Historic : VoiceCommand
    data object Surroundings : VoiceCommand
    data object Help : VoiceCommand
    /** [start] false ise hedef yalnızca seçilir. */
    data class Destination(val query: String, val start: Boolean = true) : VoiceCommand
    data object ReadSavedRoutes : VoiceCommand
    data class StartSavedRoute(val name: String) : VoiceCommand
    data object SaveRoute : VoiceCommand
    /** Son okunan listedeki 1 tabanlı seçenek; etkin liste yoksa yok sayılır. */
    data class Choice(val number: Int) : VoiceCommand
    data class Speech(val enabled: Boolean) : VoiceCommand
    data class Speed(val faster: Boolean) : VoiceCommand
    data class Cane(val action: CaneAction) : VoiceCommand
}

object VoiceCommandRouter {
    fun parse(text: String): VoiceCommand? = when (TurkishNormalizer.normalize(text)) {
        "onumde ne var", "etrafimi tara", "son tespitleri soyle" -> VoiceCommand.Scan
        "aciklamayi tekrar et", "aciklamayi tekrar dinle" -> VoiceCommand.Replay
        "neredeyim" -> VoiceCommand.Locate
        "hedefime ne kadar kaldi", "hedefe ne kadar kaldi" -> VoiceCommand.Distance
        "bir sonraki donusum ne zaman", "bir sonraki donus ne zaman" -> VoiceCommand.NextTurn
        "navigasyonu baslat", "rotayi baslat" -> VoiceCommand.Start
        "navigasyonu durdur", "rotayi durdur" -> VoiceCommand.Stop
        "bu tarihi eser nedir" -> VoiceCommand.Historic
        "bulundugum yerde ne var" -> VoiceCommand.Surroundings
        "seslendirmeyi ac" -> VoiceCommand.Speech(true)
        "seslendirmeyi kapat" -> VoiceCommand.Speech(false)
        "daha yavas konus" -> VoiceCommand.Speed(false)
        "daha hizli konus" -> VoiceCommand.Speed(true)
        "yardim et" -> VoiceCommand.Help
        "bastona baglan", "bastonu bagla" -> VoiceCommand.Cane(CaneAction.CONNECT)
        "baston baglantisini kes" -> VoiceCommand.Cane(CaneAction.DISCONNECT)
        "bastonu sustur", "baston sesini kapat" -> VoiceCommand.Cane(CaneAction.MUTE)
        "baston sesini ac" -> VoiceCommand.Cane(CaneAction.UNMUTE)
        "dusme uyarisini kapat", "dusme uyarisini sifirla" -> VoiceCommand.Cane(CaneAction.CLEAR_FALL)
        "baston durumu", "baston mesafesi" -> VoiceCommand.Cane(CaneAction.STATUS)
        else -> navigation(text)
    }

    /** Tanınmayan ama navigasyonla ilgili olduğu anlaşılan cümleler sesli geri bildirim alır. */
    fun soundsLikeNavigation(text: String): Boolean =
        TurkishNormalizer.normalize(text).split(' ').any { word -> NAVIGATION_STEMS.any(word::startsWith) }

    private fun navigation(text: String): VoiceCommand? {
        val spoken = TurkishNormalizer.normalize(text)
        if (SAVED_LIST.matches(spoken) || READ_ROUTES.containsMatchIn(spoken)) return VoiceCommand.ReadSavedRoutes
        if (SAVE_ROUTE.matches(spoken)) return VoiceCommand.SaveRoute
        CHOICE.matchEntire(spoken)?.let { match ->
            val word = match.groupValues[1]
            val number = word.toIntOrNull() ?: (NUMBERS.indexOfFirst { word in it } + 1)
            return if (number in 1..MAX_SPOKEN_ROUTES) VoiceCommand.Choice(number) else null
        }
        SELECT.matchEntire(text.trim())?.let { return VoiceCommand.Destination(it.groupValues[1].withoutCase(), start = false) }
        val canonical = GO.matchEntire(text.trim())?.let { "${it.groupValues[1]} git" } ?: text
        return when (val command = NavigationVoiceCommandParser.parse(canonical)) {
            is NavigationVoiceCommand.SetDestination -> VoiceCommand.Destination(command.query)
            is NavigationVoiceCommand.StartSavedRoute -> VoiceCommand.StartSavedRoute(command.name)
            else -> null
        }
    }

    private fun String.withoutCase() = replace(Regex("""[’'][\p{L}]+$"""), "").trim()

    private val SAVED_LIST = Regex(
        "(?:bana )?(?:kayitli|kaydedilen|kaydettigim) rota(?:lar|larim|lari|larimi)?(?: (?:sesli|bana))*(?: (?:oku|okur musun|soyle|listele|goster|neler|nelerdir|hangileri|var mi))?" +
            "|rotalarimi (?:oku|soyle|listele)|rotalarim (?:neler|hangileri)",
    )
    /** Cümle uzasa da "kayıtlı rotaları oku…" isteği anlaşılır. */
    private val READ_ROUTES = Regex("^(?:bana )?kayitli rota\\w* (?:sesli )?(?:oku|soyle|listele)|^(?:\\w+ ){0,2}r?ot[ao]lari(?:mi)? oku$")
    /** Başa karışan bir iki sözcük komutu bozmaz. */
    private val SAVE_ROUTE = Regex("^(?:\\w+ ){0,2}(?:rotayi|rotami|rota|hedefi) kaydet$")
    private val NUMBERS = listOf(
        listOf("bir", "birinci"), listOf("iki", "ikinci"), listOf("uc", "ucuncu"), listOf("dort", "dorduncu"),
        listOf("bes", "besinci"), listOf("alti", "altinci"), listOf("yedi", "yedinci"), listOf("sekiz", "sekizinci"),
        listOf("dokuz", "dokuzuncu"), listOf("on", "onuncu"),
    )
    private val CHOICE = Regex(
        "([0-9]{1,2}|${NUMBERS.flatten().sortedByDescending(String::length).joinToString("|")})(?:yi|yu|i|u)?" +
            "(?: (?:numara|numarayi|numarali|rota|rotayi|yer|yeri|secenek|secenegi))*(?: (?:sec|baslat|git))?",
    )
    private val SELECT = Regex("""(?iu)(?:haritada\s+|hedef olarak\s+)(.+?)\s+seç[.!]*""")
    private val GO = Regex(
        """(?iu)(?:beni\s+|haritada\s+)*(.+?)(?:\s+için)?\s+(?:götür|gitmek istiyorum|gidelim|git|rota(?:sı)? (?:oluştur|çiz|yap))[.!?]*""",
    )
    private val NAVIGATION_STEMS = listOf("rota", "navigasyon", "hedef", "git", "gid", "gotur")
}
