package com.smartcane.app.data.repository

import com.smartcane.app.domain.model.ModuleState
import com.smartcane.app.domain.repository.SystemStatusRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Aşama 1 uygulaması: Hiçbir donanım/servis entegrasyonu yoktur.
 * Her modül dürüstçe "henüz geliştirilmedi" ve geliştirileceği aşama ile bildirilir.
 * İlgili aşamalarda her akış gerçek veri kaynağına (BleRepository, CameraRepository...) bağlanacaktır.
 */
@Singleton
class StageOneSystemStatusRepository @Inject constructor() : SystemStatusRepository {
    override val caneState: StateFlow<ModuleState> =
        MutableStateFlow<ModuleState>(ModuleState.NotImplemented(stage = 2)).asStateFlow()
    override val cameraState: StateFlow<ModuleState> =
        MutableStateFlow<ModuleState>(ModuleState.NotImplemented(stage = 3)).asStateFlow()
    override val aiState: StateFlow<ModuleState> =
        MutableStateFlow<ModuleState>(ModuleState.NotImplemented(stage = 4)).asStateFlow()
    override val gpsState: StateFlow<ModuleState> =
        MutableStateFlow<ModuleState>(ModuleState.NotImplemented(stage = 6)).asStateFlow()
    override val speechState: StateFlow<ModuleState> =
        MutableStateFlow<ModuleState>(ModuleState.NotImplemented(stage = 6)).asStateFlow()
}
