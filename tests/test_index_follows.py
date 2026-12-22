"""What Photos shows is what is on the disk, the moment a write is done.

The December 2026 audit found it minutes behind (LB3, LT3, LT4, LT5, NP3): a star
set in the viewer waited for the next walk of the library, and a photo then moved
kept its old stars for good.
"""

import os
import shutil
import sys
import tempfile
import unittest
from unittest import mock

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)

import app.tasks                                    # noqa: E402,F401
from app import registry as R, server as SRV        # noqa: E402
from core import (browse as B, catalogue as C, exifwrite as ew, filesops as F,  # noqa: E402
                  find, quickedit as Q, settings as S)

FIX = os.path.join(ROOT, "tests", "fixtures")


class Follows(unittest.TestCase):
    def setUp(self):
        self.dir = os.path.realpath(tempfile.mkdtemp(prefix="follow-"))
        self._was = os.environ.get("PM_DATA")
        os.environ["PM_DATA"] = os.path.join(self.dir, "data")
        S.forget()
        C.forget_all()
        self.share = os.path.join(self.dir, "share")
        self.lib = os.path.join(self.share, "Photos")
        os.makedirs(os.path.join(self.share, "#recycle"))
        for folder in ("A", "B"):
            os.makedirs(os.path.join(self.lib, folder))
            for n in range(3):
                shutil.copy(os.path.join(FIX, "plain.jpg"),
                            os.path.join(self.lib, folder, f"{folder}{n}.jpg"))
        S.save({"library": self.lib})
        self.cat = C.shared()
        self.cat.refresh([self.lib])
        self.one = os.path.join(self.lib, "A", "A0.jpg")

    def tearDown(self):
        if self.cat._saving is not None:
            self.cat._saving.cancel()
        C.forget_all()
        if self._was is None:
            os.environ.pop("PM_DATA", None)
        else:
            os.environ["PM_DATA"] = self._was
        S.forget()
        shutil.rmtree(self.dir, ignore_errors=True)

    def shown(self, ask=None, **asks):
        ask = find.Ask(**asks) if asks else ask
        return {os.path.relpath(p, self.lib).replace(os.sep, "/")
                for _k, p in B.matching(self.cat, ask)}

    def disk_and_index_agree(self):
        """No pass may be needed: a fresh index says what this one says."""
        fresh = C.Catalogue("")
        fresh.refresh([self.lib])
        self.assertEqual(set(self.cat.files), set(fresh.files))
        for path, e in fresh.files.items():
            for field in ("stars", "colour", "tags", "lat"):
                self.assertEqual(self.cat.files[path][C._AT[field]],
                                 e[C._AT[field]], f"{field} of {path}")

    def test_every_edit_in_the_viewer(self):
        changes = self.cat.changes
        Q.set_stars(self.one, 5)
        self.assertEqual(self.shown(stars_from=5), {"A/A0.jpg"})
        self.assertGreater(self.cat.changes, changes, "an open page asks for this")
        Q.set_colour(self.one, "red")
        self.assertEqual(self.shown(colour="red"), {"A/A0.jpg"})
        Q.add_tag(self.one, "giraffe")
        self.assertEqual(self.shown(tags=("giraffe",)), {"A/A0.jpg"})
        Q.remove_tag(self.one, "giraffe")
        self.assertEqual(self.shown(tags=("giraffe",)), set())
        ew.write_gps(self.one, 25.5, 51.5)
        C.changed([self.one])
        self.assertEqual(self.shown(located="yes"), {"A/A0.jpg"})
        Q.unlocate(self.one)
        self.assertEqual(self.shown(located="yes"), set())
        self.disk_and_index_agree()

    def test_delete_and_its_undo(self):
        got = Q.delete(self.one)
        self.assertNotIn("A/A0.jpg", self.shown())
        Q.undo(got["moves"])
        self.assertIn("A/A0.jpg", self.shown())
        got = F.delete([self.one])
        self.assertNotIn("A/A0.jpg", self.shown())
        F.undo(got["moves"])
        self.assertIn("A/A0.jpg", self.shown())
        self.disk_and_index_agree()

    def test_a_photo_marked_behind_the_index_and_then_moved(self):
        ew.write_rating(self.one, 5)             # Lightroom, say: nobody told us
        F.run(F.gather([os.path.join(self.lib, "A")], os.path.join(self.lib, "B")),
              move=True)
        self.assertEqual(self.shown(stars_from=5), {"B/A/A0.jpg"})
        F.rename(os.path.join(self.lib, "B", "A", "A1.jpg"), "new.jpg")
        self.assertIn("B/A/new.jpg", self.shown())
        self.disk_and_index_agree()

    def test_moving_a_photo_already_read_opens_nothing(self):
        with mock.patch.object(C, "_read_entry", side_effect=AssertionError("read")):
            F.run(F.gather([self.one], os.path.join(self.lib, "B")), move=True)
        self.assertIn("B/A0.jpg", self.shown())

    def run_job(self, name, **opts):
        job = SRV.Job(R.get(name), raw=opts)
        job.look()
        self.assertFalse(job.plan.blocked, job.plan.blocked)
        job.run()
        self.assertFalse(job.error, job.error)
        return job

    def test_a_run_that_moves_files(self):
        for n in range(3):
            ew.write_rating(os.path.join(self.lib, "A", f"A{n}.jpg"), 1)
        self.cat.refresh([self.lib])
        job = self.run_job("cull", folder=self.lib, jpeg_at_or_below=2,
                           raw_at_or_below=-1)
        self.assertEqual(job.result.done, 3)
        self.assertEqual(self.shown(), {f"B/B{n}.jpg" for n in range(3)},
                         "a photo put aside has left the grid")
        from core import moves
        done = moves.put_back(job.result.moves)
        self.assertEqual(done["failed"], 0)
        C.changed(moves=[[now, was] for was, now in job.result.moves])
        self.assertEqual(len(self.shown()), 6)
        self.disk_and_index_agree()

    def test_a_pressed_run_is_looked_at_now(self):
        SRV.INDEX_DUE.clear()
        SRV.INDEX_NUDGE.clear()
        self.addCleanup(SRV.INDEX_DUE.clear)
        self.addCleanup(SRV.INDEX_NUDGE.clear)
        SRV.run_then_look(mock.Mock())
        self.assertTrue(SRV.INDEX_DUE.is_set() and SRV.INDEX_NUDGE.is_set())

    def test_a_burst_of_stars_is_one_save(self):
        with mock.patch.object(self.cat, "save") as save:
            for n in (1, 2, 3, 4):
                Q.set_stars(self.one, n)
            save.assert_not_called()
            self.cat._saving.cancel()
            self.cat._save_now()
            save.assert_called_once()

    def test_a_kept_search_for_unrated_photos_stays_one(self):
        """Nought stars was dropped as if it were an empty box."""
        Q.set_stars(self.one, 5)
        find.keep("Not rated", find.Ask(stars_to=0))
        self.assertEqual(len(self.shown(B.album_ask("kept:Not rated"))), 5)
        ask = {a["key"]: a["ask"] for a in B.albums(self.cat)}
        self.assertEqual(ask["unrated"], {"stars_to": 0})
        self.assertEqual(find._clean(find.Ask()), {})

    def test_an_album_narrowed(self):
        Q.set_stars(self.one, 5)
        Q.add_tag(self.one, "travel")
        Q.add_tag(os.path.join(self.lib, "A", "A1.jpg"), "travel")
        self.assertEqual(self.shown(B.within_album("tag:travel")),
                         {"A/A0.jpg", "A/A1.jpg"})
        self.assertEqual(self.shown(B.within_album("tag:travel",
                                                   find.Ask(stars_from=5))),
                         {"A/A0.jpg"})
        self.assertEqual(self.shown(B.within_album("tag:travel",
                                                   find.Ask(name="A1"))),
                         {"A/A1.jpg"})


if __name__ == "__main__":
    unittest.main()
