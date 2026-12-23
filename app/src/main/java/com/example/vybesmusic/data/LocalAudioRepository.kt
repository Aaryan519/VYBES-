package com.example.vybesmusic.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.example.vybesmusic.model.LocalSortOrder
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LocalAudioRepository(private val context: Context) {

    fun requiredAudioPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, requiredAudioPermission()) == PackageManager.PERMISSION_GRANTED

    suspend fun scanDeviceAudio(
        sortOrder: LocalSortOrder = LocalSortOrder.RECENTLY_ADDED,
        query: String = ""
    ): List<MusicTrack> = withContext(Dispatchers.IO) {
        if (!hasAudioPermission()) return@withContext emptyList()

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DATE_ADDED
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sqlSort = when (sortOrder) {
            LocalSortOrder.RECENTLY_ADDED -> "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            LocalSortOrder.TITLE_AZ -> "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
            LocalSortOrder.ARTIST -> "${MediaStore.Audio.Media.ARTIST} COLLATE NOCASE ASC"
            LocalSortOrder.DURATION -> "${MediaStore.Audio.Media.DURATION} DESC"
        }

        val results = mutableListOf<MusicTrack>()
        val albumArtBase = Uri.parse("content://media/external/audio/albumart")

        runCatching {
            context.contentResolver.query(collection, projection, selection, null, sqlSort)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val duration = cursor.getLong(durationCol)
                    if (duration < 5_000L) continue
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol).orEmpty().ifBlank { "Untitled Track" }
                    val artist = cursor.getString(artistCol).orEmpty().let {
                        if (it.isBlank() || it == "<unknown>") "Local Artist" else it
                    }
                    val album = cursor.getString(albumCol).orEmpty()
                    val albumId = cursor.getLong(albumIdCol)
                    val dateAdded = cursor.getLong(addedCol)
                    val contentUri = ContentUris.withAppendedId(collection, id).toString()
                    val artUri = if (albumId > 0L) ContentUris.withAppendedId(albumArtBase, albumId).toString() else ""

                    results.add(
                        MusicTrack(
                            id = "local_$id",
                            title = title,
                            artist = artist,
                            album = album,
                            artworkUrl = artUri,
                            durationMs = duration,
                            source = TrackSource.LOCAL,
                            localContentUri = contentUri,
                            dateAddedSec = dateAdded
                        )
                    )
                }
            }
        }

        val trimmed = query.trim().lowercase()
        if (trimmed.isEmpty()) results else results.filter {
            it.title.lowercase().contains(trimmed) ||
                it.artist.lowercase().contains(trimmed) ||
                it.album.lowercase().contains(trimmed)
        }
    }
}
