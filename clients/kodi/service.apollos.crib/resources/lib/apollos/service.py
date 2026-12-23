"""The service: follow an Ankyra, and say what it says where Kodi can show it.

Two places:

* Home window properties, for a skin: every point, a rotating current one
  and each query's lines (see the README for the names).
* points.json in this add-on's data folder, in the shape of apollos-dbus's
  Points property, which the moire screensaver (screensaver.neiam.moire)
  shows in its corner where there is no session bus -- as on LibreELEC.

Nothing is polled: the Pythiae publishes on change. On every connect this
asks for a fresh board, and the last board is kept on disk, so a restart
shows what was true at shutdown, marked stale once it is.
"""

import json
import os
import socket
import time

import xbmc
import xbmcaddon
import xbmcgui
import xbmcvfs

from .board import Board, parse_board, parse_link
from .mqtt import Client, MqttError, matches

ADDON = xbmcaddon.Addon()
ID = ADDON.getAddonInfo("id")
HOME = xbmcgui.Window(10000)
PREFIX = "ApollosCrib."

# How often the files and properties are rewritten with nothing new heard:
# often enough that staleness shows within a minute, and that the
# screensaver can tell a live service from one that has gone.
REWRITE_EVERY = 60


def log(msg, level=xbmc.LOGINFO):
    xbmc.log("[%s] %s" % (ID, msg), level)


def setting(key):
    return ADDON.getSetting(key).strip()


def read_config():
    """The broker and topic: the pairing link, with any field set beside it
    taking precedence, as apollos-dbus's config does."""
    link = {}
    if setting("link"):
        try:
            link = parse_link(setting("link"))
        except ValueError as e:
            log("pairing link: %s" % e, xbmc.LOGWARNING)
    port = setting("port")
    tls = setting("tls")  # "link", "on" or "off"
    config = {
        "host": setting("host") or link.get("host", ""),
        "port": int(port) if port.isdigit() and int(port) > 0 else link.get("port", 1883),
        "user": setting("user") or link.get("user", ""),
        "pass": setting("pass") or link.get("pass", ""),
        "topic": setting("topic") or link.get("topic", ""),
        "tls": tls == "on" if tls in ("on", "off") else link.get("tls", False),
        "client_id": setting("client_id") or "apollos-kodi-" + socket.gethostname(),
        "stale_after": max(1, int(setting("stale_after") or 15)) * 60,
        "dwell": max(2, int(setting("dwell") or 8)),
        # An Ankyra answers <topic>.publish.board with a fresh board; a plain
        # broker carrying boards some other way has no one to answer it.
        "request": setting("request") != "false",
    }
    return config


class Output:
    """The window properties and the files."""

    def __init__(self, folder):
        self.folder = folder
        self.shown = 0
        self.queries = set()
        self.current = 0
        self.last_turn = 0.0

    def connected(self, yes, status):
        HOME.setProperty(PREFIX + "Connected", "true" if yes else "")
        HOME.setProperty(PREFIX + "Status", status)

    def write(self, board, now):
        points = board.points(now)
        live = [p for p in points if not p["stale"]]

        for i, p in enumerate(points, 1):
            base = "%sPoint.%d." % (PREFIX, i)
            HOME.setProperty(base + "Key", p["key"])
            HOME.setProperty(base + "Name", p["name"])
            HOME.setProperty(base + "Type", p["type"])
            HOME.setProperty(base + "Text", p["text"])
            HOME.setProperty(base + "Color", p.get("color", ""))
            HOME.setProperty(base + "Stale", "true" if p["stale"] else "")
        for i in range(len(points) + 1, self.shown + 1):
            base = "%sPoint.%d." % (PREFIX, i)
            for f in ("Key", "Name", "Type", "Text", "Color", "Stale"):
                HOME.clearProperty(base + f)
        self.shown = len(points)
        HOME.setProperty(PREFIX + "Count", str(len(points)))
        HOME.setProperty(PREFIX + "Ticker", "  •  ".join(p["text"] for p in live))

        queries = {}
        for p in points:
            queries.setdefault(p["key"], (p["name"], []))[1].append(p["text"])
        for key, (name, lines) in queries.items():
            HOME.setProperty("%sQuery.%s.Name" % (PREFIX, key), name)
            HOME.setProperty("%sQuery.%s.Text" % (PREFIX, key), "[CR]".join(lines))
        for gone in self.queries - queries.keys():
            HOME.clearProperty("%sQuery.%s.Name" % (PREFIX, gone))
            HOME.clearProperty("%sQuery.%s.Text" % (PREFIX, gone))
        self.queries = set(queries)
        HOME.setProperty(PREFIX + "Updated", time.strftime("%H:%M", time.localtime(now)))

        self._save("points.json", json.dumps(points))
        self._save("board.json", board.dump())
        self.live = live
        self.turn(now, force=True)

    def turn(self, now, dwell=8, force=False):
        """The current point, one live one at a time, for a skin that has
        room for a line and no wish to cycle through them itself."""
        live = getattr(self, "live", [])
        if not force and now - self.last_turn < dwell:
            return
        if not force:
            self.current += 1
        self.last_turn = now
        if not live:
            for f in ("Name", "Text", "Color"):
                HOME.clearProperty(PREFIX + "Current." + f)
            return
        p = live[self.current % len(live)]
        HOME.setProperty(PREFIX + "Current.Name", p["name"])
        HOME.setProperty(PREFIX + "Current.Text", p["text"])
        HOME.setProperty(PREFIX + "Current.Color", p.get("color", ""))

    def _save(self, name, text):
        # Written aside and renamed over, so a reader never sees half.
        path = os.path.join(self.folder, name)
        tmp = path + ".new"
        try:
            with open(tmp, "w", encoding="utf-8") as f:
                f.write(text)
            os.replace(tmp, path)
        except OSError as e:
            log("writing %s: %s" % (path, e), xbmc.LOGWARNING)


class Monitor(xbmc.Monitor):
    def __init__(self):
        super().__init__()
        self.changed = False

    def onSettingsChanged(self):
        self.changed = True


def run():
    monitor = Monitor()
    folder = xbmcvfs.translatePath("special://profile/addon_data/%s/" % ID)
    os.makedirs(folder, exist_ok=True)
    out = Output(folder)

    config = read_config()
    board = Board(config["stale_after"])
    try:
        with open(os.path.join(folder, "board.json"), encoding="utf-8") as f:
            board.load(f.read())
    except OSError:
        pass
    out.write(board, time.time())

    backoff = 2
    while not monitor.abortRequested():
        monitor.changed = False
        config = read_config()
        board.stale_after = config["stale_after"]
        if not config["host"] or not config["topic"]:
            out.connected(False, "Not set up: paste the pairing link in the add-on's settings")
            while not monitor.abortRequested() and not monitor.changed:
                monitor.waitForAbort(1)
            continue

        client = Client(config["client_id"])
        where = "%s:%d" % (config["host"], config["port"])
        try:
            log("connecting to %s as %s" % (where, config["client_id"]))
            client.connect(config["host"], config["port"], config["user"], config["pass"], config["tls"])
            client.subscribe(config["topic"])
            if config["request"] and not any(c in config["topic"] for c in "+#"):
                # A fresh board, rather than waiting on the next change.
                client.publish(config["topic"] + ".publish.board", "{}")
            out.connected(True, "Connected to " + where)
            log("connected; following %s" % config["topic"])
            backoff = 2
            last_write = time.time()

            def on_message(t, payload):
                # The board itself, not the requests for one that a
                # wildcard would also catch.
                if not matches(config["topic"], t) or t.replace("/", ".").endswith(".publish.board"):
                    return
                try:
                    readings = parse_board(payload)
                except ValueError as e:
                    log("unreadable board: %s" % e, xbmc.LOGWARNING)
                    return
                board.apply(readings, time.time(), t.replace("/", "."))
                out.write(board, time.time())

            while not monitor.abortRequested() and not monitor.changed:
                client.loop(on_message, 1.0)
                now = time.time()
                if now - last_write >= REWRITE_EVERY:
                    out.write(board, now)
                    last_write = now
                out.turn(now, config["dwell"])
        except (MqttError, OSError) as e:
            log("%s: %s" % (where, e), xbmc.LOGWARNING)
            out.connected(False, "%s: %s" % (where, e))
        finally:
            client.close()

        if monitor.changed or monitor.abortRequested():
            continue
        # Waiting out a broker that is down, still rewriting so staleness
        # shows and the screensaver knows the service is here.
        until = time.time() + backoff
        while time.time() < until and not monitor.abortRequested() and not monitor.changed:
            monitor.waitForAbort(1)
            out.turn(time.time(), config["dwell"])
        out.write(board, time.time())
        backoff = min(backoff * 2, 60)

    out.connected(False, "")
    log("stopped")
