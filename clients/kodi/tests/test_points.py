# The cases of apollos-dbus's src/points.rs, verbatim: the two must agree.
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "service.apollos.crib", "resources", "lib"))

from apollos.points import clock, summarise  # noqa: E402


def texts(kind, data):
    return [p.text for p in summarise(kind, data)]


class Points(unittest.TestCase):
    def test_transit_is_soonest_first_and_prefers_the_live_time(self):
        data = [
            {"route": "87", "dest": "Arlington", "dir": "In", "mode": "Bus", "times": ["08:30:00"]},
            {"route": "14", "route_name": "14", "dest": "Heath St", "dir": "In", "mode": "Bus",
             "times": ["08:00:00", "08:20:00"], "times_live": ["08:03:00", None], "color": "#FFC72C"},
        ]
        p = summarise("gtfs", data)
        self.assertEqual(p[0].text, "14 Heath St · 08:03 08:20")
        self.assertEqual(p[0].color, "#FFC72C")
        self.assertEqual(p[1].text, "87 Arlington · 08:30")

    def test_after_midnight_reads_as_a_clock(self):
        self.assertEqual(clock("25:10:00"), "01:10")

    def test_a_dock_and_the_loose_bikes_around_it(self):
        data = [
            {"name": "Union Sq", "id": "1", "avail": 5, "avail_elec": 2, "docks_avail": 7, "ebikes_info": []},
            {"name": "bike", "id": "b1", "kind": "free_bike", "ebikes_info": []},
            {"name": "bike", "id": "b2", "kind": "free_bike", "ebikes_info": []},
        ]
        self.assertEqual(texts("gbfs", data), ["Union Sq: 5 bikes (2 e) · 7 docks", "2 free nearby"])

    def test_weather_carries_its_units(self):
        data = [{"name": "Home", "weather": "light rain", "temp": 11.6, "feel": 10.0, "hum": 80.0,
                 "pressure": 1012.0, "wind": {"speed": 3.0, "deg": 90.0}, "units": "metric"}]
        self.assertEqual(texts("weather", data), ["Home: 12°C light rain"])

    def test_air_quality_is_its_numbers_not_the_publishers_string(self):
        data = [
            {"combined": "O2: 27, PM2.5: 12, NO2: 3, ", "name": "Boston Metro", "no2": 3, "ozone": 27, "pm25": 12},
            {"combined": "PM2.5: , ", "name": None, "pm25": None},
        ]
        self.assertEqual(texts("aqi", data), ["Boston Metro: NO₂ 3 · O₃ 27 · PM2.5 12"])

    def test_the_sky_in_the_order_it_happens(self):
        data = [{"name": "Here", "sunrise": "06:46:09.140", "moonset": "15:50:42", "sunset": "18:19:09.288",
                 "moonrise": "01:14:35", "phase": "waning_crescent"}]
        self.assertEqual(texts("ephem", data),
                         ["Here: moonrise 01:14 · sunrise 06:46 · moonset 15:50 · sunset 18:19 · waning crescent"])

    def test_what_does_not_parse_says_nothing(self):
        self.assertEqual(summarise("gtfs", {"not": "a list"}), [])
        self.assertEqual(summarise("bourse", [1, 2]), [])

    # Beyond the Rust cases: what serde would refuse, this refuses too.
    def test_a_reading_missing_a_field_says_nothing(self):
        self.assertEqual(texts("weather", [{"name": "Home", "temp": 3.0}]), [])
        self.assertEqual(texts("gtfs", [{"route": "1", "times": ["08:00:00"]}]), [])

    def test_tides_and_the_calendar(self):
        self.assertEqual(texts("tidal", [{"first_h": "04:12", "first_l": "10:30"}, {}]), ["High 04:12 · Low 10:30"])
        self.assertEqual(texts("calendar", [{"date_start": "2026-12-24", "description": "Eve"},
                                            {"date_start": "2026-12-23", "description": "Shop"}]),
                         ["Shop · 2026-12-23", "Eve · 2026-12-24"])


if __name__ == "__main__":
    unittest.main()
