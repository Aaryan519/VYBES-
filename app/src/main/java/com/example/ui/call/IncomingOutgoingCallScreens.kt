package com.example.ui.call

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.call.CallUiState
import com.example.data.model.CallMode
import com.example.data.model.CallState
import com.example.data.model.CallType
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAuraBackground
import com.example.ui.theme.VybesPulseBadge
import kotlinx.coroutines.delay

@Composable
fun IncomingCallScreen(
    uiState: CallUiState,
    onAccept: (cameraDisabledInitially: Boolean) -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier
) {
    val meta = uiState.meta
    val isVideo = meta.callType == CallType.VIDEO
    val isGroup = meta.mode == CallMode.GROUP
    val accent = if (isVideo) NeonCyan else ElectricPurpleBright

    VybesAuraBackground(accentColor = accent, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VybesPulseBadge(
                        text = if (isVideo) "Incoming Video" else "Incoming Audio",
                        color = accent,
                        modifier = Modifier.testTag("incoming_call_type_badge")
                    )
                    if (isGroup) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = ElectricPurple.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, ElectricPurpleBright.copy(alpha = 0.5f)),
                            modifier = Modifier.testTag("incoming_group_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Group, contentDescription = null, tint = SoftLavender, modifier = Modifier.size(14.dp))
                                Text(
                                    text = "${meta.groupMemberCount.coerceAtLeast(2)} people",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SoftLavender
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "VYBES Call",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CallPulsingAvatar(
                    avatarUrl = meta.peerAvatarUrl,
                    displayName = meta.peerName.ifBlank { "VYBES User" },
                    isPulsing = !meta.actionInFlight,
                    size = 132.dp,
                    accentColor = accent
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    text = meta.peerName.ifBlank { "VYBES User" },
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("incoming_caller_name")
                )
                if (meta.peerUsername.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "@${meta.peerUsername}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = when {
                        meta.actionInFlight -> "Responding…"
                        isGroup -> "Invited you to a group ${if (isVideo) "video" else "audio"} call"
                        isVideo -> "is inviting you to a video call"
                        else -> "is calling you"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = SoftLavender,
                    textAlign = TextAlign.Center
                )
                if (uiState.errorMessage != null) {
                    Spacer(Modifier.height(14.dp))
                    CallPermissionBanner(message = uiState.errorMessage)
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                if (isVideo && !meta.actionInFlight) {
                    Surface(
                        onClick = { onAccept(true) },
                        shape = RoundedCornerShape(50),
                        color = ElevatedGlass,
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("incoming_accept_camera_off_btn")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.VideocamOff, contentDescription = null, tint = SoftLavender, modifier = Modifier.size(18.dp))
                            Text("Accept with camera off", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CallControlButton(
                        icon = Icons.Rounded.CallEnd,
                        label = "Decline",
                        contentDescription = "Decline call",
                        containerColor = CoralError,
                        contentColor = Color.White,
                        buttonSize = 72.dp,
                        enabled = !meta.actionInFlight,
                        onClick = onDecline,
                        testTag = "incoming_decline_btn"
                    )
                    CallControlButton(
                        icon = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.Call,
                        label = if (isVideo) "Accept Video" else "Accept",
                        contentDescription = "Accept call",
                        containerColor = EmeraldLive,
                        contentColor = Color.White,
                        buttonSize = 72.dp,
                        enabled = !meta.actionInFlight,
                        onClick = { onAccept(false) },
                        testTag = "incoming_accept_btn"
                    )
                }
            }
        }
    }
}

@Composable
fun OutgoingCallScreen(
    uiState: CallUiState,
    onCancel: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleMute: () -> Unit,
    modifier: Modifier = Modifier
) {
    val meta = uiState.meta
    val isVideo = meta.callType == CallType.VIDEO
    val isGroup = meta.mode == CallMode.GROUP
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(meta.ringExpiresAtMs) {
        if (meta.ringExpiresAtMs <= 0L) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            if (nowMs >= meta.ringExpiresAtMs) break
            delay(500L)
        }
    }

    val remainingSec = if (meta.ringExpiresAtMs > nowMs) {
        ((meta.ringExpiresAtMs - nowMs) / 1000L).toInt()
    } else 0

    // Strict invariant: NEVER show "Connected" on the outgoing screen.
    val statusText = when {
        meta.actionInFlight -> "Cancelling…"
        meta.serverState == CallState.CONNECTING -> "Connecting…"
        meta.serverState == CallState.RINGING -> "Ringing…"
        else -> "Calling…"
    }

    VybesAuraBackground(accentColor = ElectricPurple, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                VybesPulseBadge(
                    text = if (isGroup) "Group ${if (isVideo) "Video" else "Audio"}" else if (isVideo) "Video Call" else "Audio Call",
                    color = SoftLavender
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleMedium,
                    color = NeonCyan,
                    modifier = Modifier.testTag("outgoing_status_text")
                )
                if (remainingSec > 0 && meta.serverState == CallState.RINGING) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "No answer timeout in ${remainingSec}s",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CallPulsingAvatar(
                    avatarUrl = meta.peerAvatarUrl,
                    displayName = meta.peerName.ifBlank { "VYBES User" },
                    isPulsing = !meta.actionInFlight,
                    size = 132.dp,
                    accentColor = ElectricPurpleBright
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    text = meta.peerName.ifBlank { "VYBES User" },
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("outgoing_recipient_name")
                )
                if (meta.peerUsername.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("@${meta.peerUsername}", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
                if (uiState.errorMessage != null) {
                    Spacer(Modifier.height(14.dp))
                    CallPermissionBanner(message = uiState.errorMessage)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CallControlButton(
                    icon = if (uiState.engine.isMicrophoneMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    label = if (uiState.engine.isMicrophoneMuted) "Unmute" else "Mute",
                    contentDescription = "Toggle microphone",
                    containerColor = if (uiState.engine.isMicrophoneMuted) TextPrimary else ElevatedGlass,
                    contentColor = if (uiState.engine.isMicrophoneMuted) Color.Black else TextPrimary,
                    onClick = onToggleMute,
                    testTag = "outgoing_mute_btn"
                )
                CallControlButton(
                    icon = Icons.Rounded.CallEnd,
                    label = "Cancel",
                    contentDescription = "Cancel call",
                    containerColor = CoralError,
                    contentColor = Color.White,
                    buttonSize = 72.dp,
                    enabled = !meta.actionInFlight,
                    onClick = onCancel,
                    testTag = "outgoing_cancel_btn"
                )
                CallControlButton(
                    icon = Icons.Rounded.VolumeUp,
                    label = if (uiState.engine.audioRouting.speakerphoneOn) "Speaker On" else "Speaker",
                    contentDescription = "Toggle speaker",
                    containerColor = if (uiState.engine.audioRouting.speakerphoneOn) ElectricPurple else ElevatedGlass,
                    contentColor = Color.White,
                    onClick = onToggleSpeaker,
                    testTag = "outgoing_speaker_btn"
                )
            }
        }
    }
}

@Composable
fun CallEndedScreen(
    uiState: CallUiState,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reason = uiState.meta.endReason.ifBlank { uiState.engine.terminalReason ?: "Call ended" }
    VybesAuraBackground(accentColor = ElectricPurple, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = uiState.meta.peerName.ifBlank { "VYBES Call" },
                style = MaterialTheme.typography.headlineMedium,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = reason,
                style = MaterialTheme.typography.bodyLarge,
                color = if (uiState.meta.serverState == CallState.FAILED) CoralError else TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("call_ended_reason")
            )
            Spacer(Modifier.height(32.dp))
            Button(
                onClick = onClose,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricPurple),
                modifier = Modifier
                    .height(50.dp)
                    .testTag("call_ended_close_btn")
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Close", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
