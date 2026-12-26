package com.example.data.firebase

import java.util.Locale

/**
 * Pure client-side validation & path builders mirroring `storage.rules` byte-for-byte.
 * Kept free of Android framework dependencies for direct JVM unit testing.
 */
object VybesStorageRules {

    const val MB = 1024L * 1024L

    val IMAGE_MIME_TYPES = setOf(
        "image/jpeg", "image/jpg", "image/png", "image/webp", "image/gif"
    )
    val VIDEO_MIME_TYPES = setOf(
        "video/mp4", "video/webm", "video/quicktime"
    )
    val AUDIO_MIME_TYPES = setOf(
        "audio/mpeg", "audio/mp4", "audio/aac", "audio/m4a", "audio/ogg", "audio/wav"
    )

    private val FILE_NAME_REGEX = Regex("^[a-zA-Z0-9._\\-]{1,160}$")
    private val SEGMENT_REGEX = Regex("^[a-zA-Z0-9._\\-]{1,120}$")

    enum class MediaCategory {
        AVATAR,
        POST,
        REEL,
        STORY,
        MESSAGE,
        BROADCAST_CHANNEL,
        MUSIC_CURATION
    }

    data class StorageObjectMetadata(
        val contentType: String,
        val customMetadata: Map<String, String>
    )

    data class UploadedMedia(
        val bucketUri: String,
        val storagePath: String,
        val downloadUrl: String,
        val contentType: String,
        val sizeBytes: Long
    )

    sealed class VybesUploadEvent {
        data class Progress(
            val bytesTransferred: Long,
            val totalBytes: Long,
            val fraction: Float
        ) : VybesUploadEvent()

        data class Completed(val media: UploadedMedia) : VybesUploadEvent()
        data object Cancelled : VybesUploadEvent()
        data class Failed(val error: VybesBackendError) : VybesUploadEvent()
    }

    fun normalizeMimeType(raw: String?): String =
        raw?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()

    fun isImageMime(mime: String): Boolean = normalizeMimeType(mime) in IMAGE_MIME_TYPES
    fun isVideoMime(mime: String): Boolean = normalizeMimeType(mime) in VIDEO_MIME_TYPES
    fun isAudioMime(mime: String): Boolean = normalizeMimeType(mime) in AUDIO_MIME_TYPES

    fun extensionForMime(mime: String): String = when (normalizeMimeType(mime)) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "video/mp4" -> "mp4"
        "video/webm" -> "webm"
        "video/quicktime" -> "mov"
        "audio/mpeg" -> "mp3"
        "audio/mp4", "audio/m4a" -> "m4a"
        "audio/aac" -> "aac"
        "audio/ogg" -> "ogg"
        "audio/wav" -> "wav"
        else -> "bin"
    }

    /** Exact per-category byte cap matching `storage.rules`, or null if MIME type is disallowed. */
    fun maxBytesFor(category: MediaCategory, contentType: String): Long? {
        val mime = normalizeMimeType(contentType)
        return when (category) {
            MediaCategory.AVATAR -> if (isImageMime(mime)) 5L * MB else null
            MediaCategory.POST -> when {
                isImageMime(mime) -> 15L * MB
                isVideoMime(mime) -> 60L * MB
                else -> null
            }
            MediaCategory.REEL -> when {
                isVideoMime(mime) -> 100L * MB
                isImageMime(mime) -> 15L * MB
                else -> null
            }
            MediaCategory.STORY -> when {
                isVideoMime(mime) -> 40L * MB
                isImageMime(mime) -> 10L * MB
                else -> null
            }
            MediaCategory.MESSAGE -> when {
                isImageMime(mime) -> 12L * MB
                isVideoMime(mime) -> 50L * MB
                isAudioMime(mime) -> 10L * MB
                else -> null
            }
            MediaCategory.BROADCAST_CHANNEL -> when {
                isImageMime(mime) -> 15L * MB
                isVideoMime(mime) -> 50L * MB
                else -> null
            }
            MediaCategory.MUSIC_CURATION -> if (isImageMime(mime)) 10L * MB else null
        }
    }

    fun validateUploadSpec(
        category: MediaCategory,
        contentType: String?,
        sizeBytes: Long
    ): Result<String> {
        val normalized = normalizeMimeType(contentType)
        if (normalized.isEmpty()) {
            return Result.failure(
                VybesBackendError.InvalidMediaType("Could not determine media type.")
            )
        }
        val cap = maxBytesFor(category, normalized)
            ?: return Result.failure(
                VybesBackendError.InvalidMediaType(
                    "File type '$normalized' is not permitted for ${category.name.lowercase(Locale.US)} uploads."
                )
            )
        if (sizeBytes < 0L) {
            return Result.failure(
                VybesBackendError.InvalidArgument("Invalid file size.")
            )
        }
        if (sizeBytes > cap) {
            val capMb = cap / MB
            return Result.failure(
                VybesBackendError.FileTooLarge(
                    "File exceeds the ${capMb} MB limit for ${category.name.lowercase(Locale.US)} uploads."
                )
            )
        }
        return Result.success(normalized)
    }

    fun sanitizeSegment(raw: String): String {
        val cleaned = raw
            .replace("..", "_")
            .replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
            .trim('_')
            .take(120)
        return cleaned
    }

    fun sanitizeFileName(raw: String, fallbackExtension: String = "bin"): String {
        val leaf = raw.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = leaf
            .replace("..", "_")
            .replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
            .trim('_')
            .take(160)
        return if (FILE_NAME_REGEX.matches(cleaned) && cleaned != "." && cleaned != "..") {
            cleaned
        } else {
            val ext = fallbackExtension.filter { it.isLetterOrDigit() }.ifBlank { "bin" }.take(8)
            "media_${System.currentTimeMillis()}.$ext"
        }
    }

    /**
     * Builds an owner-scoped, traversal-safe Storage object path matching `storage.rules`:
     * - AVATAR: `avatars/{uid}/{fileName}`
     * - POST: `posts/{uid}/{postId}/{fileName}`
     * - REEL: `reels/{uid}/{reelId}/{fileName}`
     * - STORY: `stories/{uid}/{storyId}/{fileName}`
     * - MESSAGE: `messages/{conversationId}/{uid}/{fileName}`
     * - MUSIC_CURATION: `music_curation/{fileName}`
     */
    fun buildValidatedPath(
        category: MediaCategory,
        ownerUid: String,
        targetId: String = "",
        fileName: String
    ): Result<String> {
        val safeUid = sanitizeSegment(ownerUid)
        if (category != MediaCategory.MUSIC_CURATION) {
            if (safeUid.isEmpty() || !SEGMENT_REGEX.matches(safeUid) || ownerUid.contains("..")) {
                return Result.failure(VybesBackendError.InvalidArgument("Invalid owner UID for storage path."))
            }
        }
        val safeFile = sanitizeFileName(fileName)
        if (!FILE_NAME_REGEX.matches(safeFile)) {
            return Result.failure(VybesBackendError.InvalidArgument("Invalid media file name."))
        }
        val path = when (category) {
            MediaCategory.AVATAR -> "avatars/$safeUid/$safeFile"
            MediaCategory.POST -> {
                val safeTarget = sanitizeSegment(targetId)
                if (safeTarget.isEmpty() || targetId.contains("..")) {
                    return Result.failure(VybesBackendError.InvalidArgument("Post ID is required for upload path."))
                }
                "posts/$safeUid/$safeTarget/$safeFile"
            }
            MediaCategory.REEL -> {
                val safeTarget = sanitizeSegment(targetId)
                if (safeTarget.isEmpty() || targetId.contains("..")) {
                    return Result.failure(VybesBackendError.InvalidArgument("Reel ID is required for upload path."))
                }
                "reels/$safeUid/$safeTarget/$safeFile"
            }
            MediaCategory.STORY -> {
                val safeTarget = sanitizeSegment(targetId)
                if (safeTarget.isEmpty() || targetId.contains("..")) {
                    return Result.failure(VybesBackendError.InvalidArgument("Story ID is required for upload path."))
                }
                "stories/$safeUid/$safeTarget/$safeFile"
            }
            MediaCategory.MESSAGE -> {
                val safeConv = sanitizeSegment(targetId)
                if (safeConv.isEmpty() || targetId.contains("..")) {
                    return Result.failure(VybesBackendError.InvalidArgument("Conversation ID is required for DM upload path."))
                }
                "messages/$safeConv/$safeUid/$safeFile"
            }
            MediaCategory.BROADCAST_CHANNEL -> {
                val safeChannel = sanitizeSegment(targetId)
                if (safeChannel.isEmpty() || targetId.contains("..")) {
                    return Result.failure(VybesBackendError.InvalidArgument("Channel ID is required for broadcast upload path."))
                }
                "broadcast_channels/$safeChannel/$safeUid/$safeFile"
            }
            MediaCategory.MUSIC_CURATION -> "music_curation/$safeFile"
        }
        if (path.contains("..")) {
            return Result.failure(VybesBackendError.InvalidArgument("Path traversal rejected."))
        }
        return Result.success(path)
    }

    /** Verifies a path strictly belongs to [signedInUid] for owner-scoped categories. */
    fun isOwnedByUser(category: MediaCategory, path: String, signedInUid: String): Boolean {
        if (signedInUid.isBlank() || path.contains("..")) return false
        val parts = path.split('/').filter { it.isNotEmpty() }
        return when (category) {
            MediaCategory.AVATAR -> parts.size == 3 && parts[0] == "avatars" && parts[1] == signedInUid
            MediaCategory.POST -> parts.size == 4 && parts[0] == "posts" && parts[1] == signedInUid
            MediaCategory.REEL -> parts.size == 4 && parts[0] == "reels" && parts[1] == signedInUid
            MediaCategory.STORY -> parts.size == 4 && parts[0] == "stories" && parts[1] == signedInUid
            MediaCategory.MESSAGE -> parts.size == 4 && parts[0] == "messages" && parts[2] == signedInUid
            MediaCategory.BROADCAST_CHANNEL -> parts.size == 4 && parts[0] == "broadcast_channels" && parts[2] == signedInUid
            MediaCategory.MUSIC_CURATION -> parts.size == 2 && parts[0] == "music_curation"
        }
    }

    fun buildMetadata(
        contentType: String,
        ownerUid: String,
        category: MediaCategory,
        entityId: String,
        nowMs: Long = System.currentTimeMillis()
    ): StorageObjectMetadata {
        val meta = linkedMapOf(
            "ownerUid" to ownerUid.take(128),
            "category" to category.name,
            "uploadedAtMs" to nowMs.toString()
        )
        if (entityId.isNotBlank()) {
            meta["entityId"] = sanitizeSegment(entityId).take(120)
        }
        return StorageObjectMetadata(contentType = normalizeMimeType(contentType), customMetadata = meta)
    }

    fun computeProgressFraction(bytesTransferred: Long, totalBytes: Long): Float {
        if (totalBytes <= 0L) return 0f
        return (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    }

    /** Only returns true for remote HTTPS/HTTP URLs that do not require uploading. */
    fun isRemoteUrl(url: String?): Boolean {
        val s = url?.trim()?.lowercase(Locale.US).orEmpty()
        return s.startsWith("https://") || s.startsWith("http://")
    }
}
