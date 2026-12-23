# Apollo's Crib for Kodi

`service.apollos.crib`, a Kodi service add-on that follows boards over
MQTT and says what each query in the vision has to say, where Kodi can
show it:

- **Window properties for a skin.** Every point, a rotating current one,
  and each query's lines, on the Home window (names below).
- **The corner of the neiam moire screensaver.** `screensaver.neiam.moire`,
  in neiam-device's `kodi/`, shows one point at a time in a corner. On a
  desktop it reads them from apollos-dbus. Where there is no session bus,
  as on LibreELEC, it reads this add-on's `points.json`, which is the same
  JSON as apollos-dbus's `Points` property.

The board comes either from an Ankyra (RabbitMQ, with the rabbit user's
login) or from any broker on your network that already carries boards. The
login is optional: leave the username empty and it connects without one.
Nothing is polled. The Pythiae publishes on change; on connect, the add-on
asks an Ankyra for a fresh board (`<topic>.publish.board`), or takes the
retained one from a plain broker. The last board is kept on disk, so after
a restart Kodi shows what was true at shutdown, marked stale once it is.

## What it shows

Every type that apollos-dbus summarises, in the same words: transit
(`gtfs`), bikeshare (`gbfs`), weather, tides, air quality, sun and moon,
and calendar. `resources/lib/apollos/points.py` is a port of apollos-dbus's
`src/points.rs`, and `tests/test_points.py` holds that file's test cases
verbatim. Keep the two in step. [`apollos-types`](https://github.com/neiam/apollos-types)
is the source of truth for the shapes. A type it does not describe, or a
reading without the shape it says, says nothing.

## Setting it up

1. Install the zip: *Add-ons → Install from zip file*. It is pure Python,
   so one zip works on every platform and on Kodi 21 and 22.
2. In its settings, either paste the Ankyra's pairing link (the
   `apolloscrib://ankyra?...` link that the **Pair a Client** QR on
   `cfg/ankyra/<id>` carries) or fill in the fields:
   - **Broker host / port / TLS.** These override the link's.
   - **Username / password.** Optional. Empty for a broker that lets
     anyone in.
   - **Topic.** An Ankyra's topic, or whatever topic your broker carries
     boards on. `+` and `#` are allowed; with a wildcard, each topic's
     board replaces only that topic's queries.
   - **Ask for a fresh board on connect.** Leave it on for an Ankyra.
     Turn it off for a broker with nothing to answer it.
   - **Client id.** Empty means `apollos-kodi-<hostname>`. An Ankyra with
     auto-registration off needs this added to its client ids.
3. For the screensaver's corner, turn on *Apollo's Crib* in the neiam
   moire screensaver's settings (under *Corners*).

## For skins

All properties are on the Home window: `$INFO[Window(Home).Property(ApollosCrib.Ticker)]`.

| Property | What it holds |
| --- | --- |
| `ApollosCrib.Connected` | `true` while connected |
| `ApollosCrib.Status` | `Connected to host:port`, or what went wrong |
| `ApollosCrib.Updated` | When the board last changed, `HH:MM` |
| `ApollosCrib.Count` | How many points there are |
| `ApollosCrib.Point.<n>.Text` | Each point, `n` from 1, in key order; also `.Name`, `.Key`, `.Type`, `.Color` (`#RRGGBB`, a transit line's) and `.Stale` (`true`) |
| `ApollosCrib.Current.Text` | One live point at a time, turning every *Seconds per point*; also `.Name` and `.Color` |
| `ApollosCrib.Ticker` | Every live point on one line, separated by ` • ` |
| `ApollosCrib.Query.<key>.Text` | One query's lines, joined with `[CR]`; also `.Name`. `key` is the board's, such as `gtfs-12` |

## Files

In `special://profile/addon_data/service.apollos.crib/`:

- `points.json` is `[{key, name, type, text, color?, stale}]`. It is
  rewritten every minute even with nothing new, so a reader can tell a
  running service (the screensaver ignores a file older than five minutes).
- `board.json` holds the last board, read back at start.

## Building and testing

    # the unit tests
    python3 -m unittest discover -s clients/kodi/tests

    # the client against a real broker, with or without a login
    MQTT_HOST=localhost MQTT_PORT=1883 [MQTT_USER=u MQTT_PASS=p] python3 -m unittest clients/kodi/tests/test_mqtt.py

    # the zip, with the tests run first, into ./out
    podman build -f clients/kodi/Dockerfile --target kodi-export --output type=local,dest=out clients/kodi

    # the add-on in Debian's Kodi, against a local Mosquitto with no login
    podman build -f clients/kodi/Dockerfile --target kodi-test-export --output type=local,dest=out clients/kodi

The last one publishes a retained board under a wildcard topic and checks
the skin properties over JSON-RPC, `points.json`, and that a query dropped
from a later board disappears. `tools/settings.py` writes the settings
page and its strings.

The MQTT client (`resources/lib/apollos/mqtt.py`) is a small MQTT 3.1.1
client of its own: QoS 0, a login or none, and TLS. It is here because
LibreELEC's Kodi carries no paho-mqtt.
