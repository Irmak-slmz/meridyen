package com.smartcane.app.domain.model

/** Stable model label mapping. IDs must match the trained SmartCane model exactly. */
enum class DetectionClass(val id: Int, val modelLabel: String) {
    PERSON(0, "person"),
    CAR(1, "car"),
    BICYCLE(2, "bicycle"),
    MOTORCYCLE(3, "motorcycle"),
    BOLLARD(4, "bollard"),
    TRASH_BIN(5, "trash_bin"),
    POLE(6, "pole");

    companion object {
        private val byId = entries.associateBy(DetectionClass::id)
        fun fromId(id: Int): DetectionClass? = byId[id]
    }
}
