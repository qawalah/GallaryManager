"""Organize, Develop, flows and Setup, each seen from the one after it: the
second audit's O2D, L2T and L2B findings (2026-12-22)."""

import datetime as dt
import os
import shutil
import tempfile
import unittest
from unittest import mock

import app.tasks                                        # noqa: F401
from app import registry as R
from app import start
from app.tasks import automation as Auto
from app.tasks import demo as Demo
from core import automation as A
from core import exifwrite, filesops, flows, paths, renames, runlog, sent, settings

FIX = os.path.join(os.path.dirname(__file__), "fixtures")


class _Trees(unittest.TestCase):
    def setUp(self):
        self.dir = os.path.realpath(tempfile.mkdtemp(prefix="toollinks-"))
        self.addCleanup(shutil.rmtree, self.dir, True)
        env = mock.patch.dict(os.environ, {"PM_DATA": os.path.join(self.dir, "data")})
        env.start()
        self.addCleanup(env.stop)
        os.makedirs(os.environ["PM_DATA"])
        self.lib = self.folder("lib")

    def folder(self, name):
        path = os.path.join(self.dir, name)
        os.makedirs(path, exist_ok=True)
        return path

    def put(self, name, src="phone_doha.jpg", stars=None, extra=b"", taken=None):
        path = os.path.join(self.dir, name)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        shutil.copy(os.path.join(FIX, src), path)
        if taken:
            exifwrite.write_datetime(path, dt.datetime.fromisoformat(taken))
        if stars:
            exifwrite.set_rating(path, stars)
        if extra:
            with open(path, "ab") as fh:
                fh.write(extra)
        return path

    def go(self, name, **opts):
        task = R.get(name)
        plan = task.make_plan(opts)
        self.assertFalse(plan.blocked, plan.blocked)
        return plan, task.apply(plan)

    def inside(self, name):
        top = os.path.join(self.dir, name)
        return sorted(os.path.relpath(os.path.join(t, n), top)
                      for t, _d, names in os.walk(top) for n in names)


class SendToDevelop(_Trees):
    def setUp(self):
        super().setUp()
        self.out = self.folder("out")
        settings.save({"library": self.lib, "develop": self.out})
        self.one = self.put("lib/A/x.jpg", stars=5)

    def send(self):
        return self.go("develop", folder=self.lib, develop=self.out)

    def test_a_folder_renamed_is_not_sent_again(self):
        self.send()
        os.rename(os.path.dirname(self.one), os.path.join(self.lib, "B"))
        plan, got = self.send()
        self.assertEqual(["move"], [r.data["action"] for r in plan.rows])
        self.assertEqual(0, got.failed, got.details)
        self.assertEqual(["B/x.jpg"], self.inside("out"))
        self.assertEqual([], self.send()[0].rows)

    def test_a_copy_worked_on_follows_and_is_still_known_to_be(self):
        self.send()
        copy = os.path.join(self.out, "A", "x.jpg")
        with open(copy, "ab") as fh:
            fh.write(b"worked on")
        os.rename(os.path.dirname(self.one), os.path.join(self.lib, "B"))
        self.send()
        self.assertEqual(["B/x.jpg"], self.inside("out"))
        self.assertIn("changed after", sent.why_not(
            os.path.join(self.out, "B", "x.jpg"), sent.read(),
            sent.Originals(self.lib)))

    def test_from_nought_stars_sends_the_unrated(self):
        self.put("lib/A/y.jpg")
        plan, _got = self.go("develop", folder=self.lib, develop=self.out,
                             jpeg_at_or_above=0)
        self.assertEqual(["x.jpg", "y.jpg"], sorted(r.name for r in plan.rows))


class FiledAndSorted(_Trees):
    def setUp(self):
        super().setUp()
        self.inbox = self.folder("inbox")
        settings.save({"library": self.lib, "inbox": self.inbox,
                       "develop": self.folder("out")})

    def test_sort_leaves_an_export_for_file_developed(self):
        self.put("lib/A/x.jpg")
        self.put("inbox/x.jpg", extra=b"edited")
        self.put("inbox/new.jpg")
        plan = R.get("bydate").make_plan({"folder": self.inbox, "into": self.lib})
        self.assertEqual(["new.jpg"], [r.name for r in plan.rows])
        self.assertIn("finished edit", " ".join(w for _p, w in plan.skipped))
        self.go("filed", inbox=self.inbox, folder=self.lib)
        self.assertIn("A/Developed/x.jpg", self.inside("lib"))

    def test_without_a_develop_tree_everything_is_sorted(self):
        settings.save({"develop": ""})
        self.put("lib/A/x.jpg")
        self.put("inbox/x.jpg", extra=b"edited")
        plan = R.get("bydate").make_plan({"folder": self.inbox, "into": self.lib})
        self.assertEqual(1, len(plan.rows))

    def test_two_exports_of_one_name_and_their_sidecars(self):
        self.put("lib/A/x.jpg")
        for n in ("1", "2"):
            side = self.put(f"inbox/{n}/x.jpg", extra=n.encode())
            with open(side[:-4] + ".xmp", "w") as fh:
                fh.write(f"<x:xmpmeta xmlns:x='adobe:ns:meta/'/>{n}")
        plan, got = self.go("filed", inbox=self.inbox, folder=self.lib)
        self.assertEqual(4, len({r.target for r in plan.rows}))
        self.assertEqual(0, got.failed, got.details)
        self.assertEqual(["x.jpg", "x.xmp", "x_1.jpg", "x_1.xmp"],
                         sorted(os.listdir(os.path.join(self.lib, "A", "Developed"))))
        self.assertEqual([], self.inside("inbox"))


class FlowsAndSetup(_Trees):
    def setUp(self):
        super().setUp()
        self.inbox = self.folder("inbox")
        settings.save({"library": self.lib, "inbox": self.inbox})
        flows.write([flows.Flow(id="f", name="F", on=True, steps=[flows.Step(
            "s", "bydate", watch="inbox", do="run",
            opts={"folder": self.inbox, "into": self.lib})])])

    def test_a_flow_follows_setup(self):
        other, box = self.folder("other"), self.folder("box")
        self.go("setup", library=other, inbox=box)
        self.assertEqual({"folder": box, "into": other},
                         flows.read()[0].steps[0].opts)

    def test_undo_is_not_undone_by_the_flow(self):
        self.put("inbox/x.jpg")
        opts = {"folder": self.inbox, "into": self.lib}
        plan, got = self.go("bydate", **opts)
        run = runlog.record("bydate", plan.opts, got, by="automation")
        A.remember("s", A.look_at([self.inbox]), "done")
        self.go("undo", no=run["no"])
        self.assertEqual(["x.jpg"], self.inside("inbox"))
        self.assertFalse(A.changed("s", A.look_at([self.inbox])))
        self.put("inbox/y.jpg")
        self.assertTrue(A.changed("s", A.look_at([self.inbox])))
        self.assertEqual([], Auto.quiet_steps("bydate"))


class AfterTheSample(_Trees):
    def setUp(self):
        super().setUp()
        self.sample = self.folder("sample")
        self.mine = {"library": self.folder("mine"), "raw": self.folder("raws"),
                     "inbox": ""}
        settings.save(self.mine)
        Demo._point_at(self.sample)

    def boxes(self):
        saved = settings.load()
        return {k: str(saved[k] or "") for k in self.mine}

    def test_your_own_library_takes_every_box_off_the_sample(self):
        self.assertEqual("", start.save({"library": self.lib}))
        want = dict(self.mine, library=self.lib)
        self.assertEqual(want, self.boxes())
        Demo._hand_back()
        self.assertEqual(want, self.boxes(), "removing the sample changed Setup")

    def test_the_sample_again_remembers_the_real_folders(self):
        settings.save({"library": self.lib})             # one box, by hand
        Demo._point_at(self.sample)
        Demo._hand_back()
        self.assertEqual(dict(self.mine, library=self.lib), self.boxes())

    def test_remove_as_before(self):
        Demo._hand_back()
        self.assertEqual(self.mine, self.boxes())


class Folders(_Trees):
    def test_skip_these_folders_in_explorer_and_rename(self):
        self.put("lib/A/x.jpg")
        self.put("lib/B/y.jpg")
        skip = [os.path.join(self.lib, "A")]
        self.assertEqual(["B"], [f["name"] for f in filesops.entries(
            self.lib, skip=skip)["folders"]])
        self.assertEqual(["B/y.jpg"], [f["name"] for f in filesops.entries(
            self.lib, deep=True, skip=skip)["files"]])
        self.assertEqual(["B"], [r["name"] for r in renames.listing(
            self.lib, 0, skip=skip)["rows"]])

    def test_undo_takes_the_folders_it_made_away(self):
        self.put("lib/A/x.jpg")
        self.put("lib/A/y.jpg")
        made = os.path.join(self.lib, "B")
        os.makedirs(made)
        settings.save({"library": self.lib})
        was = os.path.join(self.lib, "A", "x.jpg")
        now = os.path.join(made, "Developed", "x.jpg")
        os.makedirs(os.path.dirname(now))
        os.rename(was, now)
        filesops.undo([[was, now]])
        self.assertFalse(os.path.exists(os.path.dirname(now)))

    def test_a_name_that_fills_255(self):
        long = "x" * 251 + ".jpg"
        one = self.put("lib/" + long)
        two = paths.safe_target(one)
        self.assertLessEqual(len(os.path.basename(two)), 255)
        self.assertTrue(two.endswith("_1.jpg"))
        exifwrite.set_rating(one, 3)
        self.assertEqual(3, exifwrite.rating_of(one))


class WhatTheScreensAsk(_Trees):
    def setUp(self):
        super().setUp()
        from core import catalogue
        settings.save({"library": self.lib})
        catalogue.forget_all()
        self.addCleanup(catalogue.forget_all)
        self.cat = catalogue.shared()

    def read(self):
        self.cat.refresh([self.lib])
        return self.cat

    def test_places_counts_a_photo_once(self):
        from core import browse
        for n, lat in enumerate((41.0, 41.1, 41.2)):
            exifwrite.write_gps(self.put(f"lib/{n}.jpg", src="plain.jpg"), lat, 2)
        got = browse.clusters(self.read(), zoom=12)
        self.assertEqual(3, got["located"])

    def test_one_heading_for_each_folder_below(self):
        from core import browse
        for n, (folder, day) in enumerate((("A", 1), ("B", 2), ("A", 3), ("B", 4))):
            self.put(f"lib/{folder}/{n}.jpg", src="plain.jpg", taken=f"2024-05-0{day}")
        items = browse.inside(self.read(), self.lib, deep=True)["items"]
        self.assertEqual(["2.jpg", "0.jpg", "3.jpg", "1.jpg"],
                         [i["name"] for i in items])

    def test_the_photos_of_one_run(self):
        from core import browse
        mine = self.put("lib/A/x.jpg", src="plain.jpg")
        self.put("lib/B/y.jpg", src="plain.jpg")
        run = runlog.record("bydate", {}, R.Result(done=1, moves=[["/in/x.jpg", mine]]))
        key = f"run:{run['no']}"
        got = browse.timeline(self.read(), browse.within_album(key))
        self.assertEqual([mine], [i["path"] for i in got["items"]])
        self.assertEqual(f"Run #{run['no']}", browse.album_named(key)["title"])

    def test_an_album_that_is_gone_is_not_everything(self):
        from core import browse, find
        for key in ("kept:Nothing", "run:999", "whatever"):
            with self.assertRaises(find.Refused):
                browse.album_ask(key)


class OnlyWhatTheAnswerUses(unittest.TestCase):
    def test_every_condition_can_come_true(self):
        """A box waiting for an answer the form does not have is a box nobody
        would ever see again."""
        seen = 0
        for task in R.all_tasks():
            options = {o.name: o for o in task.options}
            for one in task.options:
                for gate, wanted in R.shown_when(one):
                    seen += 1
                    kind = options[gate]
                    can = {"true", "false"} if kind.kind == "flag" else \
                        {c["value"] for c in kind.describe()["choices"]}
                    self.assertLessEqual(set(wanted), can, f"{task.name}.{one.name}")
        self.assertGreater(seen, 30)

    def test_a_box_that_waits_for_nothing_is_refused(self):
        bad = R.Task(name="x-bad", title="Bad", summary="", options=[
            R.Option("a", "A", only_when="gone=1")], plan=None, apply=None)
        with self.assertRaises(ValueError):
            R.register(bad)
        self.assertIsNone(R.get("x-bad"))


if __name__ == "__main__":
    unittest.main()
