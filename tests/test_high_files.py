"""The high file-moving bugs of the December 2026 audit (OD, RM5, LT2, LT8)."""

import datetime as dt
import os
import shutil
import sys
import unittest
from unittest import mock

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)

import app.tasks                                    # noqa: E402,F401
from app import registry as R                       # noqa: E402
from core import (exifwrite as ew, filesops as F, moves as M, pairs,  # noqa: E402
                  quickedit as Q, renames, settings as S)
from core.exifwrite import rating_of as read_rating  # noqa: E402
from tests.test_high_metadata import FIX            # noqa: E402
import tempfile                                     # noqa: E402

SIDE = ('<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org'
        '/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" '
        'xmlns:xmp="http://ns.adobe.com/xap/1.0/" xmp:Rating="4"/></rdf:RDF>'
        '</x:xmpmeta>')


class Files(unittest.TestCase):
    def setUp(self):
        self.dir = os.path.realpath(tempfile.mkdtemp(prefix="highfiles-"))
        self._was = os.environ.get("PM_DATA")
        os.environ["PM_DATA"] = os.path.join(self.dir, "data")
        S.forget()
        self.lib, self.raw, self.prev, self.video = (
            os.path.join(self.dir, n) for n in ("Photos", "Raw", "Prev", "Video"))
        for d in (self.lib, self.raw, self.prev, self.video):
            os.makedirs(d)
        S.save({"library": self.lib, "raw": self.raw, "previews": self.prev,
                "video": self.video})

    def tearDown(self):
        if self._was is None:
            os.environ.pop("PM_DATA", None)
        else:
            os.environ["PM_DATA"] = self._was
        S.forget()
        shutil.rmtree(self.dir, ignore_errors=True)

    def put(self, *parts, root=None, fixture="plain.jpg", when=None, text=None):
        path = os.path.join(root or self.lib, *parts)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        if text is not None:
            with open(path, "w", encoding="utf-8") as fh:
                fh.write(text)
            return path
        shutil.copy(os.path.join(FIX, fixture), path)
        if when:
            # A RAW is only ever dated through its sidecar, so it is made here as
            # a JPEG and given its name after.
            made = os.path.join(self.dir, "made.jpg")
            shutil.copy(os.path.join(FIX, fixture), made)
            ew.set_datetime(made, when)
            os.replace(made, path)
        return path

    def run_task(self, name, **opts):
        task = R.get(name)
        plan = task.make_plan(opts)
        self.assertFalse(plan.blocked, plan.blocked)
        return plan, task.apply(plan)

    def there(self, *paths):
        for p in paths:
            self.assertTrue(os.path.exists(p), f"{p} is not there")

    def gone(self, *paths):
        for p in paths:
            self.assertFalse(os.path.exists(p), f"{p} is still there")


class OneSidecarForTwo(Files):                                    # LT2, OD4
    def pair(self):
        return (self.put("S", "a.JPG"), self.put("S", "a.RW2"),
                self.put("S", "a.xmp", text=SIDE))

    def both_have_it(self, one, other):
        for side in (one, other):
            with open(side, encoding="utf-8") as fh:
                self.assertIn('xmp:Rating="4"', fh.read())

    def test_separate_raws_leaves_it_with_the_jpeg(self):
        jpg, _raw, side = self.pair()
        self.run_task("unpair", folder=self.lib, raw=self.raw)
        self.there(jpg, os.path.join(self.raw, "S", "a.RW2"))
        self.both_have_it(side, os.path.join(self.raw, "S", "a.xmp"))

    def test_moving_or_deleting_one_leaves_it_with_the_other(self):
        jpg, raw, side = self.pair()
        into = os.path.join(self.lib, "T")
        os.makedirs(into)
        F.run(F.gather([jpg], into, False, False), move=True)
        self.there(raw)
        self.both_have_it(side, os.path.join(into, "a.xmp"))
        os.makedirs(os.path.join(self.dir, "#recycle"))
        jpg = self.put("S", "a.JPG")
        F.delete([jpg])
        self.gone(jpg)
        self.there(raw, side)
        jpg = self.put("S", "a.JPG")
        Q.delete(jpg)
        self.gone(jpg)
        self.there(raw, side)

    def test_and_goes_when_both_go(self):
        jpg, raw, side = self.pair()
        into = os.path.join(self.lib, "T")
        os.makedirs(into)
        F.run(F.gather([jpg, raw], into), move=True)
        self.gone(jpg, raw, side)
        self.there(os.path.join(into, "a.xmp"))

    def test_cull_leaves_it_with_the_raw(self):
        jpg, raw, side = self.pair()
        ew.set_rating(jpg, 1)
        self.run_task("cull", folder=self.lib, jpeg_at_or_below=1,
                      raw_at_or_below=-1, mirror=False)
        self.gone(jpg)
        self.there(raw, side, os.path.join(self.lib, "_Culled", "S", "a.xmp"))


class Sidecars(Files):                                            # OD5
    def test_a_preview_moved_back_brings_its_sidecar(self):
        self.put("B", "p.JPG")
        self.put("A", "p.jpg", root=self.prev)
        side = self.put("A", "p.xmp", root=self.prev, text=SIDE)
        self.run_task("remirror_previews", folder=self.lib, previews=self.prev)
        self.gone(side)
        self.there(os.path.join(self.prev, "B", "p.xmp"),
                   os.path.join(self.prev, "B", "p.jpg"))

    def test_a_video_moved_out_brings_its_sidecar(self):
        self.put("A", "c.mp4", fixture="tiny.mp4")
        side = self.put("A", "c.xmp", text=SIDE)
        self.run_task("videos", folder=self.lib, video=self.video)
        self.gone(side)
        found = [n for _h, _d, names in os.walk(self.video) for n in names]
        self.assertEqual(sorted(found), ["c.mp4", "c.xmp"])


class ANameIsNotAMatch(Files):                                    # RM5, OD8
    OLD = dt.datetime(2019, 1, 1, 10, 0, 0)

    def test_cull_leaves_the_raw_of_another_photo(self):
        bad = self.put("2019", "P1.JPG", when=self.OLD)
        ew.set_rating(bad, 1)
        good = self.put("2022", "P1.JPG")
        ew.set_rating(good, 5)
        raw = self.put("2022", "P1.RW2", root=self.raw)
        plan, _r = self.run_task("cull", folder=self.lib, raw=self.raw,
                                 jpeg_at_or_below=1, raw_at_or_below=1, mirror=False)
        self.gone(bad)
        self.there(raw, good)
        self.assertIn("may not be its RAW", " ".join(w for _p, w in plan.skipped))

    def test_a_raw_two_photos_share_stays_for_the_one_kept(self):
        copy = self.put("Edits", "P1.JPG")
        ew.set_rating(copy, 1)
        good = self.put("2022", "P1.JPG")
        ew.set_rating(good, 5)
        raw = self.put("2022", "P1.RW2", root=self.raw)
        opts = dict(folder=self.lib, raw=self.raw, jpeg_at_or_below=1,
                    raw_at_or_below=1, mirror=False)
        self.run_task("cull", **opts)
        self.gone(copy)
        self.there(raw, good)
        ew.set_rating(good, 1)
        self.run_task("cull", **opts)
        self.gone(good, raw)

    def test_a_shoot_whose_clock_was_corrected_still_pairs(self):
        jpg = self.put("2022", "P1.JPG", when=self.OLD)
        ew.set_rating(jpg, 1)
        raw = self.put("2022", "P1.RW2", root=self.raw)
        self.run_task("cull", folder=self.lib, raw=self.raw, jpeg_at_or_below=1,
                      raw_at_or_below=1, mirror=False)
        self.gone(jpg, raw)

    def test_remirror_lists_it_instead_of_moving_it(self):
        self.put("2019", "P1.JPG", when=self.OLD)
        raw = self.put("2022", "P1.RW2", root=self.raw)
        plan, _r = self.run_task("remirror", folder=self.lib, raw=self.raw)
        self.there(raw)
        self.assertIn("left alone", " ".join(w for _p, w in plan.skipped))

    def test_a_whole_shoot_is_moved_when_every_clock_is_out_by_the_same(self):
        def shoots(step):
            for n in range(3):
                at = dt.datetime(2022, 7, 14, 10, n * 5)
                self.put("New", f"P{n}.JPG", when=at + dt.timedelta(hours=1))
                self.put("Old", f"P{n}.RW2", root=self.raw,
                         when=at + dt.timedelta(minutes=n * step))
        shoots(7)                           # the same numbers, another shoot
        self.run_task("remirror", folder=self.lib, raw=self.raw)
        self.assertEqual(len(os.listdir(os.path.join(self.raw, "Old"))), 3)
        shoots(0)
        self.run_task("remirror", folder=self.lib, raw=self.raw)
        self.assertEqual(sorted(os.listdir(os.path.join(self.raw, "New"))),
                         ["P0.RW2", "P1.RW2", "P2.RW2"])

    def test_no_time_at_all_is_not_a_match_by_time(self):
        a = self.put("X", "P1.JPG", fixture="noexif.jpg")
        b = self.put("Y", "P1.RW2", root=self.raw)
        idx = pairs.build_index([a])
        self.assertFalse(pairs.find_partner(b, pairs.read_capture(b), idx).confident)

    def test_an_export_is_not_filed_on_its_name(self):
        inbox = os.path.join(self.dir, "Exports")
        out = self.put("P1.jpg", root=inbox, when=self.OLD)
        self.put("2022", "P1.JPG")
        plan, _r = self.run_task("filed", inbox=inbox, folder=self.lib)
        self.there(out)
        self.assertIn("may come from", " ".join(w for _p, w in plan.skipped))


class Sorting(Files):
    def test_the_preview_of_a_capital_jpg_follows(self):           # OD6
        self.put("In", "a.JPG")
        self.put("In", "a.jpg", root=self.prev)
        self.run_task("bydate", folder=self.lib, shape="year_month")
        self.there(os.path.join(self.lib, "2022", "07", "a.JPG"),
                   os.path.join(self.prev, "2022", "07", "a.jpg"))

    def test_an_inbox_outside_the_library(self):                   # OD7
        inbox = os.path.join(self.dir, "Inbox")
        self.put("b.JPG", root=inbox)
        self.put("b.RW2", root=self.raw)
        into = os.path.join(self.lib, "Sorted")
        self.run_task("bydate", folder=inbox, into=into, shape="year_month")
        self.there(os.path.join(into, "2022", "07", "b.JPG"),
                   os.path.join(self.raw, "Sorted", "2022", "07", "b.RW2"))

    def test_and_a_raw_that_has_its_photo_is_not_pulled_away(self):
        inbox = os.path.join(self.dir, "Inbox")
        self.put("b.JPG", root=inbox)
        self.put("Trip", "b.JPG")
        raw = self.put("Trip", "b.RW2", root=self.raw)
        self.run_task("bydate", folder=inbox, into=os.path.join(self.lib, "Sorted"),
                      shape="year_month")
        self.there(raw)


class Renaming(Files):                                            # OD9, LT8
    def shot(self):
        return (self.put("S", "a.JPG"), self.put("S", "a.RW2", root=self.raw),
                self.put("S", "a.jpg", root=self.prev),
                self.put("S", "a.xmp", root=self.raw, text=SIDE))

    def new(self):
        return (os.path.join(self.lib, "S", "z.JPG"), os.path.join(self.raw, "S", "z.RW2"),
                os.path.join(self.prev, "S", "z.jpg"), os.path.join(self.raw, "S", "z.xmp"))

    def test_the_explorer_takes_the_whole_shot_and_undo_puts_it_back(self):
        was = self.shot()
        got = F.rename(was[0], "z.JPG")
        self.gone(*was)
        self.there(*self.new())
        self.assertEqual(got["followed"], 3)
        self.assertEqual(F.undo(got["moves"])["restored"], 4)
        self.there(*was)

    def test_power_rename_does_too(self):
        was = self.shot()
        renames.apply([{"path": was[0], "name": "z.JPG"}])
        self.gone(*was)
        self.there(*self.new())

    def test_a_folder_takes_its_mirrors(self):
        self.shot()
        F.rename(os.path.join(self.lib, "S"), "T")
        for tree in (self.lib, self.raw, self.prev):
            self.there(os.path.join(tree, "T"))
            self.gone(os.path.join(tree, "S"))

    def test_a_name_taken_in_the_raw_tree_stops_it_before_anything_moves(self):
        was = self.shot()
        self.put("S", "z.RW2", root=self.raw)
        with self.assertRaisesRegex(F.Refused, "z.RW2 is already in"):
            F.rename(was[0], "z.JPG")
        self.there(*was)

    def test_a_chain_of_names_loses_nothing(self):
        a, b = self.put("S", "a.JPG"), self.put("S", "b.JPG", fixture="rated.jpg")
        stars = read_rating(b)
        self.assertTrue(stars)
        got = renames.apply([{"path": a, "name": "b.JPG"}, {"path": b, "name": "c.JPG"}])
        self.assertEqual(got["failed"], [])
        self.assertEqual(sorted(os.listdir(os.path.dirname(a))), ["b.JPG", "c.JPG"])
        self.assertEqual(read_rating(os.path.join(os.path.dirname(a), "c.JPG")), stars)


class Refusing(Files):
    def test_an_exports_folder_that_holds_the_library(self):       # OD10
        plan = R.get("filed").make_plan({"inbox": self.dir, "folder": self.lib})
        self.assertIn("inside the exports folder", plan.blocked)

    def test_a_move_that_cannot_finish_leaves_no_copy(self):       # OD11
        src, dst = self.put("S", "a.JPG"), os.path.join(self.lib, "T", "a.JPG")
        real = os.remove

        def held(path, *a, **k):
            if os.path.abspath(path) == src:
                raise PermissionError(13, "Permission denied")
            return real(path, *a, **k)

        with mock.patch("os.rename", side_effect=OSError(18, "Cross-device link")), \
                mock.patch("os.replace", side_effect=OSError(18, "Cross-device link")), \
                mock.patch("os.remove", held), mock.patch("os.unlink", held):
            with self.assertRaises(OSError):
                M.shift(R.Result(), src, dst)
        self.there(src)
        self.gone(dst)

    def test_separate_raws_leaves_no_copy_either(self):
        self.put("S", "a.JPG")
        src = self.put("S", "a.RW2")
        real = os.remove

        def held(path, *a, **k):
            if os.path.abspath(path) == src:
                raise PermissionError(13, "Permission denied")
            return real(path, *a, **k)

        with mock.patch("os.remove", held):
            _p, result = self.run_task("unpair", folder=self.lib, raw=self.raw)
        self.assertEqual(result.failed, 1)
        self.there(src)
        self.gone(os.path.join(self.raw, "S", "a.RW2"))


if __name__ == "__main__":
    unittest.main()
