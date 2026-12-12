package com.smartcane.app.presentation.home

import com.smartcane.app.core.common.IdGenerator
import com.smartcane.app.core.common.TimeProvider
import com.smartcane.app.data.repository.PrototypeWalkSessionRepository
import com.smartcane.app.data.repository.StageOneSystemStatusRepository
import com.smartcane.app.data.detection.DetectionRuntimeStatusStore
import com.smartcane.app.domain.model.ModuleState
import com.smartcane.app.domain.model.WalkSessionState
import com.smartcane.app.domain.repository.WalkSessionRepository
import com.smartcane.app.domain.usecase.ObserveAppStatusUseCase
import com.smartcane.app.domain.usecase.StartWalkSessionUseCase
import com.smartcane.app.domain.usecase.StopWalkSessionUseCase
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val time = object : TimeProvider { override fun nowMillis() = 1_000L }
    private val ids = object : IdGenerator { override fun newId() = "session-1" }

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(walk: WalkSessionRepository = PrototypeWalkSessionRepository(time, ids)): HomeViewModel {
        val system = StageOneSystemStatusRepository()
        return HomeViewModel(
            ObserveAppStatusUseCase(system, walk),
            StartWalkSessionUseCase(walk),
            StopWalkSessionUseCase(walk),
            DetectionRuntimeStatusStore(),
        )
    }

    @Test
    fun `stage one never reports hardware as connected`() = runTest(dispatcher) {
        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }
        val s = vm.uiState.value
        assertEquals(ModuleState.NotImplemented(2), s.cane)
        assertEquals(ModuleState.NotImplemented(3), s.camera)
        assertEquals(ModuleState.NotImplemented(4), s.ai)
        assertEquals(ModuleState.NotImplemented(6), s.gps)
        listOf(s.cane, s.camera, s.ai, s.gps).forEach { assertFalse(it is ModuleState.Active) }
    }

    @Test
    fun `start then stop walk toggles prototype session`() = runTest(dispatcher) {
        val vm = viewModel()
        backgroundScope.launch { vm.uiState.collect {} }
        assertFalse(vm.uiState.value.isWalkActive)

        vm.onAction(HomeAction.StartWalk)
        advanceUntilIdle()
        val active = vm.uiState.value
        assertTrue(active.isWalkActive)
        assertTrue("Oturum prototip olarak işaretlenmeli", active.isWalkPrototype)
        assertEquals("session-1", (active.walk as WalkSessionState.Active).session.sessionId)

        vm.onAction(HomeAction.StopWalk)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isWalkActive)
        assertFalse(vm.uiState.value.isWalkActionInProgress)
    }

    @Test
    fun `failed start exposes error and it can be dismissed`() = runTest(dispatcher) {
        val walk = mockk<WalkSessionRepository>()
        every { walk.state } returns MutableStateFlow(WalkSessionState.Idle)
        coEvery { walk.start() } returns Result.failure(IllegalStateException("izin yok"))
        val vm = viewModel(walk)
        backgroundScope.launch { vm.uiState.collect {} }

        vm.onAction(HomeAction.StartWalk)
        advanceUntilIdle()
        assertEquals("izin yok", vm.uiState.value.errorMessage)
        assertFalse(vm.uiState.value.isWalkActive)

        vm.onAction(HomeAction.DismissError)
        assertEquals(null, vm.uiState.value.errorMessage)
    }
}
