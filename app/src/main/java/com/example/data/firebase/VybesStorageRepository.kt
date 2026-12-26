package com.example.data.firebase

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.firebase.VybesStorageRules.MediaCategory
import com.example.data.firebase.VybesStorageRules.UploadedMedia
import com.example.data.firebase.VybesStorageRules.VybesUploadEvent
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.io.File
import java.util.UUID

/**
 * Dedicated-bucket Firebase Storage repository for VYBES.
 * - Strictly initializes from [VybesFirebaseConfig.storageInstance] (never default bucket).
 * - Enforces auth, MIME allowlist, size caps, sanitized owner paths, and progress/cancellation.
 * - Retrieves download URLs only after upload succeeds.
 * - Supports safe orphan cleanup when a subsequent Firestore metadata write fails.
 */
class VybesStorageRepository(
    private val context: Context,
    private val storageProvider: () -> Result<FirebaseStorage> = {
        VybesFirebaseConfig.storageInstance(context)
    },
    private val uidProvider: () -> String? = {
        Firebase.auth.currentUser?.uid
    }
) {

    fun inspectUri(uri: Uri): Pair<String, Long> {
        val mime = context.contentResolver.getType(uri).orEmpty()
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !c.isNull(idx)) size = c.getLong(idx)
                }
            }
        }
        if (size < 0L) {
            runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length >= 0L) size = afd.length
                }
            }
        }
        return mime to size
    }

    fun uploadFromUri(
        uri: Uri,
        category: MediaCategory,
        targetId: String = "",
        explicitMimeType: String? = null,
        explicitFileName: String? = null
    ): Flow<VybesUploadEvent> = callbackFlow {
        val uid = uidProvider()
        if (uid.isNullOrBlank()) {
            trySend(VybesUploadEvent.Failed(VybesBackendError.Unauthenticated("Sign in required to upload media.")))
            close()
            return@callbackFlow
        }

        val storage = storageProvider().getOrElse { err ->
            trySend(VybesUploadEvent.Failed(VybesErrorMapper.fromThrowable(err)))
            close()
            return@callbackFlow
        }

        val (detectedMime, detectedSize) = inspectUri(uri)
        val rawMime = explicitMimeType?.takeIf { it.isNotBlank() } ?: detectedMime
        val validMime = VybesStorageRules.validateUploadSpec(category, rawMime, detectedSize.coerceAtLeast(0L))
            .getOrElse { err ->
                trySend(VybesUploadEvent.Failed(VybesErrorMapper.fromThrowable(err)))
                close()
                return@callbackFlow
            }

        val ext = VybesStorageRules.extensionForMime(validMime)
        val fileName = explicitFileName?.takeIf { it.isNotBlank() }
            ?: "${UUID.randomUUID().toString().replace("-", "").take(16)}.$ext"
        val path = VybesStorageRules.buildValidatedPath(category, uid, targetId, fileName)
            .getOrElse { err ->
                trySend(VybesUploadEvent.Failed(VybesErrorMapper.fromThrowable(err)))
                close()
                return@callbackFlow
            }

        if (!VybesStorageRules.isOwnedByUser(category, path, uid)) {
            trySend(VybesUploadEvent.Failed(VybesBackendError.PermissionDenied("Upload path does not match authenticated user.")))
            close()
            return@callbackFlow
        }

        val specMeta = VybesStorageRules.buildMetadata(validMime, uid, category, targetId)
        val firebaseMeta = StorageMetadata.Builder()
            .setContentType(specMeta.contentType)
            .apply {
                specMeta.customMetadata.forEach { (k, v) -> setCustomMetadata(k, v) }
            }
            .build()

        val ref = storage.reference.child(path)
        val task = ref.putFile(uri, firebaseMeta)
        val bucketUri = "gs://${storage.reference.bucket}"

        task.addOnProgressListener { snap ->
            val fraction = VybesStorageRules.computeProgressFraction(snap.bytesTransferred, snap.totalByteCount)
            trySend(VybesUploadEvent.Progress(snap.bytesTransferred, snap.totalByteCount, fraction))
        }.addOnSuccessListener { snap ->
            val total = snap.totalByteCount.takeIf { it > 0L } ?: detectedSize.coerceAtLeast(0L)
            ref.downloadUrl
                .addOnSuccessListener { dlUri ->
                    trySend(
                        VybesUploadEvent.Completed(
                            UploadedMedia(
                                bucketUri = bucketUri,
                                storagePath = path,
                                downloadUrl = dlUri.toString(),
                                contentType = validMime,
                                sizeBytes = total
                            )
                        )
                    )
                    close()
                }
                .addOnFailureListener { urlErr ->
                    // Clean up object if URL retrieval fails unexpectedly
                    ref.delete()
                    trySend(VybesUploadEvent.Failed(VybesErrorMapper.fromThrowable(urlErr)))
                    close()
                }
        }.addOnCanceledListener {
            trySend(VybesUploadEvent.Cancelled)
            close()
        }.addOnFailureListener { err ->
            trySend(VybesUploadEvent.Failed(VybesErrorMapper.fromThrowable(err)))
            close()
        }

        awaitClose {
            if (task.isInProgress || task.isPaused) {
                task.cancel()
            }
        }
    }

    fun uploadFile(
        file: File,
        category: MediaCategory,
        contentType: String,
        targetId: String = "",
        explicitFileName: String? = null
    ): Flow<VybesUploadEvent> = uploadFromUri(
        uri = Uri.fromFile(file),
        category = category,
        targetId = targetId,
        explicitMimeType = contentType,
        explicitFileName = explicitFileName ?: file.name
    )

    suspend fun uploadAndAwait(
        uri: Uri,
        category: MediaCategory,
        targetId: String = "",
        explicitMimeType: String? = null,
        onProgress: (Float) -> Unit = {}
    ): Result<UploadedMedia> {
        var result: Result<UploadedMedia> = Result.failure(VybesBackendError.UploadFailed("Upload did not complete."))
        try {
            uploadFromUri(uri, category, targetId, explicitMimeType).collect { event ->
                when (event) {
                    is VybesUploadEvent.Progress -> onProgress(event.fraction)
                    is VybesUploadEvent.Completed -> result = Result.success(event.media)
                    VybesUploadEvent.Cancelled -> result = Result.failure(VybesBackendError.Cancelled())
                    is VybesUploadEvent.Failed -> result = Result.failure(event.error)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            result = Result.failure(VybesErrorMapper.fromThrowable(e))
        }
        return result
    }

    /**
     * Best-effort cleanup of an uploaded Storage object (used when Firestore metadata commit fails).
     */
    suspend fun deleteObject(storagePath: String): Result<Unit> = try {
        val storage = storageProvider().getOrThrow()
        if (storagePath.isBlank() || storagePath.contains("..")) {
            throw VybesBackendError.InvalidArgument("Invalid storage path.")
        }
        storage.reference.child(storagePath).delete().await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(VybesErrorMapper.fromThrowable(e))
    }

    /**
     * Uploads [uris] sequentially with aggregate progress, executes [commitMetadata] only
     * after every upload succeeds, and automatically removes all uploaded objects if
     * [commitMetadata] fails to prevent orphaned media.
     */
    suspend fun <T> uploadBatchWithFirestoreCommit(
        uris: List<Uri>,
        category: MediaCategory,
        targetId: String,
        onProgress: (Float) -> Unit = {},
        commitMetadata: suspend (List<UploadedMedia>) -> Result<T>
    ): Result<T> {
        if (uris.isEmpty()) {
            return Result.failure(VybesBackendError.InvalidArgument("Select at least one media item."))
        }
        val uploaded = mutableListOf<UploadedMedia>()
        val count = uris.size.toFloat()
        for ((idx, uri) in uris.withIndex()) {
            val res = uploadAndAwait(
                uri = uri,
                category = category,
                targetId = targetId,
                onProgress = { itemFraction ->
                    onProgress(((idx + itemFraction) / count).coerceIn(0f, 1f))
                }
            )
            val media = res.getOrElse { err ->
                // Roll back previously uploaded items in this batch
                uploaded.forEach { deleteObject(it.storagePath) }
                return Result.failure(err)
            }
            uploaded.add(media)
        }
        val commitResult = try {
            commitMetadata(uploaded)
        } catch (e: CancellationException) {
            uploaded.forEach { deleteObject(it.storagePath) }
            throw e
        } catch (e: Exception) {
            uploaded.forEach { deleteObject(it.storagePath) }
            return Result.failure(VybesErrorMapper.fromThrowable(e))
        }
        if (commitResult.isFailure) {
            uploaded.forEach { deleteObject(it.storagePath) }
        }
        return commitResult
    }
}
