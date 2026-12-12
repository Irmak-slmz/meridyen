package com.smartcane.app.domain.model

/**
 * Bir sistem modülünün (baston, kamera, yapay zekâ, GPS, ses) genel durumu.
 *
 * Domain katmanında Android bağımlılığı yoktur. Sunum katmanı bu durumu
 * metin + şekil ile gösterir; durum hiçbir zaman yalnızca renkle bildirilmez.
 */
sealed interface ModuleState {
    /** Modül henüz geliştirilmedi. [stage]: modülün geliştirileceği aşama. */
    data class NotImplemented(val stage: Int) : ModuleState

    /** Modül mevcut ama kapalı / bağlı değil. */
    data object Inactive : ModuleState

    /** Bağlanıyor, yükleniyor, taranıyor vb. */
    data object InProgress : ModuleState

    /** Modül gerçekten çalışıyor (yalnızca doğrulanmış durumlarda kullanılır). */
    data object Active : ModuleState

    /** Modül hata durumunda. */
    data class Error(val reason: String) : ModuleState
}
