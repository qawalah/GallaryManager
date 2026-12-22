"""The audit's results as data: read out of the reports, and compared honestly."""

import json
import os
import sys
import unittest

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)

from tools import audit_results as A          # noqa: E402

RUNS = sorted(n[:-5] for n in os.listdir(A.RUNS) if n.endswith(".json") and n != "index.json")


class ReadingAReport(unittest.TestCase):
    def test_each_way_a_finding_was_written(self):
        got = A.findings_in(
            "## Bugs\n### OD1. critical. Sort: one\n**NP2 - high - Viewer - two.**\n"
            "**MD15. medium (rare) - three**\n### Medium\n| RM11 | Library | four | x |\n"
            "### Low\n- **RM34, Compare**: five\n## Leaner\n- LB9 fixes this\n")
        self.assertEqual([(f["id"], f["severity"]) for f in got],
                         [("OD1", "critical"), ("NP2", "high"), ("MD15", "medium"),
                          ("RM11", "medium"), ("RM34", "low")])
        self.assertEqual(got[3]["title"], "Library: four")

    def test_the_baseline_holds_every_finding_in_its_reports(self):
        told = A.extract(os.path.join(ROOT, "docs", "audit", "2026-12-22"))
        kept = A.load("2026-12-22-baseline")["findings"]
        self.assertEqual([(f["id"], f["severity"], f["title"]) for f in told],
                         [(f["id"], f["severity"], f["title"]) for f in kept])


class TheRunFiles(unittest.TestCase):
    def test_the_page_is_told_about_every_run(self):
        with open(os.path.join(A.RUNS, "index.json"), encoding="utf-8") as fh:
            self.assertEqual(sorted(json.load(fh)), RUNS)

    def test_they_can_all_be_compared(self):
        self.assertTrue(RUNS)
        keys = None
        for name in RUNS:
            with self.subTest(run=name):
                run = A.load(name)
                ids = [f["id"] for f in run["findings"]]
                self.assertEqual(len(ids), len(set(ids)))
                for f in run["findings"]:
                    self.assertIn(f["status"], ("open", "fixed", "unchecked"))
                    self.assertIn(f["severity"], A.SEVERITIES)
                    self.assertIn(f["area"], A.AREAS)
                    self.assertIn(f.get("same_as", f["id"]), ids)
                keys = keys or set(run["sizes"])
                self.assertEqual(set(run["sizes"]), keys)


class Comparing(unittest.TestCase):
    def run_of(self, **states):
        return {"sizes": {"tools": 1}, "findings": [
            {"id": i, "area": "RM", "severity": "low", "title": i, "status": s,
             **({"same_as": "RM1"} if i == "RM2" else {})} for i, s in states.items()]}

    def test_one_bug_two_audits_met_is_fixed_when_both_are(self):
        was = self.run_of(RM1="open", RM2="open")
        self.assertEqual(len(A.distinct(was)), 1)
        self.assertEqual(A.compare(was, self.run_of(RM1="fixed", RM2="open"))["fixed"], [])
        self.assertEqual(A.compare(was, self.run_of(RM1="fixed", RM2="fixed"))["fixed"],
                         ["RM1"])

    def test_unchecked_is_not_fixed_and_a_return_is_said(self):
        got = A.compare(self.run_of(RM1="open", RM3="fixed"),
                        self.run_of(RM1="unchecked", RM3="open", RM4="open"))
        self.assertEqual(got["fixed"], [])
        self.assertEqual((got["unchecked"], got["back"], got["new"]),
                         (["RM1"], ["RM3"], ["RM4"]))


if __name__ == "__main__":
    unittest.main()
