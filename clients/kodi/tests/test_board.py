import json
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "service.apollos.crib", "resources", "lib"))

from apollos.board import Board, parse_board, parse_link, split_key  # noqa: E402

WEATHER = [{"name": "Home", "weather": "clear", "temp": 2.4, "feel": 0.0, "hum": 60.0, "pressure": 1020.0,
            "wind": {"speed": 1.0, "deg": 0.0}, "units": "metric"}]


class Wire(unittest.TestCase):
    def test_a_key_splits_on_its_first_dash(self):
        self.assertEqual(split_key("gtfs-12"), ("gtfs", "12"))
        self.assertEqual(split_key("gtfs-4:place-sstat"), ("gtfs", "4:place-sstat"))
        self.assertIsNone(split_key("nodash"))
        self.assertIsNone(split_key("-1"))

    def test_a_board_wrapped_and_bare(self):
        payload = json.dumps({
            "weather-3": {"data": WEATHER, "query": {"name": "Outside", "meta": {}}},
            "tidal-5": [{"first_h": "04:00"}],
            "junk": 1,
        }).encode()
        got = sorted(parse_board(payload))
        self.assertEqual(got, [("tidal-5", "tidal", None, [{"first_h": "04:00"}]),
                               ("weather-3", "weather", "Outside", WEATHER)])

    def test_not_json_raises(self):
        with self.assertRaises(ValueError):
            parse_board(b"{nope")

    def test_the_pairing_link(self):
        link = "apolloscrib://ankyra?host=mq.example&port=8883&user=u&pass=p&topic=Chocolate-Purple-Healer&tls=1"
        self.assertEqual(parse_link(link), {"host": "mq.example", "port": 8883, "user": "u", "pass": "p",
                                            "topic": "Chocolate-Purple-Healer", "tls": True})
        with self.assertRaises(ValueError):
            parse_link("https://ankyra?host=x")


class Keeping(unittest.TestCase):
    def test_points_carry_the_name_and_go_stale(self):
        b = Board(stale_after=60)
        b.apply([("weather-3", "weather", "Outside", WEATHER), ("tidal-5", "tidal", None, [{"first_h": "04:00"}])], 1000)
        self.assertEqual(b.points(1030), [
            {"key": "tidal-5", "name": "tidal-5", "type": "tidal", "text": "High 04:00", "stale": False},
            {"key": "weather-3", "name": "Outside", "type": "weather", "text": "Home: 2°C clear", "stale": False},
        ])
        self.assertTrue(all(p["stale"] for p in b.points(1061)))

    def test_a_board_is_the_whole_vision(self):
        b = Board()
        b.apply([("weather-3", "weather", None, WEATHER), ("tidal-5", "tidal", None, [])], 1)
        b.apply([("weather-3", "weather", None, WEATHER)], 2)
        self.assertEqual(list(b.entries), ["weather-3"])

    def test_two_topics_keep_their_own(self):
        b = Board()
        b.apply([("weather-3", "weather", None, WEATHER)], 1, "home")
        b.apply([("tidal-5", "tidal", None, [])], 1, "harbour")
        b.apply([], 2, "home")
        self.assertEqual(list(b.entries), ["tidal-5"])

    def test_it_survives_a_restart(self):
        b = Board()
        b.apply([("weather-3", "weather", "Outside", WEATHER)], 5)
        c = Board()
        c.load(b.dump())
        self.assertEqual(c.points(6), b.points(6))
        c.load("not json")
        self.assertEqual(len(c.entries), 1)


if __name__ == "__main__":
    unittest.main()
