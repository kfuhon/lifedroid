package org.lifedroid.upload

/** A destination that stores files by path. Implementations must be safe to retry. */
interface CloudStorage {

    /**
     * Creates or replaces the file at [path] (absolute, starting with "/") with [content].
     * [remoteId] is the id returned by a previous upload of the same path, if known.
     * Returns the provider's id for the file, or null if the provider does not use ids.
     */
    suspend fun put(path: String, content: ByteArray, mimeType: String, remoteId: String?): String?
}

/** The user must authorize again (revoked or expired credentials). Retrying will not help. */
class AuthorizationRequiredException(message: String) : Exception(message)

/** The request failed in a way that may succeed later (network, rate limit, server error). */
class TransientUploadException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The request was rejected and will not succeed if repeated unchanged. */
class PermanentUploadException(message: String) : Exception(message)
