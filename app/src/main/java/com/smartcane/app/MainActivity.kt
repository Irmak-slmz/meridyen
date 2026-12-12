package com.smartcane.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.akillibaston.domain.nav.NavPriority
import com.smartcane.app.data.ble.BlePermissionHelper
import com.smartcane.app.data.ble.SmartCaneBleClient
import com.smartcane.app.data.camera.CameraXSession
import com.smartcane.app.data.caption.Caption
import com.smartcane.app.data.caption.CaptionSpeed
import com.smartcane.app.data.navigation.NavigationVoiceManager
import com.smartcane.app.data.speech.ForegroundSpeechRecognizer
import com.smartcane.app.domain.ble.SmartCaneFeedbackCoordinator
import com.smartcane.app.domain.ble.SmartCaneVoiceCommandHandler
import com.smartcane.app.domain.usecase.CaneAction
import com.smartcane.app.domain.usecase.DetectionVoiceResponse
import com.smartcane.app.domain.usecase.VoiceCommand
import com.smartcane.app.domain.usecase.VoiceCommandRouter
import com.smartcane.app.presentation.detection.DetectionViewModel
import com.smartcane.app.presentation.navigation.MapViewModel
import com.smartcane.app.presentation.navigation.SmartCaneNavHost
import com.smartcane.app.presentation.theme.SmartCaneTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var audio: NavigationVoiceManager
    @Inject lateinit var cane: SmartCaneBleClient
    @Inject lateinit var caneFeedback: SmartCaneFeedbackCoordinator
    @Inject lateinit var caneCommands: SmartCaneVoiceCommandHandler
    internal val detection by viewModels<DetectionViewModel>()
    internal val map by viewModels<MapViewModel>()
    private lateinit var preview: PreviewView
    private lateinit var recognizer: ForegroundSpeechRecognizer
    private val assistantSettings by lazy { getSharedPreferences("voice-assistant", MODE_PRIVATE) }
    private var camera: CameraXSession? = null
    private var cameraEnabled = true
    private var resumed = false
    private var restoreTracking = false
    private var commandJob: Job? = null
    private var pendingLocation: VoiceCommand? = null
    private var locationResult: Boolean? = null

    private val mediaPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (resumed) resumeMedia()
    }
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        locationResult = hasLocation()
        if (resumed) finishLocationRequest()
    }

    private val canePermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // İzin verilmediyse istemci PermissionRequired durumunu yayınlar.
        reply(caneCommands.execute(CaneAction.CONNECT))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraEnabled = savedInstanceState?.getBoolean("cameraEnabled") ?: true
        restoreTracking = savedInstanceState?.getBoolean("trackingActive") ?: false
        preview = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        recognizer = ForegroundSpeechRecognizer(
            this, { audio.setUserSpeaking(true) }, { audio.setUserSpeaking(false) }, ::hear,
        )
        audio.onPlayback = recognizer::playing
        audio.onAccessibleAnnouncement = recognizer::accessibilityAnnouncement
        recognizer.allowOnline(assistantSettings.getBoolean("online", false))
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        caneFeedback.startObserving()
        setContent {
            SmartCaneTheme {
                SmartCaneNavHost(
                    audio = audio,
                    detection = detection,
                    preview = preview,
                    startCamera = ::requestCamera,
                    stopCamera = { cameraEnabled = false; closeCamera() },
                    microphone = recognizer.state,
                    map = map,
                    connectCane = ::connectCane,
                    onlineInitial = assistantSettings.getBoolean("online", false),
                    setOnline = { enabled ->
                        assistantSettings.edit().putBoolean("online", enabled).apply()
                        recognizer.allowOnline(enabled)
                    },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (cane.autoConnect) cane.startConnection()
    }

    override fun onStop() {
        if (!isChangingConfigurations) cane.suspendConnection()
        super.onStop()
    }

    override fun onPostResume() {
        super.onPostResume()
        resumed = true
        audio.setForeground(true)
        resumeMedia()
        if (restoreTracking && hasLocation()) map.setTracking(true)
        restoreTracking = false
        finishLocationRequest()
        val missing = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .filterNot(::hasPermission)
        if (missing.isNotEmpty() && !assistantSettings.getBoolean("permissionsRequested", false)) {
            assistantSettings.edit().putBoolean("permissionsRequested", true).apply()
            mediaPermission.launch(missing.toTypedArray())
        }
    }

    override fun onPause() {
        resumed = false
        recognizer.foreground(false, permitted = false)
        audio.setForeground(false)
        commandJob?.cancel()
        closeCamera()
        restoreTracking = map.state.value.trackingActive
        if (restoreTracking) map.setTracking(false)
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("cameraEnabled", cameraEnabled)
        outState.putBoolean("trackingActive", restoreTracking || map.state.value.trackingActive)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        recognizer.close()
        audio.onPlayback = null
        audio.onAccessibleAnnouncement = null
        super.onDestroy()
    }

    private fun hasPermission(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasLocation() = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) ||
        hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun resumeMedia() {
        recognizer.foreground(true, hasPermission(Manifest.permission.RECORD_AUDIO))
        val allowed = hasPermission(Manifest.permission.CAMERA)
        if (camera == null) detection.onPermissionResult(allowed)
        if (cameraEnabled && allowed) startCamera()
    }

    private fun connectCane() {
        if (BlePermissionHelper.hasAllPermissions(this)) reply(caneCommands.execute(CaneAction.CONNECT))
        else canePermission.launch(BlePermissionHelper.requiredPermissions())
    }

    private fun requestCamera() {
        cameraEnabled = true
        if (hasPermission(Manifest.permission.CAMERA)) {
            detection.onPermissionResult(true)
            startCamera()
        } else mediaPermission.launch(arrayOf(Manifest.permission.CAMERA))
    }

    private fun startCamera() {
        if (!resumed || camera != null) return
        detection.onCameraStartRequested()
        camera = CameraXSession(this, this, preview, detection::onFrame, detection::onCameraStarted) { error ->
            camera?.close()
            camera = null
            detection.onCameraError(error)
        }
    }

    internal fun closeCamera() {
        val session = camera ?: return
        camera = null
        session.close()
        detection.onCameraStopped()
    }

    /** Tanıyıcının seçeneklerinden ilk anlaşılanı yürütür. */
    internal fun hear(alternatives: List<String>) {
        val command = alternatives.firstOrNull { VoiceCommandRouter.parse(it) != null }
        if (command != null) acceptCommand(command)
        else if (resumed && alternatives.any(VoiceCommandRouter::soundsLikeNavigation)) {
            reply("“${alternatives.first()}” komutunu anlayamadım. Yer adından sonra git deyin ya da kayıtlı rotalarımı oku deyin.")
        }
    }

    internal fun acceptCommand(text: String) {
        if (!resumed) return
        when (val command = VoiceCommandRouter.parse(text)) {
            null -> Unit
            VoiceCommand.Scan -> {
                val snapshot = detection.uiState.value
                reply(DetectionVoiceResponse.describe(snapshot.latestResult, snapshot.latestResultNanos, System.nanoTime()))
            }
            VoiceCommand.Replay -> audio.replay()
            is VoiceCommand.Speech -> {
                audio.updatePreferences { it.copy(automatic = command.enabled) }
                reply(if (command.enabled) "Seslendirme açık." else "Seslendirme kapalı.")
            }
            is VoiceCommand.Speed -> {
                val speed = if (command.faster) CaptionSpeed.FAST else CaptionSpeed.SLOW
                audio.updatePreferences { it.copy(speed = speed) }
                reply(if (command.faster) "Seslendirme hızı artırıldı." else "Seslendirme hızı azaltıldı.")
            }
            VoiceCommand.Help -> reply(
                "Önümde ne var, neredeyim, hedefime ne kadar kaldı veya bu tarihî eser nedir diyebilirsiniz. " +
                    "Hedef seçmek için yer adından sonra git deyin; rota başlar. Kayıtlı rotalarımı oku da diyebilirsiniz. Açıklamayı tekrar et komutu son yanıtı okur. " +
                    "Baston için bastona bağlan veya baston durumu diyebilirsiniz.",
            )
            VoiceCommand.Stop -> map.stop(::reply)
            VoiceCommand.ReadSavedRoutes -> runMapCommand(command)
            is VoiceCommand.Choice -> if (map.hasChoices()) withLocation(command)
            is VoiceCommand.Cane ->
                if (command.action == CaneAction.CONNECT) connectCane() else reply(caneCommands.execute(command.action))
            else -> withLocation(command)
        }
    }

    private fun withLocation(command: VoiceCommand) {
        if (hasLocation()) runMapCommand(command)
        else {
            pendingLocation = command
            locationResult = null
            recognizer.handlingCommand(true)
            locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    private fun finishLocationRequest() {
        val granted = locationResult ?: return
        val command = pendingLocation ?: return
        locationResult = null
        pendingLocation = null
        recognizer.handlingCommand(false)
        if (granted) runMapCommand(command) else reply("Bu komut için konum izni gerekiyor.")
    }

    private fun runMapCommand(command: VoiceCommand) {
        commandJob?.cancel()
        recognizer.handlingCommand(true)
        commandJob = lifecycleScope.launch {
            try {
                if (command != VoiceCommand.ReadSavedRoutes) map.setTracking(true)
                // Rota komutları GPS'i kendileri bekler; mikrofon bu sürede kapalı kalmaz.
                val routing = MapViewModel.isRouteCommand(command)
                withTimeoutOrNull(8_000) {
                    map.state.first { state -> !state.loading && (routing || state.position?.isFresh() == true) }
                }
                if (routing) map.routeCommand(command, ::reply) else reply(map.assistantAnswer(command))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                reply("Harita komutu şu anda tamamlanamadı.")
            } finally {
                recognizer.handlingCommand(false)
            }
        }
    }

    private fun reply(text: String) = audio.submit(Caption(text, priority = NavPriority.P5_SCREEN))
}
