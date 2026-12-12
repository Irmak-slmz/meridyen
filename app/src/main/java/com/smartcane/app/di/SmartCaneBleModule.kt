package com.smartcane.app.di

import com.akillibaston.domain.nav.NavPriority
import com.smartcane.app.data.caption.Caption
import com.smartcane.app.data.navigation.NavigationVoiceManager
import com.smartcane.app.domain.ble.CaneAlertPriority
import com.smartcane.app.domain.ble.MeridyenFeedbackBridge
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SmartCaneBleModule {
    /** NavigationVoiceManager, FeedbackArbiter kuyruğunu ve GlobalCaptionManager'ı birlikte yürütür. */
    @Provides
    @Singleton
    fun provideMeridyenFeedbackBridge(audio: NavigationVoiceManager) = MeridyenFeedbackBridge { event ->
        audio.submit(Caption(event.messageTr, priority = event.priority.toNavPriority()))
    }
}

internal fun CaneAlertPriority.toNavPriority(): NavPriority = when (this) {
    CaneAlertPriority.CRITICAL -> NavPriority.P0_ESP32_CRITICAL
    CaneAlertPriority.HIGH -> NavPriority.P1_NEAR_OBSTACLE
    CaneAlertPriority.NORMAL -> NavPriority.P5_SCREEN
}
