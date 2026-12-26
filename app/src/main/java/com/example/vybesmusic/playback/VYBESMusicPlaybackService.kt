package com.example.vybesmusic.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Dedicated mediaPlayback ForegroundService for VYBES Music.
 * Hosts platform MediaSession + lock-screen / notification transport controls with album art.
 */
class VYBESMusicPlaybackService : Service() {

    private lateinit var mediaSession: MediaSession
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateJob: Job? = null
    private var artJob: Job? = null
    private var lastArtUrl: String = ""
    private var lastTrackKey: String = ""
    private var artRequestToken: Long = 0L
    private var cachedArt: Bitmap? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        mediaSession = MediaSession(this, "VYBESMusicSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    YouTubePlayerController.getInstance(applicationContext).togglePlayPause(forcePlay = true)
                }

                override fun onPause() {
                    YouTubePlayerController.getInstance(applicationContext).pause()
                }

                override fun onSkipToNext() {
                    YouTubePlayerController.getInstance(applicationContext).skipNext()
                }

                override fun onSkipToPrevious() {
                    YouTubePlayerController.getInstance(applicationContext).skipPrevious()
                }

                override fun onSeekTo(pos: Long) {
                    YouTubePlayerController.getInstance(applicationContext).seekTo(pos)
                }

                override fun onStop() {
                    YouTubePlayerController.getInstance(applicationContext).pause()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            })
            isActive = true
        }

        val controller = YouTubePlayerController.getInstance(applicationContext)
        stateJob = serviceScope.launch {
            controller.state.collect { snap ->
                val track = snap.currentTrack
                if (track == null) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    return@collect
                }
                if (track.stableKey != lastTrackKey || track.artworkUrl != lastArtUrl) {
                    lastTrackKey = track.stableKey
                    lastArtUrl = track.artworkUrl
                    // Clear stale bitmap immediately so previous song art NEVER flashes
                    cachedArt = null
                    val token = ++artRequestToken
                    val expectedUrl = track.artworkUrl
                    val expectedTitle = snap.titleOrEmpty()
                    val expectedArtist = snap.artistOrEmpty()
                    fetchArtwork(expectedUrl) { bmp ->
                        if (token == artRequestToken && expectedUrl == lastArtUrl) {
                            cachedArt = bmp
                            val latest = controller.state.value
                            if (latest.currentTrack?.stableKey == track.stableKey) {
                                updateMediaSessionAndNotification(
                                    expectedTitle,
                                    expectedArtist,
                                    latest.isPlaying,
                                    latest.positionMs,
                                    latest.durationMs,
                                    bmp
                                )
                            }
                        }
                    }
                }
                updateMediaSessionAndNotification(snap.titleOrEmpty(), snap.artistOrEmpty(), snap.isPlaying, snap.positionMs, snap.durationMs, cachedArt)
            }
        }
    }

    private fun com.example.vybesmusic.model.MusicPlayerSnapshot.titleOrEmpty() = currentTrack?.title.orEmpty()
    private fun com.example.vybesmusic.model.MusicPlayerSnapshot.artistOrEmpty() = currentTrack?.artist.orEmpty()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = YouTubePlayerController.getInstance(applicationContext)
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> controller.togglePlayPause()
            ACTION_NEXT -> controller.skipNext()
            ACTION_PREV -> controller.skipPrevious()
            ACTION_STOP -> {
                controller.pause()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        val snap = controller.state.value
        val notif = buildNotification(
            snap.currentTrack?.title.orEmpty().ifBlank { getString(R.string.vybes_music_brand) },
            snap.currentTrack?.artist.orEmpty(),
            snap.isPlaying,
            cachedArt
        )
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
        }
        return START_NOT_STICKY
    }

    private fun updateMediaSessionAndNotification(
        title: String,
        artist: String,
        isPlaying: Boolean,
        positionMs: Long,
        durationMs: Long,
        artwork: Bitmap?
    ) {
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs.coerceAtLeast(0L))
            .apply {
                if (artwork != null) putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artwork)
            }
            .build()
        mediaSession.setMetadata(metadata)

        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_STOP

        val playbackState = PlaybackState.Builder()
            .setActions(actions)
            .setState(
                if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                positionMs.coerceAtLeast(0L),
                1.0f
            )
            .build()
        mediaSession.setPlaybackState(playbackState)

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(title, artist, isPlaying, artwork))
    }

    private fun buildNotification(title: String, artist: String, isPlaying: Boolean, artwork: Bitmap?): Notification {
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevAction = Notification.Action.Builder(
            android.R.drawable.ic_media_previous,
            getString(R.string.vybes_music_cd_previous),
            servicePendingIntent(ACTION_PREV, 1)
        ).build()

        val playPauseAction = Notification.Action.Builder(
            if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            getString(R.string.vybes_music_cd_play_pause),
            servicePendingIntent(ACTION_PLAY_PAUSE, 2)
        ).build()

        val nextAction = Notification.Action.Builder(
            android.R.drawable.ic_media_next,
            getString(R.string.vybes_music_cd_next),
            servicePendingIntent(ACTION_NEXT, 3)
        ).build()

        val style = Notification.MediaStyle()
            .setMediaSession(mediaSession.sessionToken)
            .setShowActionsInCompactView(0, 1, 2)

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vybes_music_mark)
            .setContentTitle(title)
            .setContentText(artist.ifBlank { getString(R.string.vybes_music_brand) })
            .setLargeIcon(artwork)
            .setContentIntent(contentIntent)
            .setStyle(style)
            .addAction(prevAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .setOngoing(isPlaying)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
    }

    private fun servicePendingIntent(action: String, code: Int): PendingIntent {
        val intent = Intent(this, VYBESMusicPlaybackService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun fetchArtwork(url: String, onDone: (Bitmap?) -> Unit) {
        artJob?.cancel()
        if (url.isBlank()) {
            onDone(null)
            return
        }
        artJob = serviceScope.launch(Dispatchers.IO) {
            val bmp = runCatching {
                val loader = ImageLoader(this@VYBESMusicPlaybackService)
                val req = ImageRequest.Builder(this@VYBESMusicPlaybackService)
                    .data(url)
                    .allowHardware(false)
                    .size(256, 256)
                    .build()
                ((loader.execute(req) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
            }.getOrNull()
            launch(Dispatchers.Main) { onDone(bmp) }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vybes_music_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vybes_music_notification_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stateJob?.cancel()
        artJob?.cancel()
        mediaSession.isActive = false
        mediaSession.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "vybes_music_playback_channel"
        const val NOTIFICATION_ID = 4201
        const val ACTION_START = "com.example.vybesmusic.action.START"
        const val ACTION_PLAY_PAUSE = "com.example.vybesmusic.action.PLAY_PAUSE"
        const val ACTION_NEXT = "com.example.vybesmusic.action.NEXT"
        const val ACTION_PREV = "com.example.vybesmusic.action.PREV"
        const val ACTION_STOP = "com.example.vybesmusic.action.STOP"

        fun ensureRunning(context: Context) {
            runCatching {
                val intent = Intent(context, VYBESMusicPlaybackService::class.java).setAction(ACTION_START)
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }
}
