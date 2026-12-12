package com.smartcane.app.di

import com.smartcane.app.data.repository.JsonSavedRouteRepository
import com.smartcane.app.domain.repository.SavedRouteRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class NavigationModule {
    @Binds @Singleton abstract fun bindSavedRouteRepository(impl: JsonSavedRouteRepository): SavedRouteRepository
}
