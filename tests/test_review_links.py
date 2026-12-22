"""Review and Maintain tools seen from the tool after them: what the second
audit (R2M, 2026-12-22) found left over."""

import os
import shutil
import tempfile
import unittest
from unittest import mock

import app.tasks                                        # noqa: F401
from app import cli
from app import registry as R
from core import exifwrite, find, moves, reclaimed, runlog, settings
from core import cleanup as C
from core import duplicates as D

FIX = os.path.join(os.path.dirname(__file__), "fixtures")


class _Library(unittest.TestCase):
    def setUp(self):
        self.dir = os.path.realpath(tempfile.mkdtemp(prefix="reviewlinks-"))
        self.addCleanup(shutil.rmtree, self.dir, True)
        env = mock.patch.dict(os.environ, {"PM_DATA": os.path.join(self.dir, "data")})
        env.start()
        self.addCleanup(env.stop)
        self.lib = os.path.join(self.dir, "lib")
        os.makedirs(self.lib)
        os.makedirs(os.environ["PM_DATA"])
        settings.save({"library": self.lib})

    def put(self, name, src="plain.jpg", stars=None, body=None):
        path = os.path.join(self.lib, name)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        if body is not None:
            with open(path, "wb") as fh:
                fh.write(body)
        else:
            shutil.copy(os.path.join(FIX, src), path)
        if stars:
            exifwrite.set_rating(path, stars)
        return path

    def go(self, name, record=False, **opts):
        task = R.get(name)
        plan = task.make_plan(opts)
        self.assertFalse(plan.blocked, plan.blocked)
        got = task.apply(plan)
        if record:
            return runlog.record(name, plan.opts, got)
        return got

    def inside(self):
        return sorted(os.path.relpath(os.path.join(t, n), self.lib)
                      for t, _d, names in os.walk(self.lib) for n in names)


class PuttingAside(_Library):
    def test_a_raw_beside_its_photo_goes_with_the_cull(self):
        self.put("A/x.jpg", stars=1)
        self.put("A/x.arw", body=b"raw")
        self.go("cull", folder=self.lib, raw_at_or_below=2)
        self.assertEqual(["A/x.jpg", "_Culled/A/x.arw"], self.inside())

    def test_not_while_another_photo_of_that_name_stays(self):
        self.put("A/x.jpg", stars=1)
        self.put("A/x.png", src="plain.jpg")
        self.put("A/x.arw", body=b"raw")
        p = R.get("cull").make_plan({"folder": self.lib, "raw_at_or_below": 2})
        self.assertEqual([], p.rows)

    def test_no_pile_inside_a_pile(self):
        self.put("_Culled/A/x.jpg", stars=1)
        pile = os.path.join(self.lib, "_Culled", "A")
        for name, opts in (("cull", {"jpeg_at_or_below": 2}), ("thin", {}),
                           ("blur", {"do": "aside"})):
            p = R.get(name).make_plan({"folder": pile, **opts})
            self.assertIn("already moved aside", p.blocked, name)

    def test_blurry_by_share_does_not_creep(self):
        self.put("A/n0.jpg")
        scores = {f"n{i}.jpg": s for i, s in
                  enumerate((10, 20, 30, 60, 100, 100, 100))}
        for name in scores:
            self.put(f"A/{name}", body=name.encode())
        with mock.patch("app.tasks.blur.sharpness",
                        side_effect=lambda p: scores[os.path.basename(p)]):
            opts = dict(folder=self.lib, do="aside", below=0, of_shoot=60)
            first = self.go("blur", **opts)
            again = R.get("blur").make_plan(opts)
        self.assertEqual(3, first.done)
        self.assertEqual([], again.rows)

    def test_brackets_tagged_once(self):
        folder = os.path.join(self.lib, "B")
        os.makedirs(folder)
        for name in os.listdir(FIX):
            if name.startswith("bracket") and name.endswith(".jpg"):
                shutil.copy(os.path.join(FIX, name), folder)
        opts = dict(folder=folder, tag="bracket")
        p = R.get("brackets").make_plan(opts)
        if not p.rows:
            self.skipTest("no bracket fixtures")
        self.go("brackets", **opts)
        self.assertEqual([], R.get("brackets").make_plan(opts).rows)


class PuttingBack(_Library):
    def test_an_old_run_does_not_take_a_newer_file(self):
        made = [["/a/x.jpg", "/p/x.jpg"]]
        later = [{"no": 7, "moves": [["/b/x.jpg", "/p/x.jpg"]]}]
        self.assertIn("#7", moves.taken_since(made, later)[0])
        back_and_again = [{"no": 7, "moves": [["/p/x.jpg", "/a/x.jpg"]]},
                          {"no": 8, "moves": [["/a/x.jpg", "/p/x.jpg"]]}]
        self.assertEqual({}, moves.taken_since(made, back_and_again))

    def test_by_way_of_the_tool(self):
        self.put("A/x.jpg", stars=1)
        old = self.go("cull", record=True, folder=self.lib, jpeg_at_or_below=1)
        shutil.rmtree(os.path.join(self.lib, "_Culled"))
        other = self.put("A/x.jpg", src="phone_doha.jpg", stars=1)
        self.go("cull", record=True, folder=self.lib, jpeg_at_or_below=1)
        p = R.get("undo").make_plan({"no": old["no"]})
        self.assertEqual([], p.rows)
        R.get("undo").apply(p)
        self.assertFalse(os.path.exists(other))

    def test_a_link_comes_back(self):
        real = self.put("B/real.jpg")
        link = os.path.join(self.lib, "A", "x.jpg")
        os.makedirs(os.path.dirname(link))
        os.symlink(os.path.relpath(real, os.path.dirname(link)), link)
        got = R.Result()
        moves.shift(got, link, os.path.join(self.lib, "_Culled", "A", "x.jpg"))
        moves.shift(got, real, os.path.join(self.lib, "C", "real.jpg"))
        moves.put_back(got.moves)
        self.assertTrue(os.path.islink(link))
        self.assertTrue(os.path.exists(link))

    def test_a_number_history_does_not_have(self):
        p = R.get("undo").make_plan({"no": 999})
        self.assertIn("no run #999", p.blocked)

    def test_put_back_is_not_aside_any_more(self):
        self.put("A/x.jpg", stars=1)
        run = self.go("cull", record=True, folder=self.lib, jpeg_at_or_below=1)
        self.assertGreater(reclaimed.summary()["aside"], 0)
        self.go("undo", record=True, no=run["no"])
        self.assertEqual(0, reclaimed.summary()["aside"])


class TheRest(_Library):
    def test_a_pile_whose_box_is_off_is_not_deleted_with_another(self):
        self.put("_Culled/A/_NoLocation/x.jpg")
        self.assertEqual(os.path.join("A", "_NoLocation"),
                         C.holds_other(os.path.join(self.lib, "_Culled"), ["culled"]))
        p = R.get("cleanup").make_plan({"folder": self.lib, "culled": True,
                                        "nolocation": False, "older_than": 0,
                                        "recycle": False})
        self.assertNotIn("culled", [r.what for r in p.rows])
        self.assertIn("box is off", " ".join(w for _p, w in p.skipped))

    def test_the_filed_copy_beats_the_one_in_the_inbox(self):
        inbox = os.path.join(self.lib, "Inbox")
        old = self.put("Inbox/x.jpg")
        os.utime(old, (1, 1))
        filed = self.put("2024/x.jpg")
        settings.save({"library": self.lib, "inbox": inbox})
        got = D.find([old, filed])
        self.assertEqual(filed, got.groups[0].keep.path)

    def test_a_tag_with_a_comma_in_it(self):
        self.assertEqual({"bride, groom"},
                         find._wanted_of(("Bride", "Groom"), {"bride, groom"}))
        self.assertEqual({"bride", "groom"},
                         find._wanted_of(("Bride", "Groom"), {"bride"}))

    def test_refused_is_not_success(self):
        with mock.patch("builtins.print"):
            self.put("A/x.jpg")
            code = cli.main(["delfolder", "--folder",
                             os.path.join(self.lib, "A"), "--apply"])
        self.assertEqual(1, code, "no Recycle Bin here, so nothing could be deleted")


if __name__ == "__main__":
    unittest.main()
