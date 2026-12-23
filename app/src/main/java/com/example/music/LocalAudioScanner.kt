package com.example.music

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import com.example.data.model.VybesTrack
import com.example.util.MediaUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object LocalAudioScanner {

    suspend fun scanDeviceAudio(context: Context): List<VybesTrack> = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<VybesTrack>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 5000"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        runCatching {
            context.contentResolver.query(collection, projection, selection, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)

                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol).orEmpty().ifBlank { "Local Track" }
                    val artist = cursor.getString(artistCol).orEmpty()
                        .takeUnless { it == "<unknown>" }.orEmpty()
                        .ifBlank { "Local Artist" }
                    val album = cursor.getString(albumCol).orEmpty()
                    val durationMs = cursor.getLong(durationCol).coerceAtLeast(0L)
                    val albumId = cursor.getLong(albumIdCol)

                    val contentUri = ContentUris.withAppendedId(collection, mediaId)
                    val artUri = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"),
                        albumId
                    )
                    tracks.add(
                        VybesTrack(
                            trackId = "local_$mediaId",
                            title = title,
                            artist = artist,
                            album = album,
                            artworkUrl = artUri.toString(),
                            streamUrl = contentUri.toString(),
                            remoteStreamUrl = contentUri.toString(),
                            durationMs = durationMs,
                            provider = "LOCAL",
                            downloadable = false,
                            fullTrackAvailable = true,
                            localUri = contentUri.toString()
                        )
                    )
                }
            }
        }
        tracks
    }

    suspend fun trackFromUri(context: Context, uri: Uri): VybesTrack? = withContext(Dispatchers.IO) {
        runCatching {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }
                ?: uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
                ?: "Device Audio"
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() } ?: "Local Artist"
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            retriever.release()

            val id = "local_${MediaUtils.sanitizeFirestoreId(uri.toString()).takeLast(24)}"
            VybesTrack(
                trackId = id,
                title = title,
                artist = artist,
                album = album,
                streamUrl = uri.toString(),
                remoteStreamUrl = uri.toString(),
                durationMs = durationMs,
                provider = "LOCAL",
                downloadable = false,
                fullTrackAvailable = true,
                localUri = uri.toString()
            )
        }.getOrNull()
    }
}
