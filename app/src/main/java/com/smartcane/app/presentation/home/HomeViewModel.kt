package com.smartcane.app.presentation.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartcane.app.data.detection.DetectionRuntimeStatusStore
import com.smartcane.app.domain.model.AppStatus
import com.smartcane.app.domain.model.ModuleState
import com.smartcane.app.domain.model.WalkSessionState
import com.smartcane.app.domain.usecase.ObserveAppStatusUseCase
import com.smartcane.app.domain.usecase.StartWalkSessionUseCase
import com.smartcane.app.domain.usecase.StopWalkSessionUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Ana ekranın tek, değişmez UI durumu. */
data class HomeUiState(
    val cane: ModuleState = ModuleState.InProgress,
    val camera: ModuleState = ModuleState.InProgress,
    val ai: ModuleState = ModuleState.InProgress,
    val gps: ModuleState = ModuleState.InProgress,
    val walk: WalkSessionState = WalkSessionState.Idle,
    val isWalkActionInProgress: Boolean = false,
    val errorMessage: String? = null,
) {
    val isWalkActive: Boolean get() = walk is WalkSessionState.Active
    val isWalkPrototype: Boolean get() = (walk as? WalkSessionState.Active)?.isPrototype == true
}

sealed interface HomeAction {
    data object StartWalk : HomeAction
    data object StopWalk : HomeAction
    data object DismissError : HomeAction
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    observeAppStatus: ObserveAppStatusUseCase,
    private val startWalk: StartWalkSessionUseCase,
    private val stopWalk: StopWalkSessionUseCase,
    detectionRuntimeStatus: DetectionRuntimeStatusStore,
) : ViewModel() {

    private data class Transient(val busy: Boolean = false, val error: String? = null)

    private val transient = MutableStateFlow(Transient())

    val uiState: StateFlow<HomeUiState> =
        combine(observeAppStatus(), transient, detectionRuntimeStatus.status) { status: AppStatus, t, runtime ->
            HomeUiState(
                cane = status.caneConnectionState,
                camera = runtime.camera,
                ai = runtime.ai,
                gps = status.gpsState,
                walk = status.walkSessionState,
                isWalkActionInProgress = t.busy,
                errorMessage = t.error,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun onAction(action: HomeAction) {
        when (action) {
            HomeAction.StartWalk -> runWalkAction { startWalk() }
            HomeAction.StopWalk -> runWalkAction { stopWalk() }
            HomeAction.DismissError -> transient.value = transient.value.copy(error = null)
        }
    }

    private fun runWalkAction(block: suspend () -> Result<Unit>) {
        if (transient.value.busy) return
        viewModelScope.launch {
            transient.value = Transient(busy = true)
            val result = block()
            transient.value = Transient(busy = false, error = result.exceptionOrNull()?.message)
        }
    }
}
