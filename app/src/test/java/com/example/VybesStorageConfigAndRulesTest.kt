package com.example

import com.example.data.firebase.VybesBackendError
import com.example.data.firebase.VybesErrorMapper
import com.example.data.firebase.VybesFirebaseConfig
import com.example.data.firebase.VybesStorageRules
import com.example.data.firebase.VybesStorageRules.MB
import com.example.data.firebase.VybesStorageRules.MediaCategory
import com.google.firebase.storage.StorageException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Local JVM unit tests for VYBES dedicated Storage bucket isolation, path ownership,
 * MIME/size validation, progress math, metadata structure, and error mapping.
 * Note: These verify client validation & config rules locally; they are NOT live bucket integration tests.
 */
class VybesStorageConfigAndRulesTest {

    @Test
    fun dedicatedBucketSelection_normalizesAndAcceptsValidDedicatedBucket() {
        assertEquals(
            "gs://vybes-kxzpmr-media",
            VybesFirebaseConfig.resolveAndValidateStorageBucketUri("gs://vybes-kxzpmr-media").getOrThrow()
        )
        assertEquals(
            "gs://vybes-kxzpmr-media",
            VybesFirebaseConfig.resolveAndValidateStorageBucketUri("vybes-kxzpmr-media").getOrThrow()
        )
    }

    @Test
    fun dedicatedBucketSelection_rejectsMissingBlankMalformedAndSharedDefault() {
        assertTrue(VybesFirebaseConfig.resolveAndValidateStorageBucketUri(null).exceptionOrNull() is VybesBackendError.NotConfigured)
        assertTrue(VybesFirebaseConfig.resolveAndValidateStorageBucketUri("   ").exceptionOrNull() is VybesBackendError.NotConfigured)
        assertTrue(
            VybesFirebaseConfig.resolveAndValidateStorageBucketUri(VybesFirebaseConfig.SHARED_DEFAULT_STORAGE_BUCKET)
                .exceptionOrNull() is VybesBackendError.InvalidBucket
        )
        assertTrue(
            VybesFirebaseConfig.resolveAndValidateStorageBucketUri("gs://${VybesFirebaseConfig.SHARED_DEFAULT_STORAGE_BUCKET}")
                .exceptionOrNull() is VybesBackendError.InvalidBucket
        )
        assertTrue(
            VybesFirebaseConfig.resolveAndValidateStorageBucketUri("gs://bad/../bucket")
                .exceptionOrNull() is VybesBackendError.InvalidBucket
        )
    }

    @Test
    fun pathOwnershipAndSanitization_enforcesOwnerScopedTraversalSafePaths() {
        val avatar = VybesStorageRules.buildValidatedPath(MediaCategory.AVATAR, "uid_123", "", "pic.jpg").getOrThrow()
        assertEquals("avatars/uid_123/pic.jpg", avatar)
        assertTrue(VybesStorageRules.isOwnedByUser(MediaCategory.AVATAR, avatar, "uid_123"))
        assertFalse(VybesStorageRules.isOwnedByUser(MediaCategory.AVATAR, avatar, "uid_other"))

        val post = VybesStorageRules.buildValidatedPath(MediaCategory.POST, "uid_123", "post_42", "../evil name?.png").getOrThrow()
        assertFalse(post.contains(".."))
        assertTrue(post.startsWith("posts/uid_123/post_42/"))
        assertTrue(VybesStorageRules.isOwnedByUser(MediaCategory.POST, post, "uid_123"))

        val dm = VybesStorageRules.buildValidatedPath(MediaCategory.MESSAGE, "uid_123", "conv_9", "voice.m4a").getOrThrow()
        assertEquals("messages/conv_9/uid_123/voice.m4a", dm)
        assertTrue(VybesStorageRules.isOwnedByUser(MediaCategory.MESSAGE, dm, "uid_123"))
        assertFalse(VybesStorageRules.isOwnedByUser(MediaCategory.MESSAGE, dm, "other_member"))

        assertTrue(VybesStorageRules.buildValidatedPath(MediaCategory.POST, "uid_123", "", "a.jpg").isFailure)
        assertTrue(VybesStorageRules.buildValidatedPath(MediaCategory.MESSAGE, "../uid", "conv_1", "a.jpg").isFailure)
    }

    @Test
    fun mimeValidation_allowsExpectedTypesAndRejectsExecutables() {
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.AVATAR, "image/jpeg", 1024).isSuccess)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.AVATAR, "video/mp4", 1024).exceptionOrNull() is VybesBackendError.InvalidMediaType)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.AVATAR, "application/x-sh", 50).exceptionOrNull() is VybesBackendError.InvalidMediaType)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.POST, "video/mp4", 1024).isSuccess)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.REEL, "video/quicktime", 1024).isSuccess)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.MESSAGE, "audio/mp4", 1024).isSuccess)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.STORY, "audio/mpeg", 1024).isFailure)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.MUSIC_CURATION, "image/webp", 1024).isSuccess)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.MUSIC_CURATION, "video/mp4", 1024).isFailure)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.POST, "", 1024).exceptionOrNull() is VybesBackendError.InvalidMediaType)
    }

    @Test
    fun fileSizeValidation_matchesExactStorageRulesCaps() {
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.AVATAR, "image/png", 5L * MB).isSuccess)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.AVATAR, "image/png", 5L * MB + 1).exceptionOrNull() is VybesBackendError.FileTooLarge)

        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.POST, "image/jpeg", 15L * MB).isSuccess)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.POST, "image/jpeg", 15L * MB + 1).exceptionOrNull() is VybesBackendError.FileTooLarge)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.POST, "video/mp4", 60L * MB).isSuccess)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.POST, "video/mp4", 60L * MB + 1).exceptionOrNull() is VybesBackendError.FileTooLarge)

        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.REEL, "video/mp4", 100L * MB).isSuccess)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.REEL, "video/mp4", 100L * MB + 1).exceptionOrNull() is VybesBackendError.FileTooLarge)

        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.STORY, "video/mp4", 40L * MB).isSuccess)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.STORY, "video/mp4", 40L * MB + 1).exceptionOrNull() is VybesBackendError.FileTooLarge)

        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.MESSAGE, "audio/mp4", 10L * MB).isSuccess)
        assertTrue(VybesStorageRules.validateUploadSpec(MediaCategory.MESSAGE, "audio/mp4", 10L * MB + 1).exceptionOrNull() is VybesBackendError.FileTooLarge)
    }

    @Test
    fun progressAndMetadataAndEventStates_behaveConsistently() {
        assertEquals(0f, VybesStorageRules.computeProgressFraction(100, 0), 0.001f)
        assertEquals(0.5f, VybesStorageRules.computeProgressFraction(50, 100), 0.001f)
        assertEquals(1f, VybesStorageRules.computeProgressFraction(150, 100), 0.001f)

        val meta = VybesStorageRules.buildMetadata("IMAGE/JPEG; charset=utf-8", "uid_7", MediaCategory.POST, "p_1", 123456L)
        assertEquals("image/jpeg", meta.contentType)
        assertEquals("uid_7", meta.customMetadata["ownerUid"])
        assertEquals("POST", meta.customMetadata["category"])
        assertEquals("p_1", meta.customMetadata["entityId"])
        assertEquals("123456", meta.customMetadata["uploadedAtMs"])

        val uploaded = VybesStorageRules.UploadedMedia("gs://vybes-kxzpmr-media", "posts/u/p/a.jpg", "https://example.com/a.jpg", "image/jpeg", 900L)
        assertTrue(VybesStorageRules.VybesUploadEvent.Completed(uploaded) is VybesStorageRules.VybesUploadEvent.Completed)
        assertTrue(VybesStorageRules.VybesUploadEvent.Cancelled is VybesStorageRules.VybesUploadEvent.Cancelled)
        assertTrue(VybesStorageRules.VybesUploadEvent.Failed(VybesBackendError.UploadFailed()) is VybesStorageRules.VybesUploadEvent.Failed)
    }

    @Test
    fun storageErrorMapping_translatesSdkCodesToTypedErrors() {
        assertTrue(VybesErrorMapper.mapStorageCode(StorageException.ERROR_NOT_AUTHENTICATED, null) is VybesBackendError.Unauthenticated)
        assertTrue(VybesErrorMapper.mapStorageCode(StorageException.ERROR_NOT_AUTHORIZED, null) is VybesBackendError.PermissionDenied)
        assertTrue(VybesErrorMapper.mapStorageCode(StorageException.ERROR_CANCELED, null) is VybesBackendError.Cancelled)
        assertTrue(VybesErrorMapper.mapStorageCode(StorageException.ERROR_RETRY_LIMIT_EXCEEDED, null) is VybesBackendError.Timeout)
        assertTrue(VybesErrorMapper.mapStorageCode(StorageException.ERROR_BUCKET_NOT_FOUND, null) is VybesBackendError.InvalidBucket)
        assertTrue(VybesErrorMapper.mapStorageCode(StorageException.ERROR_QUOTA_EXCEEDED, null) is VybesBackendError.InternalError)
    }
}
