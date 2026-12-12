package com.smartcane.app.data.detection

import com.smartcane.app.domain.model.BoundingBox

data class DetectionCandidate(val classId: Int, val confidence: Float, val box: BoundingBox) {
    init { require(classId >= 0 && confidence.isFinite() && confidence in 0f..1f) }
}

object NonMaximumSuppression {
    fun apply(candidates: List<DetectionCandidate>, iouThreshold: Float): List<DetectionCandidate> {
        require(iouThreshold in 0f..1f)
        val kept = mutableListOf<DetectionCandidate>()
        candidates.groupBy(DetectionCandidate::classId).values.forEach { classCandidates ->
            val remaining = classCandidates.sortedByDescending(DetectionCandidate::confidence).toMutableList()
            while (remaining.isNotEmpty()) {
                val best = remaining.removeAt(0)
                kept += best
                remaining.removeAll { intersectionOverUnion(best.box, it.box) > iouThreshold }
            }
        }
        return kept.sortedByDescending(DetectionCandidate::confidence)
    }

    private fun intersectionOverUnion(a: BoundingBox, b: BoundingBox): Float {
        val left = maxOf(a.left, b.left)
        val top = maxOf(a.top, b.top)
        val right = minOf(a.right, b.right)
        val bottom = minOf(a.bottom, b.bottom)
        val intersection = (right - left).coerceAtLeast(0f) * (bottom - top).coerceAtLeast(0f)
        val areaA = (a.right - a.left) * (a.bottom - a.top)
        val areaB = (b.right - b.left) * (b.bottom - b.top)
        val union = areaA + areaB - intersection
        return if (union > 0f) intersection / union else 0f
    }
}
