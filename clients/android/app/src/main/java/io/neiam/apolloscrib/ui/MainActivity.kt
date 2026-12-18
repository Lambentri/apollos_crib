package io.neiam.apolloscrib.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import org.neiam.backdrop.BackgroundControls
import org.neiam.backdrop.BackgroundStore
import org.neiam.backdrop.Backgrounds
import org.neiam.backdrop.LocalBackgrounds
import org.neiam.backdrop.Patterns
import org.neiam.backdrop.PickChip
import org.neiam.backdrop.ShaderBackground
import org.neiam.backdrop.ShaderColours
import org.neiam.backdrop.ShaderSettings
import io.neiam.apolloscrib.ui.theme.AppTheme
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import io.neiam.apolloscrib.data.Pairing
import io.neiam.apolloscrib.feed.FeedProvider
import kotlinx.coroutines.delay
import io.neiam.apolloscrib.data.Settings
import io.neiam.apolloscrib.widget.BoardWidget
import io.neiam.apolloscrib.widget.RichBoardWidget
import io.neiam.apolloscrib.ui.theme.ALL_THEMES
import io.neiam.apolloscrib.ui.theme.CribTheme
import io.neiam.apolloscrib.ui.theme.LocalAppTheme
import io.neiam.apolloscrib.ui.theme.SYSTEM_THEME_KEY
import io.neiam.apolloscrib.ui.theme.appThemeForKey
import io.neiam.apolloscrib.data.VisionStore
import android.content.Intent
import android.widget.Toast
import io.neiam.apolloscrib.mqtt.AnkyraClient
import io.neiam.apolloscrib.mqtt.AnkyraService
import java.text.DateFormat
import java.util.Date

/**
 * The connection, and what has arrived over it.
 *
 * Deliberately one screen: the app itself is plumbing for the Targets, and
 * everything the user configures per Target is configured from Smartspacer.
 */
class MainActivity : ComponentActivity() {

    /**
     * Bumped when a pairing link lands, so the fields below re-read what it
     * wrote rather than keeping what the user was looking at.
     */
    private val paired = mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = Settings(this)
        val store = VisionStore(this)

        pair(intent, settings)
        // A board the user set up once should be live by the time they have
        // finished opening the app.
        AnkyraService.resume(this)

        // Off until somebody picks a pattern: this app is as often a panel
        // left on a wall as a phone in a hand.
        val off = ShaderSettings(pattern = Patterns.OFF)
        val backgrounds = Backgrounds(BackgroundStore(this, "apollos_crib", off), off)

        setContent {
            var themeKey by remember { mutableStateOf(settings.themeKey) }
            // The connection is setup, not the app. Once there is one, the
            // board is what the app is for; the form is a page you go back to.
            var editing by remember(paired.value) { mutableStateOf(!settings.isConfigured) }

            val pickTheme: (String) -> Unit = {
                settings.themeKey = it
                themeKey = it
                // The widget reads the palette when it redraws, and it
                // redraws when a board lands -- which could be minutes. Tell
                // it now, or the home screen keeps the old colours until
                // something unrelated happens.
                BoardWidget.refresh(this)
                RichBoardWidget.refresh(this)
            }

            val theme = appThemeForKey(themeKey)
            CribTheme(theme = theme, clearBackground = true) {
            CompositionLocalProvider(LocalBackgrounds provides backgrounds) {
                // The shader, then the ground over it: opaque with no
                // pattern, a veil with one, so the header and the notes
                // between cards stay readable -- the cards keep their own
                // solid colour either way.
                val shaderOn = backgrounds.isOn
                if (shaderOn) {
                    ShaderBackground(backgrounds.mine, remember(theme) { theme.shaderColours() }, Modifier.fillMaxSize())
                }
                Box(
                    Modifier.fillMaxSize()
                        .background(if (shaderOn) theme.bg.copy(alpha = SHADER_VEIL) else theme.bg)
                )

                Scaffold { padding ->
                    val modifier = Modifier.fillMaxSize().padding(padding)
                    if (editing) {
                        ConnectionScreen(
                            modifier = modifier,
                            settings = settings,
                            pairingKey = paired.value,
                            themeKey = themeKey,
                            onThemeChange = pickTheme,
                            onConnect = {
                                AnkyraService.start(this)
                                editing = false
                            },
                            onDisconnect = { AnkyraService.stop(this) },
                            onDone = { editing = false }.takeIf { settings.isConfigured }
                        )
                    } else {
                        BoardScreen(
                            modifier = modifier,
                            store = store,
                            onEditConnection = { editing = true },
                            themeKey = themeKey,
                            onPickTheme = pickTheme
                        )
                    }
                }
            }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Opening the app is the moment a board from an hour ago is most
        // obviously wrong, so ask for one. Costs nothing if the server does
        // not take requests.
        AnkyraService.requestBoard(this)
    }

    // singleTop, so a scan while the app is already open arrives here rather
    // than as a second copy of the activity.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pair(intent, Settings(this))
    }

    /**
     * Take a pairing link, if this intent is one, and connect on it. Said out
     * loud: a scan that silently rewrote the connection would be indistinguishable
     * from one that did nothing.
     */
    private fun pair(intent: Intent?, settings: Settings) {
        val pairing = Pairing.from(intent?.data) ?: return
        pairing.applyTo(settings)
        paired.value = paired.value + 1
        AnkyraService.start(this)
        Toast.makeText(this, "Paired with ${pairing.topic}", Toast.LENGTH_LONG).show()
    }
}

/** How much of the ground lies over a shader background, as in party². */
private const val SHADER_VEIL = 0.55f

/**
 * The shader's colours for this app's palette, the library's way
 * ([ShaderColours.forTheme]): the library takes its own neiam-theme
 * palette, so this one is handed over field for field.
 */
private fun AppTheme.shaderColours(): List<FloatArray> = ShaderColours.forTheme(
    org.neiam.theme.AppTheme(
        name = name, key = key, bg = bg, cardBg = cardBg, content = content,
        primary = primary, onPrimary = onPrimary, accent = accent, isLight = isLight,
    )
)

@Composable
private fun ConnectionScreen(
    modifier: Modifier = Modifier,
    settings: Settings,
    pairingKey: Int,
    themeKey: String,
    onThemeChange: (String) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    /** Null before there is a connection to go back to. */
    onDone: (() -> Unit)?
) {
    var host by remember(pairingKey) { mutableStateOf(settings.host) }
    var port by remember(pairingKey) { mutableStateOf(settings.port.toString()) }
    var username by remember(pairingKey) { mutableStateOf(settings.username) }
    var password by remember(pairingKey) { mutableStateOf(settings.password) }
    var topic by remember(pairingKey) { mutableStateOf(settings.topic) }
    var tls by remember(pairingKey) { mutableStateOf(settings.useTls) }

    // Android 13+ will not show the service's notification without this, and
    // the service is the connection -- so it is asked for here rather than
    // being allowed to fail quietly later.
    val notifications = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val context = LocalContext.current

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Ankyra", style = MaterialTheme.typography.headlineSmall)
        Text(
            "The rabbit user your Pythiae publishes to. Find these under " +
                "cfg/ankyra in Apollo's Crib -- the client id below must be " +
                "registered there, or auto-registration left on.",
            style = MaterialTheme.typography.bodySmall
        )

        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            label = { Text("Broker host") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = port,
            onValueChange = { port = it.filter(Char::isDigit) },
            label = { Text("Port") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("Username") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = topic,
            onValueChange = { topic = it },
            label = { Text("Topic") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Column {
            Text("TLS", style = MaterialTheme.typography.bodyLarge)
            Switch(checked = tls, onCheckedChange = { tls = it })
        }

        // The widgets only: the app's own screens keep their ground, which is
        // what makes the board readable in the hand. A home screen already
        // has a picture behind it.
        var transparentWidgets by remember(pairingKey) {
            mutableStateOf(settings.transparentWidgets)
        }
        Column {
            Text("Transparent widgets", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Drops the home screen widgets' background so the wallpaper " +
                    "shows through. The cards keep a faint wash to sit the text on.",
                style = MaterialTheme.typography.bodySmall,
                color = LocalAppTheme.current.dim
            )
            Switch(
                checked = transparentWidgets,
                onCheckedChange = {
                    settings.transparentWidgets = it
                    transparentWidgets = it
                    // Both widgets redraw now rather than at the next board:
                    // a setting whose effect waits for a bus is a setting the
                    // user thinks did nothing.
                    BoardWidget.refresh(context)
                    RichBoardWidget.refresh(context)
                }
            )
        }

        // Opt-in, and the permission is asked for only when it is switched
        // on: a client on a wall showing a fixed vision has no business
        // holding one.
        var reportLocation by remember(pairingKey) { mutableStateOf(settings.publishLocation) }
        val locationPermission = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { granted ->
            val allowed = granted.values.any { it }
            settings.publishLocation = allowed
            reportLocation = allowed
            AnkyraService.start(context)
        }

        Column {
            Text("Report this client's location", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Publishes where this device is to the Ankyra, for a focus that " +
                    "travels with it. Off unless you turn it on.",
                style = MaterialTheme.typography.bodySmall,
                color = LocalAppTheme.current.dim
            )
            Switch(
                checked = reportLocation,
                onCheckedChange = { wanted ->
                    if (wanted) {
                        locationPermission.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                Manifest.permission.ACCESS_FINE_LOCATION
                            )
                        )
                    } else {
                        settings.publishLocation = false
                        reportLocation = false
                        AnkyraService.start(context)
                    }
                }
            )

            // Only worth offering once reporting is on -- and worth offering
            // at all because the automatic report waits for two minutes *and*
            // a hundred metres, so a phone standing still never sends one.
            if (reportLocation) {
                // "" is untried, which shows nothing; the button says enough
                // on its own until it has been pressed.
                var result by remember { mutableStateOf("") }

                // A result that stayed on screen would be read as the current
                // state of something, and it is not -- it is what happened
                // when the button was last pressed.
                LaunchedEffect(result) {
                    if (result.isNotEmpty()) {
                        delay(4000)
                        result = ""
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(onClick = {
                        result = ""
                        AnkyraService.reportLocationNow(context) { sent ->
                            result = if (sent) "Sent" else "No fix to send"
                        }
                    }) {
                        Text("Report now")
                    }
                    if (result.isNotEmpty()) {
                        Text(
                            result,
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalAppTheme.current.dim
                        )
                    }
                }
            }
        }

        Text("Client id: ${settings.clientId}", style = MaterialTheme.typography.bodySmall)
        // Only of interest to somebody wiring this up as a launcher feed, but
        // that is exactly who cannot get it any other way.
        FeedProvider.signatureHash(LocalContext.current)?.let { hash ->
            Text(
                "Feed signature: $hash",
                style = MaterialTheme.typography.bodySmall,
                color = LocalAppTheme.current.dim
            )
        }

        Button(
            onClick = {
                settings.host = host
                settings.port = port.toIntOrNull() ?: 1883
                settings.username = username
                settings.password = password
                settings.topic = topic
                settings.useTls = tls
                notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                onConnect()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save and connect")
        }
        OutlinedButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth()) {
            Text("Disconnect")
        }

        Text("Theme", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // System first, as in the web picker.
            PickChip("System", themeKey == SYSTEM_THEME_KEY) { onThemeChange(SYSTEM_THEME_KEY) }
            ALL_THEMES.forEach { theme ->
                PickChip(theme.name, theme.key == themeKey) { onThemeChange(theme.key) }
            }
        }

        BackgroundControls()

        onDone?.let {
            OutlinedButton(onClick = it, modifier = Modifier.fillMaxWidth()) {
                Text("Back to the board")
            }
        }
    }
}
