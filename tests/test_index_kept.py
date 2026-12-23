"""What the index keeps when a pass goes wrong, and what it writes to disk.

An index is only a copy of what the photos say, so losing it breaks nothing.
But a photograph missing from it is missing from Photos, which looks exactly
like a photograph that was deleted.
"""

import json
import os
import shutil
import sys
import tempfile
import time
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from core import catalogue as C                # noqa: E402
from core import facts, jpegseg, store         # noqa: E402
from core import settings as S                 # noqa: E402

FIX = os.path.join(os.path.dirname(__file__), "fixtures")


class Kept(unittest.TestCase):
    def setUp(self):
        self._was = os.environ.get("PM_DATA")
        self.dir = tempfile.mkdtemp(prefix="index-kept-")
        self.data = os.path.join(self.dir, "data")
        os.environ["PM_DATA"] = self.data
        S.forget()
        C.forget_all()
        self.lib = os.path.join(self.dir, "Photos")
        for folder in ("A", "B", "C"):
            os.makedirs(os.path.join(self.lib, folder))
            for n in range(30):
                shutil.copy(os.path.join(FIX, "rated.jpg"),
                            os.path.join(self.lib, folder, f"{folder}{n:02}.jpg"))
        S.save({"library": self.lib})
        self.cat = C.shared()

    def tearDown(self):
        if self.cat._saving is not None:
            self.cat._saving.cancel()
        facts.flush()
        C.forget_all()
        if self._was is None:
            os.environ.pop("PM_DATA", None)
        else:
            os.environ["PM_DATA"] = self._was
        S.forget()
        shutil.rmtree(self.dir, ignore_errors=True)

    def on_disk(self, name="catalogue.json") -> dict:
        with open(os.path.join(self.data, name), encoding="utf-8") as fh:
            return json.load(fh)["files"]

    def closed(self, folder, exc=PermissionError(13, "Permission denied")):
        """os.scandir, with one folder that will not open."""
        real = os.scandir

        def scandir(path="."):
            if str(path) == folder:
                exc.filename = folder
                raise exc
            return real(path)
        return mock.patch("os.scandir", scandir)


class AFolderThatWillNotOpen(Kept):
    def test_its_photos_stay_and_it_is_named(self):
        self.cat.refresh([self.lib])
        b = os.path.join(self.lib, "B")
        with self.closed(b):
            out = self.cat.refresh([self.lib])
        self.assertEqual((out["photos"], out["gone"]), (90, 0))
        self.assertEqual([f["path"] for f in self.cat.state()["unread_folders"]], [b])
        from app.tasks import checklist
        self.assertIn(b, checklist._index_line()[2])
        self.cat.refresh([self.lib])
        self.assertEqual(self.cat.state()["unread_folders"], [])

    def test_a_folder_really_deleted_still_goes(self):
        self.cat.refresh([self.lib])
        shutil.rmtree(os.path.join(self.lib, "B"))
        out = self.cat.refresh([self.lib])
        self.assertEqual((out["photos"], out["gone"]), (60, 30))

    def test_and_so_does_one_deleted_while_the_walk_was_on_its_way(self):
        self.cat.refresh([self.lib])
        b = os.path.join(self.lib, "B")
        real = os.scandir

        def scandir(path="."):
            if str(path) == b:
                shutil.rmtree(b)
            return real(path)
        with mock.patch("os.scandir", scandir):
            out = self.cat.refresh([self.lib])
        self.assertEqual(out["photos"], 60)
        self.assertEqual(self.cat.state()["unread_folders"], [])

    def test_a_folder_put_aside_does_not_come_back_through_it(self):
        self.cat.refresh([self.lib])
        with self.closed(self.lib), \
                mock.patch.object(self.cat, "_belongs", lambda: (
                    lambda p: os.sep + "C" + os.sep not in p)):
            out = self.cat.refresh([self.lib])
        self.assertEqual(out["photos"], 60)

    def test_one_file_that_will_not_say_stays_too(self):
        self.cat.refresh([self.lib])
        one = os.path.join(self.lib, "A", "A03.jpg")
        real = os.stat

        def stat(path, *a, **k):
            if path == one:
                raise OSError(5, "Input/output error", one)
            return real(path, *a, **k)
        with mock.patch("os.stat", stat):
            out = self.cat.refresh([self.lib])
        self.assertEqual(out["photos"], 90)
        self.assertEqual(self.cat.state()["unreadable"], 1)


class APassThatIsStopped(Kept):
    def stop_at(self, count):
        return lambda n, _total, _name: self.cat.stop() if n >= count else None

    def test_the_rest_of_the_library_stays(self):
        self.cat.refresh([self.lib])
        out = self.cat.refresh([self.lib], progress=self.stop_at(25))
        self.assertTrue(out["stopped"])
        self.assertEqual((out["photos"], out["gone"]), (90, 0))
        self.assertTrue(self.cat.stale, "the rest is still owed a look")

    def test_a_move_made_meanwhile_is_not_undone(self):
        self.cat.refresh([self.lib])
        was = os.path.join(self.lib, "C", "C29.jpg")
        now = os.path.join(self.lib, "C", "moved.jpg")

        def progress(n, _total, _name):
            if n == 25:
                os.rename(was, now)
                self.cat.followed(moves=[(was, now)])
                self.cat.stop()
        self.cat.refresh([self.lib], progress=progress)
        self.assertIn(now, self.cat.files)
        self.assertNotIn(was, self.cat.files)

    def test_a_first_pass_writes_down_what_it_has_learned_on_the_way(self):
        held = []

        def progress(n, _total, _name):
            if n == 75:
                until = time.time() + 5
                while time.time() < until and not os.path.exists(
                        os.path.join(self.data, "facts.json")):
                    time.sleep(0.01)
                held.append(len(self.on_disk("facts.json")))
        with mock.patch.object(C, "SAVE_PART", 0.0), \
                mock.patch.object(facts, "SAVE_AFTER", 0.01):
            self.cat.refresh([self.lib], progress=progress)
        self.assertGreaterEqual(held[0], 24)


class RereadLibrary(Kept):
    def opened(self, **how) -> int:
        with mock.patch.object(jpegseg, "open", create=True, wraps=open) as opens:
            self.cat.refresh([self.lib], **how)
        return opens.call_count

    def test_it_opens_every_photo_and_the_ordinary_pass_none(self):
        self.cat.refresh([self.lib])
        self.assertEqual(self.opened(), 0)
        self.assertGreaterEqual(self.opened(deep=True), 90)


class WritingIt(Kept):
    def test_many_changes_are_one_write(self):
        self.cat.refresh([self.lib])
        with mock.patch.object(self.cat, "_save", wraps=self.cat._save) as save:
            for n in range(20):
                self.cat.reread([os.path.join(self.lib, "A", f"A{n:02}.jpg")])
            self.assertEqual(save.call_count, 0)
            self.assertTrue(C.flush())
            self.assertEqual(save.call_count, 1)
            self.assertFalse(C.flush(), "nothing new, nothing to write")

    def test_quitting_the_windows_program_writes_it(self):
        self.cat.refresh([self.lib])
        one = os.path.join(self.lib, "A", "A00.jpg")
        os.remove(one)
        self.cat.reread([one])
        self.assertIn(one, self.on_disk())
        from core import desktop
        with mock.patch("os._exit"), \
                mock.patch.object(desktop, "data_home", lambda *a: self.dir):
            desktop.quit()
        self.assertNotIn(one, self.on_disk())

    def test_the_rows_read_back_as_they_were(self):
        where = os.path.join(self.dir, "rows.json")
        for many in (0, 1, 3, 4, 7):
            rows = {f"/a/\u00e9 \"{n}\".jpg": [n, None, "x,}{", 1.5]
                    for n in range(many)}
            with mock.patch.object(store, "ROWS_AT_ONCE", 3), \
                    open(where, "w", encoding="utf-8") as fh:
                store.write_rows(fh, {"v": 2, "roots": ["/a"]}, "files", rows)
            with open(where, encoding="utf-8") as fh:
                self.assertEqual(json.load(fh),
                                 {"v": 2, "roots": ["/a"], "files": rows})


if __name__ == "__main__":
    unittest.main()
