package com.smartcane.app.di

import com.smartcane.app.data.detection.AndroidModelAssetSource
import com.smartcane.app.data.detection.YoloOnnxObjectDetector
import com.smartcane.app.data.detection.ModelAssetSource
import com.smartcane.app.data.detection.ObjectDetector
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DetectionModule {
    @Binds @Singleton abstract fun bindModelAssetSource(impl: AndroidModelAssetSource): ModelAssetSource
    @Binds @Singleton abstract fun bindObjectDetector(impl: YoloOnnxObjectDetector): ObjectDetector
}

