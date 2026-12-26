package com.example.ui.call

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.SignalCellularConnectedNoInternet0Bar
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.call.CallAudioRoute
import com.example.call.CallNetworkQuality
import com.example.call.CallVideoSurfaceController
import com.example.call.CallVideoTrackHandle
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.ElectricPurpleBright
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SoftLavender
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VybesAvatar

@Composable
fun CallPulsingAvatar(
    avatarUrl: String?,
    displayName: String,
    isPulsing: Boolean,
    size: Dp = 128.dp,
    accentColor: Color = ElectricPurpleBright,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.size(size + 52.dp), contentAlignment = Alignment.Center) {
        if (isPulsing) {
            val transition = rememberInfiniteTransition(label = "call_ring_pulse")
            val ringScale by transition.animateFloat(
                initialValue = 1f,
                targetValue = 1.32f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "ring_scale"
            )
            val ringAlpha by transition.animateFloat(
                initialValue = 0.55f,
                targetValue = 0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "ring_alpha"
            )
            Box(
                modifier = Modifier
                    .size(size + 8.dp)
                    .scale(ringScale)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = ringAlpha * 0.45f))
                    .border(1.5.dp, accentColor.copy(alpha = ringAlpha), CircleShape)
            )
            Box(
                modifier = Modifier
                    .size(size + 26.dp)
                    .clip(CircleShape)
                    .border(1.dp, NeonCyan.copy(alpha = ringAlpha * 0.65f), CircleShape)
            )
        }
        VybesAvatar(
            imageUrl = avatarUrl,
            displayName = displayName,
            size = size,
            showRing = true,
            ringBrush = Brush.linearGradient(listOf(accentColor, NeonCyan))
        )
    }
}

@Composable
fun CallControlButton(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = ElevatedGlass,
    contentColor: Color = TextPrimary,
    activeBorderColor: Color? = null,
    enabled: Boolean = true,
    buttonSize: Dp = 60.dp,
    testTag: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = CircleShape,
            color = if (enabled) containerColor else containerColor.copy(alpha = 0.45f),
            border = activeBorderColor?.let { BorderStroke(1.5.dp, it) }
                ?: BorderStroke(1.dp, GlassBorder),
            modifier = Modifier
                .size(buttonSize.coerceAtLeast(48.dp))
                .testTag(testTag)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = if (enabled) contentColor else TextMuted,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        if (label.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (enabled) TextSecondary else TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ConnectionQualityPill(
    quality: CallNetworkQuality,
    isReconnecting: Boolean,
    modifier: Modifier = Modifier
) {
    val (label, color, icon) = when {
        isReconnecting -> Triple("Reconnecting…", AmberWarning, Icons.Rounded.SignalCellularConnectedNoInternet0Bar)
        quality == CallNetworkQuality.EXCELLENT -> Triple("HD", EmeraldLive, Icons.Rounded.SignalCellularAlt)
        quality == CallNetworkQuality.GOOD -> Triple("Good", NeonCyan, Icons.Rounded.SignalCellularAlt)
        quality == CallNetworkQuality.POOR -> Triple("Weak", AmberWarning, Icons.Rounded.WarningAmber)
        quality == CallNetworkQuality.LOST -> Triple("No signal", CoralError, Icons.Rounded.SignalCellularConnectedNoInternet0Bar)
        else -> Triple("Connected", EmeraldLive, Icons.Rounded.SignalCellularAlt)
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = Color(0xB30D0D16),
        border = BorderStroke(1.dp, color.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = color)
        }
    }
}

@Composable
fun CallPermissionBanner(
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = AmberWarning.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(18.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) {
                    Text(actionLabel, color = NeonCyan, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
fun AudioRoutePickerDialog(
    activeRoute: CallAudioRoute,
    availableRoutes: List<CallAudioRoute>,
    bluetoothPermissionGranted: Boolean,
    onSelectRoute: (CallAudioRoute) -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        title = { Text("Audio Output", color = TextPrimary, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val displayRoutes = if (availableRoutes.isEmpty()) {
                    listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER)
                } else availableRoutes

                displayRoutes.forEach { route ->
                    val (label, icon) = when (route) {
                        CallAudioRoute.EARPIECE -> "Earpiece" to Icons.Rounded.PhoneInTalk
                        CallAudioRoute.SPEAKER -> "Speaker" to Icons.Rounded.VolumeUp
                        CallAudioRoute.WIRED_HEADSET -> "Wired Headset" to Icons.Rounded.Headset
                        CallAudioRoute.BLUETOOTH -> "Bluetooth" to Icons.Rounded.BluetoothAudio
                    }
                    val selected = activeRoute == route
                    Surface(
                        onClick = {
                            onSelectRoute(route)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) ElectricPurple.copy(alpha = 0.28f) else ElevatedGlass,
                        border = BorderStroke(1.dp, if (selected) ElectricPurpleBright else GlassBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("audio_route_option_${route.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(icon, contentDescription = null, tint = if (selected) NeonCyan else SoftLavender, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(label, color = TextPrimary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            if (selected) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = NeonCyan, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (!bluetoothPermissionGranted) {
                    TextButton(
                        onClick = {
                            onDismiss()
                            onRequestBluetoothPermission()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.BluetoothAudio, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Allow Bluetooth device access", color = NeonCyan)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = SoftLavender) }
        }
    )
}

/**
 * Provider-agnostic Compose wrapper around `CallVideoSurfaceController`.
 * Never references LiveKit or WebRTC classes directly.
 */
@Composable
fun CallVideoSurface(
    controller: CallVideoSurfaceController?,
    track: CallVideoTrackHandle?,
    mirror: Boolean,
    modifier: Modifier = Modifier
) {
    if (controller == null || track == null) return
    val context = LocalContext.current
    val rendererView = remember(controller) { controller.createRendererView(context) }

    DisposableEffect(rendererView, controller) {
        onDispose {
            controller.releaseRendererView(rendererView)
        }
    }

    AndroidView(
        factory = { rendererView },
        update = { view -> controller.bindTrack(view, track, mirror) },
        modifier = modifier.fillMaxSize()
    )
}
