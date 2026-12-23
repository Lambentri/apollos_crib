package io.neiam.apolloscrib.introducer

import android.content.Context
import androidx.core.content.edit

/**
 * The server, the token it gave this device, and the broker address if it was
 * corrected here. App-private and never backed up (see the manifest); the
 * credentials the token reads are fetched each time and not kept.
 */
class Store(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences("introducer", Context.MODE_PRIVATE)

    var server: String
        get() = prefs.getString("server", null) ?: BuildConfig.DEFAULT_SERVER
        set(value) = prefs.edit { putString("server", value) }

    var token: String?
        get() = prefs.getString("token", null)
        set(value) = prefs.edit { putString("token", value) }

    var broker: Broker?
        get() = prefs.getString("broker_host", null)?.let {
            Broker(it, prefs.getInt("broker_port", 1883), prefs.getBoolean("broker_tls", false))
        }
        set(value) = prefs.edit {
            if (value == null) {
                remove("broker_host")
            } else {
                putString("broker_host", value.host)
                putInt("broker_port", value.port)
                putBoolean("broker_tls", value.tls)
            }
        }

    /**
     * A single sign-on under way: the server it was started on and its PKCE
     * verifier. On disk because Android may drop the app while the browser is
     * in front.
     */
    fun startSso(server: String, verifier: String) =
        prefs.edit { putString("sso_server", server).putString("sso_verifier", verifier) }

    /** The sign-on under way, once: a second code has nothing to be spent with. */
    fun takeSso(): Pair<String, String>? {
        val server = prefs.getString("sso_server", null)
        val verifier = prefs.getString("sso_verifier", null)
        prefs.edit { remove("sso_server").remove("sso_verifier") }
        return if (server != null && verifier != null) server to verifier else null
    }

    fun signedIn(server: String, token: String) {
        // Another server's broker is another broker.
        if (server != this.server) broker = null
        this.server = server
        this.token = token
    }

    fun signOut() {
        token = null
        broker = null
    }
}
