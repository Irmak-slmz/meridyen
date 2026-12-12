package com.smartcane.app.data.detection

import android.content.Context
import android.content.res.AssetManager
import androidx.annotation.VisibleForTesting
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidModelAssetSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : ModelAssetSource {
    override fun mapModel(): MappedByteBuffer? = try {
        context.assets.openFd(MODEL_ASSET).use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                channel.map(FileChannel.MapMode.READ_ONLY, descriptor.startOffset, descriptor.declaredLength)
            }
        }
    } catch (_: FileNotFoundException) {
        null
    }

    companion object {
        const val MODEL_ASSET = DemoModelConfig.MODEL_ASSET
    }
}

