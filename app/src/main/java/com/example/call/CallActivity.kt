package com.example.call

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import com.example.data.model.CallMode
import com.example.data.model.CallType
import com.example.ui.call.ActiveAudioCallScreen
import com.example.ui.call.ActiveVideoCallScreen
import com.example.ui.call.CallEndedScreen
import com.example.ui.call.GroupCallScreen
import com.example.ui.call.IncomingCallScreen
import com.example.ui.call.OutgoingCallScreen
import com.example.ui.theme.VybesTheme
import kotlinx.coroutines.delay

/**
 * Dedicated full-screen calling activity supporting:
 * - Incoming, Outgoing, Active Audio, Active Video, and Group Call screens
 * - Android Picture-in-Picture (API 26+, auto-enter on API 31+, never forced when unsupported)
 * - Lock-screen display & turn-screen-on for incoming calls
 * - Runtime permission requests (`RECORD_AUDIO`, `CAMERA`, `BLUETOOTH_CONNECT`)
 * - Activity recreation & configuration changes without killing active calls
 *
 * Security invariant: Contains ZERO LiveKit tokens or secrets in Intent extras.
 */
class CallActivity : ComponentActivity() {

    private lateinit var sessionController: VybesCallSessionController
    private var pendingAcceptCameraOff: Boolean? = null

    private val callPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        syncPermissionsAndPip()
        val pendingCamOff = pendingAcceptCameraOff
        if (pendingCamOff != null) {
            pendingAcceptCameraOff = null
            sessionController.acceptIncomingCall(
                permissions = currentPermissions(),
                cameraDisabledInitially = pendingCamOff
            )
        }
    }

    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        syncPermissionsAndPip()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb())
        )
        super.onCreate(savedInstanceState)
        configureLockScreenFlags()

        sessionController = VybesCallRuntime.sessionController(applicationContext)
        syncPermissionsAndPip()
        handleLaunchIntent(intent)

        setContent {
            VybesTheme {
                val uiState by sessionController.uiState.collectAsState()

                LaunchedEffect(uiState.screenMode, uiState.meta.callType, uiState.engine.connectionState) {
                    updateAutoPipParams(uiState)
                }

                // Auto-close Ended screen briefly after termination so no orphaned Activity lingers.
                LaunchedEffect(uiState.screenMode) {
                    if (uiState.screenMode == CallScreenMode.ENDED) {
                        delay(1800L)
                        closeAndClear()
                    } else if (uiState.screenMode == CallScreenMode.HIDDEN) {
                        finish()
                    }
                }

                // Pressing Back on an active video call enters PiP when available; otherwise leaves activity safely.
                BackHandler {
                    val canPip = CallPipPolicy.canEnterPipNow(
                        sdkInt = Build.VERSION.SDK_INT,
                        hasSystemPipFeature = hasPipFeature(),
                        screenMode = uiState.screenMode,
                        callType = uiState.meta.callType,
                        connectionState = uiState.engine.connectionState
                    )
                    if (canPip) {
                        tryEnterPip(uiState)
                    } else if (uiState.screenMode == CallScreenMode.ENDED || uiState.screenMode == CallScreenMode.HIDDEN) {
                        closeAndClear()
                    } else {
                        moveTaskToBack(true)
                    }
                }

                when (uiState.screenMode) {
                    CallScreenMode.INCOMING -> IncomingCallScreen(
                        uiState = uiState,
                        onAccept = { cameraOff ->
                            val needed = buildList {
                                if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
                                    add(Manifest.permission.RECORD_AUDIO)
                                }
                                if (uiState.meta.callType == CallType.VIDEO && !cameraOff && !hasPermission(Manifest.permission.CAMERA)) {
                                    add(Manifest.permission.CAMERA)
                                }
                            }
                            if (needed.isNotEmpty()) {
                                pendingAcceptCameraOff = cameraOff
                                callPermissionLauncher.launch(needed.toTypedArray())
                            } else {
                                sessionController.acceptIncomingCall(
                                    permissions = currentPermissions(),
                                    cameraDisabledInitially = cameraOff
                                )
                            }
                        },
                        onDecline = { sessionController.declineIncomingCall() }
                    )

                    CallScreenMode.OUTGOING -> OutgoingCallScreen(
                        uiState = uiState,
                        onCancel = { sessionController.cancelOutgoingCall() },
                        onToggleSpeaker = { sessionController.toggleSpeaker() },
                        onToggleMute = { sessionController.toggleMute() }
                    )

                    CallScreenMode.ACTIVE_AUDIO -> ActiveAudioCallScreen(
                        uiState = uiState,
                        onToggleMute = { sessionController.toggleMute() },
                        onToggleSpeaker = { sessionController.toggleSpeaker() },
                        onSelectAudioRoute = { sessionController.selectAudioRoute(it) },
                        onRequestMicPermission = {
                            callPermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                        },
                        onRequestBluetoothPermission = { requestBluetoothPermissionIfNeeded() },
                        onEndCall = { sessionController.hangUp(endForAll = true) }
                    )

                    CallScreenMode.ACTIVE_VIDEO -> ActiveVideoCallScreen(
                        uiState = uiState,
                        videoSurfaceController = sessionController.videoSurfaceController(),
                        onToggleMute = { sessionController.toggleMute() },
                        onToggleCamera = { sessionController.toggleCamera() },
                        onSwitchCamera = { sessionController.switchCamera() },
                        onSelectAudioRoute = { sessionController.selectAudioRoute(it) },
                        onEnterPip = { tryEnterPip(uiState) },
                        onRetryVideo = {
                            if (!hasPermission(Manifest.permission.CAMERA)) {
                                callPermissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                            } else {
                                sessionController.retryVideo()
                            }
                        },
                        onRequestCameraPermission = {
                            callPermissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                        },
                        onRequestMicPermission = {
                            callPermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                        },
                        onRequestBluetoothPermission = { requestBluetoothPermissionIfNeeded() },
                        onEndCall = { sessionController.hangUp(endForAll = true) }
                    )

                    CallScreenMode.ACTIVE_GROUP -> GroupCallScreen(
                        uiState = uiState,
                        videoSurfaceController = sessionController.videoSurfaceController(),
                        onToggleMute = { sessionController.toggleMute() },
                        onToggleCamera = {
                            if (!hasPermission(Manifest.permission.CAMERA) && !uiState.engine.isCameraEnabled) {
                                callPermissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                            } else {
                                sessionController.toggleCamera()
                            }
                        },
                        onSwitchCamera = { sessionController.switchCamera() },
                        onSelectAudioRoute = { sessionController.selectAudioRoute(it) },
                        onEnterPip = { tryEnterPip(uiState) },
                        onRequestBluetoothPermission = { requestBluetoothPermissionIfNeeded() },
                        onLeaveCall = { sessionController.hangUp(endForAll = false) },
                        onEndForAll = { sessionController.hangUp(endForAll = true) }
                    )

                    CallScreenMode.ENDED,
                    CallScreenMode.HIDDEN -> CallEndedScreen(
                        uiState = uiState,
                        onClose = { closeAndClear() }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        syncPermissionsAndPip()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val state = sessionController.uiState.value
        val canPip = CallPipPolicy.canEnterPipNow(
            sdkInt = Build.VERSION.SDK_INT,
            hasSystemPipFeature = hasPipFeature(),
            screenMode = state.screenMode,
            callType = state.meta.callType,
            connectionState = state.engine.connectionState
        )
        if (canPip && Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S) {
            tryEnterPip(state)
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        sessionController.setInPipMode(isInPictureInPictureMode)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        val callId = intent?.getStringExtra(CallNotificationActions.EXTRA_CALL_ID)?.trim().orEmpty()
        if (callId.isBlank()) return
        val mode = intent?.getStringExtra(EXTRA_LAUNCH_MODE).orEmpty()
        if (mode == MODE_OUTGOING) {
            // Outgoing call metadata is already populated via VybesCallSessionController.attachInitiatedOutgoingCall
            return
        }
        val convId = intent?.getStringExtra(CallNotificationActions.EXTRA_CONVERSATION_ID).orEmpty()
        val callType = CallType.fromWire(intent?.getStringExtra(CallNotificationActions.EXTRA_CALL_TYPE)) ?: CallType.AUDIO
        val callMode = CallMode.fromWire(intent?.getStringExtra(CallNotificationActions.EXTRA_CALL_MODE)) ?: CallMode.DIRECT
        val callerName = intent?.getStringExtra(EXTRA_CALLER_NAME).orEmpty()
        val callerAvatar = intent?.getStringExtra(EXTRA_CALLER_AVATAR).orEmpty()
        sessionController.attachIncomingCall(
            callId = callId,
            conversationId = convId,
            callTypeHint = callType,
            modeHint = callMode,
            callerNameHint = callerName,
            callerAvatarHint = callerAvatar
        )
    }

    private fun tryEnterPip(uiState: CallUiState) {
        if (!CallPipPolicy.canEnterPipNow(
                sdkInt = Build.VERSION.SDK_INT,
                hasSystemPipFeature = hasPipFeature(),
                screenMode = uiState.screenMode,
                callType = uiState.meta.callType,
                connectionState = uiState.engine.connectionState
            )
        ) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(CallPipPolicy.safeVideoAspectRatio(9, 16))
                .build()
            runCatching { enterPictureInPictureMode(params) }
        }
    }

    private fun updateAutoPipParams(uiState: CallUiState) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !hasPipFeature()) return
        val canAutoEnter = CallPipPolicy.canEnterPipNow(
            sdkInt = Build.VERSION.SDK_INT,
            hasSystemPipFeature = true,
            screenMode = uiState.screenMode,
            callType = uiState.meta.callType,
            connectionState = uiState.engine.connectionState
        )
        runCatching {
            setPictureInPictureParams(
                PictureInPictureParams.Builder()
                    .setAspectRatio(CallPipPolicy.safeVideoAspectRatio(9, 16))
                    .setAutoEnterEnabled(canAutoEnter)
                    .build()
            )
        }
    }

    private fun configureLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun requestBluetoothPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasPermission(Manifest.permission.BLUETOOTH_CONNECT)) {
            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }

    private fun currentPermissions(): CallEnginePermissions = CallEnginePermissions(
        hasRecordAudio = hasPermission(Manifest.permission.RECORD_AUDIO),
        hasCamera = hasPermission(Manifest.permission.CAMERA)
    )

    private fun syncPermissionsAndPip() {
        val btGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
        } else true
        sessionController.updateRuntimeFlags(
            hasRecordAudio = hasPermission(Manifest.permission.RECORD_AUDIO),
            hasCamera = hasPermission(Manifest.permission.CAMERA),
            hasBluetooth = btGranted,
            pipSupported = CallPipPolicy.isPipAvailable(Build.VERSION.SDK_INT, hasPipFeature())
        )
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasPipFeature(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun closeAndClear() {
        sessionController.clearEndedState()
        finish()
    }

    companion object {
        const val EXTRA_LAUNCH_MODE = "vybes_call_launch_mode"
        const val EXTRA_CALLER_NAME = "vybes_call_caller_name"
        const val EXTRA_CALLER_AVATAR = "vybes_call_caller_avatar"
        const val MODE_INCOMING = "INCOMING"
        const val MODE_OUTGOING = "OUTGOING"

        fun createIncomingIntent(
            context: Context,
            callId: String,
            conversationId: String,
            callType: CallType,
            mode: CallMode = CallMode.DIRECT,
            callerName: String = "",
            callerAvatarUrl: String = ""
        ): Intent = Intent(context, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(EXTRA_LAUNCH_MODE, MODE_INCOMING)
            putExtra(CallNotificationActions.EXTRA_CALL_ID, callId)
            putExtra(CallNotificationActions.EXTRA_CONVERSATION_ID, conversationId)
            putExtra(CallNotificationActions.EXTRA_CALL_TYPE, callType.wire)
            putExtra(CallNotificationActions.EXTRA_CALL_MODE, mode.wire)
            putExtra(EXTRA_CALLER_NAME, callerName)
            putExtra(EXTRA_CALLER_AVATAR, callerAvatarUrl)
        }

        fun createOutgoingIntent(
            context: Context,
            callId: String,
            conversationId: String,
            callType: CallType,
            mode: CallMode
        ): Intent = Intent(context, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_LAUNCH_MODE, MODE_OUTGOING)
            putExtra(CallNotificationActions.EXTRA_CALL_ID, callId)
            putExtra(CallNotificationActions.EXTRA_CONVERSATION_ID, conversationId)
            putExtra(CallNotificationActions.EXTRA_CALL_TYPE, callType.wire)
            putExtra(CallNotificationActions.EXTRA_CALL_MODE, mode.wire)
        }
    }
}
