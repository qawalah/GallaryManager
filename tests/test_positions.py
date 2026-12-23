"""Where a phone was, handed over with the photos it sent."""

import json
import os
import tempfile
import unittest
import urllib.request
from unittest import mock

from core import timeline
from core.store import store_path
from tests.test_server import Served

NOON = "2026-12-20T12:00:00\t180\t24.4670000\t39.6110000\t8.0"
LATER = "2026-12-20T12:01:00\t180\t24.4680000\t39.6120000\t8.0"


class Joining(unittest.TestCase):
    def setUp(self):
        d = tempfile.TemporaryDirectory()
        self.addCleanup(d.cleanup)
        self.dir = d.name
        self.store = os.path.join(d.name, "timeline.tsv")

    def held(self):
        return timeline.read_store(self.store)

    def test_positions_are_kept_in_order_and_once(self):
        self.assertEqual(2, timeline.add_positions(self.store, [LATER, NOON]))
        self.assertEqual(1, timeline.add_positions(self.store, [NOON]))
        self.assertEqual([0, 1], [f.local.minute for f in self.held()])
        self.assertEqual(180, self.held()[0].offset_minutes)

    def test_what_cannot_be_read_is_left_out(self):
        self.assertEqual(1, timeline.add_positions(
            self.store, ["", "2026-12-20T12:0", NOON[:30], None, 7, NOON]))
        self.assertEqual(1, len(self.held()))

    def test_nothing_to_add_writes_nothing(self):
        self.assertEqual(0, timeline.add_positions(self.store, ["x"]))
        self.assertFalse(os.path.exists(self.store))

    def test_a_new_export_keeps_what_the_phone_wrote(self):
        timeline.add_positions(self.store, [NOON])
        export = os.path.join(self.dir, "Timeline.json")
        with open(export, "w", encoding="utf-8") as fh:
            json.dump({"semanticSegments": [{
                "startTime": "2025-01-01T10:00:00.000+03:00",
                "endTime": "2025-01-01T11:00:00.000+03:00",
                "timelinePath": [{"point": "21.4°, 39.8°",
                                  "time": "2025-01-01T10:30:00.000+03:00"}]}]}, fh)
        for _twice in range(2):
            info = timeline.import_export(export, self.store)
            self.assertEqual(2, info.count)
        self.assertEqual([2025, 2026], [f.local.year for f in self.held()])
        self.assertEqual(export, info.source)


class OverTheWire(Served):
    def test_a_phone_hands_them_over(self):
        with tempfile.TemporaryDirectory() as d, \
                mock.patch.dict(os.environ, {"PM_DATA": d}):
            r = urllib.request.Request(
                self.base + "api/positions", data=json.dumps({"lines": [NOON]}).encode(),
                headers={"Content-Type": "application/json"})
            with urllib.request.urlopen(r, timeout=20) as f:
                self.assertEqual({"positions": 1}, json.load(f))
            self.assertEqual(1, timeline.store_info(store_path("timeline.tsv")).count)
