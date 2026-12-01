package org.lifedroid.upload

import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Dropbox credentials. The refresh token does not expire unless revoked. */
data class DropboxTokens(
    val accessToken: String,
    val expiresAtMillis: Long,
    val refreshToken: String,
)

/** Browser authorization with PKCE, a state nonce, and an automatic app callback. */
class DropboxAuth(
    private val appKey: String,
    private val client: OkHttpClient = Http.client,
    private val apiBase: HttpUrl = "https://api.dropboxapi.com".toHttpUrl(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    data class Pending(val verifier: String, val state: String, val url: String)

    companion object {
        const val REDIRECT_URI = "org.lifedroid://oauth/dropbox"

        internal fun authorizationCode(
            expectedState: String?, state: String?, code: String?, error: String?,
            startedAtMillis: Long, nowMillis: Long,
        ): String {
            require(expectedState != null && state == expectedState) { "Dropbox sign-in could not be verified. Please try again." }
            require(nowMillis - startedAtMillis in 0..(15 * 60_000L)) { "Dropbox sign-in expired. Please try again." }
            require(error == null) { if (error == "access_denied") "Dropbox access was declined." else "Dropbox sign-in failed. Please try again." }
            require(!code.isNullOrBlank()) { "Dropbox did not complete sign-in. Please try again." }
            return code
        }
    }

    fun begin(): Pending {
        val bytes = ByteArray(48).also(SecureRandom()::nextBytes)
        val verifier = base64Url(bytes)
        val challenge = base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        val state = base64Url(ByteArray(32).also(SecureRandom()::nextBytes))
        val url = "https://www.dropbox.com/oauth2/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", appKey)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("redirect_uri", REDIRECT_URI)
            .addQueryParameter("state", state)
            .addQueryParameter("token_access_type", "offline")
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("code_challenge_method", "S256")
            .build()
        return Pending(verifier, state, url.toString())
    }

    suspend fun exchange(code: String, verifier: String): DropboxTokens {
        val json = token(
            FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code.trim())
                .add("client_id", appKey)
                .add("code_verifier", verifier)
                .add("redirect_uri", REDIRECT_URI)
                .build(),
        )
        val refresh = json["refresh_token"]?.jsonPrimitive?.contentOrNull
            ?: throw PermanentUploadException("Dropbox did not return a refresh token")
        return tokensFrom(json, refresh)
    }

    suspend fun refresh(refreshToken: String): DropboxTokens = tokensFrom(
        token(
            FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", refreshToken)
                .add("client_id", appKey)
                .build(),
        ),
        refreshToken,
    )

    /** Revokes the access token. Failures are ignored: the local tokens are deleted either way. */
    suspend fun revoke(accessToken: String) {
        runCatching {
            client.execute(
                Request.Builder()
                    .url(apiBase.newBuilder().addPathSegments("2/auth/token/revoke").build())
                    .header("Authorization", "Bearer $accessToken")
                    .post(ByteArray(0).toRequestBody())
                    .build(),
            ).close()
        }
    }

    private suspend fun token(body: FormBody): JsonObject {
        val response = client.execute(Request.Builder().url(apiBase.newBuilder().addPathSegments("oauth2/token").build()).post(body).build())
        if (!response.isSuccessful) {
            // invalid_grant: wrong/expired code or revoked refresh token.
            if (response.code == 400) {
                val text = response.use { it.body.string() }
                if ("invalid_grant" in text) throw AuthorizationRequiredException("Dropbox rejected the authorization: $text")
                throw PermanentUploadException("Dropbox token request failed: $text")
            }
            throw response.failure("Dropbox token request")
        }
        return response.use { Json.parseToJsonElement(it.body.string()).jsonObject }
    }

    private fun tokensFrom(json: JsonObject, refreshToken: String): DropboxTokens {
        val access = json["access_token"]?.jsonPrimitive?.contentOrNull ?: throw PermanentUploadException("Dropbox did not return an access token")
        val expiresIn = json["expires_in"]?.jsonPrimitive?.longOrNull ?: 14_400
        return DropboxTokens(access, now() + expiresIn * 1000, refreshToken)
    }

    private fun base64Url(bytes: ByteArray): String = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

/** Uploads with the Dropbox HTTP API. Files are overwritten in place. */
class DropboxStorage(
    private val accessToken: suspend () -> String,
    private val client: OkHttpClient = Http.client,
    private val contentBase: HttpUrl = "https://content.dropboxapi.com".toHttpUrl(),
) : CloudStorage {

    override suspend fun put(path: String, content: ByteArray, mimeType: String, remoteId: String?): String? {
        require(content.size <= MAX_SIMPLE_UPLOAD) { "File too large for a single upload: $path" }
        val arg = buildJsonObject {
            put("path", path)
            put("mode", "overwrite")
            put("autorename", false)
            put("mute", true)
            put("strict_conflict", false)
        }
        val request = Request.Builder()
            .url(contentBase.newBuilder().addPathSegments("2/files/upload").build())
            .header("Authorization", "Bearer ${accessToken()}")
            .header("Dropbox-API-Arg", asciiJson(arg))
            .post(content.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        val response = client.execute(request)
        if (!response.isSuccessful) throw response.failure("Dropbox upload of $path")
        return response.use { Json.parseToJsonElement(it.body.string()).jsonObject["id"]?.jsonPrimitive?.contentOrNull }
    }

    companion object {
        /** The upload endpoint accepts up to 150 MB; larger files would need an upload session. */
        const val MAX_SIMPLE_UPLOAD = 150 * 1024 * 1024

        /** HTTP headers must be ASCII, so Dropbox requires non-ASCII characters to be escaped. */
        internal fun asciiJson(obj: JsonObject): String = buildString {
            for (c in Json.encodeToString(JsonObject.serializer(), obj)) {
                if (c.code < 0x7f) append(c) else append("\\u%04x".format(c.code))
            }
        }
    }
}
