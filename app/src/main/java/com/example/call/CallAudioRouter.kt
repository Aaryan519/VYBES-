package com.example.call

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class CallAudioRoute {
    EARPIECE,
    SPEAKER,
    WIRED_HEADSET,
    BLUETOOTH
}

data class CallAudioRoutingState(
    val activeRoute: CallAudioRoute = CallAudioRoute.EARPIECE,
    val availableRoutes: List<CallAudioRoute> = listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
    val hasAudioFocus: Boolean = false,
    val bluetoothPermissionGranted: Boolean = false,
    val speakerphoneOn: Boolean = false
)

/** Abstraction over Android AudioFocus + modern communication device routing. */
interface CallAudioController {
    val routingState: StateFlow<CallAudioRoutingState>
    fun acquireCallAudio(preferSpeaker: Boolean): Boolean
    fun releaseCallAudio()
    fun selectRoute(route: CallAudioRoute): Boolean
    fun setSpeakerphone(enabled: Boolean): Boolean
    fun setMicrophoneMuted(muted: Boolean)
}

/**
 * Pure route-selection policy used by AndroidCallAudioController and unit tests.
 * Never selects Bluetooth when permission is missing or no Bluetooth device is connected.
 */
object CallAudioRoutePolicy {
    fun resolvePreferredRoute(
        available: Set<CallAudioRoute>,
        preferSpeaker: Boolean,
        bluetoothPermissionGranted: Boolean
    ): CallAudioRoute {
        if (bluetoothPermissionGranted && CallAudioRoute.BLUETOOTH in available) {
            return CallAudioRoute.BLUETOOTH
        }
        if (CallAudioRoute.WIRED_HEADSET in available) {
            return CallAudioRoute.WIRED_HEADSET
        }
        if (preferSpeaker && CallAudioRoute.SPEAKER in available) {
            return CallAudioRoute.SPEAKER
        }
        return if (CallAudioRoute.EARPIECE in available) {
            CallAudioRoute.EARPIECE
        } else {
            available.firstOrNull() ?: CallAudioRoute.SPEAKER
        }
    }

    fun canSelectRoute(
        target: CallAudioRoute,
        available: Set<CallAudioRoute>,
        bluetoothPermissionGranted: Boolean
    ): Boolean {
        if (target == CallAudioRoute.BLUETOOTH && !bluetoothPermissionGranted) return false
        return target in available
    }
}

/**
 * Production Android communication audio router using:
 * - `AudioFocusRequest` (`USAGE_VOICE_COMMUNICATION`, `AUDIOFOCUS_GAIN_TRANSIENT`) on API 26+
 * - `AudioManager.setCommunicationDevice()` / `availableCommunicationDevices` on API 31+
 * - `AudioDeviceCallback` hot-plug detection for wired headset & Bluetooth devices
 * - Strict `BLUETOOTH_CONNECT` runtime permission gating on API 31+
 * - Graceful restoration of previous audio mode and focus on release
 */
class AndroidCallAudioController(
    context: Context
) : CallAudioController {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _routingState = MutableStateFlow(CallAudioRoutingState())
    override val routingState: StateFlow<CallAudioRoutingState> = _routingState.asStateFlow()

    private var focusRequest: AudioFocusRequest? = null
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var isActive = false
    private var preferSpeakerFlag = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        val hasFocus = change == AudioManager.AUDIOFOCUS_GAIN ||
            change == AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        _routingState.update { it.copy(hasAudioFocus = hasFocus) }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            if (isActive) refreshRoutesAndApplyPreferred()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            if (isActive) refreshRoutesAndApplyPreferred()
        }
    }

    override fun acquireCallAudio(preferSpeaker: Boolean): Boolean {
        preferSpeakerFlag = preferSpeaker
        if (!isActive) {
            previousAudioMode = runCatching { audioManager.mode }.getOrDefault(AudioManager.MODE_NORMAL)
            isActive = true
            runCatching { audioManager.registerAudioDeviceCallback(deviceCallback, null) }
        }
        val granted = requestFocus()
        runCatching { audioManager.mode = AudioManager.MODE_IN_COMMUNICATION }
        refreshRoutesAndApplyPreferred()
        _routingState.update { it.copy(hasAudioFocus = granted) }
        return granted
    }

    override fun releaseCallAudio() {
        if (!isActive) return
        isActive = false
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { audioManager.clearCommunicationDevice() }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                audioManager.isSpeakerphoneOn = false
                audioManager.stopBluetoothSco()
                audioManager.isBluetoothScoOn = false
            }
        }
        runCatching {
            audioManager.isMicrophoneMute = false
            audioManager.mode = previousAudioMode
        }
        abandonFocus()
        _routingState.update {
            it.copy(
                hasAudioFocus = false,
                speakerphoneOn = false,
                activeRoute = CallAudioRoute.EARPIECE
            )
        }
    }

    override fun selectRoute(route: CallAudioRoute): Boolean {
        val btAllowed = hasBluetoothConnectPermission()
        val available = queryAvailableRoutes(btAllowed)
        if (!CallAudioRoutePolicy.canSelectRoute(route, available, btAllowed)) {
            Log.d(TAG, "Ignoring unavailable audio route: $route (btPerm=$btAllowed)")
            return false
        }
        val applied = applyRoute(route, btAllowed)
        if (applied) {
            _routingState.update {
                it.copy(
                    activeRoute = route,
                    availableRoutes = available.toList(),
                    bluetoothPermissionGranted = btAllowed,
                    speakerphoneOn = route == CallAudioRoute.SPEAKER
                )
            }
        }
        return applied
    }

    override fun setSpeakerphone(enabled: Boolean): Boolean {
        preferSpeakerFlag = enabled
        val target = if (enabled) CallAudioRoute.SPEAKER else {
            val btAllowed = hasBluetoothConnectPermission()
            val available = queryAvailableRoutes(btAllowed)
            CallAudioRoutePolicy.resolvePreferredRoute(available, preferSpeaker = false, btAllowed)
        }
        return selectRoute(target)
    }

    override fun setMicrophoneMuted(muted: Boolean) {
        runCatching { audioManager.isMicrophoneMute = muted }
    }

    private fun refreshRoutesAndApplyPreferred() {
        val btAllowed = hasBluetoothConnectPermission()
        val available = queryAvailableRoutes(btAllowed)
        val current = _routingState.value.activeRoute
        val target = if (CallAudioRoutePolicy.canSelectRoute(current, available, btAllowed) &&
            current != CallAudioRoute.EARPIECE
        ) {
            current
        } else {
            CallAudioRoutePolicy.resolvePreferredRoute(available, preferSpeakerFlag, btAllowed)
        }
        applyRoute(target, btAllowed)
        _routingState.update {
            it.copy(
                activeRoute = target,
                availableRoutes = available.toList(),
                bluetoothPermissionGranted = btAllowed,
                speakerphoneOn = target == CallAudioRoute.SPEAKER
            )
        }
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun queryAvailableRoutes(btAllowed: Boolean): Set<CallAudioRoute> {
        val routes = linkedSetOf<CallAudioRoute>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = runCatching { audioManager.availableCommunicationDevices }.getOrDefault(emptyList())
            for (d in devices) {
                when (d.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_SPEAKER -> if (btAllowed) routes.add(CallAudioRoute.BLUETOOTH)
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET -> routes.add(CallAudioRoute.WIRED_HEADSET)
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> routes.add(CallAudioRoute.SPEAKER)
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> routes.add(CallAudioRoute.EARPIECE)
                }
            }
        } else {
            routes.add(CallAudioRoute.EARPIECE)
            routes.add(CallAudioRoute.SPEAKER)
            val outputs = runCatching {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            }.getOrDefault(emptyArray())
            for (d in outputs) {
                when (d.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET -> routes.add(CallAudioRoute.WIRED_HEADSET)
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> if (btAllowed) routes.add(CallAudioRoute.BLUETOOTH)
                }
            }
        }
        if (routes.isEmpty()) {
            routes.add(CallAudioRoute.SPEAKER)
        }
        return routes
    }

    private fun applyRoute(route: CallAudioRoute, btAllowed: Boolean): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = runCatching { audioManager.availableCommunicationDevices }.getOrDefault(emptyList())
            val match = devices.firstOrNull { d ->
                when (route) {
                    CallAudioRoute.BLUETOOTH -> btAllowed && d.type in setOf(
                        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                        AudioDeviceInfo.TYPE_BLE_HEADSET,
                        AudioDeviceInfo.TYPE_BLE_SPEAKER,
                        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                    )
                    CallAudioRoute.WIRED_HEADSET -> d.type in setOf(
                        AudioDeviceInfo.TYPE_WIRED_HEADSET,
                        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                        AudioDeviceInfo.TYPE_USB_HEADSET
                    )
                    CallAudioRoute.SPEAKER -> d.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    CallAudioRoute.EARPIECE -> d.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
            } ?: return false
            runCatching { audioManager.setCommunicationDevice(match) }.getOrDefault(false)
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                when (route) {
                    CallAudioRoute.SPEAKER -> {
                        audioManager.stopBluetoothSco()
                        audioManager.isBluetoothScoOn = false
                        audioManager.isSpeakerphoneOn = true
                    }
                    CallAudioRoute.BLUETOOTH -> {
                        audioManager.isSpeakerphoneOn = false
                        audioManager.startBluetoothSco()
                        audioManager.isBluetoothScoOn = true
                    }
                    CallAudioRoute.WIRED_HEADSET,
                    CallAudioRoute.EARPIECE -> {
                        audioManager.stopBluetoothSco()
                        audioManager.isBluetoothScoOn = false
                        audioManager.isSpeakerphoneOn = false
                    }
                }
                true
            }.getOrDefault(false)
        }
    }

    private fun requestFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
                .also { focusRequest = it }
            runCatching {
                audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }.getOrDefault(false)
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                audioManager.requestAudioFocus(
                    focusListener,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }.getOrDefault(false)
        }
    }

    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        } else {
            @Suppress("DEPRECATION")
            runCatching { audioManager.abandonAudioFocus(focusListener) }
        }
    }

    companion object {
        private const val TAG = "CallAudioRouter"
    }
}
