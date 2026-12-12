package com.smartcane.app.assistant

import com.smartcane.app.data.speech.ListeningPolicy
import com.smartcane.app.domain.model.BoundingBox
import com.smartcane.app.domain.model.DetectionResult
import com.smartcane.app.domain.model.ObjectDetection
import com.smartcane.app.domain.usecase.CaneAction
import com.smartcane.app.domain.usecase.DetectionVoiceResponse
import com.smartcane.app.domain.usecase.VoiceCommand
import com.smartcane.app.domain.usecase.VoiceCommandRouter
import org.junit.Assert.*
import org.junit.Test

class AssistantPolicyTest {
    @Test fun requestedTurkishCommandsMapToDistinctActions() {
        val cases = mapOf(
            "Önümde ne var?" to VoiceCommand.Scan,
            "Etrafımı tara." to VoiceCommand.Scan,
            "Son tespitleri söyle." to VoiceCommand.Scan,
            "Açıklamayı tekrar et." to VoiceCommand.Replay,
            "Neredeyim?" to VoiceCommand.Locate,
            "Hedefime ne kadar kaldı?" to VoiceCommand.Distance,
            "Bir sonraki dönüşüm ne zaman?" to VoiceCommand.NextTurn,
            "Navigasyonu başlat." to VoiceCommand.Start,
            "Navigasyonu durdur." to VoiceCommand.Stop,
            "Bu tarihî eser nedir?" to VoiceCommand.Historic,
            "Bulunduğum yerde ne var?" to VoiceCommand.Surroundings,
            "Seslendirmeyi aç." to VoiceCommand.Speech(true),
            "Seslendirmeyi kapat." to VoiceCommand.Speech(false),
            "Daha yavaş konuş." to VoiceCommand.Speed(false),
            "Daha hızlı konuş." to VoiceCommand.Speed(true),
            "Yardım et." to VoiceCommand.Help,
            "Beni Ulu Camii'ne götür." to VoiceCommand.Destination("Ulu Camii"),
            "Çifte Minareli Medrese'ye gitmek istiyorum" to VoiceCommand.Destination("Çifte Minareli Medrese"),
            "Ulu Camii için rota oluştur" to VoiceCommand.Destination("ulu camii"),
            "Haritada Ulu Camii'yi seç." to VoiceCommand.Destination("Ulu Camii", start = false),
            "Kayıtlı rotalarımı oku." to VoiceCommand.ReadSavedRoutes,
            "Kayıtlı rotalarım neler?" to VoiceCommand.ReadSavedRoutes,
            "Kayıtlı rotalar" to VoiceCommand.ReadSavedRoutes,
            "Üniversite rotasını başlat." to VoiceCommand.StartSavedRoute("universite"),
            "Kayıtlı rotaları oku dediğimizde" to VoiceCommand.ReadSavedRoutes,
            "Kayısılar otolarımı oku" to VoiceCommand.ReadSavedRoutes,
            "Seyit rotayı kaydet" to VoiceCommand.SaveRoute,
            "Rotayı kaydet" to VoiceCommand.SaveRoute,
            "Eve git" to VoiceCommand.StartSavedRoute("ev"),
            "Birinciyi başlat." to VoiceCommand.Choice(1),
            "İkinci rotayı başlat" to VoiceCommand.Choice(2),
            "3" to VoiceCommand.Choice(3),
            "Üçüncü" to VoiceCommand.Choice(3),
            "Dört numarayı seç" to VoiceCommand.Choice(4),
            "Bastona bağlan." to VoiceCommand.Cane(CaneAction.CONNECT),
            "Baston bağlantısını kes." to VoiceCommand.Cane(CaneAction.DISCONNECT),
            "Bastonu sustur." to VoiceCommand.Cane(CaneAction.MUTE),
            "Baston sesini aç." to VoiceCommand.Cane(CaneAction.UNMUTE),
            "Düşme uyarısını kapat." to VoiceCommand.Cane(CaneAction.CLEAR_FALL),
            "Baston durumu." to VoiceCommand.Cane(CaneAction.STATUS),
            "Çifte Minareli Medrese'ye git." to VoiceCommand.Destination("Çifte Minareli Medrese"),
        )
        cases.forEach { (text, expected) -> assertEquals(text, expected, VoiceCommandRouter.parse(text)) }
        listOf("Bugün hava çok güzel", "Görüntünün solunda sandalye var.", "Dikkat, önünüzde 14 santimetre mesafede engel var.",
            "2 kayıtlı rotanız var.", "45").forEach { assertNull(it, VoiceCommandRouter.parse(it)) }
        assertTrue(VoiceCommandRouter.soundsLikeNavigation("rotamı aç bakalım"))
        assertFalse(VoiceCommandRouter.soundsLikeNavigation("Bugün hava çok güzel"))
        assertNull(VoiceCommandRouter.parse("Son kamera karesinde model bir tespit üretmedi."))
    }

    @Test fun listeningRequiresForegroundAndPausesForPlaybackAndCommandProcessing() {
        val policy = ListeningPolicy()
        policy.foreground = true
        assertFalse(policy.canListen)
        policy.permitted = true
        assertTrue(policy.canListen)
        policy.playing = true
        policy.occupied = true
        assertFalse(policy.canListen)
        policy.playing = false
        assertFalse(policy.canListen)
        policy.occupied = false
        assertTrue(policy.canListen)
        policy.foreground = false
        assertFalse(policy.canListen)
    }

    @Test fun recognitionBackoffIsBoundedAndResetsOnNormalSilence() {
        val policy = ListeningPolicy()
        assertEquals(1_000L, policy.retryDelay(true))
        assertEquals(2_000L, policy.retryDelay(true))
        repeat(12) { assertTrue(policy.retryDelay(true) <= 30_000L) }
        assertEquals(500L, policy.retryDelay(false))
        assertEquals(1_000L, policy.retryDelay(true))
    }

    @Test fun scanUsesFreshFramesAndReportsUnverifiedLabelsWithoutDistances() {
        val raw = ObjectDetection(0, .98f, BoundingBox(.1f, .2f, .5f, .6f), "class_0")
        val result = DetectionResult(listOf(raw), 512, 512, 0, 50)
        val fresh = DetectionVoiceResponse.describe(result, 1_000_000_000L, 3_000_000_000L)
        assertTrue(fresh.contains("class_0"))
        assertTrue(fresh.contains("doğrulanmayı bekliyor"))
        assertFalse(fresh.contains("metre"))
        val stale = DetectionVoiceResponse.describe(result, 1_000_000_000L, 7_000_000_000L)
        assertFalse(stale.contains("class_0"))
        assertTrue(stale.contains("güncel"))
        val chair = raw.copy(classId = 2, displayName = "sandalye", labelVerified = true)
        val known = result.copy(detections = listOf(chair, chair, chair.copy(classId = 1, displayName = "masa")))
        assertEquals("Kamerada 2 sandalye, 1 masa görünüyor.", DetectionVoiceResponse.describe(known, 1_000_000_000L, 2_000_000_000L))
        assertTrue(DetectionVoiceResponse.describe(result.copy(detections = emptyList()), 1L, 2L).contains("Başka engeller olabilir"))
    }
}
