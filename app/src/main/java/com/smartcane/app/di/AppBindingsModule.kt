package com.smartcane.app.di

import com.smartcane.app.core.common.IdGenerator
import com.smartcane.app.core.common.SystemTimeProvider
import com.smartcane.app.core.common.TimeProvider
import com.smartcane.app.core.common.UuidIdGenerator
import com.smartcane.app.data.repository.PrototypeWalkSessionRepository
import com.smartcane.app.data.repository.CaneSystemStatusRepository
import com.smartcane.app.domain.repository.SystemStatusRepository
import com.smartcane.app.domain.repository.WalkSessionRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class AppBindingsModule {
    @Binds abstract fun bindTime(impl: SystemTimeProvider): TimeProvider
    @Binds abstract fun bindIds(impl: UuidIdGenerator): IdGenerator
    @Binds abstract fun bindSystemStatus(impl: CaneSystemStatusRepository): SystemStatusRepository
    @Binds abstract fun bindWalkSession(impl: PrototypeWalkSessionRepository): WalkSessionRepository
}
