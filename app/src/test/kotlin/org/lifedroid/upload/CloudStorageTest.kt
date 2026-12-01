package org.lifedroid.upload

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.security.MessageDigest
import java.util.Base64
import okhttp3.OkHttpClient

class DropboxTest {
    private val server = MockWebServer()
    private val client = OkHttpClient()

    @BeforeTest
    fun start() = server.start()

    @AfterTest
    fun stop() = server.close()

    @Test
    fun `upload overwrites at the path with an ascii-safe argument header`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("""{"id":"id:abc"}""").build())
        val storage = DropboxStorage({ "token" }, client, server.url("/"))
        val id = storage.put("/LifeDroid/pixel/2026/2026-12-01/location.jsonl", "x".toByteArray(), "text/plain", null)
        assertEquals("id:abc", id)
        val request = server.takeRequest()
        assertEquals("/2/files/upload", request.url.encodedPath)
        assertEquals("Bearer token", request.headers["Authorization"])
        val arg = request.headers["Dropbox-API-Arg"]!!
        assertTrue("\"mode\":\"overwrite\"" in arg, arg)
        assertTrue("/LifeDroid/pixel/2026/2026-12-01/location.jsonl" in arg, arg)
    }

    @Test
    fun `non ascii characters are escaped`() {
        val arg = DropboxStorage.asciiJson(buildJsonObject { put("path", JsonPrimitive("/ライフ")) })
        assertEquals("{\"path\":\"/\\u30e9\\u30a4\\u30d5\"}", arg)
    }

    @Test
    fun `errors are classified`() = runTest {
        val storage = DropboxStorage({ "token" }, client, server.url("/"))
        server.enqueue(MockResponse.Builder().code(401).body("expired").build())
        assertFailsWith<AuthorizationRequiredException> { storage.put("/a", ByteArray(0), "text/plain", null) }
        server.enqueue(MockResponse.Builder().code(503).build())
        assertFailsWith<TransientUploadException> { storage.put("/a", ByteArray(0), "text/plain", null) }
        server.enqueue(MockResponse.Builder().code(409).body("""{"error_summary":"path/conflict"}""").build())
        assertFailsWith<PermanentUploadException> { storage.put("/a", ByteArray(0), "text/plain", null) }
    }

    @Test
    fun `callback rejects missing or mismatched state expired consent and missing codes`() {
        assertEquals("code", DropboxAuth.authorizationCode("nonce", "nonce", "code", null, 1_000, 2_000))
        assertFailsWith<IllegalArgumentException> { DropboxAuth.authorizationCode(null, null, "code", null, 1_000, 2_000) }
        assertFailsWith<IllegalArgumentException> { DropboxAuth.authorizationCode("nonce", "wrong", "code", null, 1_000, 2_000) }
        assertFailsWith<IllegalArgumentException> { DropboxAuth.authorizationCode("nonce", "nonce", "code", null, 1_000, 901_001) }
        assertFailsWith<IllegalArgumentException> { DropboxAuth.authorizationCode("nonce", "nonce", "code", null, 2_000, 1_000) }
        assertFailsWith<IllegalArgumentException> { DropboxAuth.authorizationCode("nonce", "nonce", "code", "access_denied", 1_000, 2_000) }
        assertFailsWith<IllegalArgumentException> { DropboxAuth.authorizationCode("nonce", "nonce", " ", null, 1_000, 2_000) }
    }

    @Test
    fun `pkce flow exchanges and refreshes tokens`() = runTest {
        val auth = DropboxAuth("key123", client, server.url("/"), now = { 1_000 })
        val pending = auth.begin()
        assertTrue("client_id=key123" in pending.url)
        assertTrue("code_challenge_method=S256" in pending.url)
        assertTrue("token_access_type=offline" in pending.url)
        val url = pending.url.toHttpUrl()
        assertEquals(DropboxAuth.REDIRECT_URI, url.queryParameter("redirect_uri"))
        assertEquals(pending.state, url.queryParameter("state"))
        assertTrue(pending.state != auth.begin().state)
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(pending.verifier.toByteArray(Charsets.US_ASCII)),
        )
        assertEquals(challenge, url.queryParameter("code_challenge"))

        server.enqueue(MockResponse.Builder().code(200).body("""{"access_token":"a1","expires_in":100,"refresh_token":"r1"}""").build())
        val tokens = auth.exchange(" code ", pending.verifier)
        assertEquals(DropboxTokens("a1", 101_000, "r1"), tokens)
        val body = server.takeRequest().body!!.utf8()
        assertTrue("grant_type=authorization_code" in body && "code=code" in body && "code_verifier=${pending.verifier}" in body, body)

        assertTrue("redirect_uri=org.lifedroid%3A%2F%2Foauth%2Fdropbox" in body, body)

        server.enqueue(MockResponse.Builder().code(200).body("""{"access_token":"a2","expires_in":100}""").build())
        assertEquals(DropboxTokens("a2", 101_000, "r1"), auth.refresh("r1"))

        server.enqueue(MockResponse.Builder().code(400).body("""{"error":"invalid_grant"}""").build())
        assertFailsWith<AuthorizationRequiredException> { auth.refresh("revoked") }
    }
}
