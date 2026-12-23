package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.google.firebase.Timestamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlin.math.max

object MediaUtils {

    /**
     * Compresses a picked photo into a compact JPEG data URI (<= ~100KB) so real
     * user-picked photos persist cleanly in Cloud Firestore without requiring Cloud Storage.
     */
    suspend fun compressUriToDataUrl(
        context: Context,
        uri: Uri,
        maxDimension: Int = 560,
        quality: Int = 64
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            val largest = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sample = 1
            while (largest / sample > maxDimension * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: error("Could not read selected image")

            val scale = (maxDimension.toFloat() / max(raw.width, raw.height).coerceAtLeast(1))
                .coerceAtMost(1f)
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else raw

            var currentQuality = quality
            var bytes: ByteArray
            do {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, currentQuality, out)
                bytes = out.toByteArray()
                currentQuality -= 10
            } while (bytes.size > 110_000 && currentQuality >= 24)

            if (scaled !== raw) scaled.recycle()
            raw.recycle()

            val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
            "data:image/jpeg;base64,$encoded"
        }
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return "%d:%02d".format(minutes, seconds)
    }

    fun formatCount(count: Long): String = when {
        count >= 1_000_000L -> "%.1fM".format(count / 1_000_000f)
        count >= 1_000L -> "%.1fK".format(count / 1_000f)
        else -> count.toString()
    }

    fun formatRelativeTime(timestamp: Timestamp?): String {
        val ms = timestamp?.toDate()?.time ?: return "Just now"
        val diffSec = ((System.currentTimeMillis() - ms) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 60 -> "Just now"
            diffSec < 3600 -> "${diffSec / 60}m ago"
            diffSec < 86400 -> "${diffSec / 3600}h ago"
            diffSec < 604800 -> "${diffSec / 86400}d ago"
            else -> "${diffSec / 604800}w ago"
        }
    }

    fun extractHashtags(text: String): List<String> {
        val regex = Regex("#([A-Za-z0-9_]{1,32})")
        return regex.findAll(text)
            .map { it.groupValues[1].lowercase() }
            .distinct()
            .take(20)
            .toList()
    }

    fun extractMentions(text: String): List<String> {
        val regex = Regex("@([A-Za-z0-9_.]{2,30})")
        return regex.findAll(text)
            .map { it.groupValues[1].lowercase() }
            .distinct()
            .take(20)
            .toList()
    }

    fun sanitizeFirestoreId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .trim('_')
            .take(120)
        if (cleaned.isNotBlank()) return cleaned
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
