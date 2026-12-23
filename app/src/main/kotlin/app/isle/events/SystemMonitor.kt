package app.isle.events

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import app.isle.R
import app.isle.core.ActivityCommand
import app.isle.core.ActivityContent
import app.isle.core.ActivityTier
import app.isle.core.Lifetime
import app.isle.core.LiveActivity
import app.isle.core.SystemAlert
import app.isle.settings.Alert
import app.isle.settings.IsleSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/**
 * Charging, low battery, Bluetooth audio, ringer and flashlight. Everything here waits for the system
 * to speak up, so it costs nothing in between.
 */
internal class SystemMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val hub: ActivityHub,
    private val toggles: DeviceToggles,
    private val intents: PendingIntents,
    private val settings: () -> IsleSettings,
) : ActivitySource {

    override val prefix = "sys"

    private val battery = context.getSystemService(BatteryManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var charging: Job? = null
    private var started = false

    private val power = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    charging?.cancel()
                    charging = scope.launch {
                        // The estimate needs a moment to settle.
                        delay(CHARGING_SETTLE_MS)
                        post(Alert.CHARGING, SystemAlert.Charging(level(), minutesToFull()))
                    }
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    charging?.cancel()
                    hub.remove(idOf(Alert.CHARGING))
                }
                Intent.ACTION_BATTERY_LOW -> post(Alert.LOW_BATTERY, SystemAlert.LowBattery(level()))
                Intent.ACTION_BATTERY_OKAY -> hub.remove(idOf(Alert.LOW_BATTERY))
            }
        }
    }

    /** Needs no Bluetooth permission: this is about where sound comes out, not about radio links. */
    private val outputs = object : AudioDeviceCallback() {
        /** Everything already connected is reported once at the start, which is no news. */
        private var isFirst = true
        private val connected = HashMap<String, Long>()

        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            val names = added.filter { it.isWireless }.map(::nameOf).distinct()
            val now = SystemClock.elapsedRealtime()
            for (name in names) {
                // One headset arrives as several devices: for music, for calls and for low energy audio.
                val isEcho = now - (connected.put(name, now) ?: -ECHO_MS) < ECHO_MS
                if (!isFirst && !isEcho) post(Alert.BLUETOOTH, SystemAlert.Bluetooth(name, connected = true))
            }
            isFirst = false
        }

        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            val left = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.isWireless }.map(::nameOf)
            for (name in removed.filter { it.isWireless }.map(::nameOf).distinct()) {
                if (name in left || connected.remove(name) == null) continue
                post(Alert.BLUETOOTH, SystemAlert.Bluetooth(name, connected = false))
            }
        }

        fun reset() {
            isFirst = true
            connected.clear()
        }
    }

    fun start() {
        if (started) return
        started = true
        ContextCompat.registerReceiver(
            context,
            power,
            IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction(Intent.ACTION_BATTERY_LOW)
                addAction(Intent.ACTION_BATTERY_OKAY)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        outputs.reset()
        audio.registerAudioDeviceCallback(outputs, Handler(Looper.getMainLooper()))
        // The tiles in the quick actions card show the change themselves.
        toggles.onRinger = { mode -> if (!hub.showsQuickActions) post(Alert.RINGER, SystemAlert.Ringer(mode)) }
        toggles.onFlashlight = { on ->
            if (!on) hub.remove(idOf(Alert.FLASHLIGHT))
            else if (!hub.showsQuickActions) post(Alert.FLASHLIGHT, SystemAlert.Flashlight)
        }
    }

    fun stop() {
        if (!started) return
        started = false
        charging?.cancel()
        context.unregisterReceiver(power)
        audio.unregisterAudioDeviceCallback(outputs)
        toggles.onRinger = {}
        toggles.onFlashlight = {}
        hub.removeAll(prefix)
    }

    private fun idOf(alert: Alert) = "$prefix:${alert.name.lowercase()}"

    private fun post(kind: Alert, alert: SystemAlert) {
        if (kind !in settings().activities.alerts) return
        hub.post(
            LiveActivity(
                id = idOf(kind),
                tier = ActivityTier.SYSTEM,
                content = ActivityContent.System(alert),
                appName = context.getString(R.string.system_name),
                lifetime = Lifetime.Brief(PeekTimes.SYSTEM),
                postedAt = SystemClock.elapsedRealtime(),
            ),
        )
    }

    /** From the broadcast the status bar uses as well, so that both show the same number. */
    private fun level(): Int {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = status?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level < 0 || scale <= 0) 0 else (level * 100 / scale).coerceIn(0, 100)
    }

    private fun minutesToFull(): Int? =
        battery.computeChargeTimeRemaining().takeIf { it > 0L }?.milliseconds?.inWholeMinutes?.toInt()?.coerceAtLeast(1)

    private val AudioDeviceInfo.isWireless: Boolean
        get() = isSink && when (type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_HEARING_AID -> true
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> true
            else -> false
        }

    /** Android answers with the phone's own name when it does not know the device's. */
    private fun nameOf(device: AudioDeviceInfo): String =
        device.productName?.toString()?.trim()?.takeUnless { it.isEmpty() || it == Build.MODEL }
            ?: context.getString(R.string.alert_bluetooth)

    override fun perform(activityId: String, command: ActivityCommand) {
        val alert = (hub[activityId]?.content as? ActivityContent.System)?.alert ?: return
        if (command == ActivityCommand.Clear) return hub.finish(activityId)
        val press = (command as? ActivityCommand.Press)?.index
        if (press == null && command != ActivityCommand.Open) return
        when (alert) {
            is SystemAlert.Charging -> intents.start(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
            is SystemAlert.LowBattery -> intents.start(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
            is SystemAlert.Bluetooth -> intents.start(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            is SystemAlert.Ringer ->
                if (press == null) intents.start(Intent(Settings.ACTION_SOUND_SETTINGS))
                else SystemAlert.Ringer.Selectable.getOrNull(press)?.let(toggles::setRinger)
            SystemAlert.Flashlight -> if (toggles.flashlightOn) toggles.toggleFlashlight()
        }
        if (alert !is SystemAlert.Ringer) hub.finish(activityId)
    }

    private companion object {
        const val CHARGING_SETTLE_MS = 700L
        const val ECHO_MS = 4_000L
    }
}
