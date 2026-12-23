package io.neiam.apolloscrib.introducer

import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CribApiTest {
    private val socket = ServerSocket(0)
    private val api = CribApi("http://localhost:${socket.localPort}")

    @After
    fun close() = socket.close()

    /** Answer one request with [status] and [body]; the request, once it came. */
    private fun answer(status: String, body: String, headers: String = ""): () -> String {
        var request = ""
        val server = thread {
            socket.accept().use { s ->
                val input = s.getInputStream()
                val head = StringBuilder()
                while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
                val length = Regex("(?i)content-length: (\\d+)").find(head)
                    ?.groupValues?.get(1)?.toInt() ?: 0
                request = head.toString() + input.readNBytes(length).decodeToString()
                s.getOutputStream().write(
                    ("HTTP/1.1 $status\r\n${headers}Content-Length: ${body.toByteArray().size}\r\n" +
                        "Connection: close\r\n\r\n$body").toByteArray()
                )
            }
        }
        return { server.join(5_000); request }
    }

    @Test
    fun `lists the Ankyra with the token`() = runBlocking {
        val request = answer(
            "200 OK",
            """{"ankyra":[{"id":7,"topic":"Kitchen","auto_register":false,
               "pairing_uri":"apolloscrib://ankyra?topic=Kitchen"}]}"""
        )
        assertEquals(
            listOf(Ankyra(7, "Kitchen", false, "apolloscrib://ankyra?topic=Kitchen")),
            api.ankyra("s3cret")
        )
        assertTrue(request().startsWith("GET /api/v1/ankyra "))
        assertTrue(request().contains("Authorization: Bearer s3cret"))
    }

    @Test
    fun `signs in with a password`() = runBlocking {
        val request = answer("200 OK", """{"token":"t0k","token_type":"Bearer"}""")
        assertEquals("t0k", api.password("me@example.com", "pw", "Pixel"))
        assertTrue(request().contains(""""username_or_email":"me@example.com""""))
    }

    @Test
    fun `a method that is off is not offered`() = runBlocking {
        answer(
            "200 OK",
            """{"password":true,"oidc":{"enabled":false,"label":"Single sign-on","login_path":null}}"""
        )
        assertEquals(Methods(password = true, ssoPath = null, ssoLabel = "Single sign-on"), api.methods())
    }

    @Test
    fun `a refusal says what the server said`() {
        answer("401 Unauthorized", """{"error":"invalid_credentials","message":"Invalid email or password."}""")
        val e = assertThrows(ApiError::class.java) { runBlocking { api.password("a", "b", "c") } }
        assertEquals(401, e.status)
        assertEquals("Invalid email or password.", e.message)
    }

    @Test
    fun `a redirect is not followed`() {
        answer("302 Found", "", "Location: http://localhost:1/\r\n")
        val e = assertThrows(ApiError::class.java) { runBlocking { api.ankyra("s3cret") } }
        assertEquals(302, e.status)
    }

    @Test
    fun `an empty answer is fine for signing out`() = runBlocking {
        answer("204 No Content", "")
        api.signOut("s3cret")
    }

    @Test
    fun `what counts as a server`() {
        assertEquals("https://ac.neiam.org", CribApi.normalize(" ac.neiam.org/ "))
        assertEquals("http://10.0.2.2:4002", CribApi.normalize("http://10.0.2.2:4002/cfg/ankyra"))
        assertNull(CribApi.normalize(""))
        assertNull(CribApi.normalize("ftp://ac.neiam.org"))
        assertNull(CribApi.normalize("not a server"))
    }

    @Test
    fun `the challenge is RFC 7636's own example`() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
        )
        assertEquals(43, Pkce.verifier().length)
    }
}
