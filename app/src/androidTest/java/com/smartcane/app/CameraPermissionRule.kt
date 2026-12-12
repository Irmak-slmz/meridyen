package com.smartcane.app

import android.Manifest
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource

/** Keep camera and microphone permission dialogs from interrupting MainActivity tests. */
class CameraPermissionRule : ExternalResource() {
    override fun before() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appId = instrumentation.targetContext.packageName
        for (permission in listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) {
            val command = instrumentation.uiAutomation.executeShellCommand("pm grant $appId $permission")
            ParcelFileDescriptor.AutoCloseInputStream(command).use { it.readBytes() }
        }
    }
}
