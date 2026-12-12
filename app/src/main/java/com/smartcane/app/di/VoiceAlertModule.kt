package com.smartcane.app.di

import com.smartcane.app.data.detection.TextToSpeechVoiceAlertManager
import com.smartcane.app.data.detection.VoiceAlertManager
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent
import dagger.hilt.android.scopes.ViewModelScoped

@Module
@InstallIn(ViewModelComponent::class)
abstract class VoiceAlertModule {
    @Binds
    @ViewModelScoped
    abstract fun bindVoiceAlertManager(impl: TextToSpeechVoiceAlertManager): VoiceAlertManager
}
