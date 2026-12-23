"""What arrives, and what is kept of it.

An Ankyra board is one JSON object per change, keyed "<type>-<id>", each
value {data, query: {name, meta}} -- or, from a publisher that could not
resolve the query, the bare data. A board is the whole vision: a key it no
longer carries has been taken out. The same reading of it as apollos-dbus's
src/wire.rs and src/store.rs; keep them in step.
"""

import json
from urllib.parse import parse_qsl, urlsplit

from . import points as summaries


def split_key(key):
    """gtfs-12 into its type and id, on the first dash.

    The id is not always a number: a Plani broken out into a card per stop
    keys each as gtfs-<source>:<stop>, and a stop id may have a dash of its
    own. Types have none, so the first dash is the one."""
    kind, dash, ident = key.partition("-")
    if not dash or not kind or not ident:
        return None
    return kind, ident


def unwrap(value):
    """{data, query: {name, meta}} apart, or the bare data as it is."""
    if isinstance(value, dict) and "data" in value and "query" in value:
        query = value.get("query")
        name = query.get("name") if isinstance(query, dict) else None
        meta = query.get("meta") if isinstance(query, dict) else None
        return value.get("data"), name if isinstance(name, str) else None, meta
    return value, None, None


def parse_board(payload):
    """A board's readings: [(key, kind, name, data)]. Raises ValueError if
    the payload is not JSON; anything but an object is an empty board."""
    value = json.loads(payload.decode("utf-8") if isinstance(payload, bytes) else payload)
    if not isinstance(value, dict):
        return []
    readings = []
    for key, v in value.items():
        split = split_key(key)
        if split is None:
            continue
        data, name, _ = unwrap(v)
        readings.append((key, split[0], name, data))
    return readings


def parse_link(link):
    """An apolloscrib://ankyra pairing link, as the Ankyra page draws it in
    its QR: {host, port, user, pass, topic, tls}, each only where given."""
    url = urlsplit(link.strip())
    if url.scheme != "apolloscrib" or url.netloc != "ankyra":
        raise ValueError("not an apolloscrib://ankyra link")
    out = {}
    for k, v in parse_qsl(url.query):
        v = v.strip()
        if not v:
            continue
        if k == "port":
            out["port"] = int(v)
        elif k == "tls":
            out["tls"] = v == "1"
        elif k in ("host", "user", "pass", "topic"):
            out[k] = v
    return out


class Board:
    """The last of every query, with when it was heard."""

    def __init__(self, stale_after=15 * 60):
        self.stale_after = stale_after
        # key -> {kind, name, data, updated}
        self.entries = {}

    def apply(self, readings, now, source=""):
        """A board from `source` (its topic): what that source sent before
        and has not sent now has been taken out. Another topic's keys,
        under a wildcard subscription, are that topic's to retract."""
        keys = set()
        for key, kind, name, data in readings:
            keys.add(key)
            self.entries[key] = {"kind": kind, "name": name, "data": data, "updated": now,
                                 "source": source}
        for gone in [k for k, e in self.entries.items() if e.get("source", "") == source and k not in keys]:
            del self.entries[gone]

    def stale(self, entry, now):
        return now - entry["updated"] > self.stale_after

    def points(self, now):
        """Every query said in a few words, in key order: the shape of
        apollos-dbus's Points property, [{key, name, type, text, color?,
        stale}], which the moire screensaver reads either way."""
        out = []
        for key in sorted(self.entries):
            e = self.entries[key]
            stale = self.stale(e, now)
            for p in summaries.summarise(e["kind"], e["data"]):
                point = {"key": key, "name": e["name"] or key, "type": e["kind"], "text": p.text,
                         "stale": stale}
                if p.color is not None:
                    point["color"] = p.color
                out.append(point)
        return out

    # On disk, so a restart shows what was true at shutdown -- marked stale
    # once it is -- rather than nothing until the next board.
    def dump(self):
        return json.dumps(self.entries)

    def load(self, text):
        try:
            entries = json.loads(text)
        except ValueError:
            return
        if isinstance(entries, dict):
            self.entries = {
                k: e for k, e in entries.items()
                if isinstance(e, dict) and {"kind", "data", "updated"} <= e.keys()
            }
