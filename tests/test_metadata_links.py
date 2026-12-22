"""What one Metadata tool writes, read by the next one, and the edges between
them that the second audit (M2D, 2026-12-22) found open."""

import datetime as dt
import os
import shutil
import tempfile
import unittest
from unittest import mock

import app.tasks                                        # noqa: F401
from app import fence
from app import registry as R
from core import exifwrite, labels, maplink, places, timeline
from core.photo import read_capture

FIX = os.path.join(os.path.dirname(__file__), "fixtures")


class _Library(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix="metalinks-")
        self.addCleanup(shutil.rmtree, self.dir, True)
        env = mock.patch.dict(os.environ, {"PM_DATA": os.path.join(self.dir, "data")})
        env.start()
        self.addCleanup(env.stop)
        os.makedirs(os.environ["PM_DATA"])
        self.lib = os.path.join(self.dir, "lib")
        os.makedirs(self.lib)

    def put(self, name, src="plain.jpg", taken=None, at=None):
        path = os.path.join(self.dir, name)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        shutil.copy(os.path.join(FIX, src), path)
        if taken:
            exifwrite.write_datetime(path, dt.datetime.fromisoformat(taken))
        if at:
            exifwrite.write_gps(path, *at)
        return path

    def run_task(self, name, apply=True, cancelled=None, **opts):
        task = R.get(name)
        plan = task.make_plan(opts)
        if not apply:
            return plan
        self.assertFalse(plan.blocked, plan.blocked)
        return plan, task.apply(plan, cancelled=cancelled)

    def taken(self, path):
        return f"{read_capture(path).taken:%Y-%m-%d %H:%M}"


class LocationTimeline(_Library):
    def two(self):
        self.put("lib/june.jpg", taken="2024-06-01T10:00:00", at=(30, 40))
        self.put("lib/may.jpg", taken="2024-05-01T10:00:00", at=(10, 20))

    def store(self):
        return timeline.read_store(os.path.join(os.environ["PM_DATA"],
                                                "timeline-photos.tsv"))

    def test_geotag_finds_the_photos_it_kept(self):
        self.two()
        self.run_task("timeline", folders=self.lib)
        cam = self.put("cam/a.jpg", taken="2024-05-01T10:10:00")
        self.run_task("geotag", folder=os.path.dirname(cam), order="photos_only")
        self.assertEqual((10, 20), tuple(round(v) for v in places.coordinates_of(cam)))

    def test_one_month_exported_keeps_the_rest_for_geotag(self):
        self.two()
        out = os.path.join(self.dir, "out")
        os.makedirs(out)
        self.run_task("timeline", folders=self.lib, since="2024-06-01",
                      until="2024-06-30", out=out)
        self.assertEqual(2, len(self.store()))
        with open(os.path.join(out, "location-timeline.csv")) as fh:
            self.assertEqual(2, len(fh.readlines()), "a heading and June")

    def test_a_place_in_the_sidecar_counts(self):
        path = self.put("lib/a.jpg", taken="2024-05-01T10:00:00")
        exifwrite.write_gps_sidecar(path, 5, 6)
        self.run_task("timeline", folders=self.lib)
        self.assertEqual([(5.0, 6.0)], [(round(f.lat, 3), round(f.lon, 3))
                                        for f in self.store()])

    def test_a_folder_the_index_never_read_is_walked(self):
        from app.tasks import timeline as T
        inside = self.put("lib/a.jpg", at=(1, 2))
        dump = self.put("dump/b.jpg", at=(3, 4))
        cat = mock.Mock()
        cat.covers = lambda under: str(under[0]).startswith(self.lib)
        cat.rows = lambda: [(0, inside)]
        cat.entry = lambda p: [None] * 12 + [(1, 2)]
        with mock.patch("core.catalogue.shared", return_value=cat):
            self.assertEqual({inside, dump},
                             set(T._located([self.lib, os.path.dirname(dump)])))

    def test_dates_the_wrong_way_round(self):
        self.two()
        p = self.run_task("timeline", apply=False, folders=self.lib,
                          since="2024-06-01", until="2024-05-01")
        self.assertIn("after To date", p.blocked)

    def test_a_disk_that_fills_up_leaves_the_old_store(self):
        path = os.path.join(self.dir, "s.tsv")
        fix = timeline.Fix(dt.datetime(2024, 1, 1), 0, 1, 2)
        timeline.write_store(path, [fix])
        broken = mock.Mock(local=dt.datetime(2024, 1, 2), offset_minutes=0,
                           lat="x")
        with self.assertRaises(ValueError):
            timeline.write_store(path, [fix, broken])
        self.assertEqual(1, len(timeline.read_store(path)))
        self.assertEqual(["s.tsv"], [n for n in os.listdir(self.dir)
                                     if n.startswith("s.tsv")])

    def test_repeats_are_the_same_place_from_the_other_source(self):
        def fix(sec, lat, kind):
            return timeline.Fix(dt.datetime(2024, 1, 1, 0, 0, sec), 0, lat, 0, kind)
        moving = [fix(0, 1.0, "path"), fix(10, 1.7, "visit"), fix(20, 2.4, "path")]
        self.assertEqual(3, len(timeline.merge(moving, apart_seconds=60)))
        both = timeline.merge([fix(1, 1.0, "photo")], [fix(3, 1.0, "path")],
                              apart_seconds=60)
        self.assertEqual(1, len(both))


class TheClock(_Library):
    def folder(self, name):
        return [self.put(f"{name}/{n}.jpg", taken=f"2024-05-01T10:0{n}:00")
                for n in range(4)]

    def test_a_second_folder_does_not_forget_the_first(self):
        a, b = self.folder("A"), self.folder("B")
        seen = []
        self.run_task("retime", folder=os.path.dirname(a[0]), mode="amount", hours=1,
                      cancelled=lambda: len(seen) >= 2 or seen.append(1))
        self.run_task("retime", folder=os.path.dirname(b[0]), mode="amount", hours=1)
        self.run_task("retime", folder=os.path.dirname(a[0]), mode="amount", hours=1)
        for lot in (a, b):
            self.assertEqual([f"2024-05-01 11:0{n}" for n in range(4)],
                             [self.taken(p) for p in lot])

    def test_the_previews_follow(self):
        one = self.put("lib/x.jpg", taken="2024-05-01T10:00:00")
        pv = self.put("pv/x.jpg", taken="2024-05-01T10:00:00")
        self.run_task("retime", folder=self.lib, mode="amount", hours=3, mirror=False,
                      previews=os.path.dirname(pv))
        self.assertEqual([self.taken(one)] * 2, ["2024-05-01 13:00", self.taken(pv)])

    def test_a_reference_by_name(self):
        self.put("lib/x.jpg", taken="2024-05-01T10:00:00")
        task = R.get("retime")
        with mock.patch.object(fence, "fence", return_value=[self.lib]):
            self.assertIsNone(fence.check_paths(
                task, {"folder": self.lib, "reference": "x.jpg"}))
            self.assertIsNotNone(fence.check_paths(
                task, {"folder": self.lib, "reference": "../x.jpg"}))


class Places(_Library):
    def test_sidecars_only_does_not_pretend_to_replace(self):
        self.put("lib/a.jpg", at=(1, 2))
        for name, opts in (("pin", {"link": "7.5, 8.5"}),):
            p = self.run_task(name, apply=False, folder=self.lib, replace=True,
                              sidecar_only=True, **opts)
            self.assertEqual([], p.rows)
            self.assertIn("inside the photo", p.skipped[0][1])

    def test_strip_never_calls_an_unread_file_clean(self):
        path = os.path.join(self.lib, "a.x3f")
        with open(path, "wb") as fh:
            fh.write(b"FOVb" + b"\0" * 400)
        p = self.run_task("unlocate", apply=False, folder=self.lib,
                          with_raw=False, with_previews=False)
        self.assertIn(("Could not be checked", "1"), p.stats)
        self.assertNotIn("none of these photos has a location", " ".join(p.notes))

    def test_strip_takes_it_off_a_video_too(self):
        clip = self.put("lib/a.mp4", src="tiny.mp4")
        exifwrite.write_gps_sidecar(clip, 1, 2)
        self.run_task("unlocate", folder=self.lib, with_raw=False, with_previews=False)
        self.assertIsNone(places.coordinates_of(clip))

    def test_forms_people_paste(self):
        for text in ("geo:0,0?q=24.467,39.611(My place)", "(24.467, 39.611)",
                     "24,467; 39,611", "N24.467 E39.611",
                     "https://yandex.com/maps/?ll=39.611,24.467&z=12",
                     "https://www.google.com/maps/dir/25.28,51.53/24.467,39.611/"
                     "@24.9,45.5,8z"):
            pin = maplink.read(text)
            self.assertEqual((24.467, 39.611), (pin.lat, pin.lon), text)


class Marks(_Library):
    def reject(self, path):
        from core import sidecar
        sidecar.write(path, **{"xmp:Rating": "-1"})

    def test_rejected_is_not_unrated(self):
        path = self.put("lib/a.jpg")
        self.reject(path)
        p = self.run_task("tags", apply=False, folder=self.lib, words="x",
                          which="unrated")
        self.assertEqual([], p.rows)
        self.assertIn((path, "rejected"), p.skipped)

    def test_a_lens_rule_with_no_lens(self):
        self.put("lib/a.jpg")
        p = self.run_task("tags", apply=False, folder=self.lib, words="x", which="lens")
        self.assertIn("lens name", p.blocked)

    def test_it_says_where_the_tags_went(self):
        self.put("lib/a.jpg")
        _p, got = self.run_task("tags", folder=self.lib, words="a;b", which="all",
                                in_file=False)
        self.assertIn("sidecars only", " ".join(got.details))
        self.assertEqual("2", dict(got.stats)["Tags written"])

    def test_a_tag_that_did_not_fit_is_said(self):
        path = self.put("lib/a.jpg")
        with mock.patch("core.tagwrite.write_xp_keywords",
                        side_effect=ValueError("would not fit")):
            got = labels.set_label(path, "red", ["Edit"])
        self.assertIn("would not fit", got["why"])


if __name__ == "__main__":
    unittest.main()
