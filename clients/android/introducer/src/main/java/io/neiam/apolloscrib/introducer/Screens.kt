package io.neiam.apolloscrib.introducer

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Everything on screen. Null is "not heard yet" throughout. */
data class UiState(
    val server: String = "",
    val signedIn: Boolean = false,
    val methods: Methods? = null,
    val ankyra: List<Ankyra>? = null,
    /** The broker as corrected on this device, over the server's guess. */
    val broker: Broker? = null,
    val busy: Boolean = false,
    val error: String? = null
)

class Actions(
    val server: (String) -> Unit = {},
    val password: (email: String, password: String) -> Unit = { _, _ -> },
    val sso: () -> Unit = {},
    val refresh: () -> Unit = {},
    val broker: (Broker?) -> Unit = {},
    val signOut: () -> Unit = {}
)

/** What [IntroducerApp] is showing the code of: an Ankyra by id, or the app itself. */
private const val INSTALL = -1L

@Composable
fun IntroducerApp(ui: UiState, actions: Actions) {
    var showing by rememberSaveable { mutableStateOf<Long?>(null) }
    val ankyra = ui.ankyra?.firstOrNull { it.id == showing }

    Scaffold { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
        when {
            !ui.signedIn -> SignInScreen(ui, actions, modifier)
            showing == INSTALL -> {
                BackHandler { showing = null }
                InstallScreen(modifier, onDone = { showing = null })
            }
            ankyra != null -> {
                BackHandler { showing = null }
                IntroduceScreen(ankyra, ui.broker, actions.broker, modifier, onDone = { showing = null })
            }
            else -> AnkyraScreen(ui, actions, modifier, onShow = { showing = it })
        }
    }
}

@Composable
private fun Page(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // A tablet's width of form or code is too much of either.
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
private fun Status(ui: UiState) {
    if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun SignInScreen(ui: UiState, actions: Actions, modifier: Modifier) {
    var server by rememberSaveable(ui.server) { mutableStateOf(ui.server) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val changed = server.trim() != ui.server

    Page(modifier) {
        Text("Crib Introducer", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Sign in to Apollo's Crib, then show other devices a code to scan. " +
                "They connect with nothing typed in.",
            style = MaterialTheme.typography.bodyMedium
        )
        Status(ui)

        OutlinedTextField(
            value = server,
            onValueChange = { server = it },
            label = { Text("Server") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )
        if (changed || (ui.methods == null && !ui.busy)) {
            // The ways in belong to a server, so nothing else shows until this one is asked.
            Button(onClick = { actions.server(server) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (changed) "Use this server" else "Try again")
            }
            return@Page
        }

        val methods = ui.methods ?: return@Page
        if (methods.ssoPath != null) {
            Button(onClick = actions.sso, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) {
                Text(methods.ssoLabel)
            }
        }
        if (methods.password) {
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = { actions.password(email, password) },
                enabled = !ui.busy && email.isNotBlank() && password.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Sign in")
            }
        }
    }
}

@Composable
private fun AnkyraScreen(ui: UiState, actions: Actions, modifier: Modifier, onShow: (Long) -> Unit) {
    Page(modifier) {
        Text("Introduce a device", style = MaterialTheme.typography.headlineSmall)
        Status(ui)

        Choice(
            title = "Get the app",
            detail = "For a phone or tablet without Apollo's Crib on it yet",
            onClick = { onShow(INSTALL) }
        )

        Text("Connect it to", style = MaterialTheme.typography.titleMedium)
        when {
            ui.ankyra == null -> {}
            ui.ankyra.isEmpty() -> Text(
                "No Ankyra yet. Make one under cfg/ankyra in Apollo's Crib, then refresh.",
                style = MaterialTheme.typography.bodyMedium
            )
            else -> ui.ankyra.forEach { a ->
                Choice(
                    title = a.topic,
                    detail = if (a.autoRegister) "Any device may join" else "Only registered client ids",
                    onClick = { onShow(a.id) }
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = actions.refresh, enabled = !ui.busy) { Text("Refresh") }
            TextButton(onClick = actions.signOut) { Text("Sign out") }
        }
        Text(ui.server.substringAfter("://"), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Choice(title: String, detail: String, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun InstallScreen(modifier: Modifier, onDone: () -> Unit) {
    ScannableScreen()
    Page(modifier) {
        Text("Get Apollo's Crib", style = MaterialTheme.typography.headlineSmall)
        QrCode(BuildConfig.INSTALL_URL, "QR code for the app's download page", Modifier.fillMaxWidth())
        Text(
            "Scan with the new device's camera and install the app from the page it " +
                "opens. Then come back here and pick what to connect it to.",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(BuildConfig.INSTALL_URL, style = MaterialTheme.typography.bodySmall)
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Done") }
    }
}

@Composable
private fun IntroduceScreen(
    ankyra: Ankyra,
    corrected: Broker?,
    onBroker: (Broker?) -> Unit,
    modifier: Modifier,
    onDone: () -> Unit
) {
    ScannableScreen()
    var editing by rememberSaveable { mutableStateOf(false) }
    val broker = corrected ?: PairingLink.broker(ankyra.link)
    val link = if (corrected == null) ankyra.link else PairingLink.withBroker(ankyra.link, corrected)

    Page(modifier) {
        Text(ankyra.topic, style = MaterialTheme.typography.titleLarge)
        if (editing) {
            BrokerForm(broker, onSave = { onBroker(it); editing = false })
            return@Page
        }

        QrCode(link, "Pairing QR code for ${ankyra.topic}", Modifier.fillMaxWidth())
        Text(
            "Scan with the new device's camera. Apollo's Crib opens and connects.",
            style = MaterialTheme.typography.bodyMedium
        )
        if (!ankyra.autoRegister) {
            Text(
                "Auto-register is off for this Ankyra: add the device's client id on its " +
                    "page, or the broker will refuse it.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        Text(
            "The code holds this Ankyra's password. Show it only to devices you want connected.",
            style = MaterialTheme.typography.bodySmall
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Broker ${broker.host}:${broker.port}" + if (broker.tls) ", TLS" else "",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { editing = true }) { Text("Change") }
        }
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Done") }
    }
}

/** The one thing the server can only guess: where devices reach RabbitMQ. */
@Composable
private fun BrokerForm(broker: Broker, onSave: (Broker?) -> Unit) {
    var host by rememberSaveable { mutableStateOf(broker.host) }
    var port by rememberSaveable { mutableStateOf(broker.port.toString()) }
    var tls by rememberSaveable { mutableStateOf(broker.tls) }
    val portNumber = port.toIntOrNull()?.takeIf { it in 1..65_535 }

    Text(
        "Where devices reach RabbitMQ, which isn't always where Apollo's Crib is. " +
            "Used for every code shown from this device.",
        style = MaterialTheme.typography.bodyMedium
    )
    OutlinedTextField(
        value = host,
        onValueChange = { host = it },
        label = { Text("Broker host") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = port,
        onValueChange = { port = it.filter(Char::isDigit) },
        label = { Text("Port") },
        singleLine = true,
        isError = portNumber == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth()
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("TLS", Modifier.weight(1f))
        Switch(checked = tls, onCheckedChange = { tls = it })
    }
    Button(
        onClick = { portNumber?.let { onSave(Broker(host.trim(), it, tls)) } },
        enabled = host.isNotBlank() && portNumber != null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("Save")
    }
    TextButton(onClick = { onSave(null) }, modifier = Modifier.fillMaxWidth()) {
        Text("Use the server's own guess", textAlign = TextAlign.Center)
    }
}

/** Full brightness, and awake, while there is a code up to be scanned. */
@Composable
private fun ScannableScreen() {
    val view = LocalView.current
    val window = LocalActivity.current?.window
    DisposableEffect(view, window) {
        val before = window?.attributes?.screenBrightness
        window?.attributes = window?.attributes?.apply { screenBrightness = 1f }
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            if (before != null) {
                window.attributes = window.attributes.apply { screenBrightness = before }
            }
        }
    }
}
