"""A query said in a few words.

A port of apollos-dbus's src/points.rs; keep the two in step. Shapes come
from apollos-types, the source of truth for the wire. A type it does not
describe, or a reading that does not have the shape it says, says nothing
rather than something wrong: apollos-dbus parses the whole reading with
serde and drops it if any of it fails, and so does this, by letting a
missing field or a wrong type raise and catching it once.
"""

import math

# Departures beyond this many routes are a timetable, not a glance.
MAX_ROUTES = 6


class Point:
    __slots__ = ("text", "color")

    def __init__(self, text, color=None):
        self.text = text
        # "#RRGGBB", where the thing has a colour of its own: a transit line.
        self.color = color

    def __eq__(self, other):
        return isinstance(other, Point) and (self.text, self.color) == (other.text, other.color)

    def __repr__(self):
        return "Point(%r, %r)" % (self.text, self.color)


class _Shape(Exception):
    pass


def _need(cond):
    if not cond:
        raise _Shape()


def _str(v):
    _need(isinstance(v, str))
    return v


def _opt_str(v):
    _need(v is None or isinstance(v, str))
    return v


def _num(v):
    _need(isinstance(v, (int, float)) and not isinstance(v, bool))
    return v


def _int(v):
    _need(isinstance(v, int) and not isinstance(v, bool))
    return v


def _list(v):
    _need(isinstance(v, list))
    return v


def _obj(v):
    _need(isinstance(v, dict))
    return v


def summarise(kind, data):
    fn = _SUMMARIES.get(kind)
    if fn is None:
        return []
    try:
        return fn([_obj(e) for e in _list(data)])
    except (_Shape, KeyError, TypeError, ValueError, AttributeError):
        return []


def clock(t):
    """08:05:00 as 08:05; GTFS's after-midnight 25:10:00 as 01:10."""
    parts = t.split(":")
    if len(parts) >= 2:
        try:
            return "%02d:%s" % (int(parts[0]) % 24, parts[1])
        except ValueError:
            pass
    return t


def _departures(r):
    """Realtime where the feed gave it, the timetable where it did not:
    paired by position, so one missing estimate does not shift the rest."""
    live = r.get("times_live")
    out = []
    for i, scheduled in enumerate(r["times"]):
        t = live[i] if live is not None and i < len(live) else None
        out.append(t if t is not None else scheduled)
    return out


def _gtfs(routes):
    for r in routes:
        _str(r["route"])
        _str(r["dest"])
        _str(r["dir"])
        _str(r["mode"])
        [_str(t) for t in _list(r["times"])]
        if r.get("times_live") is not None:
            [_opt_str(t) for t in _list(r["times_live"])]
        _opt_str(r.get("route_name"))
        _opt_str(r.get("color"))
    # Soonest first: the feed's order says nothing about which bus is next.
    # Sorted on the clock as sent, where 25:10 rightly follows 23:50.
    routes = sorted(routes, key=lambda r: (_departures(r) or ["99"])[0])
    points = []
    for r in routes:
        if not r["times"]:
            continue
        if len(points) == MAX_ROUTES:
            break
        times = [clock(t) for t in _departures(r)[:2]]
        name = r.get("route_name") or r["route"]
        points.append(Point("%s %s · %s" % (name, r["dest"], " ".join(times)), r.get("color")))
    return points


def _gbfs(entries):
    for e in entries:
        _str(e["name"])
        _str(e["id"])
        for k in ("avail", "avail_elec", "docks_avail"):
            _int(e.get(k, 0))
        _opt_str(e.get("kind"))
    loose = [e for e in entries if e.get("kind") == "free_bike"]
    docks = [e for e in entries if e.get("kind") != "free_bike"]
    points = []
    for d in docks:
        avail, elec = d.get("avail", 0), d.get("avail_elec", 0)
        bikes = "%d bikes (%d e)" % (avail, elec) if elec > 0 else "%d bikes" % avail
        points.append(Point("%s: %s · %d docks" % (d["name"], bikes, d.get("docks_avail", 0))))
    if loose:
        points.append(Point("%d free nearby" % len(loose)))
    return points


def _round(x):
    """Rust's f64::round: halves away from zero, not to even."""
    r = math.floor(abs(x) + 0.5)
    return int(r if x >= 0 else -r)


def _weather(entries):
    points = []
    for w in entries:
        for k in ("temp", "feel", "hum", "pressure"):
            _num(w[k])
        _num(_obj(w["wind"])["speed"])
        unit = {"metric": "°C", "imperial": "°F"}.get(_str(w["units"]), "°")
        points.append(Point("%s: %d%s %s" % (_str(w["name"]), _round(w["temp"]), unit, _str(w["weather"]))))
    return points


def _tidal(entries):
    points = []
    for t in entries:
        parts = []
        if _opt_str(t.get("first_h")) is not None:
            parts.append("High " + t["first_h"])
        if _opt_str(t.get("first_l")) is not None:
            parts.append("Low " + t["first_l"])
        if parts:
            points.append(Point(" · ".join(parts)))
    return points


_POLLUTANTS = {"pm25": "PM2.5", "pm10": "PM10", "ozone": "O₃", "no2": "NO₂", "so2": "SO₂", "co": "CO"}


def _aqi(entries):
    points = []
    for a in entries:
        name = _opt_str(a.get("name"))
        # Whatever the monitor measured; nothing is assumed present. Only
        # numbers: `combined` is the publisher's own rendering of these,
        # and a monitor with nothing to report sends nulls.
        readings = sorted(
            (_POLLUTANTS.get(k, k.upper()), str(v))
            for k, v in a.items()
            if k != "name" and isinstance(v, (int, float)) and not isinstance(v, bool)
        )
        if not readings:
            continue
        text = " · ".join("%s %s" % kv for kv in readings)
        points.append(Point("%s: %s" % (name, text) if name is not None else text))
    return points


def _ephem(entries):
    points = []
    for e in entries:
        name = _str(e["name"])
        periods = {k: _str(v) for k, v in e.items() if k != "name"}

        # Times in the order the day happens, then whatever is not a time --
        # the moon's phase -- said in words.
        def is_time(v):
            return len(v) >= 5 and v[2] == ":"

        times = sorted(((k, v) for k, v in periods.items() if is_time(v)), key=lambda kv: kv[1])
        others = sorted((k, v) for k, v in periods.items() if not is_time(v))
        text = ["%s %s" % (k, clock(v)) for k, v in times] + [v.replace("_", " ") for _, v in others]
        points.append(Point("%s: %s" % (name, " · ".join(text))))
    return points


def _calendar(events):
    for e in events:
        _str(e["date_start"])
        _str(e["description"])
    events = sorted(events, key=lambda e: e["date_start"])
    return [Point("%s · %s" % (e["description"], e["date_start"])) for e in events]


_SUMMARIES = {
    "gtfs": _gtfs,
    "gbfs": _gbfs,
    "weather": _weather,
    "tidal": _tidal,
    "aqi": _aqi,
    "ephem": _ephem,
    "calendar": _calendar,
}
