package io.neiam.apolloscrib.introducer

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONException
import org.neiam.theme.NeiamTheme
import org.neiam.theme.SYSTEM_THEME_KEY
import org.neiam.theme.appThemeForKey

/**
 * Introduces other devices to Apollo's Crib: signs in once, then shows any of
 * the user's Ankyra as the QR its page on the web draws. The device being
 * introduced needs only its camera.
 */
class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private var ui by mutableStateOf(UiState())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        ui = UiState(server = store.server, signedIn = store.token != null, broker = store.broker)

        // Not on a recreation: the intent is the old one, its code long spent.
        val returning = savedInstanceState == null && finishSso(intent)
        if (store.token != null) loadAnkyra() else if (!returning) loadMethods()

        setContent {
            NeiamTheme(theme = appThemeForKey(SYSTEM_THEME_KEY)) {
                IntroducerApp(
                    ui,
                    Actions(
                        server = ::changeServer,
                        password = ::signIn,
                        sso = ::startSso,
                        refresh = { if (store.token != null) loadAnkyra() else loadMethods() },
                        broker = {
                            store.broker = it
                            ui = ui.copy(broker = it)
                        },
                        signOut = ::signOut
                    )
                )
            }
        }
    }

    // singleTask, so the browser's answer lands on the app that asked.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        finishSso(intent)
    }

    /** Run [block] with the spinner up, and say what went wrong if it did. */
    private fun work(block: suspend () -> Unit) {
        ui = ui.copy(busy = true, error = null)
        lifecycleScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError) {
                // The token is spent: expired, or the password was changed.
                if (e.status == 401 && store.token != null) {
                    store.token = null
                    ui = ui.copy(signedIn = false, ankyra = null, methods = null)
                    runCatching { CribApi(store.server).methods() }
                        .onSuccess { ui = ui.copy(methods = it) }
                }
                ui = ui.copy(error = e.message)
            } catch (e: JSONException) {
                ui = ui.copy(error = "That server's answer made no sense.")
            } catch (e: IOException) {
                val host = store.server.substringAfter("://")
                ui = ui.copy(error = "Couldn't reach $host: ${e.message}")
            } finally {
                ui = ui.copy(busy = false)
            }
        }
    }

    private fun loadMethods() = work {
        ui = ui.copy(methods = null)
        ui = ui.copy(methods = CribApi(store.server).methods())
    }

    private fun loadAnkyra() = work {
        val token = store.token ?: return@work
        ui = ui.copy(ankyra = CribApi(store.server).ankyra(token))
    }

    private fun changeServer(typed: String) {
        val server = CribApi.normalize(typed)
        if (server == null) {
            ui = ui.copy(error = "\"$typed\" is not a server address.")
            return
        }
        store.server = server
        ui = ui.copy(server = server)
        loadMethods()
    }

    private fun signIn(email: String, password: String) {
        val server = store.server
        work { signedIn(server, CribApi(server).password(email.trim(), password, deviceName())) }
    }

    private suspend fun signedIn(server: String, token: String) {
        store.signedIn(server, token)
        ui = ui.copy(server = server, signedIn = true, broker = store.broker, ankyra = null)
        ui = ui.copy(ankyra = CribApi(server).ankyra(token))
    }

    /** The provider's own page, in the browser: this app never sees that password. */
    private fun startSso() {
        val path = ui.methods?.ssoPath ?: return
        val verifier = Pkce.verifier()
        store.startSso(store.server, verifier)
        val uri = Uri.parse(store.server + path).buildUpon()
            .appendQueryParameter("app", "1")
            .appendQueryParameter("challenge", Pkce.challenge(verifier))
            .appendQueryParameter("device_name", deviceName())
            .build()
        try {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(this, uri)
        } catch (e: ActivityNotFoundException) {
            ui = ui.copy(error = "There is no browser to sign in with.")
        }
    }

    /** Whether [intent] was a sign-on coming back, which is then finished. */
    private fun finishSso(intent: Intent?): Boolean {
        val uri = intent?.data?.takeIf { it.scheme == SSO_SCHEME && it.host == "auth" }
            ?: return false
        val pending = store.takeSso()
        val code = uri.getQueryParameter("code")
        // Already in: somebody else's link does not get to change who as.
        if (store.token != null) return false
        if (pending == null || code == null) {
            loadMethods()
            ui = ui.copy(error = "That sign-in wasn't started here. Please try again.")
            return true
        }
        val (server, verifier) = pending
        work {
            try {
                signedIn(server, CribApi(server).exchange(code, verifier, deviceName()))
            } finally {
                if (store.token == null && ui.methods == null) {
                    runCatching { CribApi(server).methods() }
                        .onSuccess { ui = ui.copy(methods = it) }
                }
            }
        }
        return true
    }

    private fun signOut() {
        val token = store.token ?: return
        val server = store.server
        store.signOut()
        ui = UiState(server = server)
        work {
            // Signed out here whatever the server says; it expires there anyway.
            runCatching { CribApi(server).signOut(token) }
            ui = ui.copy(methods = CribApi(server).methods())
        }
    }

    private fun deviceName() = "${Build.MANUFACTURER} ${Build.MODEL} (introducer)"

    companion object {
        const val SSO_SCHEME = "apollosintroducer"
    }
}
