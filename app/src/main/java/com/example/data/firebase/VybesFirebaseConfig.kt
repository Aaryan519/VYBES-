package com.example.data.firebase

import android.content.Context
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.FirebaseStorage

/**
 * Centralized, fail-closed Firebase resource configuration for VYBES.
 * Ensures VYBES never silently falls back to the shared default Storage bucket
 * and never silently assumes an unverified Cloud Functions region.
 */
object VybesFirebaseConfig {

    const val FIREBASE_PROJECT_ID = "gen-lang-client-0495321550"
    const val NAMED_FIRESTORE_DATABASE_ID =
        "ai-studio-android-vybes-1f702227-bd7f-4708-b134-82eaa0770854"

    const val SHARED_DEFAULT_STORAGE_BUCKET =
        "gen-lang-client-0495321550.firebasestorage.app"
    const val DEDICATED_STORAGE_BUCKET_NAME = "vybes-kxzpmr-media"
    const val DEDICATED_STORAGE_BUCKET_URI = "gs://vybes-kxzpmr-media"

    private val BUCKET_NAME_REGEX = Regex("^[a-z0-9][a-z0-9._-]{1,220}[a-z0-9]$")
    private val REGION_REGEX = Regex("^[a-z]+-[a-z]+\\d+$")

    /**
     * Validates an explicit dedicated Storage bucket URI or name and returns normalized `gs://<bucket>`.
     * Rejects missing, malformed, traversal-containing, or shared default bucket values.
     */
    fun resolveAndValidateStorageBucketUri(raw: String?): Result<String> {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return Result.failure(
                VybesBackendError.NotConfigured(
                    "VYBES Storage bucket is not configured. Refusing to fall back to the shared default bucket."
                )
            )
        }
        val bucketName = if (trimmed.startsWith("gs://", ignoreCase = true)) {
            trimmed.substring(5).trim()
        } else {
            trimmed
        }
        if (bucketName.isEmpty() || bucketName.contains("..") || bucketName.contains("/") || !BUCKET_NAME_REGEX.matches(bucketName)) {
            return Result.failure(
                VybesBackendError.InvalidBucket("Invalid VYBES Storage bucket configuration: $trimmed")
            )
        }
        if (bucketName.equals(SHARED_DEFAULT_STORAGE_BUCKET, ignoreCase = true)) {
            return Result.failure(
                VybesBackendError.InvalidBucket(
                    "Refusing to use the shared default Storage bucket ($SHARED_DEFAULT_STORAGE_BUCKET). Configure dedicated bucket $DEDICATED_STORAGE_BUCKET_URI."
                )
            )
        }
        return Result.success("gs://$bucketName")
    }

    /**
     * Validates an explicit Cloud Functions deployment region string.
     * Intentionally rejects blank values so the client never assumes an unverified default region.
     */
    fun resolveAndValidateFunctionsRegion(raw: String?): Result<String> {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return Result.failure(
                VybesBackendError.NotConfigured(
                    "Cloud Functions region is not configured yet. Verify deployed region via `firebase functions:list` and set `vybes_functions_region`."
                )
            )
        }
        if (!REGION_REGEX.matches(trimmed)) {
            return Result.failure(
                VybesBackendError.NotConfigured("Invalid Cloud Functions region: $trimmed")
            )
        }
        return Result.success(trimmed)
    }

    /**
     * Initializes [FirebaseStorage] strictly bound to the validated dedicated VYBES bucket URI.
     * Never calls parameterless `FirebaseStorage.getInstance()`.
     */
    fun storageInstance(context: Context): Result<FirebaseStorage> = runCatching {
        val raw = context.getString(R.string.vybes_storage_bucket)
        val bucketUri = resolveAndValidateStorageBucketUri(raw).getOrThrow()
        FirebaseStorage.getInstance(FirebaseApp.getInstance(), bucketUri)
    }.recoverCatching { throw VybesErrorMapper.fromThrowable(it) }

    /**
     * Initializes [FirebaseFunctions] strictly bound to the validated explicit region.
     * Fails closed when `vybes_functions_region` is empty or invalid.
     */
    fun functionsInstance(context: Context): Result<FirebaseFunctions> = runCatching {
        val raw = context.getString(R.string.vybes_functions_region)
        val region = resolveAndValidateFunctionsRegion(raw).getOrThrow()
        FirebaseFunctions.getInstance(FirebaseApp.getInstance(), region)
    }.recoverCatching { throw VybesErrorMapper.fromThrowable(it) }
}
