"""The medium and low bugs of the December 2026 audit in the tools that move
files and in the ones that put them aside (OD12 to OD33, RM11 to RM42, LT9 to
LT15)."""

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
from app.tasks import history                       # noqa: E402
from core import (cleanup as C, duplicates as D, exifwrite as ew,  # noqa: E402
                  filesops as F, find, ledger, moves as M, naming, renames,
                  runlog, settings as S, tagwrite)
from tests.test_high_files import SIDE, Files      # noqa: E402

NOON = dt.datetime(2022, 7, 14, 12, 0)


class ByHand(Files):
    """The File explorer and Power rename."""

    def test_two_names_can_change_places(self):                     # OD15
        self.put("Spain", "a.jpg")
        self.put("Italy", "b.jpg")
        got = renames.apply([{"path": os.path.join(self.lib, "Spain"), "name": "Italy"},
                             {"path": os.path.join(self.lib, "Italy"), "name": "Spain"}])
        self.assertFalse(got.get("failed"), got)
        self.there(os.path.join(self.lib, "Spain", "b.jpg"),
                   os.path.join(self.lib, "Italy", "a.jpg"))

    def test_undo_of_folders_inside_folders(self):                  # OD14
        photo = self.put("Trip", "Day", "a.jpg")
        outer, inner = os.path.join(self.lib, "Trip"), os.path.join(self.lib, "Trip", "Day")
        got = renames.apply([{"path": inner, "name": "Day 1"},
                             {"path": outer, "name": "Trip 2022"}])
        self.there(os.path.join(self.lib, "Trip 2022", "Day 1", "a.jpg"))
        run = runlog.record("rename", {"folder": self.lib}, R.Result(
            done=2, moves=got["moves"]))
        _plan, back = self.run_task("undo", no=run["no"])
        self.assertEqual(back.failed, 0, back.details)
        self.there(photo)

    def test_a_folder_onto_itself_changes_nothing(self):            # OD16, LT14
        photo = self.put("S", "a.jpg")
        for move in (True, False):
            jobs = F.gather([photo], os.path.dirname(photo))
            jobs = jobs[0] if isinstance(jobs, tuple) else jobs
            F.run(jobs, move)
        self.assertEqual(os.listdir(os.path.dirname(photo)), ["a.jpg"])

    def test_a_folder_and_a_photo_inside_it_is_one_move(self):      # OD30
        photo, other = self.put("S", "a.jpg"), self.put("S", "b.jpg")
        into = os.path.join(self.lib, "To")
        os.makedirs(into)
        jobs = F.gather([os.path.dirname(photo), photo], into)
        got = F.run(jobs[0] if isinstance(jobs, tuple) else jobs, True)
        self.assertFalse(got.get("failed"), got)
        self.gone(photo, other)
        self.there(os.path.join(into, "S", "a.jpg"))

    def test_the_library_itself_cannot_be_renamed_or_deleted(self):  # OD18
        self.put("S", "a.jpg")
        with self.assertRaises(F.Refused):
            F.rename(self.lib, "Pictures")
        os.makedirs(os.path.join(self.dir, "#recycle"), exist_ok=True)
        try:
            got = F.delete([self.lib])
        except F.Refused:
            got = {}
        self.assertFalse(got.get("moves"))
        self.there(self.lib)

    def test_a_name_the_app_would_then_hide_is_refused(self):       # OD29
        self.put("S", "a.jpg")
        for bad in ("@eaDir", ".hidden", "tail.", "CON", "a" * 260):
            self.assertTrue(renames.trouble(bad), bad)
        self.assertEqual(renames.trouble("Summer 2022"), "")


class Sorting(Files):
    def test_a_window_of_no_hours_is_none(self):                    # OD12
        from core import shoots
        self.assertEqual(shoots.hours_of(0), 0)
        self.assertEqual(shoots.hours_of("0"), 0)

    def test_one_sidecar_is_one_line_and_nothing_fails(self):       # OD13
        inbox = os.path.join(self.dir, "In")
        self.put("a.jpg", root=inbox, when=NOON)
        self.put("a.RW2", root=inbox, when=NOON)
        self.put("a.xmp", root=inbox, text=SIDE)
        plan, got = self.run_task("bydate", folder=inbox, into=self.lib)
        self.assertGreater(got.done, 2)
        self.assertEqual(got.failed, 0, got.details)
        sides = [r for r in plan.rows if r.source.lower().endswith(".xmp")]
        self.assertLessEqual(len(sides), 1)

    def test_a_darktable_sidecar_goes_with_its_photo(self):         # OD20
        self.put("In", "a.JPG", when=NOON)
        side = self.put("In", "a.JPG.xmp", text=SIDE)
        self.run_task("bydate", folder=os.path.join(self.lib, "In"), into=self.lib)
        self.gone(side)
        self.assertTrue(any(f == "a.JPG.xmp" for _r, _d, fs in os.walk(self.lib)
                            for f in fs))

    def test_a_pattern_that_starts_in_a_pile_is_refused(self):      # OD31
        self.assertTrue(naming.problem("_Culled/{year}"))
        self.assertFalse(naming.problem("{year}/{month}"))

    def test_an_unknown_shape_is_not_year_and_month(self):          # OD32
        self.put("In", "a.JPG", when=NOON)
        plan = R.get("bydate").make_plan({"folder": self.lib, "shape": "nonsense"})
        self.assertTrue(plan.blocked)


class Pairs(Files):
    def test_copying_raws_twice_makes_one_copy(self):               # OD21
        self.put("S", "a.jpg", when=NOON)
        self.put("S", "a.RW2", when=NOON)
        self.run_task("unpair", folder=self.lib, copy=True)
        plan = R.get("unpair").make_plan({"folder": self.lib, "copy": True})
        if not plan.blocked:
            R.get("unpair").apply(plan)
        raws = [f for _r, _d, fs in os.walk(self.raw) for f in fs if f.endswith(".RW2")]
        self.assertEqual(raws, ["a.RW2"])

    def test_two_raws_of_one_name_are_said(self):                   # OD19
        self.put("In", "a.jpg", when=NOON)
        raws = [self.put("In", n, root=self.raw, when=NOON) for n in ("a.ARW", "a.DNG")]
        plan = R.get("bydate").make_plan({"folder": os.path.join(self.lib, "In"),
                                          "into": self.lib})
        self.assertTrue(any("several RAW files" in s[1] for s in plan.skipped),
                        plan.skipped)
        self.there(*raws)

    def test_a_raw_tree_inside_the_library_is_refused(self):        # OD28
        inside = os.path.join(self.lib, "RAW")
        os.makedirs(inside)
        self.put("S", "a.jpg")
        self.assertTrue(R.get("remirror").make_plan(
            {"library": self.lib, "raw": inside}).blocked)

    def test_a_jpeg_and_a_png_of_one_name_settle(self):             # OD26
        try:
            from PIL import Image
        except ImportError:
            self.skipTest("Pillow is not here")
        for name, colour in (("a.JPG", "red"), ("a.png", "blue")):
            path = self.put("S", name)
            Image.new("RGB", (400, 300), colour).save(path)
        plan, _got = self.run_task("previews", folder=self.lib, long_edge=200)
        self.assertTrue(any("same name" in s[1] for s in plan.skipped), plan.skipped)
        again = R.get("previews").make_plan({"folder": self.lib, "long_edge": 200})
        self.assertEqual([r for r in again.rows if r.what != "skip"], [])


class Developed(Files):
    def filed(self, **more):
        self.photo = self.put("2022", "a.jpg", when=NOON)
        self.inbox = os.path.join(self.dir, "Exports")
        self.export = self.put("a.jpg", root=self.inbox, when=NOON)
        return self.run_task("filed", inbox=self.inbox, folder=self.lib, **more)

    def exports(self):
        return [os.path.join(r, f) for r, _d, fs in os.walk(self.lib) for f in fs
                if os.path.join(r, f) != self.photo]

    def test_keeping_exports_files_them_once(self):                 # OD22
        self.filed(keep_exports=True)
        self.assertEqual(len(self.exports()), 1)
        # another version of it arrives, and is kept beside the first, once
        ew.set_rating(self.export, 4)
        self.there(self.export)
        self.run_task("filed", inbox=self.inbox, folder=self.lib, keep_exports=True)
        many = len(self.exports())
        plan = R.get("filed").make_plan({"inbox": self.inbox, "folder": self.lib,
                                         "keep_exports": True})
        if not plan.blocked:
            R.get("filed").apply(plan)
        self.assertEqual(len(self.exports()), many)
        self.there(self.export)

    def test_a_folder_name_that_is_a_path_is_refused(self):         # OD23
        self.put("2022", "a.jpg", when=NOON)
        inbox = os.path.join(self.dir, "Exports")
        self.put("a.jpg", root=inbox, when=NOON)
        for bad in ("../Out", "a/b"):
            self.assertTrue(R.get("filed").make_plan(
                {"inbox": inbox, "folder": self.lib, "subfolder": bad}).blocked, bad)

    def test_put_back_is_no_longer_developed(self):                 # OD25, LT9
        _plan, got = self.filed()
        run = runlog.record("filed", {"folder": self.lib}, got)
        self.assertTrue(ledger.read())
        plan = R.get("undo").make_plan({"no": run["no"]})
        self.assertFalse(plan.blocked, plan.blocked)
        R.get("undo").apply(plan)
        self.assertFalse(ledger.read())


class Culling(Files):
    def test_a_photo_rated_since_the_list_is_not_culled(self):      # LT11
        photo = self.put("S", "a.jpg", when=NOON)
        ew.set_rating(photo, 1)
        task = R.get("cull")
        plan = task.make_plan({"folder": self.lib, "jpeg_at_or_below": 2})
        self.assertTrue(plan.rows)
        ew.set_rating(photo, 5)
        task.apply(plan)
        self.there(photo)

    def test_an_xmp_in_capitals_goes_too(self):                     # RM14
        photo = self.put("S", "a.jpg", when=NOON)
        ew.set_rating(photo, 1)
        side = self.put("S", "a.XMP", text=SIDE.replace('"4"', '"1"'))
        self.run_task("cull", folder=self.lib, jpeg_at_or_below=2)
        self.gone(photo, side)

    def test_one_raw_of_two_photos_is_one_line(self):               # RM18
        for n in ("a.jpg", "a.jpeg"):
            ew.set_rating(self.put("S", n, when=NOON), 1)
        self.put("S", "a.RW2", root=self.raw, when=NOON)
        plan, got = self.run_task("cull", folder=self.lib, jpeg_at_or_below=2)
        raws = [r for r in plan.rows if r.source.endswith(".RW2")]
        self.assertLessEqual(len(raws), 1)
        self.assertEqual(got.failed, 0, got.details)


class Copies(Files):
    def test_an_exact_copy_beside_a_resaved_one_still_moves(self):  # RM15
        try:
            from PIL import Image
        except ImportError:
            self.skipTest("Pillow is not here")
        a = self.put("S", "a.jpg", when=NOON)
        b = os.path.join(self.lib, "T", "a.jpg")
        os.makedirs(os.path.dirname(b))
        shutil.copy2(a, b)
        with Image.open(a) as im:
            im.save(os.path.join(self.lib, "T", "a (1).jpg"), quality=40,
                    exif=im.info.get("exif", b""))
        plan = R.get("duplicates").make_plan({"folder": self.lib})
        self.assertTrue(plan.rows, plan.notes)

    def test_two_empty_files_are_not_one_photo(self):               # RM17
        for d in ("S", "T"):
            self.put(d, "a.jpg", text="")
        self.assertEqual(D.find([os.path.join(self.lib, d, "a.jpg") for d in "ST"]).groups, [])

    def test_a_rating_only_on_the_copy_going_is_said(self):         # RM16
        a = self.put("S", "a.jpg", when=NOON)
        b = self.put("Zed", "deep", "a.jpg")
        shutil.copy2(a, b)
        self.put("Zed", "deep", "a.xmp", text=SIDE)
        plan = R.get("duplicates").make_plan({"folder": self.lib,
                                              "prefer": os.path.dirname(a)})
        self.assertIn(b, [r.source for r in plan.rows])
        self.assertTrue(any("have a rating" in n for n in plan.notes), plan.notes)


class Piles(Files):
    def test_an_empty_pile_is_one_line(self):                       # RM19
        os.makedirs(os.path.join(self.lib, "_Culled"))
        plan, got = self.run_task("cleanup", folder=self.lib, recycle=False, confirm=True)
        self.assertEqual(len([r for r in plan.rows
                              if r.source.endswith("_Culled")]), 1)
        self.assertEqual(got.failed, 0, got.details)

    def test_the_bin_gives_back_nothing_yet(self):                  # RM20
        os.makedirs(os.path.join(self.dir, "#recycle"))
        self.put("_Culled", "a.jpg")
        with mock.patch.object(C, "recycle_root",
                               lambda *_a, **_k: os.path.join(self.dir, "#recycle")):
            _plan, got = self.run_task("cleanup", folder=self.lib, recycle=True, confirm=True)
        self.assertGreater(got.done, 0, got.details)
        self.assertNotEqual((got.reclaim_kind, bool(got.reclaimed)), ("freed", True))

    def test_a_long_arabic_path_fits_in_the_bin(self):              # RM22
        deep = os.path.join(self.lib, *["رحلة الصيف الى الجبال الخضراء"] * 6, "_Culled")
        name = os.path.basename(C.recycle_target(deep, os.path.join(self.dir, C.RECYCLE)))
        self.assertLessEqual(len(name.encode("utf-8")), 255)

    def test_a_folder_that_is_gone_takes_no_other(self):            # RM23
        self.put("Trip", "a.RW2", root=self.raw)
        os.makedirs(os.path.join(self.dir, C.RECYCLE))
        plan = R.get("delfolder").make_plan({"folder": os.path.join(self.lib, "Trip")})
        self.assertEqual([r.source for r in plan.rows
                          if r.source.startswith(self.raw)], [])


class Told(Files):
    def test_faster_than_says_what_it_does(self):                   # RM27
        said = {o.name: (o.label + o.help).lower() for o in R.get("search").options}
        self.assertIn("this shutter speed or faster", said["faster_than"])
        self.assertIn("this shutter speed or slower", said["slower_than"])

    def test_photos_and_raws_is_no_videos(self):                    # RM26
        self.assertNotIn("video", str(find.PHOTOS))

    def test_a_run_put_back_part_way_says_so(self):                 # RM29
        photos = [self.put("S", f"{n}.jpg", when=NOON) for n in "abc"]
        for p in photos:
            ew.set_rating(p, 1)
        _plan, got = self.run_task("cull", folder=self.lib, jpeg_at_or_below=2)
        run = runlog.record("cull", {"folder": self.lib}, got)
        task, calls = R.get("undo"), []
        back = task.apply(task.make_plan({"no": run["no"]}),
                          cancelled=lambda: calls.append(1) or len(calls) > 1)
        self.assertTrue(back.cancelled)

    def test_a_capped_run_says_it_is_partial(self):                 # RM30
        for n in "abcd":
            ew.set_rating(self.put("S", f"{n}.jpg", when=NOON), 1)
        with mock.patch.object(M, "CAP", 2):
            _plan, got = self.run_task("cull", folder=self.lib, jpeg_at_or_below=2)
        self.assertGreater(got.moves_unlisted, 0)
        run = runlog.record("cull", {"folder": self.lib}, got)
        plan = R.get("undo").make_plan({"no": run["no"]})
        self.assertTrue(plan.blocked or any(str(got.moves_unlisted) in n
                                            for n in plan.notes), plan.notes)

    def test_a_tag_that_cannot_be_written_is_a_failure(self):       # RM31
        self.put("S", "a.jpg")
        task = R.get("exposure")
        plan = task.make_plan({"folder": self.lib, "under_pct": 0, "over_pct": 0})
        plan.blocked = ""
        plan.rows = [R.Row(what="over", name="a.jpg",
                           source=os.path.join(self.lib, "S", "a.jpg"),
                           data={"verdict": "over", "tag": "overexposed"})]
        nothing = {"sidecar": False, "xmp": False, "windows": False,
                   "errors": ["Permission denied"]}
        with mock.patch.object(tagwrite, "add", return_value=nothing):
            got = task.apply(plan)
        self.assertEqual((got.done, got.failed), (0, 1), got.details)

    def test_tags_only_is_not_moved_aside(self):                    # RM32
        self.assertEqual(history.ACTIONS[("blur", "tagged")], ("Tagged", "photos"))

    def test_a_stopped_run_does_not_say_all_of_it(self):            # OD27
        for n in range(4):
            self.put("In", f"{n}.jpg", when=NOON + dt.timedelta(minutes=n))
        task, calls = R.get("bydate"), []
        plan = task.make_plan({"folder": os.path.join(self.lib, "In"), "into": self.lib})
        got = task.apply(plan, cancelled=lambda: calls.append(1) or len(calls) > 1)
        self.assertTrue(got.cancelled)
        self.assertTrue(any("top" in d for d in got.lines() + got.details),
                        got.details)

    def test_counts_read_as_a_person_says_them(self):               # ND16
        from core.wording import counted
        self.assertEqual(counted("1 file(s) and 12 copy(s)"), "1 file and 12 copies")
        self.assertEqual(counted("2 star, 1 star"), "2 stars, 1 star")
        self.assertEqual(counted("IMG(s)_1.jpg"), "IMG(s)_1.jpg")


if __name__ == "__main__":
    unittest.main()
