package com.smartcane.app.core.common

import javax.inject.Inject

/** Test edilebilirlik için saat soyutlaması. */
interface TimeProvider {
    fun nowMillis(): Long
}

class SystemTimeProvider @Inject constructor() : TimeProvider {
    override fun nowMillis(): Long = System.currentTimeMillis()
}

/** Benzersiz kimlik üretimi soyutlaması. */
interface IdGenerator {
    fun newId(): String
}

class UuidIdGenerator @Inject constructor() : IdGenerator {
    override fun newId(): String = java.util.UUID.randomUUID().toString()
}
