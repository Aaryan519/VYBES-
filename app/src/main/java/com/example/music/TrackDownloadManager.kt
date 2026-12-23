package com.example.music

import android.content.Context
import android.net.Uri
import com.example.data.model.VybesTrack
import com.example.util.MediaUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

class TrackDownloadManager(context: Context) {
    private val appContext = context.applicationContext
    private val downloadDir = File(appContext.filesDir, "vybes_downloads").apply { mkdirs() }
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun localFileFor(trackId: String): File =
        File(downloadDir, "${MediaUtils.sanitizeFirestoreId(trackId)}.mp3")

    fun isDownloaded(trackId: String): Boolean {
        val f = localFileFor(trackId)
        return f.exists() && f.length() > 1024L
    }

    suspend fun downloadTrack(track: VybesTrack): Result<VybesTrack> = withContext(Dispatchers.IO) {
        runCatching {
            require(track.downloadable) {
                "Offline download is only permitted when authorized by the track owner."
            }
            val url = track.remoteStreamUrl.ifBlank { track.streamUrl }
            require(url.startsWith("https://")) { "Invalid stream URL for download" }

            val target = localFileFor(track.trackId)
            val temp = File(downloadDir, "${target.name}.part")
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("Download failed (HTTP ${response.code})")
                }
                val body = response.body ?: error("Empty download response")
                temp.outputStream().use { out ->
                    body.byteStream().copyTo(out)
                }
            }
            if (target.exists()) target.delete()
            check(temp.renameTo(target)) { "Failed to finalize offline track" }
            val fileUri = Uri.fromFile(target).toString()
            track.copy(
                streamUrl = fileUri,
                localUri = fileUri,
                provider = "OFFLINE"
            )
        }
    }

    suspend fun deleteDownload(trackId: String): Boolean = withContext(Dispatchers.IO) {
        val f = localFileFor(trackId)
        if (f.exists()) f.delete() else true
    }
}
