package app.isle.events

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import app.isle.core.SystemAlert.Ringer.Mode
import app.isle.overlay.content.QuickToggles

/** Flashlight and ringer: their current state, and the means to change it. */
class DeviceToggles(private val context: Context) : QuickToggles {

    private val camera = context.getSystemService(CameraManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var torchId: String? = null
    private var running = false

    override var flashlightOn by mutableStateOf(false)
        private set
    override var ringer by mutableStateOf(readRinger())
        private set

    /** Called with every change after [start], but not with the state found at that moment. */
    var onFlashlight: (Boolean) -> Unit = {}
    var onRinger: (Mode) -> Unit = {}

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId != torchId) return
            val changed = enabled != flashlightOn
            flashlightOn = enabled
            if (changed) onFlashlight(enabled)
        }
    }

    private val ringerReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context, intent: Intent) {
            val next = readRinger()
            if (next == ringer) return
            ringer = next
            onRinger(next)
        }
    }

    fun start() {
        if (running) return
        running = true
        torchId = findTorch()
        camera?.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
        ringer = readRinger()
        ContextCompat.registerReceiver(
            context,
            ringerReceiver,
            IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    fun stop() {
        if (!running) return
        running = false
        camera?.unregisterTorchCallback(torchCallback)
        context.unregisterReceiver(ringerReceiver)
    }

    /** @return false when there is no flash or another app is using the camera. */
    fun toggleFlashlight(): Boolean {
        val id = torchId ?: return false
        return try {
            camera.setTorchMode(id, !flashlightOn)
            true
        } catch (_: CameraAccessException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    /** Back and forth between sound and vibrate. Silent mode, set elsewhere, goes back to sound. */
    fun cycleRinger(): Boolean = setRinger(if (readRinger() == Mode.SOUND) Mode.VIBRATE else Mode.SOUND)

    fun setRinger(mode: Mode): Boolean {
        return try {
            audio.ringerMode = when (mode) {
                Mode.SOUND -> AudioManager.RINGER_MODE_NORMAL
                Mode.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
                Mode.SILENT -> AudioManager.RINGER_MODE_SILENT
            }
            // Android 17 may ignore the request without an error.
            readRinger() == mode
        } catch (_: SecurityException) {
            false
        }
    }

    private fun readRinger(): Mode = when (audio.ringerMode) {
        AudioManager.RINGER_MODE_SILENT -> Mode.SILENT
        AudioManager.RINGER_MODE_VIBRATE -> Mode.VIBRATE
        else -> Mode.SOUND
    }

    private fun findTorch(): String? = try {
        camera?.cameraIdList?.firstOrNull { id ->
            val traits = camera.getCameraCharacteristics(id)
            traits.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                traits.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }
    } catch (_: CameraAccessException) {
        null
    }
}
