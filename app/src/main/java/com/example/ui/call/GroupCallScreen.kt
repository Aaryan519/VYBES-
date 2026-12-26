package com.example.ui.call

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.call.CallAudioRoute
import com.example.call.CallDurationFormatter
import com.example.call.CallGroupGridPolicy
import com.example.call.CallNetworkQuality
import com.example.call.CallUiState
import com.example.call.CallVideoSurfaceController
import com.example.call.CallVideoTrackHandle
import com.example.call.CameraFacing
import com.example.call.MediaConnectionState
import com.example.data.model.CallMode
import com.example.data.model.CallType
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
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

private data class GroupTileItem(
    val id: String,
    val name: String,
    val avatarUrl: String,
    val isLocal: Boolean,
    val isSpeaking: Boolean,
    val isMicMuted: Boolean,
    val isVideoEnabled: Boolean,
    val quality: CallNetworkQuality,
    val videoTrack: CallVideoTrackHandle?
)

@Composable
fun GroupCallScreen(
    uiState: CallUiState,
    videoSurfaceController: CallVideoSurfaceController?,
    onToggleMute: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onSelectAudioRoute: (CallAudioRoute) -> Unit,
    onEnterPip: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onLeaveCall: () -> Unit,
    onEndForAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val engine = uiState.engine
    val meta = uiState.meta
    val isVideoCall = meta.callType == CallType.VIDEO
    val canEndForAll = CallGroupGridPolicy.canShowEndForEveryone(CallMode.GROUP, meta.isHost)

    var showRoutePicker by remember { mutableStateOf(false) }
    var showParticipantsDialog by remember { mutableStateOf(false) }
    var nowMs by remember(engine.connectedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(engine.connectedAtMs, meta.connectedAtMs) {
        val anchor = engine.connectedAtMs.takeIf { it > 0L } ?: meta.connectedAtMs
        if (anchor <= 0L) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }
    val durationText = CallDurationFormatter.formatElapsed(
        engine.connectedAtMs.takeIf { it > 0L } ?: meta.connectedAtMs,
        nowMs
    )

    val avatarByUid = remember(uiState.firestoreParticipants) {
        uiState.firestoreParticipants.associate { it.userId to it.avatarUrl }
    }

    val tiles = remember(engine.remoteParticipants, engine.isMicrophoneMuted, engine.isCameraEnabled, engine.localVideoTrack, avatarByUid) {
        buildList {
            add(
                GroupTileItem(
                    id = "local_self",
                    name = if (meta.isHost) "You (Host)" else "You",
                    avatarUrl = "",
                    isLocal = true,
                    isSpeaking = false,
                    isMicMuted = engine.isMicrophoneMuted,
                    isVideoEnabled = isVideoCall && engine.isCameraEnabled,
                    quality = engine.localQuality,
                    videoTrack = engine.localVideoTrack
                )
            )
            engine.remoteParticipants.take(CallGroupGridPolicy.MAX_PARTICIPANTS - 1).forEach { p ->
                add(
                    GroupTileItem(
                        id = p.identity,
                        name = p.name,
                        avatarUrl = avatarByUid[p.identity].orEmpty(),
                        isLocal = false,
                        isSpeaking = p.isSpeaking,
                        isMicMuted = p.isMicMuted,
                        isVideoEnabled = p.isVideoEnabled,
                        quality = p.quality,
                        videoTrack = p.videoTrack
                    )
                )
            }
        }
    }

    if (uiState.isInPipMode) {
        val featured = tiles.firstOrNull { !it.isLocal && it.isSpeaking }
            ?: tiles.firstOrNull { !it.isLocal && it.isVideoEnabled }
            ?: tiles.firstOrNull()
        Box(modifier = modifier.fillMaxSize().background(MidnightBlack).testTag("group_pip_container")) {
            if (featured != null && featured.isVideoEnabled && featured.videoTrack != null && videoSurfaceController != null) {
                CallVideoSurface(
                    controller = videoSurfaceController,
                    track = featured.videoTrack,
                    mirror = featured.isLocal && engine.cameraFacing == CameraFacing.FRONT
                )
            } else {
                Text(
                    text = "${tiles.size} in call",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
        return
    }

    val columns = CallGroupGridPolicy.columnCount(tiles.size)

    VybesAuraBackground(accentColor = ElectricPurple, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = meta.peerName.ifBlank { "Group Call" },
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${tiles.size}/${CallGroupGridPolicy.MAX_PARTICIPANTS} joined • $durationText",
                        style = MaterialTheme.typography.labelSmall,
                        color = SoftLavender,
                        modifier = Modifier.testTag("group_participant_count")
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ConnectionQualityPill(
                        quality = engine.localQuality,
                        isReconnecting = engine.connectionState == MediaConnectionState.RECONNECTING
                    )
                    if (uiState.pipSupported && isVideoCall) {
                        IconButton(onClick = onEnterPip, modifier = Modifier.testTag("group_pip_btn")) {
                            Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = "Minimize", tint = TextPrimary)
                        }
                    }
                    IconButton(onClick = { showParticipantsDialog = true }, modifier = Modifier.testTag("group_participants_btn")) {
                        Icon(Icons.Rounded.Group, contentDescription = "View participants", tint = SoftLavender)
                    }
                }
            }

            // Responsive Participant Grid
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("group_call_grid"),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(tiles, key = { it.id }) { tile ->
                    GroupParticipantTile(
                        item = tile,
                        videoSurfaceController = videoSurfaceController,
                        mirrorLocal = engine.cameraFacing == CameraFacing.FRONT
                    )
                }
            }

            // Controls bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianSurface.copy(alpha = 0.94f))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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
                        buttonSize = 52.dp,
                        onClick = onToggleMute,
                        testTag = "group_mute_btn"
                    )
                    if (isVideoCall) {
                        CallControlButton(
                            icon = if (engine.isCameraEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                            label = "",
                            contentDescription = "Toggle camera",
                            containerColor = if (engine.isCameraEnabled) ElevatedGlass else TextPrimary,
                            contentColor = if (engine.isCameraEnabled) TextPrimary else Color.Black,
                            buttonSize = 52.dp,
                            onClick = onToggleCamera,
                            testTag = "group_camera_btn"
                        )
                        CallControlButton(
                            icon = Icons.Rounded.Cameraswitch,
                            label = "",
                            contentDescription = "Switch camera",
                            buttonSize = 52.dp,
                            enabled = engine.isCameraEnabled && uiState.hasCameraPermission,
                            onClick = onSwitchCamera,
                            testTag = "group_flip_btn"
                        )
                    }
                    CallControlButton(
                        icon = Icons.Rounded.VolumeUp,
                        label = "",
                        contentDescription = "Audio output",
                        buttonSize = 52.dp,
                        onClick = { showRoutePicker = true },
                        testTag = "group_audio_btn"
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = onLeaveCall,
                        enabled = !meta.actionInFlight,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (canEndForAll) ElevatedGlass else CoralError
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("group_leave_btn")
                    ) {
                        Icon(Icons.Rounded.CallEnd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Leave", fontWeight = FontWeight.Bold)
                    }

                    // Strictly hidden for non-host participants!
                    if (canEndForAll) {
                        Button(
                            onClick = onEndForAll,
                            enabled = !meta.actionInFlight,
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(containerColor = CoralError),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("group_end_all_btn")
                        ) {
                            Text("End for all", fontWeight = FontWeight.Bold)
                        }
                    }
                }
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
        CallParticipantsInfoDialog(uiState = uiState, onDismiss = { showParticipantsDialog = false })
    }
}

@Composable
private fun GroupParticipantTile(
    item: GroupTileItem,
    videoSurfaceController: CallVideoSurfaceController?,
    mirrorLocal: Boolean
) {
    val borderColor = if (item.isSpeaking) NeonCyan else GlassBorder
    val borderWidth = if (item.isSpeaking) 2.dp else 1.dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.85f)
            .clip(RoundedCornerShape(18.dp))
            .background(ElevatedGlass)
            .border(BorderStroke(borderWidth, borderColor), RoundedCornerShape(18.dp))
            .testTag("group_tile_${item.id}")
    ) {
        if (item.isVideoEnabled && item.videoTrack != null && videoSurfaceController != null) {
            CallVideoSurface(
                controller = videoSurfaceController,
                track = item.videoTrack,
                mirror = item.isLocal && mirrorLocal,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                VybesAvatar(
                    imageUrl = item.avatarUrl.ifBlank { null },
                    displayName = item.name,
                    size = 64.dp,
                    showRing = item.isSpeaking
                )
            }
        }

        // Active speaker badge
        if (item.isSpeaking) {
            Surface(
                shape = RoundedCornerShape(50),
                color = NeonCyan.copy(alpha = 0.22f),
                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.7f)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
            ) {
                Text(
                    text = "Speaking",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonCyan,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }

        // Name + mute pill
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Color(0xA606060B))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (item.isMicMuted) {
                Icon(
                    imageVector = Icons.Rounded.MicOff,
                    contentDescription = "Muted",
                    tint = CoralError,
                    modifier = Modifier.size(14.dp)
                )
            }
            if (item.quality == CallNetworkQuality.POOR || item.quality == CallNetworkQuality.LOST) {
                Text("!", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        }
    }
}
