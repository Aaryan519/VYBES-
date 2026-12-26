package com.example.ui.call

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.call.CallAudioRoute
import com.example.call.CallDurationFormatter
import com.example.call.CallGroupGridPolicy
import com.example.call.CallUiState
import com.example.call.CallVideoSurfaceController
import com.example.call.CameraFacing
import com.example.call.MediaConnectionState
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.MidnightBlack
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAuraBackground
import com.example.ui.theme.VybesAvatar
import kotlinx.coroutines.delay

@Composable
private fun rememberElapsedDurationText(connectedAtMs: Long): String {
    var nowMs by remember(connectedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(connectedAtMs) {
        if (connectedAtMs <= 0L) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }
    return CallDurationFormatter.formatElapsed(connectedAtMs, nowMs)
}

@Composable
fun ActiveAudioCallScreen(
    uiState: CallUiState,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onSelectAudioRoute: (CallAudioRoute) -> Unit,
    onRequestMicPermission: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onEndCall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val engine = uiState.engine
    val meta = uiState.meta
    val durationText = rememberElapsedDurationText(engine.connectedAtMs.takeIf { it > 0L } ?: meta.connectedAtMs)
    var showRoutePicker by remember { mutableStateOf(false) }
    var showParticipantsDialog by remember { mutableStateOf(false) }

    VybesAuraBackground(accentColor = ElectricPurpleBright, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ConnectionQualityPill(
                    quality = engine.localQuality,
                    isReconnecting = engine.connectionState == MediaConnectionState.RECONNECTING
                )
                Text(
                    text = durationText,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary,
                    modifier = Modifier.testTag("active_call_duration")
                )
                IconButton(
                    onClick = { showParticipantsDialog = true },
                    modifier = Modifier.testTag("active_audio_participants_btn")
                ) {
                    Icon(Icons.Rounded.Group, contentDescription = "Participants", tint = SoftLavender)
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val speaking = engine.remoteParticipants.any { it.isSpeaking }
                CallPulsingAvatar(
                    avatarUrl = meta.peerAvatarUrl,
                    displayName = meta.peerName.ifBlank { "VYBES User" },
                    isPulsing = speaking,
                    size = 136.dp,
                    accentColor = if (speaking) NeonCyan else ElectricPurpleBright
                )
                Spacer(Modifier.height(22.dp))
                Text(
                    text = meta.peerName.ifBlank { "VYBES User" },
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("active_audio_peer_name")
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when {
                        engine.connectionState == MediaConnectionState.RECONNECTING -> "Reconnecting audio…"
                        engine.remoteParticipants.firstOrNull()?.isMicMuted == true -> "Muted"
                        speaking -> "Speaking…"
                        else -> "Audio call"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (speaking) NeonCyan else TextSecondary
                )
                if (!uiState.hasRecordAudioPermission) {
                    Spacer(Modifier.height(14.dp))
                    CallPermissionBanner(
                        message = "Microphone permission is required to speak on this call.",
                        actionLabel = "Grant",
                        onAction = onRequestMicPermission
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    CallControlButton(
                        icon = if (engine.isMicrophoneMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        label = if (engine.isMicrophoneMuted) "Unmute" else "Mute",
                        contentDescription = if (engine.isMicrophoneMuted) "Unmute microphone" else "Mute microphone",
                        containerColor = if (engine.isMicrophoneMuted) TextPrimary else ElevatedGlass,
                        contentColor = if (engine.isMicrophoneMuted) Color.Black else TextPrimary,
                        onClick = onToggleMute,
                        testTag = "audio_mute_btn"
                    )
                    CallControlButton(
                        icon = Icons.Rounded.VolumeUp,
                        label = if (engine.audioRouting.speakerphoneOn) "Speaker On" else "Speaker",
                        contentDescription = "Toggle speakerphone",
                        containerColor = if (engine.audioRouting.speakerphoneOn) ElectricPurple else ElevatedGlass,
                        contentColor = Color.White,
                        onClick = onToggleSpeaker,
                        testTag = "audio_speaker_btn"
                    )
                    val routeIcon = when (engine.audioRouting.activeRoute) {
                        CallAudioRoute.BLUETOOTH -> Icons.Rounded.BluetoothAudio
                        CallAudioRoute.WIRED_HEADSET -> Icons.Rounded.Headset
                        CallAudioRoute.SPEAKER -> Icons.Rounded.VolumeUp
                        CallAudioRoute.EARPIECE -> Icons.Rounded.PhoneInTalk
                    }
                    CallControlButton(
                        icon = routeIcon,
                        label = "Audio",
                        contentDescription = "Select audio route",
                        onClick = { showRoutePicker = true },
                        testTag = "audio_route_btn"
                    )
                }

                CallControlButton(
                    icon = Icons.Rounded.CallEnd,
                    label = "End call",
                    contentDescription = "End call",
                    containerColor = CoralError,
                    contentColor = Color.White,
                    buttonSize = 72.dp,
                    enabled = !meta.actionInFlight,
                    onClick = onEndCall,
                    testTag = "audio_end_btn"
                )
            }
        }
    }

    if (showRoutePicker) {
        AudioRoutePickerDialog(
            activeRoute = engine.audioRouting.activeRoute,
            availableRoutes = engine.audioRouting.availableRoutes,
            bluetoothPermissionGranted = uiState.hasBluetoothPermission,
            onSelectRoute = onSelectAudioRoute,
            onRequestBluetoothPermission = onRequestBluetoothPermission,
            onDismiss = { showRoutePicker = false }
        )
    }

    if (showParticipantsDialog) {
        CallParticipantsInfoDialog(
            uiState = uiState,
            onDismiss = { showParticipantsDialog = false }
        )
    }
}

@Composable
fun ActiveVideoCallScreen(
    uiState: CallUiState,
    videoSurfaceController: CallVideoSurfaceController?,
    onToggleMute: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onSelectAudioRoute: (CallAudioRoute) -> Unit,
    onEnterPip: () -> Unit,
    onRetryVideo: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onEndCall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val engine = uiState.engine
    val meta = uiState.meta
    val remotePeer = engine.remoteParticipants.firstOrNull()
    val durationText = rememberElapsedDurationText(engine.connectedAtMs.takeIf { it > 0L } ?: meta.connectedAtMs)
    var showRoutePicker by remember { mutableStateOf(false) }

    // Dedicated ultra-clean PiP presentation: remote video + audio preserved, zero clutter.
    if (uiState.isInPipMode) {
        Box(modifier = modifier.fillMaxSize().background(MidnightBlack).testTag("video_pip_container")) {
            if (remotePeer?.isVideoEnabled == true && remotePeer.videoTrack != null && videoSurfaceController != null) {
                CallVideoSurface(
                    controller = videoSurfaceController,
                    track = remotePeer.videoTrack,
                    mirror = false,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    VybesAvatar(meta.peerAvatarUrl, meta.peerName.ifBlank { "V" }, size = 56.dp, showRing = true)
                    Spacer(Modifier.height(6.dp))
                    Text(durationText, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                }
            }
        }
        return
    }

    Box(modifier = modifier.fillMaxSize().background(MidnightBlack)) {
        // Remote full-bleed video or graceful avatar fallback
        if (remotePeer?.isVideoEnabled == true && remotePeer.videoTrack != null && videoSurfaceController != null) {
            CallVideoSurface(
                controller = videoSurfaceController,
                track = remotePeer.videoTrack,
                mirror = false,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            VybesAuraBackground(accentColor = ElectricPurple) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CallPulsingAvatar(
                        avatarUrl = meta.peerAvatarUrl,
                        displayName = remotePeer?.name ?: meta.peerName.ifBlank { "VYBES User" },
                        isPulsing = remotePeer?.isSpeaking == true,
                        size = 128.dp
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = remotePeer?.name ?: meta.peerName.ifBlank { "VYBES User" },
                        style = MaterialTheme.typography.headlineMedium,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (engine.videoDowngradedToAudio) "Audio-only mode" else "Camera off",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // Top scrim + status controls
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xCC06060B), Color.Transparent)))
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = remotePeer?.name ?: meta.peerName.ifBlank { "VYBES User" },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(durationText, style = MaterialTheme.typography.labelSmall, color = SoftLavender)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ConnectionQualityPill(
                        quality = engine.localQuality,
                        isReconnecting = engine.connectionState == MediaConnectionState.RECONNECTING
                    )
                    if (uiState.pipSupported) {
                        IconButton(
                            onClick = onEnterPip,
                            modifier = Modifier.testTag("video_pip_btn")
                        ) {
                            Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = "Minimize to Picture-in-Picture", tint = TextPrimary)
                        }
                    }
                }
            }
        }

        // Local camera preview (corner rounded card)
        if (engine.isCameraEnabled && uiState.hasCameraPermission && engine.localVideoTrack != null && videoSurfaceController != null) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.5.dp, NeonCyan.copy(alpha = 0.7f)),
                color = ObsidianSurface,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 148.dp)
                    .size(width = 110.dp, height = 152.dp)
                    .clickable { onSwitchCamera() }
                    .testTag("video_local_preview")
            ) {
                CallVideoSurface(
                    controller = videoSurfaceController,
                    track = engine.localVideoTrack,
                    mirror = engine.cameraFacing == CameraFacing.FRONT,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Bottom banners & controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE606060B))))
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!uiState.hasCameraPermission) {
                CallPermissionBanner(
                    message = "Camera permission needed for video. Continuing in audio-only mode.",
                    actionLabel = "Allow",
                    onAction = onRequestCameraPermission,
                    modifier = Modifier.testTag("video_camera_permission_banner")
                )
            } else if (engine.videoDowngradedToAudio) {
                CallPermissionBanner(
                    message = "Connection weakened — switched to audio-only to keep your call stable.",
                    actionLabel = "Try video",
                    onAction = onRetryVideo,
                    modifier = Modifier.testTag("video_downgraded_banner")
                )
            }
            if (!uiState.hasRecordAudioPermission) {
                CallPermissionBanner(
                    message = "Microphone permission is required to speak.",
                    actionLabel = "Allow",
                    onAction = onRequestMicPermission
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CallControlButton(
                    icon = if (engine.isMicrophoneMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    label = "",
                    contentDescription = if (engine.isMicrophoneMuted) "Unmute" else "Mute",
                    containerColor = if (engine.isMicrophoneMuted) TextPrimary else ElevatedGlass,
                    contentColor = if (engine.isMicrophoneMuted) Color.Black else TextPrimary,
                    buttonSize = 54.dp,
                    onClick = onToggleMute,
                    testTag = "video_mute_btn"
                )
                CallControlButton(
                    icon = if (engine.isCameraEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                    label = "",
                    contentDescription = if (engine.isCameraEnabled) "Turn camera off" else "Turn camera on",
                    containerColor = if (engine.isCameraEnabled) ElevatedGlass else TextPrimary,
                    contentColor = if (engine.isCameraEnabled) TextPrimary else Color.Black,
                    buttonSize = 54.dp,
                    onClick = {
                        if (!uiState.hasCameraPermission && !engine.isCameraEnabled) {
                            onRequestCameraPermission()
                        } else {
                            onToggleCamera()
                        }
                    },
                    testTag = "video_camera_toggle_btn"
                )
                CallControlButton(
                    icon = Icons.Rounded.Cameraswitch,
                    label = "",
                    contentDescription = "Switch camera",
                    buttonSize = 54.dp,
                    enabled = engine.isCameraEnabled && uiState.hasCameraPermission,
                    onClick = onSwitchCamera,
                    testTag = "video_flip_camera_btn"
                )
                CallControlButton(
                    icon = Icons.Rounded.VolumeUp,
                    label = "",
                    contentDescription = "Audio output route",
                    buttonSize = 54.dp,
                    onClick = { showRoutePicker = true },
                    testTag = "video_audio_route_btn"
                )
                CallControlButton(
                    icon = Icons.Rounded.CallEnd,
                    label = "",
                    contentDescription = "End call",
                    containerColor = CoralError,
                    contentColor = Color.White,
                    buttonSize = 60.dp,
                    enabled = !meta.actionInFlight,
                    onClick = onEndCall,
                    testTag = "video_end_btn"
                )
            }
        }
    }

    if (showRoutePicker) {
        AudioRoutePickerDialog(
            activeRoute = engine.audioRouting.activeRoute,
            availableRoutes = engine.audioRouting.availableRoutes,
            bluetoothPermissionGranted = uiState.hasBluetoothPermission,
            onSelectRoute = onSelectAudioRoute,
            onRequestBluetoothPermission = onRequestBluetoothPermission,
            onDismiss = { showRoutePicker = false }
        )
    }
}

@Composable
internal fun CallParticipantsInfoDialog(
    uiState: CallUiState,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text("Participants", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Group calls support up to ${CallGroupGridPolicy.MAX_PARTICIPANTS} participants.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    VybesAvatar(null, "You", size = 36.dp, showRing = true)
                    Text(
                        text = if (uiState.meta.isHost) "You (Host)" else "You",
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    if (uiState.engine.isMicrophoneMuted) {
                        Icon(Icons.Rounded.MicOff, contentDescription = "Muted", tint = CoralError, modifier = Modifier.size(16.dp))
                    }
                }
                uiState.engine.remoteParticipants.forEach { p ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        VybesAvatar(null, p.name, size = 36.dp)
                        Text(
                            text = p.name,
                            color = TextPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        if (p.isMicMuted) {
                            Icon(Icons.Rounded.MicOff, contentDescription = "Muted", tint = TextMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = SoftLavender) }
        }
    )
}
