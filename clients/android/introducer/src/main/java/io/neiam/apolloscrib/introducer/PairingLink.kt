package io.neiam.apolloscrib.introducer

import android.net.Uri

/** Where the devices being introduced reach RabbitMQ. */
data class Broker(val host: String, val port: Int, val tls: Boolean)

/**
 * The `apolloscrib://ankyra?...` link the server hands out, and the QR says.
 *
 * Kept as the server wrote it but for the broker: that is the one part the
 * server only guesses at, since the app's address is not always RabbitMQ's.
 */
object PairingLink {
    fun broker(link: String): Broker {
        val uri = Uri.parse(link)
        return Broker(
            host = uri.getQueryParameter("host").orEmpty(),
            port = uri.getQueryParameter("port")?.toIntOrNull() ?: 1883,
            tls = uri.getQueryParameter("tls") == "1"
        )
    }

    fun withBroker(link: String, broker: Broker): String {
        val uri = Uri.parse(link)
        val changed = mapOf(
            "host" to broker.host,
            "port" to broker.port.toString(),
            "tls" to if (broker.tls) "1" else "0"
        )
        val out = uri.buildUpon().clearQuery()
        uri.queryParameterNames.forEach { name ->
            out.appendQueryParameter(name, changed[name] ?: uri.getQueryParameter(name))
        }
        (changed.keys - uri.queryParameterNames).forEach { out.appendQueryParameter(it, changed[it]) }
        return out.build().toString()
    }
}
