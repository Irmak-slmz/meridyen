package com.smartcane.app.domain

import com.smartcane.app.core.common.IdGenerator
import com.smartcane.app.core.common.TimeProvider
import com.smartcane.app.data.repository.PrototypeWalkSessionRepository
import com.smartcane.app.domain.model.BoundingBox
import com.smartcane.app.domain.model.SessionStatus
import com.smartcane.app.domain.model.WalkSession
import com.smartcane.app.domain.model.WalkSessionState
import com.smartcane.app.domain.model.Warning
import com.smartcane.app.domain.model.WarningPriority
import com.smartcane.app.domain.model.WarningSource
import com.smartcane.app.domain.model.WarningType
import com.smartcane.app.domain.usecase.StartWalkSessionUseCase
import com.smartcane.app.domain.usecase.StopWalkSessionUseCase
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainAndRepositoryTest {

    private var clock = 10_000L
    private var counter = 0
    private val time = object : TimeProvider { override fun nowMillis() = clock }
    private val ids = object : IdGenerator { override fun newId() = "id-${++counter}" }

    @Test
    fun `starting twice keeps the same session`() = runTest {
        val repo = PrototypeWalkSessionRepository(time, ids)
        val start = StartWalkSessionUseCase(repo)
        start()
        val first = repo.state.value
        clock += 5_000
        start()
        assertSame(first, repo.state.value)
        assertEquals(1, counter)
    }

    @Test
    fun `stop when idle is a no-op success`() = runTest {
        val repo = PrototypeWalkSessionRepository(time, ids)
        assertTrue(StopWalkSessionUseCase(repo)().isSuccess)
        assertEquals(WalkSessionState.Idle, repo.state.value)
    }

    @Test
    fun `session duration uses end time or now and never negative`() {
        val active = WalkSession("a", startTime = 1_000, sessionStatus = SessionStatus.ACTIVE)
        assertEquals(4_000, active.durationMillis(now = 5_000))
        assertEquals(0, active.durationMillis(now = 500))
        val done = active.copy(endTime = 3_000, sessionStatus = SessionStatus.COMPLETED)
        assertEquals(2_000, done.durationMillis(now = 99_999))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `invalid bounding box is rejected`() {
        BoundingBox(left = 0.8f, top = 0.1f, right = 0.2f, bottom = 0.5f)
    }

    @Test
    fun `warning expiry`() {
        val w = Warning("w", WarningType.CONNECTION, "Baston bağlantısı koptu", WarningPriority.HIGH,
            WarningSource.SYSTEM, timestamp = 0, expirationTime = 3_000)
        assertFalse(w.isExpired(2_999))
        assertTrue(w.isExpired(3_000))
    }
}
