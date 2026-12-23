package io.neiam.apolloscrib.introducer

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** One of the user's Ankyra, with its link ready to be drawn. */
data class Ankyra(val id: Long, val topic: String, val autoRegister: Boolean, val link: String)

/** What the server lets a person sign in with. */
data class Methods(
    val password: Boolean,
    /** The browser's way in, or null when there is none. */
    val ssoPath: String?,
    val ssoLabel: String
)

/** A refusal the server explained. */
class ApiError(val status: Int, override val message: String) : IOException(message)

/** Apollo's Crib's `/api/v1`, as much of it as an introducer needs. */
class CribApi(private val server: String) {

    suspend fun methods(): Methods {
        val body = call("GET", "/api/v1/auth/methods")
        val sso = body.optJSONObject("oidc")
        return Methods(
            password = body.optBoolean("password"),
            ssoPath = sso?.takeIf { it.optBoolean("enabled") }?.optString("login_path")
                ?.takeIf { it.startsWith("/") },
            ssoLabel = sso?.optString("label").orEmpty().ifEmpty { "Single sign-on" }
        )
    }

    /** The token this device is signed in with from here on. */
    suspend fun password(email: String, password: String, device: String): String =
        call(
            "POST", "/api/v1/auth/password",
            body = JSONObject()
                .put("username_or_email", email)
                .put("password", password)
                .put("device_name", device)
        ).getString("token")

    suspend fun exchange(code: String, verifier: String, device: String): String =
        call(
            "POST", "/api/v1/auth/oidc/exchange",
            body = JSONObject()
                .put("code", code)
                .put("code_verifier", verifier)
                .put("device_name", device)
        ).getString("token")

    suspend fun ankyra(token: String): List<Ankyra> {
        val list = call("GET", "/api/v1/ankyra", token).getJSONArray("ankyra")
        return List(list.length()) { i ->
            val a = list.getJSONObject(i)
            Ankyra(
                id = a.getLong("id"),
                topic = a.getString("topic"),
                autoRegister = a.optBoolean("auto_register"),
                link = a.getString("pairing_uri")
            )
        }
    }

    suspend fun signOut(token: String) {
        call("DELETE", "/api/v1/sessions/current", token)
    }

    private suspend fun call(
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val http = URI(server + path).toURL().openConnection() as HttpURLConnection
        try {
            http.requestMethod = method
            http.connectTimeout = 15_000
            http.readTimeout = 30_000
            // Never carry a password or a token to wherever a redirect points.
            http.instanceFollowRedirects = false
            http.setRequestProperty("Accept", "application/json")
            token?.let { http.setRequestProperty("Authorization", "Bearer $it") }
            body?.let {
                http.doOutput = true
                http.setRequestProperty("Content-Type", "application/json")
                http.outputStream.use { out -> out.write(it.toString().toByteArray()) }
            }

            val status = http.responseCode
            val ok = status in 200..299
            val text = (if (ok) http.inputStream else http.errorStream)
                ?.use { it.readBytes().decodeToString() }.orEmpty()
            val json = try {
                JSONObject(text.ifEmpty { "{}" })
            } catch (e: JSONException) {
                if (ok) throw IOException("That server isn't Apollo's Crib.", e)
                JSONObject()
            }
            if (!ok) {
                throw ApiError(status, json.optString("message").ifEmpty { "The server said $status." })
            }
            json
        } finally {
            http.disconnect()
        }
    }

    companion object {
        /**
         * What somebody typed as a server, or null if it is not one. `https`
         * unless they said otherwise.
         */
        fun normalize(typed: String): String? {
            val text = typed.trim().trimEnd('/')
            val uri = runCatching { URI(if ("://" in text) text else "https://$text") }.getOrNull()
            if (uri?.host == null || uri.scheme !in setOf("http", "https")) return null
            return "${uri.scheme}://${uri.authority}"
        }
    }
}

/** RFC 7636, S256: what ties the browser's code to this app. */
object Pkce {
    private val base64 = Base64.getUrlEncoder().withoutPadding()

    fun verifier(): String =
        base64.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))

    fun challenge(verifier: String): String =
        base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
}
