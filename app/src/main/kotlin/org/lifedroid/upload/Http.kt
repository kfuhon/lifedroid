package org.lifedroid.upload

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal object Http {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build()
    }
}

/** Executes the request without blocking a thread, cancelling it if the coroutine is cancelled. */
internal suspend fun OkHttpClient.execute(request: Request): Response = suspendCancellableCoroutine { cont ->
    val call = newCall(request)
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            cont.resumeWithException(TransientUploadException("Network error: ${e.message}", e))
        }

        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { _, _, _ -> response.close() }
        }
    })
}

/** Maps an unsuccessful response to the matching exception. Consumes and closes the response. */
internal fun Response.failure(what: String): Exception {
    val body = use { it.body.string().take(500) }
    return when (code) {
        401 -> AuthorizationRequiredException("$what: not authorized ($body)")
        408, 429 -> TransientUploadException("$what: HTTP $code")
        in 500..599 -> TransientUploadException("$what: HTTP $code")
        else -> PermanentUploadException("$what: HTTP $code $body")
    }
}
