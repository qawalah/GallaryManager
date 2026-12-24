"""A round of the flows: which are due, what a phone may ask of it, and Stop."""

import os
import tempfile
import time
import unittest
from unittest import mock

from app import server
from core import flows as F


class ARound(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)
        for p in (mock.patch.dict(os.environ, {"PM_DATA": self.dir.name}),
                  mock.patch.dict(server._FLOWS_SEEN, clear=True),
                  mock.patch.object(server, "LAST_PASS", [0.0])):
            p.start()
            self.addCleanup(p.stop)
        self.ran = []
        self.stop = False

        def one_pass(flow, cancelled=None):
            self.ran.append(flow.id)
            self.stop = flow.id == "slow"
            return []
        p = mock.patch("app.tasks.automation.one_pass", one_pass)
        p.start()
        self.addCleanup(p.stop)

    def flows(self, *ids, **more):
        F.write([F._as_flow({"id": i, "name": i, "on": True, "every": 60,
                             "steps": [], **more}) for i in ids])

    def test_each_runs_once_until_its_time_comes_round(self):
        self.flows("a", "b")
        server.run_due_flows()
        server.run_due_flows()
        self.assertEqual(["a", "b"], self.ran)

    def test_a_minute_too_soon_does_not_cost_a_phone_its_turn(self):
        self.flows("a")
        F.note_fired({"a": time.time() - 59 * 60})
        server.run_due_flows()
        self.assertEqual([], self.ran)
        server.run_due_flows(early=90)
        self.assertEqual(["a"], self.ran)

    def test_stop_leaves_the_next_flow_due(self):
        self.flows("slow", "b")
        server.run_due_flows(cancelled=lambda: self.stop)
        self.assertEqual(["slow"], self.ran)
        self.stop = False
        server.run_due_flows()
        self.assertEqual(["slow", "b"], self.ran)

    def test_one_cut_short_goes_on_before_its_time_unless_switched_off(self):
        self.flows("a")
        server.run_due_flows()
        server.run_due_flows(also=["a"])
        self.assertEqual(["a", "a"], self.ran)
        self.flows("a", on=False)
        server.run_due_flows(also=["a"])
        self.assertEqual(["a", "a"], self.ran)

    def test_a_note_that_cannot_be_written_does_not_run_it_over_and_over(self):
        self.flows("a")
        with mock.patch.object(F, "note_fired"):
            server.run_due_flows()
            server.run_due_flows()
        self.assertEqual(["a"], self.ran)


if __name__ == "__main__":
    unittest.main()
