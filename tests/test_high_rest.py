"""The high bugs of the December 2026 audit in time, place, settings, login,
flows and search (MD3, MD4, MD11 to MD13, PL, RM7 to RM10, ND5)."""

import datetime as dt
import json
import os
import subprocess
import sys
import time
import unittest
import urllib.request
from unittest import mock

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)

import app.tasks                                    # noqa: E402,F401
from app import registry as R                       # noqa: E402
from app.tasks import history                       # noqa: E402
from core import (access, browse, catalogue, exifwrite as ew, find,  # noqa: E402
                  flows, geo, runlog, settings as S, survey, timeline)
from core.photo import read_capture                 # noqa: E402
from tests.test_high_files import Files             # noqa: E402

NOON = dt.datetime(2022, 7, 14, 12, 0)


class TheClock(Files):
    def shoot(self):
        return [self.put("S", f"{n}.jpg", when=NOON + dt.timedelta(minutes=n))
                for n in range(4)]

    def says(self, paths):
        return [read_capture(p).taken - NOON for p in paths]

    def test_stopped_then_run_again_moves_each_photo_once(self):    # MD3
        photos = self.shoot()
        opts = dict(folder=self.lib, mode="amount", hours=1, mirror=False)
        task, calls = R.get("retime"), []
        result = task.apply(task.make_plan(opts),
                            cancelled=lambda: calls.append(1) or len(calls) > 2)
        self.assertTrue(result.cancelled)
        plan, again = self.run_task("retime", **opts)
        self.assertEqual((len(plan.rows), again.done), (2, 2))
        self.assertEqual(self.says(photos),
                         [dt.timedelta(hours=1, minutes=n) for n in range(4)])
        # and finished is finished: the next correction is a new one
        self.assertEqual(len(R.get("retime").make_plan(opts).rows), 4)

    def test_the_kept_original_is_never_written_over(self):         # MD4
        photo = self.put("S", "a.jpg", when=NOON)
        for _ in range(2):
            plan, _r = self.run_task("retime", folder=self.lib, mode="amount", hours=1,
                                     keep_originals=True, mirror=False)
            self.assertEqual(len(plan.rows), 1)
        kept = os.path.join(self.lib, "S", "_BeforeRetime")
        self.assertEqual(read_capture(os.path.join(kept, "a.jpg")).taken, NOON)
        self.assertEqual(self.says([photo]), [dt.timedelta(hours=2)])
        plan = R.get("cleanup").make_plan({"folder": self.lib, "recycle": False,
                                           "beforeretime": True, "empty": False})
        self.assertEqual([r.data["path"] for r in plan.rows], [kept])


class ThePlace(Files):
    def fix(self, minute, lat, lon, **more):
        return timeline.Fix(NOON + dt.timedelta(minutes=minute), 0, lat, lon, **more)

    def test_across_the_180th_meridian(self):                       # MD11
        for one, two in ((179.8, -179.8), (-179.8, 179.8)):
            idx = geo.Index([self.fix(0, -17, one), self.fix(20, -17, two)])
            got = geo.place(idx, NOON + dt.timedelta(minutes=10))
            self.assertAlmostEqual(abs(got.lon), 180, places=3)
            got = geo.place(idx, NOON + dt.timedelta(minutes=5))
            self.assertAlmostEqual(got.lon, one * 179.9 / 179.8, places=3)

    def import_(self, doc):
        path = os.path.join(self.dir, "t.json")
        with open(path, "w", encoding="utf-8") as fh:
            json.dump(doc, fh)
        store = os.path.join(self.dir, "t.tsv")
        timeline.import_export(path, store)
        return store

    def test_the_middle_of_a_long_stay(self):                       # MD12
        store = self.import_({"semanticSegments": [
            {"startTime": f"2022-07-14T{a}:00:00.000+03:00",
             "endTime": f"2022-07-14T{b}:00:00.000+03:00",
             "visit": {"topCandidate": {"placeLocation": {"latLng": where}}}}
            for a, b, where in (("08", "17", "25.0\u00b0, 51.0\u00b0"),
                                ("21", "23", "26.0\u00b0, 52.0\u00b0"))]})
        noon = dt.datetime(2022, 7, 14, 12, 30)
        near = timeline.read_store(store, noon - dt.timedelta(hours=1),
                                   noon + dt.timedelta(hours=1))
        for fixes in (near, timeline.read_store(store)):
            got = geo.place(geo.Index(fixes), noon)
            self.assertTrue(got.ok, got.why)
            self.assertEqual((got.lat, got.lon), (25.0, 51.0))
        # between the two stays nobody knows
        self.assertFalse(geo.place(geo.Index(timeline.read_store(store)),
                                   dt.datetime(2022, 7, 14, 19, 0)).ok)

    def test_an_iphone_export(self):                                # MD13
        store = self.import_([
            {"startTime": "2022-07-14T08:00:00.000+03:00",
             "endTime": "2022-07-14T10:00:00.000+03:00",
             "visit": {"topCandidate": {"placeLocation": "geo:25.100000,51.200000"}}},
            {"startTime": "2022-07-14T10:00:00.000+03:00",
             "endTime": "2022-07-14T11:00:00.000+03:00",
             "timelinePath": [{"point": "geo:25.300000,51.400000",
                               "durationMinutesOffsetFromStartTime": "30"}]},
            {"startTime": "2022-07-14T11:00:00.000+03:00",
             "endTime": "2022-07-14T12:00:00.000+03:00",
             "activity": {"start": "geo:25.5,51.5", "end": "geo:25.6,51.6"}}])
        got = {(f.local.strftime("%H:%M"), f.lat, f.lon)
               for f in timeline.read_store(store)}
        self.assertEqual(got, {("08:00", 25.1, 51.2), ("10:00", 25.1, 51.2),
                               ("10:30", 25.3, 51.4), ("11:00", 25.5, 51.5),
                               ("12:00", 25.6, 51.6)})

    def test_an_old_takeout_is_called_by_its_name(self):
        for key, name in (("locations", "Records.json"),
                          ("timelineObjects", "Semantic Location History")):
            with self.assertRaisesRegex(ValueError, name):
                self.import_({key: [{}]})


class Settings(Files):
    def test_every_emptied_box_stays_empty(self):                   # PL6, PL7
        from app.registry import Option
        for name in ("setup", "app", "labels"):
            task = R.get(name)
            texts = [o for o in task.options
                     if o.setting and type(o).coerce is Option.coerce]
            self.assertTrue(texts)
            for o in texts:
                said = {"public_port": "8080"}.get(o.name, "word")
                for value in (said, ""):
                    self.run_task(name, **{o.name: value})
                    self.assertEqual(S.load()[o.setting], value, o.name)
                    self.assertEqual(o.saved_default(), value, o.name)

    def test_also_allowed_is_saved(self):                           # PL6
        self.run_task("setup", also_allowed=self.video)
        self.assertEqual(S.load()["also_allowed"], self.video)

    def test_a_blank_tag_writes_nothing(self):                      # RM8
        try:
            from PIL import Image
        except ImportError:
            self.skipTest("Pillow is not installed")
        Image.new("RGB", (64, 64), "white").save(os.path.join(self.lib, "w.jpg"))
        task = R.get("exposure")
        plan = task.make_plan({"folder": self.lib, "tag_over": "", "tag_under": ""})
        self.assertEqual([r.data["tag"] for r in plan.rows], [""])
        self.assertFalse(plan.writes)
        self.assertEqual(task.coerce({})["tag_over"], "overexposed")
        plan = R.get("blur").make_plan({"folder": self.lib, "word": "", "below": 5000})
        self.assertTrue(plan.rows)
        self.assertFalse(plan.writes)


class TheLock(Files):                                             # PL11
    def setUp(self):
        super().setUp()
        access.forget()
        self.addCleanup(access.forget)
        env = mock.patch.dict(os.environ)
        env.start()
        self.addCleanup(env.stop)
        os.environ.pop("PM_PASSWORD", None)

    def test_no_empty_key_when_nothing_can_be_saved(self):
        os.environ["PM_PASSWORD"] = "correct horse"
        with mock.patch.object(access, "_write", return_value=False):
            self.assertGreaterEqual(len(access._secret()), 32)
            self.assertTrue(access.ticket_ok(access.ticket()))
            import hashlib
            import hmac
            body = f"1.{int(time.time()) + 9999}"
            forged = hmac.new(b"", body.encode(), hashlib.sha256).hexdigest()
            self.assertFalse(access.ticket_ok(f"{body}.{forged}"))

    def test_a_damaged_file_is_locked_and_not_written_over(self):
        self.assertTrue(access.set_password("correct horse"))
        where = access._path()
        with open(where, "w", encoding="utf-8") as fh:
            fh.write('{"hash": "abc')
        access.forget()
        self.assertTrue(access.is_on())
        self.assertTrue(access.damaged())
        self.assertFalse(access.correct("correct horse"))
        self.assertFalse(access.ticket_ok("1.99999999999.x"))
        with open(where, encoding="utf-8") as fh:
            self.assertEqual(fh.read(), '{"hash": "abc')
        os.remove(where)
        self.assertFalse(access.is_on())


class Flows(Files):                                               # PL8, PL4
    def flow(self, id, do="report", task="cull"):
        return {"id": id, "name": id, "on": False,
                "steps": [{"id": "s", "task": task, "on": True, "do": do, "opts": {
                    "jpeg_at_or_below": 5, "raw_at_or_below": -1}}]}

    def save(self, *made):
        self.assertTrue(flows.write([flows._as_flow(f) for f in made]))

    def test_only_the_flow_that_was_shown_is_run(self):
        photo = self.put("S", "a.jpg")
        ew.set_rating(photo, 1)
        task = R.get("automation")
        self.save(self.flow("first", "run"), self.flow("second"))
        self.assertEqual([f.id for f in flows.read()], ["first", "second"])
        for after in ([self.flow("first", "run")],
                      [self.flow("first", "run"), self.flow("second", "run")]):
            self.save(self.flow("first", "run"), self.flow("second"))
            plan = task.make_plan({"which": "second"})
            self.save(*after)
            result = task.apply(plan)
            self.assertEqual((result.done, result.failed), (0, 1))
            self.there(photo)

    def test_a_background_run_is_in_the_list_of_runs(self):
        for n in range(3):
            self.put("S", f"{n}.jpg")
        import socket
        with socket.socket() as s:
            s.bind(("127.0.0.1", 0))
            port = s.getsockname()[1]
        env = dict(os.environ, PORT=str(port), PYTHONPATH=ROOT)
        env.pop("PM_PASSWORD", None)
        code = ("import sys, runpy, threading, time\n"
                "from http.server import ThreadingHTTPServer as T\n"
                "real = T.serve_forever\n"
                "def serve(self, *a, **k):\n"
                "    import app.server as s, app.tasks.automation\n"
                "    same = self.RequestHandlerClass is s.Handler\n"
                "    print('SAME' if same else 'TWO COPIES', flush=True)\n"
                "T.serve_forever = serve\n"
                "sys.argv = ['x']\n"
                "runpy.run_module('app.server', run_name='__main__')\n")
        for args in (["-c", code],):
            out = subprocess.run([sys.executable, *args], cwd=ROOT, env=env, timeout=60,
                                 capture_output=True, text=True)
            self.assertIn("SAME", out.stdout, out.stdout + out.stderr)


class WhatIsShown(Files):
    def test_the_library_sees_what_another_tool_made(self):         # RM7
        self.put("S", "a.jpg")
        cache = survey.Cache(os.path.join(self.dir, "c.json"))
        here = os.path.join(self.lib, "S")

        def look(raw=self.raw, prev=self.prev):
            return survey.survey(self.lib, raw, prev, cache=cache).folders[here]
        self.assertEqual(look().previews, 0)
        self.put("S", "a.jpg", root=self.prev)
        self.put("S", "a.RW2", root=self.raw)
        self.assertEqual((look().previews, look().raws_apart), (1, 1))
        self.assertEqual(look(raw="").raws_apart, 0)
        self.assertEqual(look().raws_apart, 1)

    def test_up_to_a_year_or_a_month_is_all_of_it(self):            # RM9
        for said, day in (("2022", "2022-12-31"), ("2024-02", "2024-02-29"),
                          ("2022-07-14", "2022-07-14")):
            self.assertEqual(find.from_dict({"until": said}).until, day)
        self.assertEqual(find.from_dict({"since": "2022"}).since, "2022-01-01")

    def test_history_says_where_a_pile_went(self):                  # RM10
        for recycle, said in ((False, "for good"), (True, "into the recycle folder")):
            self.put("_Culled", "a.jpg")
            if recycle:
                os.makedirs(os.path.join(self.dir, "#recycle"))
            opts = {"folder": self.lib, "recycle": recycle, "confirm": True}
            _p, result = self.run_task("cleanup", **opts)
            self.assertEqual(result.done, 1)
            line = history.said_plainly(runlog.record("cleanup", opts, result))
            self.assertTrue(line.endswith(said), line)


class TheSearchBox(Files):                                        # ND5
    def test_every_word_anywhere(self):
        a = self.put("Cape Town", "one.jpg")
        b = self.put("Oslo", "two.jpg", fixture="phone_doha.jpg")
        catalogue.shared().refresh([self.lib])

        def both(text):
            ask = find.from_dict({"text": text})
            got = {p for _k, p in browse.matching(catalogue.shared(), ask)}
            self.assertEqual(got, {h.path for h in find.search([self.lib], ask).hits},
                             text)
            return got
        self.assertEqual(both("gh4"), {a})
        self.assertEqual(both("cape TOWN"), {a})
        self.assertEqual(both("town gh4 one"), {a})
        self.assertEqual(both("oslo sm-g991b"), {b})
        self.assertEqual(both("town oslo"), set())
        # the library's own folder is not something a photo is told apart by
        self.assertEqual(both("photos"), set())
        self.assertEqual(find._clean(find.from_dict({"text": "oslo"})), {"text": "oslo"})

    def test_a_place_counts_too(self):
        self.put("x", "two.jpg", fixture="phone_doha.jpg")
        self.put("x", "one.jpg")
        catalogue.shared().refresh([self.lib])
        with mock.patch.object(browse, "place_namer",
                               return_value=lambda lat, lon: "Doha, Qatar"):
            got = browse.matching(catalogue.shared(), find.from_dict({"text": "qatar x"}))
        self.assertEqual([os.path.basename(p) for _k, p in got], ["two.jpg"])


if __name__ == "__main__":
    unittest.main()
