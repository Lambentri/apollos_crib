#!/usr/bin/env python3
"""Run the service in a real Kodi against a real broker.

    clients/kodi/tools/kodi-test.py OUTDIR

Run inside the kodi-test stage of clients/kodi/Dockerfile: Debian's Kodi
under Xvfb, Mosquitto on localhost with no login (a broker on the network
that already carries boards), and the add-on in ~/.kodi/addons. It
publishes a retained board under a wildcard topic, enables the add-on over
JSON-RPC, and checks what a skin would read -- the Home window's
ApollosCrib.* properties -- and the points.json the moire screensaver
reads. Then it publishes a second board without one of the queries, and
checks that query is gone.

If the moire screensaver (screensaver.neiam.moire) is installed too, it
also starts it and captures the screen, so its corner can be seen showing
what the service heard.
"""

import json
import os
import shutil
import socket
import subprocess
import sys
import time
from pathlib import Path

ADDON = "service.apollos.crib"
SCREENSAVER = "screensaver.neiam.moire"
HOME = Path.home() / ".kodi"
DISPLAY = ":99"
TOPIC = "crib/boards/den"

WEATHER = [{"name": "Somerville", "weather": "light snow", "temp": -1.6, "feel": -5.0, "hum": 80.0,
            "pressure": 1012.0, "wind": {"speed": 3.0, "deg": 90.0}, "units": "metric"}]
GTFS = [{"route": "87", "dest": "Arlington Center", "dir": "Outbound", "mode": "Bus",
         "times": ["18:30:00", "18:50:00"]},
        {"route": "Orange", "route_name": "OL", "dest": "Oak Grove", "dir": "North", "mode": "Subway",
         "times": ["18:20:00", "18:28:00"], "times_live": ["18:22:00", None], "color": "#ED8B00"}]
GBFS = [{"name": "Assembly Row", "id": "1", "avail": 5, "avail_elec": 2, "docks_avail": 7, "ebikes_info": []}]

BOARD = {
    "weather-3": {"data": WEATHER, "query": {"name": "Outside", "meta": {}}},
    "gtfs-12": {"data": GTFS, "query": {"name": "Assembly", "meta": {}}},
    "gbfs-4": GBFS,
}
EXPECTED = {
    "gbfs-4": ["Assembly Row: 5 bikes (2 e) · 7 docks"],
    "gtfs-12": ["OL Oak Grove · 18:22 18:28", "87 Arlington Center · 18:30 18:50"],
    "weather-3": ["Somerville: -2°C light snow"],
}


def rpc(method, params=None, timeout=5):
    request = {"jsonrpc": "2.0", "id": 1, "method": method}
    if params is not None:
        request["params"] = params
    with socket.create_connection(("127.0.0.1", 9090), timeout=timeout) as s:
        s.sendall(json.dumps(request).encode())
        data = b""
        while True:
            chunk = s.recv(65536)
            if not chunk:
                break
            data += chunk
            try:
                reply = json.loads(data)
            except ValueError:
                continue
            if reply.get("id") == 1:
                if "error" in reply:
                    raise RuntimeError("%s: %s" % (method, reply["error"]))
                return reply.get("result")
            data = b""
    raise RuntimeError(method + ": no reply")


def wait(what, check, seconds=60):
    deadline = time.time() + seconds
    last = None
    while time.time() < deadline:
        try:
            last = check()
            if last:
                return last
        except (OSError, RuntimeError, ValueError):
            pass
        time.sleep(1)
    raise SystemExit("never %s (last: %r)" % (what, last))


def labels(*names):
    got = rpc("XBMC.GetInfoLabels", {"labels": ["Window(Home).Property(ApollosCrib.%s)" % n for n in names]})
    return [got["Window(Home).Property(ApollosCrib.%s)" % n] for n in names]


def publish(board):
    subprocess.run(["mosquitto_pub", "-h", "127.0.0.1", "-t", TOPIC, "-r", "-m", json.dumps(board)], check=True)


def write_settings(addon, values):
    folder = HOME / "userdata/addon_data" / addon
    folder.mkdir(parents=True, exist_ok=True)
    rows = "\n".join('    <setting id="%s">%s</setting>' % kv for kv in values.items())
    (folder / "settings.xml").write_text('<settings version="2">\n%s\n</settings>\n' % rows)


def capture(path):
    xwd = subprocess.run(["xwd", "-root", "-silent", "-display", DISPLAY], check=True, capture_output=True).stdout
    pnm = subprocess.run(["xwdtopnm"], input=xwd, check=True, capture_output=True).stdout
    Path(path).write_bytes(subprocess.run(["pnmtopng"], input=pnm, check=True, capture_output=True).stdout)


def main():
    out = Path(sys.argv[1] if len(sys.argv) > 1 else "out")
    out.mkdir(parents=True, exist_ok=True)
    screensaver = (HOME / "addons" / SCREENSAVER).exists()

    mosquitto = subprocess.Popen(["mosquitto", "-c", "/etc/mosquitto/anonymous.conf"])
    xvfb = subprocess.Popen(["Xvfb", DISPLAY, "-screen", "0", "1280x720x24", "-nolisten", "tcp"])
    time.sleep(2)
    # Retained, and there before the service: the board a broker on the
    # network already has, with no Ankyra to ask for a fresh one.
    publish(BOARD)
    write_settings(ADDON, {"host": "127.0.0.1", "topic": "crib/boards/+", "request": "false"})
    if screensaver:
        write_settings(SCREENSAVER, {"level": "0", "Pattern": "moire", "Theme": "her", "CribPoints": "true",
                                     "CribCorner": "bottomLeft", "CribDwell": "4", "FadeIn": "0"})

    log = HOME / "temp/kodi.log"
    env = dict(os.environ, DISPLAY=DISPLAY, LIBGL_ALWAYS_SOFTWARE="1")
    kodi = subprocess.Popen(["kodi", "--windowing=x11"], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        wait("heard Kodi's JSON-RPC", lambda: rpc("JSONRPC.Ping") == "pong", 90)
        for addon in [ADDON] + ([SCREENSAVER] if screensaver else []):
            rpc("Addons.SetAddonEnabled", {"addonid": addon, "enabled": True})

        connected, status = wait("connected", lambda: (lambda c, s: c and (c, s))(*labels("Connected", "Status")))
        print("status:", status)
        count = int(wait("got the board", lambda: labels("Count")[0] not in ("", "0") and labels("Count")[0]))
        points = [labels("Point.%d.Key" % i, "Point.%d.Name" % i, "Point.%d.Text" % i, "Point.%d.Color" % i)
                  for i in range(1, count + 1)]
        for p in points:
            print("  point:", p)
        got = {}
        for key, _, text, _ in points:
            got.setdefault(key, []).append(text)
        if got != EXPECTED:
            raise SystemExit("the points were %r, not %r" % (got, EXPECTED))
        if ["Outside", "Assembly", "gbfs-4"] != [labels("Query.%s.Name" % k)[0] for k in
                                                 ("weather-3", "gtfs-12", "gbfs-4")]:
            raise SystemExit("query names wrong")
        if points[1][3] != "#ED8B00" and points[2][3] != "#ED8B00":
            raise SystemExit("the Orange Line lost its colour")
        print("ticker:", labels("Ticker")[0])
        print("current:", labels("Current.Text")[0])

        file = HOME / "userdata/addon_data" / ADDON / "points.json"
        written = json.loads(file.read_text())
        if sorted(p["text"] for p in written) != sorted(t for ts in EXPECTED.values() for t in ts):
            raise SystemExit("points.json says %r" % written)
        shutil.copy(file, out / "points.json")

        if screensaver:
            rpc("Settings.SetSettingValue", {"setting": "screensaver.mode", "value": SCREENSAVER})
            rpc("GUI.ActivateScreensaver")
            for i in range(3):
                time.sleep(4.5)
                capture(out / ("screensaver-%d.png" % i))

        # The vision without its weather: the property and the file both lose it.
        smaller = dict(BOARD)
        del smaller["weather-3"]
        publish(smaller)
        wait("dropped the weather", lambda: labels("Count")[0] == "3" and not labels("Query.weather-3.Text")[0])
        print("a board without the weather: dropped")
    finally:
        try:
            rpc("Application.Quit", timeout=2)
        except (OSError, RuntimeError, ValueError):
            pass
        try:
            kodi.wait(timeout=20)
        except subprocess.TimeoutExpired:
            kodi.kill()
        xvfb.terminate()
        mosquitto.terminate()
        if log.exists():
            shutil.copy(log, out / "kodi.log")

    text = log.read_text(errors="replace")
    ours = [l for l in text.splitlines() if ADDON in l or "neiam moire" in l]
    for line in ours:
        print("  log:", line.strip())
    if any(" error " in l.lower() or "traceback" in l.lower() for l in ours):
        raise SystemExit("Kodi logged an error from the add-on")
    print("ok")


if __name__ == "__main__":
    main()
