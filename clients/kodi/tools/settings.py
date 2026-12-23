#!/usr/bin/env python3
"""Writes the add-on's settings.xml and its en_GB strings from one table.

    python3 clients/kodi/tools/settings.py
"""
from pathlib import Path
from xml.sax.saxutils import escape

ADDON = Path(__file__).resolve().parent.parent / "service.apollos.crib"

# (id, type, default, label, help, options)
CATEGORIES = [
    ("Connection", [
        ("link", "string", "", "Pairing link",
         "The apolloscrib://ankyra link from the Ankyra's page in Apollo's Crib (cfg/ankyra/<id>, under Pair a "
         "Client). Optional: the fields below do the same, and take precedence over it.", None),
        ("host", "string", "", "Broker host", "The MQTT broker: RabbitMQ for an Ankyra, or any broker carrying "
         "boards. Empty: the link's.", None),
        ("port", "integer", 0, "Broker port", "0: the link's, or 1883.", None),
        ("tls", "spinner", "link", "TLS", "Whether to connect over TLS.",
         [("link", "As the link says (off without one)"), ("on", "On"), ("off", "Off")]),
        ("user", "string", "", "Username", "Optional: with none, this connects without logging in, to a "
         "broker that lets anyone in. Empty: the link's, if any.", None),
        ("pass", "password", "", "Password", "Optional. Empty: the link's, if any.", None),
        ("topic", "string", "", "Topic", "Where the boards are: an Ankyra's topic (the rabbit user's), or any "
         "topic on your broker carrying them. MQTT wildcards (+, #) are allowed. Empty: the link's.", None),
        ("request", "boolean", True, "Ask for a fresh board on connect",
         "Publishes to <topic>.publish.board, which an Ankyra answers with the board at once. Off for a broker "
         "with nothing to answer it (a retained board arrives on its own).", None),
        ("client_id", "string", "", "Client id", "What the broker knows this client as. An Ankyra with "
         "auto-registration off needs it added to its client ids. Empty: apollos-kodi-<hostname>.", None),
    ]),
    ("Display", [
        ("stale_after", "integer", 15, "Stale after (minutes)",
         "How long a query may go unheard before it is marked stale and the screensaver passes it over.", None),
        ("dwell", "integer", 8, "Seconds per point", "How long ApollosCrib.Current shows each point.", None),
    ]),
]
LIMITS = {"port": (0, 65535), "stale_after": (1, 1440), "dwell": (2, 120)}


def main():
    strings = {}

    def s(text):
        for k, v in strings.items():
            if v == text:
                return k
        k = 30000 + len(strings)
        strings[k] = text
        return k

    out = ['<?xml version="1.0" encoding="utf-8" standalone="yes"?>',
           "<!-- Written by tools/settings.py; edit that instead. -->",
           '<settings version="1">', '  <section id="service.apollos.crib">']
    for cat, items in CATEGORIES:
        out += ['    <category id="%s" label="%d">' % (cat.lower(), s(cat)), '      <group id="1">']
        for sid, typ, default, label, help_, options in items:
            kodi_type = {"password": "string", "spinner": "string"}.get(typ, typ)
            out.append('        <setting id="%s" type="%s" label="%d" help="%d">' % (sid, kodi_type, s(label), s(help_)))
            out.append("          <level>0</level>")
            value = str(default).lower() if typ == "boolean" else str(default)
            out.append("          <default>%s</default>" % escape(value))
            if typ == "integer":
                lo, hi = LIMITS[sid]
                out.append("          <constraints><minimum>%d</minimum><maximum>%d</maximum></constraints>" % (lo, hi))
                out.append('          <control type="edit" format="integer"><heading>%d</heading></control>' % s(label))
            elif typ == "spinner":
                out.append("          <constraints><options>")
                out += ['            <option label="%d">%s</option>' % (s(l), v) for v, l in options]
                out.append("          </options></constraints>")
                out.append('          <control type="spinner" format="string"/>')
            elif typ == "boolean":
                out.append('          <control type="toggle"/>')
            else:
                hidden = " <hidden>true</hidden>" if typ == "password" else ""
                out.append("          <constraints><allowempty>true</allowempty></constraints>")
                out.append('          <control type="edit" format="string"><heading>%d</heading>%s</control>'
                           % (s(label), hidden))
            out.append("        </setting>")
        out += ["      </group>", "    </category>"]
    out += ["  </section>", "</settings>", ""]
    (ADDON / "resources/settings.xml").write_text("\n".join(out))

    po = ["# Apollo's Crib for Kodi. Written by tools/settings.py.", 'msgid ""', 'msgstr ""',
          '"Content-Type: text/plain; charset=UTF-8\\n"', '"Language: en_GB\\n"', ""]
    for k, v in strings.items():
        po += ['msgctxt "#%d"' % k, 'msgid "%s"' % v.replace("\\", "\\\\").replace('"', '\\"'), 'msgstr ""', ""]
    (ADDON / "resources/language/resource.language.en_gb/strings.po").write_text("\n".join(po))


if __name__ == "__main__":
    main()
