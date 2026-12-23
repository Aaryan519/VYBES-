package com.example.vybesmusic.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.example.vybesmusic.model.DownloadProgress
import com.example.vybesmusic.model.MusicTrack
import com.example.vybesmusic.model.OfflineTrackRecord
import com.example.vybesmusic.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted offline vault for VYBES Music.
 * - Uses Android Keystore AES-256-GCM to encrypt audio `.vybes` blobs, thumbnails, and the index.
 * - Decrypts into app-private play cache on Dispatchers.IO for smooth seekable offline playback.
 * - Exports clean decrypted files to Music/VYBES/ via MediaStore on API 29+ (zero broad storage perms).
 */
class OfflineDownloadsRepository(private val context: Context) {

    private val vaultDir = File(context.filesDir, "offline_music").apply { mkdirs() }
    private val cacheDir = File(context.cacheDir, "vybes_offline_play_cache").apply { mkdirs() }
    private val indexFile = File(vaultDir, "index.vybes")
    private val indexMutex = Mutex()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _downloads = MutableStateFlow<List<OfflineTrackRecord>>(emptyList())
    val downloads: StateFlow<List<OfflineTrackRecord>> = _downloads.asStateFlow()

    private val _activeProgress = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    val activeProgress: StateFlow<Map<String, DownloadProgress>> = _activeProgress.asStateFlow()

    private val _totalBytes = MutableStateFlow(0L)
    val totalBytes: StateFlow<Long> = _totalBytes.asStateFlow()

    suspend fun initialize() = withContext(Dispatchers.IO) {
        cleanupTempFiles()
        loadIndex()
    }

    private fun cleanupTempFiles() {
        vaultDir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".part") || f.name.endsWith(".tmp")) f.delete()
        }
        cacheDir.listFiles()?.forEach { it.delete() }
    }

    private fun getOrCreateKey(): SecretKey {
        val alias = "vybes_music_vault_aes_key"
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(alias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun safeVaultFile(name: String): File {
        val clean = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val file = File(vaultDir, clean).canonicalFile
        require(file.path.startsWith(vaultDir.canonicalPath + File.separator)) { "Invalid vault path" }
        return file
    }

    private fun encryptBytesToFile(data: ByteArray, target: File) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val tmp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(iv.size)
            out.write(iv)
            CipherOutputStream(out, cipher).use { cos ->
                cos.write(data)
            }
        }
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private fun decryptFileToBytes(source: File): ByteArray {
        FileInputStream(source).use { input ->
            val ivSize = input.read()
            require(ivSize in 12..16) { "Corrupted encrypted blob header" }
            val iv = ByteArray(ivSize)
            val readIv = input.read(iv)
            require(readIv == ivSize) { "Incomplete IV" }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            return CipherInputStream(input, cipher).use { it.readBytes() }
        }
    }

    private fun encryptStreamFromHttp(url: String, target: File, progressKey: String, onProgress: (Float) -> Unit): Pair<Long, String> {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "VYBESMusic/1.0")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Download failed (HTTP ${resp.code})")
            val body = resp.body ?: error("Empty download response")
            val contentType = body.contentType()?.toString().orEmpty()
            val mime = when {
                contentType.contains("mp4") || contentType.contains("m4a") -> "audio/mp4"
                contentType.contains("webm") -> "audio/webm"
                contentType.contains("ogg") -> "audio/ogg"
                else -> "audio/mpeg"
            }
            val totalLen = body.contentLength()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val tmp = File(target.parentFile, "${target.name}.part")
            var written = 0L
            FileOutputStream(tmp).use { out ->
                out.write(iv.size)
                out.write(iv)
                CipherOutputStream(out, cipher).use { cos ->
                    val buf = ByteArray(16 * 1024)
                    val src = body.byteStream()
                    while (true) {
                        val n = src.read(buf)
                        if (n <= 0) break
                        cos.write(buf, 0, n)
                        written += n
                        if (totalLen > 0L) {
                            onProgress((written.toFloat() / totalLen.toFloat()).coerceIn(0.02f, 0.96f))
                        } else {
                            onProgress(((written % (2 * 1024 * 1024)) / (2f * 1024f * 1024f)).coerceIn(0.1f, 0.9f))
                        }
                    }
                }
            }
            if (written < 8 * 1024L) {
                tmp.delete()
                error("Downloaded audio appears incomplete or unavailable")
            }
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            return written to mime
        }
    }

    suspend fun downloadTrack(track: MusicTrack, resolvedAudioUrl: String): Result<OfflineTrackRecord> =
        withContext(Dispatchers.IO) {
            val safeId = track.downloadSafeId
            updateProgress(safeId, DownloadProgress(safeId, 0.05f, "Starting…"))
            try {
                val blobFile = safeVaultFile("$safeId.vybes")
                val (sizeBytes, mime) = encryptStreamFromHttp(resolvedAudioUrl, blobFile, safeId) { p ->
                    updateProgress(safeId, DownloadProgress(safeId, p, "Encrypting…"))
                }

                // Best-effort encrypted thumbnail
                var hasArt = false
                if (track.artworkUrl.startsWith("https://") || track.artworkUrl.startsWith("http://")) {
                    runCatching {
                        val req = Request.Builder().url(track.artworkUrl).build()
                        client.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val bytes = resp.body?.bytes()
                                if (bytes != null && bytes.size in 512..2_000_000) {
                                    encryptBytesToFile(bytes, safeVaultFile("$safeId.art.vybes"))
                                    hasArt = true
                                }
                            }
                        }
                    }
                }

                val offlineTrack = track.copy(
                    source = TrackSource.OFFLINE,
                    offlineEncryptedId = safeId,
                    directAudioUrl = null
                )
                val record = OfflineTrackRecord(
                    track = offlineTrack,
                    fileSizeBytes = sizeBytes,
                    savedAtMs = System.currentTimeMillis(),
                    mimeType = mime,
                    hasArtwork = hasArt
                )

                indexMutex.withLock {
                    val next = _downloads.value.filterNot { it.track.downloadSafeId == safeId } + record
                    _downloads.value = next.sortedByDescending { it.savedAtMs }
                    recalcTotalBytes()
                    saveIndexLocked()
                }
                updateProgress(safeId, null)
                Result.success(record)
            } catch (e: Exception) {
                updateProgress(safeId, null)
                Result.failure(e)
            }
        }

    fun isDownloaded(track: MusicTrack): Boolean {
        val safeId = track.offlineEncryptedId ?: track.downloadSafeId
        return _downloads.value.any { it.track.downloadSafeId == safeId || it.track.offlineEncryptedId == safeId }
    }

    fun getRecord(track: MusicTrack): OfflineTrackRecord? {
        val safeId = track.offlineEncryptedId ?: track.downloadSafeId
        return _downloads.value.firstOrNull { it.track.downloadSafeId == safeId || it.track.offlineEncryptedId == safeId }
    }

    /** Decrypts an offline blob into an app-private seekable play-cache file. */
    suspend fun decryptToPlayCache(track: MusicTrack): File? = withContext(Dispatchers.IO) {
        val record = getRecord(track) ?: return@withContext null
        val safeId = record.track.downloadSafeId
        val blob = safeVaultFile("$safeId.vybes")
        if (!blob.exists()) return@withContext null
        val ext = if (record.mimeType.contains("mp4")) "m4a" else "mp3"
        val outFile = File(cacheDir, "$safeId.$ext")
        if (outFile.exists() && outFile.length() > 8 * 1024L) return@withContext outFile

        runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            FileInputStream(blob).use { input ->
                val ivSize = input.read()
                require(ivSize in 12..16)
                val iv = ByteArray(ivSize)
                input.read(iv)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
                CipherInputStream(input, cipher).use { cis ->
                    FileOutputStream(outFile).use { fos ->
                        cis.copyTo(fos, 16 * 1024)
                    }
                }
            }
            outFile
        }.onFailure { outFile.delete() }.getOrNull()
    }

    suspend fun removeDownload(trackId: String) = withContext(Dispatchers.IO) {
        val clean = trackId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(80)
        runCatching { safeVaultFile("$clean.vybes").delete() }
        runCatching { safeVaultFile("$clean.art.vybes").delete() }
        cacheDir.listFiles()?.filter { it.name.startsWith(clean) }?.forEach { it.delete() }
        indexMutex.withLock {
            _downloads.value = _downloads.value.filterNot { it.track.downloadSafeId == clean || it.track.offlineEncryptedId == clean }
            recalcTotalBytes()
            saveIndexLocked()
        }
    }

    suspend fun clearAllDownloads() = withContext(Dispatchers.IO) {
        vaultDir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".vybes")) f.delete()
        }
        cacheDir.listFiles()?.forEach { it.delete() }
        indexMutex.withLock {
            _downloads.value = emptyList()
            _totalBytes.value = 0L
            saveIndexLocked()
        }
    }

    /**
     * Explicit "Save to device" export into Music/VYBES/ via MediaStore on API 29+.
     * Returns true if exported directly; on API < 29 returns Result.failure with marker "SAF_REQUIRED".
     */
    suspend fun exportToDeviceMusic(
        track: MusicTrack,
        streamUrlFallback: String?
    ): Result<String> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext Result.failure(IllegalStateException("SAF_REQUIRED"))
        }
        try {
            val safeName = track.title.replace(Regex("[^a-zA-Z0-9 _-]"), "").trim().take(60).ifBlank { "VYBES_Track" }
            val record = getRecord(track)
            val mime = record?.mimeType ?: "audio/mpeg"
            val ext = if (mime.contains("mp4")) "m4a" else "mp3"
            val displayName = "$safeName.$ext"

            val sourceFile: File? = when {
                record != null -> decryptToPlayCache(track)
                !track.localContentUri.isNullOrBlank() -> null
                !streamUrlFallback.isNullOrBlank() -> {
                    val temp = File(cacheDir, "export_${track.downloadSafeId}.$ext")
                    val req = Request.Builder().url(streamUrlFallback).header("User-Agent", "VYBESMusic/1.0").build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) error("Could not fetch audio for export (HTTP ${resp.code})")
                        resp.body?.byteStream()?.use { inp ->
                            FileOutputStream(temp).use { out -> inp.copyTo(out) }
                        }
                    }
                    temp
                }
                else -> error("No audio source available to export")
            }

            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Audio.Media.TITLE, track.title)
                put(MediaStore.Audio.Media.ARTIST, track.artist)
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/VYBES")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val destUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create file in Music/VYBES")

            resolver.openOutputStream(destUri)?.use { out ->
                if (sourceFile != null) {
                    FileInputStream(sourceFile).use { inp -> inp.copyTo(out) }
                } else {
                    resolver.openInputStream(Uri.parse(track.localContentUri!!))?.use { inp -> inp.copyTo(out) }
                        ?: error("Unable to read local audio file")
                }
            } ?: error("Unable to write to Music/VYBES")

            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(destUri, values, null, null)

            if (sourceFile?.name?.startsWith("export_") == true) sourceFile.delete()
            Result.success("Saved to Music/VYBES/$displayName")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Writes a track to a SAF CreateDocument URI (for Android 9 and below). */
    suspend fun writeTrackToSafUri(track: MusicTrack, targetUri: Uri, streamUrlFallback: String?): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cached = decryptToPlayCache(track)
                context.contentResolver.openOutputStream(targetUri)?.use { out ->
                    when {
                        cached != null -> FileInputStream(cached).use { it.copyTo(out) }
                        !track.localContentUri.isNullOrBlank() -> {
                            context.contentResolver.openInputStream(Uri.parse(track.localContentUri))?.use { it.copyTo(out) }
                        }
                        !streamUrlFallback.isNullOrBlank() -> {
                            val req = Request.Builder().url(streamUrlFallback).build()
                            client.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                                resp.body?.byteStream()?.use { it.copyTo(out) }
                            }
                        }
                        else -> error("No audio available")
                    }
                } ?: error("Could not open destination")
                "Saved to device"
            }
        }

    private suspend fun loadIndex() = indexMutex.withLock {
        if (!indexFile.exists()) {
            _downloads.value = emptyList()
            _totalBytes.value = 0L
            return@withLock
        }
        runCatching {
            val raw = String(decryptFileToBytes(indexFile), Charsets.UTF_8)
            val arr = JSONArray(raw)
            val loaded = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val track = MusicPreferencesStore.jsonToTrack(o.getJSONObject("track")) ?: continue
                    val blob = safeVaultFile("${track.downloadSafeId}.vybes")
                    if (blob.exists()) {
                        add(
                            OfflineTrackRecord(
                                track = track,
                                fileSizeBytes = o.optLong("fileSizeBytes", blob.length()),
                                savedAtMs = o.optLong("savedAtMs"),
                                mimeType = o.optString("mimeType", "audio/mpeg"),
                                hasArtwork = o.optBoolean("hasArtwork", false)
                            )
                        )
                    }
                }
            }
            _downloads.value = loaded.sortedByDescending { it.savedAtMs }
            recalcTotalBytes()
        }.onFailure {
            _downloads.value = emptyList()
            _totalBytes.value = 0L
        }
    }

    private fun saveIndexLocked() {
        val arr = JSONArray()
        _downloads.value.forEach { rec ->
            arr.put(
                JSONObject().apply {
                    put("track", MusicPreferencesStore.trackToJson(rec.track))
                    put("fileSizeBytes", rec.fileSizeBytes)
                    put("savedAtMs", rec.savedAtMs)
                    put("mimeType", rec.mimeType)
                    put("hasArtwork", rec.hasArtwork)
                }
            )
        }
        runCatching { encryptBytesToFile(arr.toString().toByteArray(Charsets.UTF_8), indexFile) }
    }

    private fun recalcTotalBytes() {
        _totalBytes.value = _downloads.value.sumOf { it.fileSizeBytes }
    }

    private fun updateProgress(trackId: String, progress: DownloadProgress?) {
        val next = _activeProgress.value.toMutableMap()
        if (progress == null) next.remove(trackId) else next[trackId] = progress
        _activeProgress.value = next
    }
}
