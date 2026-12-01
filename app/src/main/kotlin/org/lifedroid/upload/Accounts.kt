package org.lifedroid.upload

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.lifedroid.BuildConfig
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.data.SecretStore

/** Dropbox credentials as stored on the device, with transparent token refresh. */
class DropboxAccount(private val secrets: SecretStore) {

    private val mutex = Mutex()
    private val version = MutableStateFlow(0)
    val changes = version.asStateFlow()

    fun beginSignIn(config: LifeDroidConfig): String {
        val key = appKey(config)
        check(key.isNotBlank()) { "Dropbox sign-in is not configured in this build." }
        val pending = DropboxAuth(key).begin()
        secrets.put(mapOf(
            PENDING_VERIFIER to pending.verifier, PENDING_STATE to pending.state,
            PENDING_KEY to key, PENDING_TIME to System.currentTimeMillis().toString(),
        ))
        return pending.url
    }

    suspend fun completeSignIn(state: String?, code: String?, error: String?) = mutex.withLock {
        val expected = secrets.get(PENDING_STATE)
        require(expected != null && state == expected) { "Dropbox sign-in could not be verified. Please try again." }
        val verifier = secrets.get(PENDING_VERIFIER)
        val key = secrets.get(PENDING_KEY)
        val started = secrets.get(PENDING_TIME)?.toLongOrNull() ?: 0L
        secrets.remove(PENDING_STATE, PENDING_VERIFIER, PENDING_KEY, PENDING_TIME)
        val authorizationCode = DropboxAuth.authorizationCode(expected, state, code, error, started, System.currentTimeMillis())
        check(verifier != null && key != null) { "Dropbox sign-in was lost. Please try again." }
        save(DropboxAuth(key).exchange(authorizationCode, verifier), key, null)
    }

    fun appKey(config: LifeDroidConfig): String = config.upload.dropboxAppKey.ifEmpty { BuildConfig.DROPBOX_APP_KEY }

    val isConnected: Boolean get() = secrets.get(REFRESH) != null

    val accountName: String? get() = secrets.get(ACCOUNT)

    fun save(tokens: DropboxTokens, appKey: String, accountName: String?) {
        secrets.put(
            mapOf(
                ACCESS to tokens.accessToken, EXPIRES to tokens.expiresAtMillis.toString(), REFRESH to tokens.refreshToken,
                APP_KEY to appKey, ACCOUNT to accountName,
            ),
        )
        version.value++
    }

    suspend fun disconnect() {
        val access = secrets.get(ACCESS)
        val key = secrets.get(APP_KEY)
        secrets.remove(ACCESS, EXPIRES, REFRESH, APP_KEY, ACCOUNT)
        version.value++
        if (access != null && key != null) DropboxAuth(key).revoke(access)
    }

    /** A valid access token, refreshed when it is about to expire. */
    suspend fun accessToken(): String = mutex.withLock {
        val refresh = secrets.get(REFRESH) ?: throw AuthorizationRequiredException("Dropbox is not connected.")
        val key = secrets.get(APP_KEY) ?: throw AuthorizationRequiredException("Dropbox is not connected.")
        val access = secrets.get(ACCESS)
        val expires = secrets.get(EXPIRES)?.toLongOrNull() ?: 0
        if (access != null && expires - System.currentTimeMillis() > 5 * 60_000) return access
        val tokens = DropboxAuth(key).refresh(refresh)
        secrets.put(mapOf(ACCESS to tokens.accessToken, EXPIRES to tokens.expiresAtMillis.toString()))
        tokens.accessToken
    }

    private companion object {
        const val PENDING_STATE = "dropbox.pending.state"
        const val PENDING_VERIFIER = "dropbox.pending.verifier"
        const val PENDING_KEY = "dropbox.pending.key"
        const val PENDING_TIME = "dropbox.pending.time"
        const val ACCESS = "dropbox.access"
        const val EXPIRES = "dropbox.expires"
        const val REFRESH = "dropbox.refresh"
        const val APP_KEY = "dropbox.appKey"
        const val ACCOUNT = "dropbox.account"
    }
}
