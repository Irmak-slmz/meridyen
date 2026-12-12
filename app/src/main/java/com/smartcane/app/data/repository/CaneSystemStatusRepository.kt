package com.smartcane.app.data.repository

import com.smartcane.app.data.ble.CaneConnectionState
import com.smartcane.app.data.ble.SmartCaneBleClient
import com.smartcane.app.domain.model.ModuleState
import com.smartcane.app.domain.repository.SystemStatusRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Baston durumunu gerçek BLE bağlantısından alır; diğer modüller Aşama 1 kaynağında kalır. */
@Singleton
class CaneSystemStatusRepository @Inject constructor(
    stageOne: StageOneSystemStatusRepository,
    bleClient: SmartCaneBleClient,
) : SystemStatusRepository by stageOne {
    override val caneState: StateFlow<ModuleState> = bleClient.telemetry
        .map { it.connectionState.toModuleState() }
        .stateIn(CoroutineScope(SupervisorJob() + Dispatchers.Default), SharingStarted.Eagerly, ModuleState.Inactive)
}

internal fun CaneConnectionState.toModuleState(): ModuleState = when (this) {
    is CaneConnectionState.Connected -> ModuleState.Active
    CaneConnectionState.Scanning, is CaneConnectionState.Connecting -> ModuleState.InProgress
    CaneConnectionState.Disconnected -> ModuleState.Inactive
    CaneConnectionState.PermissionRequired -> ModuleState.Error("Bluetooth izni gerekli")
    CaneConnectionState.BluetoothDisabled -> ModuleState.Error("Bluetooth kapalı")
    is CaneConnectionState.Error -> ModuleState.Error(message)
}
