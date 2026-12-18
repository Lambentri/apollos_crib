package io.neiam.apolloscrib.data

import org.neiam.theme.SYSTEM_THEME_KEY
import org.neiam.theme.canonicalThemeKey
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.util.UUID

/**
 * The Ankyra connection, and which query each added Target is showing.
 *
 * One connection for the whole app: an Ankyra is a single rabbit user with a
 * single topic, and a phone subscribing to two of them is not a case that
 * exists yet.
 */
class Settings(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    var host: String
        get() = prefs.getString(KEY_HOST, "").orEmpty()
        set(value) = prefs.edit { putString(KEY_HOST, value.trim()) }

    var port: Int
        get() = prefs.getInt(KEY_PORT, 1883)
        set(value) = prefs.edit { putInt(KEY_PORT, value) }

    var username: String
        get() = prefs.getString(KEY_USER, "").orEmpty()
        set(value) = prefs.edit { putString(KEY_USER, value.trim()) }

    var password: String
        get() = prefs.getString(KEY_PASS, "").orEmpty()
        set(value) = prefs.edit { putString(KEY_PASS, value) }

    /** The rabbit user's topic, verbatim -- the same string the LilyGo client subscribes to. */
    var topic: String
        get() = prefs.getString(KEY_TOPIC, "").orEmpty()
        set(value) = prefs.edit { putString(KEY_TOPIC, value.trim()) }

    /**
     * Whether this client reports where it is.
     *
     * Off, and stays off until somebody turns it on. Most of these are on a
     * wall showing a fixed vision and have no business asking for a location
     * permission, let alone publishing one -- so nothing about location
     * happens, including the permission request, until this is true.
     */
    var publishLocation: Boolean
        get() = prefs.getBoolean(KEY_PUBLISH_LOCATION, false)
        set(value) = prefs.edit { putBoolean(KEY_PUBLISH_LOCATION, value) }

    /**
     * How many detailed cards the board shows: 0 for the compact board, 1 to 3
     * for that many rich ones. Cycled by holding the compass.
     *
     * A count rather than a switch, because how much detail you want is not a
     * yes or no -- one card is a departure board for the stop you are standing
     * at, three is a comparison. Coerced into range on read, so a value left
     * by an older build cannot put the screen in a state the gesture cannot
     * get out of.
     */
    /**
     * How long a card stays before the next slides in, in milliseconds.
     *
     * Cycled by tapping the compass. Offered as a short list rather than a
     * number: the useful range is "faster than I can read" to "long enough to
     * feel stuck", and five steps cover it.
     *
     * Snapped to the nearest offered value on read, so a stored number this
     * build no longer offers still lands somewhere sensible.
     */
    var rotationMs: Int
        get() {
            val stored = prefs.getInt(KEY_ROTATION_MS, ROTATION_CHOICES.last())
            return ROTATION_CHOICES.minByOrNull { kotlin.math.abs(it - stored) }
                ?: ROTATION_CHOICES.last()
        }
        set(value) = prefs.edit { putInt(KEY_ROTATION_MS, value) }

    var richCards: Int
        get() = prefs.getInt(KEY_RICH_CARDS, 0).coerceIn(0, MAX_RICH_CARDS)
        set(value) = prefs.edit { putInt(KEY_RICH_CARDS, value.coerceIn(0, MAX_RICH_CARDS)) }

    /**
     * Whether the static board -- the one that does not turn -- draws every
     * query as a detailed card rather than a compact one. Toggled by tapping
     * the compass while nothing is turning.
     */
    var staticLarge: Boolean
        get() = prefs.getBoolean(KEY_STATIC_LARGE, false)
        set(value) = prefs.edit { putBoolean(KEY_STATIC_LARGE, value) }

    /**
     * Cards pinned to the top of the static board, most recently pinned
     * first. A list rather than a set because the order is the point.
     */
    var pinned: List<String>
        get() = readKeys(KEY_PINNED)
        set(value) = writeKeys(KEY_PINNED, value)

    /** Cards held in the rotation, most recently held (or woken) first. */
    var held: List<String>
        get() = readKeys(KEY_HELD)
        set(value) = writeKeys(KEY_HELD, value)

    /** Held cards that went quiet and dropped out, waiting for an update. */
    var dormant: Set<String>
        get() = readKeys(KEY_DORMANT).toSet()
        set(value) = writeKeys(KEY_DORMANT, value.toList())

    // Newline-separated: a card key is built from query ids and route names,
    // neither of which carries one, and a StringSet would lose the order.
    private fun readKeys(key: String): List<String> =
        prefs.getString(key, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    private fun writeKeys(key: String, value: List<String>) =
        prefs.edit { putString(key, value.joinToString("\n")) }

    /**
     * Which of the ported palettes the app's own screens use. Mostly named
     * themes the Scribus routes also render under, which the user picks; the
     * exception is "system", the default, which follows the OS between the
     * two palettes named light and dark the way the web frontends do. A key
     * stored before neiam-theme-android ("after-dark") reads as the
     * library's ("afterdark"), so the pickers tick it.
     */
    var themeKey: String
        get() = canonicalThemeKey(prefs.getString(KEY_THEME, SYSTEM_THEME_KEY).orEmpty())
        set(value) = prefs.edit { putString(KEY_THEME, value) }

    /**
     * Whether the home screen widgets drop their own background and let the
     * wallpaper through.
     *
     * The board's colours stay the theme's -- this is not a second palette,
     * it is the same one with the ground taken out. The cards keep a faint
     * wash of their card colour rather than going fully clear: a card with
     * nothing behind it is unreadable over a photograph, and the wash is
     * enough to sit the text on without being a panel.
     */
    var transparentWidgets: Boolean
        get() = prefs.getBoolean(KEY_TRANSPARENT_WIDGETS, false)
        set(value) = prefs.edit { putBoolean(KEY_TRANSPARENT_WIDGETS, value) }

    var useTls: Boolean
        get() = prefs.getBoolean(KEY_TLS, false)
        set(value) = prefs.edit { putBoolean(KEY_TLS, value) }

    /**
     * Stable per-install client id. Ankyra counts its consumers by looking for
     * `mqtt-subscription-<client_id>qos0`, so this has to survive restarts for
     * the phone to show up as connected in the Ankyra config page -- and has
     * to be registered there (or auto-registration left on) to connect at all.
     */
    val clientId: String
        get() = prefs.getString(KEY_CLIENT_ID, null) ?: UUID.randomUUID().toString()
            .take(8).let { "smartspacer-$it" }.also { prefs.edit { putString(KEY_CLIENT_ID, it) } }

    val isConfigured: Boolean
        get() = host.isNotEmpty() && topic.isNotEmpty()

    /**
     * Whether this connection has ever actually worked.
     *
     * Set the first time a subscription lands, and the licence to reconnect
     * without being asked. Configured is not the same thing: a typed-in host
     * that has never answered should not have the app dialling it on every
     * launch.
     */
    var hasConnected: Boolean
        get() = prefs.getBoolean(KEY_HAS_CONNECTED, false)
        set(value) = prefs.edit { putBoolean(KEY_HAS_CONNECTED, value) }

    /**
     * The entry key (`"gtfs-12"`) a given Target instance shows, chosen in the
     * configuration activity Smartspacer opens. Null means "not chosen yet",
     * which the providers render as a prompt rather than as nothing.
     */
    fun boundKey(smartspacerId: String): String? =
        prefs.getString("$KEY_BINDING_PREFIX$smartspacerId", null)

    fun bind(smartspacerId: String, entryKey: String) =
        prefs.edit { putString("$KEY_BINDING_PREFIX$smartspacerId", entryKey) }

    fun unbind(smartspacerId: String) =
        prefs.edit { remove("$KEY_BINDING_PREFIX$smartspacerId") }

    /**
     * Targets the user has dismissed, kept until the underlying data changes.
     * Smartspacer asks us to forget them ourselves; keyed by target id so
     * dismissing one route does not dismiss the stop.
     */
    fun dismiss(targetId: String) =
        prefs.edit { putStringSet(KEY_DISMISSED, dismissed() + targetId) }

    fun dismissed(): Set<String> = prefs.getStringSet(KEY_DISMISSED, emptySet()).orEmpty()

    fun clearDismissed() = prefs.edit { remove(KEY_DISMISSED) }

    companion object {
        private const val NAME = "apollos_crib"
        private const val KEY_HOST = "host"
        private const val KEY_PORT = "port"
        private const val KEY_USER = "username"
        private const val KEY_PASS = "password"
        private const val KEY_TOPIC = "topic"
        private const val KEY_TLS = "tls"
        private const val KEY_THEME = "theme"
        private const val KEY_HAS_CONNECTED = "has_connected"
        private const val KEY_PUBLISH_LOCATION = "publish_location"
        private const val KEY_RICH_CARDS = "rich_cards"
        private const val KEY_ROTATION_MS = "rotation_ms"
        private const val KEY_TRANSPARENT_WIDGETS = "transparent_widgets"
        private const val KEY_STATIC_LARGE = "static_large"
        private const val KEY_PINNED = "pinned_cards"
        private const val KEY_HELD = "held_cards"
        private const val KEY_DORMANT = "dormant_cards"

        /**
         * The turns on offer, quickest first. Twelve seconds is the default
         * because a card nobody has read yet is worse than one that lingers.
         */
        val ROTATION_CHOICES = listOf(2_000, 3_000, 5_000, 8_000, 12_000)

        /** Past three the screen is a list again, which is the other mode. */
        const val MAX_RICH_CARDS = 3
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_BINDING_PREFIX = "binding_"
        private const val KEY_DISMISSED = "dismissed"
    }
}
