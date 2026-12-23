"""A copy is on the disk before its original goes.

A finished write sits in memory for up to half a minute. These check the order
of things, which is all a test can: nobody can pull the plug from here.
"""

import errno
import os
import shutil
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from app.registry import Result                # noqa: E402
from core import moves, replace as RP          # noqa: E402

FIX = os.path.join(os.path.dirname(__file__), "fixtures", "plain.jpg")


class BeforeTheOriginalGoes(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix="on-disk-")
        self.folder = os.path.join(self.dir, "from")
        os.makedirs(self.folder)
        self.src = os.path.join(self.folder, "a.jpg")
        shutil.copy(FIX, self.src)
        self.dst = os.path.join(self.dir, "to", "a.jpg")
        os.makedirs(os.path.dirname(self.dst))
        self.did = []
        fsync, remove, replace, unlink = os.fsync, os.remove, os.replace, os.unlink

        def forced(fd):
            self.did.append("forced")
            return fsync(fd)

        def noted(real, word):
            def inner(*a, **k):
                self.did.append(word)
                return real(*a, **k)
            return inner

        def rename(src, dst, *a, **k):
            raise OSError(errno.EXDEV, "another drive")
        for name, fake in (("fsync", forced), ("rename", rename),
                           ("remove", noted(remove, "gone")),
                           ("unlink", noted(unlink, "gone")),
                           ("replace", noted(replace, "replaced"))):
            patch = mock.patch(f"os.{name}", fake)
            patch.start()
            self.addCleanup(patch.stop)
        self.addCleanup(shutil.rmtree, self.dir, ignore_errors=True)

    def before(self, word):
        self.assertIn(word, self.did)
        self.assertIn("forced", self.did[:self.did.index(word)], self.did)

    def test_a_photo_moved_to_another_drive(self):
        moves.shift(Result(), self.src, self.dst)
        self.before("gone")
        self.assertFalse(os.path.exists(self.src))

    def test_a_folder_moved_to_another_drive(self):
        moves.shift(Result(), self.folder, os.path.join(self.dir, "to", "from"))
        self.before("gone")
        self.assertFalse(os.path.exists(self.folder))

    def test_a_move_put_back_from_another_drive(self):
        moves.put_back([[self.dst, self.src]], Result())
        self.before("gone")
        self.assertTrue(os.path.exists(self.dst))

    def test_a_copy_and_a_photo_written_over(self):
        moves.copy_whole(self.src, self.dst)
        self.before("replaced")
        self.did.clear()
        RP.write_over(self.src, b"new", ".tmp")
        self.before("replaced")

    def test_a_disk_that_fails_keeps_the_original(self):
        with mock.patch("os.fsync", side_effect=OSError(errno.EIO, "disk error")):
            with self.assertRaises(OSError):
                moves.shift(Result(), self.src, self.dst)
            with self.assertRaises(OSError):
                RP.write_over(self.src, b"new", ".tmp")
        self.assertFalse(os.path.exists(self.dst))
        with open(self.src, "rb") as now, open(FIX, "rb") as was:
            self.assertEqual(now.read(), was.read())

    def test_a_drive_that_cannot_be_asked_still_works(self):
        with mock.patch("os.fsync", side_effect=OSError(errno.EINVAL, "no")):
            moves.shift(Result(), self.src, self.dst)
        self.assertTrue(os.path.exists(self.dst))
        self.assertFalse(os.path.exists(self.src))

    def test_a_read_only_copy_is_forced_the_windows_way_and_stays_read_only(self):
        os.chmod(self.src, 0o444)
        with mock.patch.object(RP, "_on_windows", lambda: True):
            RP.copy_kept(self.src, self.dst)
        self.assertIn("forced", self.did)
        self.assertEqual(os.stat(self.dst).st_mode & 0o777, 0o444)
        self.assertEqual(os.stat(self.dst).st_mtime_ns, os.stat(self.src).st_mtime_ns)


if __name__ == "__main__":
    unittest.main()
