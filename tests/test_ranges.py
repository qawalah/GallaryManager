"""The two ends of a range: declared once, drawn together, forgiving to type."""

import os
import re
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import app.tasks                               # noqa: E402,F401
from app.registry import Number, all_tasks, get     # noqa: E402
from core import find                          # noqa: E402

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
KOTLIN = os.path.join(HERE, "android", "app", "src", "main", "java", "com",
                      "photomanager", "client")


def read(*parts):
    with open(os.path.join(*parts), encoding="utf-8") as f:
        return f.read()


class Declared(unittest.TestCase):
    def test_both_ends_are_boxes_of_one_group_with_a_name_between_them(self):
        """An end in another group, or folded away while the other is not, would
        be drawn alone under a name that promises two."""
        seen = 0
        for task in all_tasks():
            by = {o.name: o for o in task.options}
            for o in task.options:
                if not o.to:
                    continue
                seen += 1
                end = by[o.to]
                self.assertTrue(o.pair, o.name)
                self.assertEqual((o.group, o.advanced, o.kind, o.only_when),
                                 (end.group, end.advanced, end.kind, end.only_when), o.name)
        self.assertGreaterEqual(seen, 7)

    def test_every_from_and_to_is_a_pair(self):
        """A new range that forgets to say so goes back to two loose boxes."""
        for task in all_tasks():
            ends = {o.to for o in task.options}
            for o in task.options:
                if o.name.endswith("_from") and o.name[:-5] + "_to" in \
                        {x.name for x in task.options}:
                    self.assertIn(o.name[:-5] + "_to", ends, f"{task.name}.{o.name}")

    def test_every_value_offered_is_one_a_search_takes(self):
        for o in get("search").options:
            for value, _label in o.common:
                find.from_dict({o.name: value})

    def test_the_phone_offers_the_same_values(self):
        said = read(KOTLIN, "data", "Ranges.kt")
        for name, rows in find.COMMON.items():
            line = said[said.index(f"val {name} ="):]
            line = line[:line.index(".map")]
            values = re.findall(r'"([^"]+)"', line) or re.findall(r"\d+", line)
            if name == "stars":
                values = [str(n) for n in range(6)]
            self.assertEqual(values, [v for v, _l in rows], name)

    def test_the_phones_map_has_the_servers_squares(self):
        """A press on a pin asks for the square it stands for."""
        from core import browse
        said = read(KOTLIN, "data", "Pins.kt")
        line = said[said.index("val GRIDS = listOf("):].split(")")[0]
        self.assertEqual([float(n) for n in re.findall(r"\d+\.\d+", line)],
                         [browse.GRIDS[z] for z in sorted(browse.GRIDS)])
        self.assertIn(f"{browse.NEAR_KM:.1f} else", said)


class Forgiving(unittest.TestCase):
    def test_the_wrong_way_round_is_still_the_range(self):
        for low, high in find.RANGES:
            ask = find.from_dict({low: "4", high: "2"})
            self.assertEqual((getattr(ask, low), getattr(ask, high)), (2, 4), low)
        ask = find.from_dict({"slower_than": "1/60", "faster_than": "1/1000"})
        self.assertEqual((ask.slower_than, ask.faster_than), (1 / 1000, 1 / 60))

    def test_two_dates_the_wrong_way_round_keep_their_whole_years(self):
        ask = find.from_dict({"since": "2023", "until": "2022"})
        self.assertEqual((ask.since, ask.until), ("2022-01-01", "2023-12-31"))

    def test_one_end_is_left_alone(self):
        ask = find.from_dict({"iso_from": "800"})
        self.assertEqual((ask.iso_from, ask.iso_to), (800, None))

    def test_a_decimal_comma_is_a_decimal_point(self):
        box = Number("f", "Aperture", default="")
        self.assertEqual(box.coerce("2,8"), 2.8)
        self.assertEqual(box.coerce("1,600"), "", "that could be either number")


class InsideTheApp(unittest.TestCase):
    def test_the_app_and_the_page_agree_on_the_name(self):
        name = re.search(r'IN_APP = "(\w+)"', read(KOTLIN, "ui", "PageScreen.kt")).group(1)
        self.assertIn(f"/{name}/.test(navigator.userAgent)",
                      read(HERE, "app", "web", "page", "index.html"))


if __name__ == "__main__":
    unittest.main()
