package com.smartcane.app.domain.usecase

import com.smartcane.app.domain.model.DetectionResult

object DetectionVoiceResponse {
    fun describe(result: DetectionResult?, capturedAtNanos: Long?, nowNanos: Long): String {
        if (result == null || capturedAtNanos == null || nowNanos - capturedAtNanos !in 0..5_000_000_000L) {
            return "Kameradan henüz güncel bir model sonucu alınamadı."
        }
        if (result.detections.isEmpty()) {
            return "Kamerada masa, sandalye veya çöp kutusu görünmüyor. Başka engeller olabilir."
        }
        val known = result.detections.filter { it.labelVerified }.groupingBy { it.displayName }.eachCount()
        val unverified = result.detections.filterNot { it.labelVerified }
        val verifiedText = known.takeIf { it.isNotEmpty() }?.entries
            ?.joinToString(", ") { (name, count) -> "$count $name" }?.let { "Kamerada $it görünüyor." }
        val rawText = unverified.takeIf { it.isNotEmpty() }
            ?.mapNotNull { it.displayName?.takeIf(RAW_LABEL::matches) }?.distinct()?.sorted()
            ?.joinToString(", ")?.let { ids ->
                val suffix = if (ids.isBlank()) "" else " Model etiketleri: $ids."
                "${unverified.size} tespit için sınıf adı doğrulanmayı bekliyor.$suffix"
            }
        return listOfNotNull(verifiedText, rawText).joinToString(" ")
    }

    private val RAW_LABEL = Regex("class_[0-9]+")
}
