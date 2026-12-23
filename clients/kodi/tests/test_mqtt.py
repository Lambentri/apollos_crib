# The client against a real broker. Skipped unless MQTT_HOST is set:
#   MQTT_HOST=localhost MQTT_PORT=1883 MQTT_USER=u MQTT_PASS=p python3 -m unittest tests/test_mqtt.py
import os
import sys
import threading
import time
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "service.apollos.crib", "resources", "lib"))

from apollos.mqtt import Client, MqttError, matches  # noqa: E402


class Filters(unittest.TestCase):
    def test_wildcards_and_either_separator(self):
        self.assertTrue(matches("crib/boards/+", "crib/boards/den"))
        self.assertTrue(matches("crib/#", "crib/boards/den"))
        self.assertTrue(matches("Chocolate-Purple-Healer", "Chocolate-Purple-Healer"))
        self.assertTrue(matches("a.b", "a/b"))
        self.assertFalse(matches("crib/boards/+", "crib/boards/den/x"))
        self.assertFalse(matches("crib/boards", "crib/boards/den"))

HOST = os.environ.get("MQTT_HOST")
PORT = int(os.environ.get("MQTT_PORT", "1883"))
USER = os.environ.get("MQTT_USER", "")
PASS = os.environ.get("MQTT_PASS", "")


@unittest.skipUnless(HOST, "MQTT_HOST not set")
class Broker(unittest.TestCase):
    def client(self, name, keepalive=60):
        c = Client(name + "-%d" % os.getpid(), keepalive=keepalive)
        c.connect(HOST, PORT, USER, PASS)
        self.addCleanup(c.close)
        return c

    def test_a_board_and_a_request(self):
        follower, pythiae = self.client("follower"), self.client("pythiae")
        follower.subscribe("Test-Topic")
        pythiae.subscribe("Test-Topic.publish.board")
        follower.loop(lambda *a: None, 0.3)  # the SUBACK
        pythiae.loop(lambda *a: None, 0.3)

        follower.publish("Test-Topic.publish.board", "{}")
        asked = []
        pythiae.loop(lambda t, p: asked.append((t, p)), 1.0)
        self.assertEqual(asked, [("Test-Topic.publish.board", b"{}")])

        # Large enough for a four-byte remaining length's worth of framing.
        big = b'{"const-1": "' + b"x" * 300000 + b'"}'
        pythiae.publish("Test-Topic", big)
        got = []
        deadline = time.time() + 5
        while not got and time.time() < deadline:
            follower.loop(lambda t, p: got.append((t, p)), 0.5)
        self.assertEqual(got, [("Test-Topic", big)])

    def test_it_keeps_the_connection_alive(self):
        c = self.client("idle", keepalive=2)
        c.loop(lambda *a: None, 5.0)  # two pings, both answered
        self.assertIsNone(c._pinged)

    def test_a_wrong_password_is_said_as_such(self):
        if not USER:
            self.skipTest("an anonymous broker takes any password")
        c = Client("wrong-%d" % os.getpid())
        with self.assertRaisesRegex(MqttError, "username or password|not authorised"):
            c.connect(HOST, PORT, USER, PASS + "nope")


if __name__ == "__main__":
    unittest.main()
