package com.example.vybesmusic.theme

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.vybesmusic.model.DownloadProgress
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.TrackSource
import com.example.vybesmusic.model.formatMusicTime

enum class GlassElevation { LOW, MID, HIGH }

@Composable
fun LiquidGlassContainer(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    elevation: GlassElevation = GlassElevation.LOW,
    shadowElevation: Dp = 8.dp,
    tintColor: Color? = null,
    borderWidth: Dp = 0.85.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val glass = LocalLiquidGlass.current
    val tilt = LocalDeviceTilt.current

    val topFill = when (elevation) {
        GlassElevation.LOW -> glass.glassLow
        GlassElevation.MID -> glass.glassMid
        GlassElevation.HIGH -> glass.glassHigh
    }
    val bottomFill = topFill.copy(alpha = (topFill.alpha * 0.58f).coerceAtLeast(0.03f))
    val baseBrush = if (tintColor != null) {
        Brush.verticalGradient(
            listOf(
                tintColor.copy(alpha = if (glass.isDark) 0.28f else 0.16f),
                topFill,
                bottomFill
            )
        )
    } else {
        Brush.verticalGradient(listOf(topFill, bottomFill))
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = shadowElevation,
                shape = shape,
                ambientColor = glass.shadowColor,
                spotColor = glass.shadowColor
            )
            .clip(shape)
            .background(baseBrush, shape)
            .border(
                border = BorderStroke(
                    width = borderWidth,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            glass.specularHighlight.copy(alpha = (glass.specularHighlight.alpha + 0.12f * tilt.y).coerceIn(0.12f, 1f)),
                            glass.borderStroke,
                            glass.borderStroke.copy(alpha = glass.borderStroke.alpha * 0.55f)
                        ),
                        start = Offset(0f + tilt.x * 160f, 0f),
                        end = Offset(400f + tilt.x * 160f, 400f + tilt.y * 160f)
                    )
                ),
                shape = shape
            )
            .drawWithContent {
                drawContent()
                // Subtle tilt-reactive top specular gleam
                val sheenX = size.width * (0.5f + tilt.x * 0.35f)
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            glass.specularHighlight.copy(alpha = if (glass.isDark) 0.42f else 0.85f),
                            Color.Transparent
                        ),
                        startX = sheenX - size.width * 0.45f,
                        endX = sheenX + size.width * 0.45f
                    ),
                    start = Offset(0f, 1.2f),
                    end = Offset(size.width, 1.2f),
                    strokeWidth = 1.6f
                )
            },
        content = content
    )
}

fun Modifier.liquidPress(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    onClick: () -> Unit
): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
        label = "liquidPressScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = androidx.compose.material3.ripple(),
            enabled = enabled
        ) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
}

@Composable
fun VybesMusicLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 30.dp
) {
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(size * 0.30f),
        color = Color(0xFF07060F),
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(MusicBrandColors.PrismViolet, MusicBrandColors.ElectricCyan)
            )
        )
    ) {
        Image(
            painter = painterResource(id = R.drawable.vybes_icon_fg),
            contentDescription = stringResource(R.string.vybes_music_cd_logo),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(size * 0.30f))
        )
    }
}

@Composable
fun EqualizerBars(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barColor: Color = MusicBrandColors.RedPlay,
    height: Dp = 16.dp
) {
    val transition = rememberInfiniteTransition(label = "eqBars")
    val h1 by transition.animateFloat(
        initialValue = 0.25f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
        label = "eq1"
    )
    val h2 by transition.animateFloat(
        initialValue = 0.85f, targetValue = 0.2f,
        animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse),
        label = "eq2"
    )
    val h3 by transition.animateFloat(
        initialValue = 0.35f, targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(370, easing = LinearEasing), RepeatMode.Reverse),
        label = "eq3"
    )

    Row(
        modifier = modifier.height(height),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        listOf(h1, h2, h3).forEach { fraction ->
            val actual = if (isPlaying) fraction else 0.28f
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(height * actual)
                    .clip(RoundedCornerShape(50))
                    .background(barColor)
            )
        }
    }
}

@Composable
fun ShimmerTrackSkeleton(
    modifier: Modifier = Modifier
) {
    val glass = LocalLiquidGlass.current
    val transition = rememberInfiniteTransition(label = "shimmer")
    val xShift by transition.animateFloat(
        initialValue = -200f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(tween(1150, easing = LinearEasing)),
        label = "shimmerX"
    )
    val shimmerBrush = Brush.linearGradient(
        colors = listOf(
            glass.glassLow,
            glass.glassHigh,
            glass.glassLow
        ),
        start = Offset(xShift, 0f),
        end = Offset(xShift + 260f, 100f)
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(shimmerBrush)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.68f)
                    .height(14.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(shimmerBrush)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.42f)
                    .height(11.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(shimmerBrush)
            )
        }
    }
}

@Composable
fun TrackArtworkThumb(
    artworkUrl: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    cornerRadius: Dp = 12.dp
) {
    val glass = LocalLiquidGlass.current
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(glass.elevatedSurface),
        contentAlignment = Alignment.Center
    ) {
        if (artworkUrl.isNotBlank()) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = contentDescription,
                tint = glass.textTertiary,
                modifier = Modifier.size(size * 0.45f)
            )
        }
    }
}

@Composable
fun GlassTrackRow(
    track: MusicTrack,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    isLiked: Boolean,
    isDownloaded: Boolean,
    downloadProgress: DownloadProgress? = null,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onStartRadio: () -> Unit,
    onDownloadOrRemove: () -> Unit,
    onSaveToDevice: () -> Unit,
    onAddToPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null
) {
    val glass = LocalLiquidGlass.current
    var menuExpanded by remember { mutableStateOf(false) }

    val rowModifier = modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 3.dp)
        .let { if (testTag != null) it.testTag(testTag) else it }

    LiquidGlassContainer(
        modifier = rowModifier.liquidPress(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        elevation = if (isCurrentTrack) GlassElevation.MID else GlassElevation.LOW,
        shadowElevation = if (isCurrentTrack) 6.dp else 1.dp,
        tintColor = if (isCurrentTrack) glass.accentPrimary else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 2.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(contentAlignment = Alignment.Center) {
                TrackArtworkThumb(
                    artworkUrl = track.artworkUrl,
                    contentDescription = track.title,
                    size = 52.dp,
                    cornerRadius = 11.dp
                )
                if (isCurrentTrack) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(Color.Black.copy(alpha = 0.48f)),
                        contentAlignment = Alignment.Center
                    ) {
                        EqualizerBars(isPlaying = isPlaying, barColor = MusicBrandColors.RedPlay, height = 18.dp)
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isCurrentTrack) MusicBrandColors.RedPlay else glass.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isDownloaded) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Downloaded offline",
                            tint = MusicBrandColors.EmeraldMint,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = buildString {
                            append(track.artist.ifBlank { "Unknown Artist" })
                            if (track.durationMs > 0L) {
                                append(" • ")
                                append(formatMusicTime(track.durationMs))
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = glass.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (downloadProgress != null) {
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        progress = { downloadProgress.progress.coerceIn(0.05f, 1f) },
                        color = MusicBrandColors.EmeraldMint,
                        trackColor = glass.glassMid,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                IconButton(
                    onClick = onToggleLike,
                    modifier = Modifier.testTag("track_like_${track.downloadSafeId}")
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = stringResource(R.string.vybes_music_cd_like),
                        tint = if (isLiked) MusicBrandColors.AuroraMagenta else glass.textTertiary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("track_menu_${track.downloadSafeId}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.vybes_music_cd_more),
                        tint = glass.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = glass.elevatedSurface
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.vybes_music_play_next), color = glass.textPrimary) },
                        leadingIcon = { Icon(Icons.Rounded.QueuePlayNext, null, tint = glass.textSecondary) },
                        onClick = { menuExpanded = false; onPlayNext() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.vybes_music_add_to_queue), color = glass.textPrimary) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = glass.textSecondary) },
                        onClick = { menuExpanded = false; onAddToQueue() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.vybes_music_start_radio), color = glass.textPrimary) },
                        leadingIcon = { Icon(Icons.Rounded.Radio, null, tint = MusicBrandColors.ElectricCyan) },
                        onClick = { menuExpanded = false; onStartRadio() }
                    )
                    if (track.source != TrackSource.LOCAL) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(if (isDownloaded) R.string.vybes_music_remove_download else R.string.vybes_music_download),
                                    color = glass.textPrimary
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (isDownloaded) Icons.Rounded.DeleteOutline else Icons.Rounded.Download,
                                    null,
                                    tint = if (isDownloaded) MusicBrandColors.CoralAlert else MusicBrandColors.EmeraldMint
                                )
                            },
                            onClick = { menuExpanded = false; onDownloadOrRemove() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.vybes_music_save_to_device), color = glass.textPrimary) },
                        leadingIcon = { Icon(Icons.Rounded.SaveAlt, null, tint = glass.textSecondary) },
                        onClick = { menuExpanded = false; onSaveToDevice() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.vybes_music_add_to_playlist), color = glass.textPrimary) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = glass.textSecondary) },
                        onClick = { menuExpanded = false; onAddToPlaylist() }
                    )
                }
            }
        }
    }
}

@Composable
fun OfflineModeBanner(
    visible: Boolean,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = LocalLiquidGlass.current
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            color = MusicBrandColors.CoralAlert.copy(alpha = if (glass.isDark) 0.22f else 0.14f),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MusicBrandColors.CoralAlert.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("music_offline_banner")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.WifiOff,
                    contentDescription = null,
                    tint = MusicBrandColors.CoralAlert,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.vybes_music_offline_banner),
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.textPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 2
                )
                TextButton(
                    onClick = onOpenDownloads,
                    modifier = Modifier.testTag("music_offline_open_downloads")
                ) {
                    Text(
                        stringResource(R.string.vybes_music_offline_open_downloads),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MusicBrandColors.CoralAlert
                    )
                }
            }
        }
    }
}

@Composable
fun GlassChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null
) {
    val glass = LocalLiquidGlass.current
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) glass.activePillBg else glass.glassLow,
        border = BorderStroke(
            width = 0.85.dp,
            color = if (selected) glass.activePillBg else glass.borderStroke
        ),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            leadingIcon?.invoke()
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) glass.activePillText else glass.textPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
fun rememberNetworkConnected(): Boolean {
    val context = LocalContext.current
    val cm = remember(context) {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }

    fun checkNow(): Boolean {
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    var connected by remember { mutableStateOf(checkNow()) }

    DisposableEffect(cm) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                connected = true
            }

            override fun onLost(network: Network) {
                connected = checkNow()
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                connected = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(request, callback) }
        onDispose { runCatching { cm.unregisterNetworkCallback(callback) } }
    }
    return connected
}

@Composable
fun PlayPillBadge(
    modifier: Modifier = Modifier
) {
    val glass = LocalLiquidGlass.current
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(glass.activePillBg),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = glass.activePillText,
            modifier = Modifier.size(20.dp)
        )
    }
}
