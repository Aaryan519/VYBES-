package com.example.data.firebase

import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.storage.StorageException
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException

/**
 * Typed error hierarchy shared by VYBES Firebase Storage and Cloud Functions repositories.
 * Avoids leaking raw internal details while preserving clear, actionable error categories.
 */
sealed class VybesBackendError(
    override val message: String,
    override val cause: Throwable? = null
) : RuntimeException(message, cause) {

    class Unauthenticated(message: String = "Please sign in to continue.", cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class PermissionDenied(message: String = "You do not have permission to perform this action.", cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class NotConfigured(message: String, cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class InvalidBucket(message: String, cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class InvalidMediaType(message: String, cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class FileTooLarge(message: String, cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class InvalidArgument(message: String, cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class NetworkError(message: String = "Network interruption. Check your connection and try again.", cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class Cancelled(message: String = "Operation cancelled.", cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class Timeout(message: String = "The server took too long to respond. Please try again.", cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class FunctionNotFound(message: String = "Backend function is not deployed yet.", cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class InvalidResponse(message: String = "Received an unexpected response from the server.", cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class PreconditionFailed(message: String, cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class AlreadyExists(message: String, cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class InternalError(message: String = "A server error occurred. Please try again later.", cause: Throwable? = null) :
        VybesBackendError(message, cause)

    class UploadFailed(message: String = "Media upload failed. Please try again.", cause: Throwable? = null) :
        VybesBackendError(message, cause)
}

object VybesErrorMapper {

    /**
     * Pure mapper from Firebase Functions error code name to [VybesBackendError].
     * Kept free of Android/Firebase static references so it is directly unit-testable on the JVM.
     */
    fun mapFunctionsCode(codeName: String, serverMessage: String?, cause: Throwable? = null): VybesBackendError {
        val safeMsg = serverMessage?.trim()?.takeIf { it.isNotEmpty() }
        return when (codeName.trim().uppercase()) {
            "UNAUTHENTICATED" -> VybesBackendError.Unauthenticated(safeMsg ?: "Authentication required.", cause)
            "PERMISSION_DENIED" -> VybesBackendError.PermissionDenied(safeMsg ?: "Permission denied.", cause)
            "INVALID_ARGUMENT" -> VybesBackendError.InvalidArgument(safeMsg ?: "Invalid request parameters.", cause)
            "NOT_FOUND" -> VybesBackendError.FunctionNotFound(safeMsg ?: "Requested resource or function was not found.", cause)
            "DEADLINE_EXCEEDED" -> VybesBackendError.Timeout(safeMsg ?: "Request timed out.", cause)
            "UNAVAILABLE" -> VybesBackendError.NetworkError(safeMsg ?: "Backend service is temporarily unavailable.", cause)
            "CANCELLED" -> VybesBackendError.Cancelled(safeMsg ?: "Request cancelled.", cause)
            "FAILED_PRECONDITION" -> VybesBackendError.PreconditionFailed(safeMsg ?: "Backend precondition not met.", cause)
            "ALREADY_EXISTS" -> VybesBackendError.AlreadyExists(safeMsg ?: "Resource already exists.", cause)
            "RESOURCE_EXHAUSTED" -> VybesBackendError.InternalError(safeMsg ?: "Rate limit or quota reached.", cause)
            "INTERNAL", "DATA_LOSS", "UNKNOWN" -> VybesBackendError.InternalError(safeMsg ?: "Internal backend error.", cause)
            else -> VybesBackendError.InternalError(safeMsg ?: "Unexpected backend error ($codeName).", cause)
        }
    }

    /**
     * Pure mapper from Firebase Storage error codes (matching [StorageException] constants) to [VybesBackendError].
     */
    fun mapStorageCode(errorCode: Int, serverMessage: String?, cause: Throwable? = null): VybesBackendError {
        val safeMsg = serverMessage?.trim()?.takeIf { it.isNotEmpty() }
        return when (errorCode) {
            StorageException.ERROR_NOT_AUTHENTICATED -> VybesBackendError.Unauthenticated(
                safeMsg ?: "Sign in required to upload or access media.",
                cause
            )
            StorageException.ERROR_NOT_AUTHORIZED -> VybesBackendError.PermissionDenied(
                safeMsg ?: "Storage permission denied for this path.",
                cause
            )
            StorageException.ERROR_CANCELED -> VybesBackendError.Cancelled(
                safeMsg ?: "Upload cancelled.",
                cause
            )
            StorageException.ERROR_RETRY_LIMIT_EXCEEDED -> VybesBackendError.Timeout(
                safeMsg ?: "Upload timed out after repeated retries.",
                cause
            )
            StorageException.ERROR_BUCKET_NOT_FOUND -> VybesBackendError.InvalidBucket(
                safeMsg ?: "Dedicated VYBES Storage bucket is not provisioned yet.",
                cause
            )
            StorageException.ERROR_PROJECT_NOT_FOUND -> VybesBackendError.NotConfigured(
                safeMsg ?: "Firebase project configuration not found.",
                cause
            )
            StorageException.ERROR_OBJECT_NOT_FOUND -> VybesBackendError.UploadFailed(
                safeMsg ?: "Media object was not found.",
                cause
            )
            StorageException.ERROR_QUOTA_EXCEEDED -> VybesBackendError.InternalError(
                safeMsg ?: "Storage quota exceeded.",
                cause
            )
            StorageException.ERROR_INVALID_CHECKSUM -> VybesBackendError.UploadFailed(
                safeMsg ?: "Upload integrity check failed. Please retry.",
                cause
            )
            else -> VybesBackendError.UploadFailed(safeMsg ?: "Media upload failed.", cause)
        }
    }

    fun fromThrowable(t: Throwable): VybesBackendError = when (t) {
        is VybesBackendError -> t
        is FirebaseFunctionsException -> mapFunctionsCode(t.code.name, t.message, t)
        is StorageException -> mapStorageCode(t.errorCode, t.message, t)
        is SocketTimeoutException, is TimeoutException -> VybesBackendError.Timeout(cause = t)
        is IOException -> VybesBackendError.NetworkError(cause = t)
        is SecurityException -> VybesBackendError.PermissionDenied(t.message ?: "Permission denied.", t)
        else -> VybesBackendError.InternalError(t.message ?: "Unexpected error.", t)
    }
}
