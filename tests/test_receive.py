"""Photos arriving from a phone: nothing overwritten, nothing half written."""

import hashlib
import io
import json
import os
import unittest
import urllib.error
import urllib.parse
import urllib.request
from unittest import mock

from app import server as S
from core import receive
from tests.test_server import FIX, Served

A = open(os.path.join(FIX, "aeb1.jpg"), "rb").read()
B = open(os.path.join(FIX, "aeb2.jpg"), "rb").read()


def sha(data):
    return hashlib.sha256(data).hexdigest()


class Uploading(Served):
    def setUp(self):
        super().setUp()
        self.into = os.path.join(self.lib, "From phone")

    def send(self, data, rel="Camera/IMG_1.jpg", into=None, headers=None, **more):
        q = dict(into=self.into if into is None else into, rel=rel, **more)
        r = urllib.request.Request(
            self.base + "api/upload?" + urllib.parse.urlencode(q), data=data,
            headers={"Content-Type": "application/octet-stream", **(headers or {})})
        try:
            with urllib.request.urlopen(r, timeout=20) as f:
                return f.status, json.load(f)
        except urllib.error.HTTPError as e:
            return e.code, json.load(e)

    def files(self):
        return sorted(os.path.relpath(os.path.join(d, n), self.into)
                      for d, _s, names in os.walk(self.into) for n in names)

    def held(self, rel):
        with open(os.path.join(self.into, rel), "rb") as fh:
            return fh.read()

    def test_a_photo_arrives_whole_with_its_date(self):
        code, got = self.send(A, sha256=sha(A), mtime="1600000000.5")
        self.assertEqual((200, "saved", sha(A)), (code, got["status"], got["sha256"]))
        self.assertEqual(A, self.held("Camera/IMG_1.jpg"))
        self.assertEqual(1600000000, int(os.path.getmtime(got["path"])))
        self.assertEqual(["Camera/IMG_1.jpg"], self.files())

    def test_the_same_photo_twice_is_kept_once(self):
        self.send(A)
        self.assertEqual("same", self.send(A)[1]["status"])
        self.assertEqual(["Camera/IMG_1.jpg"], self.files())

    def test_another_photo_with_the_same_name_gets_its_own(self):
        self.send(A)
        got = self.send(B)[1]
        self.assertEqual("Camera/IMG_1_1.jpg", got["rel"])
        self.assertEqual(A, self.held("Camera/IMG_1.jpg"))
        self.assertEqual(B, self.held("Camera/IMG_1_1.jpg"))

    def test_an_edit_on_the_phone_replaces_the_copy_it_sent(self):
        self.send(A)
        self.assertEqual("replaced", self.send(B, replaces=sha(A))[1]["status"])
        self.assertEqual(["Camera/IMG_1.jpg"], self.files())
        self.assertEqual(B, self.held("Camera/IMG_1.jpg"))

    def test_a_copy_changed_here_since_is_not_replaced(self):
        self.send(A)
        self.send(B, replaces=sha(b"what the phone sent before"))
        self.assertEqual(A, self.held("Camera/IMG_1.jpg"))
        self.assertEqual(2, len(self.files()))

    def test_a_copy_sorted_here_since_is_updated_where_it_is(self):
        """The road an edit on the phone takes after the NAS sorted the photo
        by date: it used to come back as a second copy under From phone."""
        from core import moves, runlog
        from app.registry import Result
        first = self.send(A)[1]
        done = Result()
        there = os.path.join(self.lib, "2024", "05", "IMG_1.jpg")
        moves.shift(done, first["path"], there)
        runlog.record("bydate", {}, done)
        renamed = Result()
        last = os.path.join(self.lib, "2024", "05", "Beach.jpg")
        moves.shift(renamed, there, last)
        runlog.record("rename", {}, renamed)
        got = self.send(B, replaces=sha(A))[1]
        self.assertEqual(("replaced", last), (got["status"], got["path"]))
        self.assertEqual("Camera/IMG_1.jpg", got["rel"], "asked for by the same name next time")
        self.assertEqual([], self.files())
        with open(last, "rb") as fh:
            self.assertEqual(B, fh.read())

    def test_a_sorted_copy_changed_since_is_left_alone(self):
        from core import moves, runlog
        from app.registry import Result
        first = self.send(A)[1]
        done = Result()
        there = os.path.join(self.lib, "2024", "IMG_1.jpg")
        moves.shift(done, first["path"], there)
        runlog.record("bydate", {}, done)
        with open(there, "ab") as fh:
            fh.write(b"rated here")
        self.assertEqual("saved", self.send(B, replaces=sha(A))[1]["status"])
        self.assertTrue(os.path.getsize(there) == len(A) + 10)

    def test_a_name_taken_twice_is_not_taken_a_third_time(self):
        self.send(A)
        self.assertEqual("Camera/IMG_1_1.jpg", self.send(B)[1]["rel"])
        again = self.send(B)[1]
        self.assertEqual(("same", "Camera/IMG_1_1.jpg"), (again["status"], again["rel"]))
        self.assertEqual(2, len(self.files()))

    def test_a_damaged_file_is_refused_and_leaves_nothing(self):
        code, got = self.send(A, sha256=sha(B))
        self.assertEqual(409, code)
        self.assertIn("Send it again", got["error"])
        self.assertEqual([], self.files())

    def test_half_a_file_is_not_kept(self):
        with self.assertRaises(receive.Refused):
            receive.take(io.BytesIO(A[:100]), len(A), self.into, "x.jpg")
        self.assertEqual([], self.files())

    def test_a_place_outside_the_folder_is_refused(self):
        for rel in ("../out.jpg", "a/../../out.jpg", "#recycle/a.jpg", "", "/"):
            code, _got = self.send(A, rel=rel)
            self.assertEqual(409, code, rel)
        self.assertFalse(os.path.exists(os.path.join(self.lib, "out.jpg")))

    def test_a_link_out_of_the_folder_is_refused(self):
        os.makedirs(self.into)
        os.symlink(self.raw, os.path.join(self.into, "away"))
        os.makedirs(self.raw, exist_ok=True)
        before = os.listdir(self.raw)
        self.assertEqual(409, self.send(A, rel="away/x.jpg")[0])
        self.assertEqual(before, os.listdir(self.raw))

    def test_only_photos_videos_and_what_travels_with_them(self):
        for rel in ("run.sh", "page.html", "x.py", "noext"):
            self.assertEqual(409, self.send(b"x", rel=rel)[0], rel)
        for rel in ("a.RW2", "a.xmp", "a.mp4", "a.HEIC", "a.THM"):
            self.assertEqual(200, self.send(b"x", rel=rel)[0], rel)

    def test_outside_the_allowed_folders(self):
        S.ALLOWED_ROOTS.append(os.path.realpath(self.raw))
        self.assertEqual(403, self.send(A)[0])
        self.assertFalse(os.path.exists(self.into))

    def test_a_full_disk_is_said_and_not_filled(self):
        with mock.patch.object(receive.shutil, "disk_usage",
                               return_value=mock.Mock(free=1000)):
            code, got = self.send(A)
        self.assertEqual(409, code)
        self.assertIn("too full", got["error"])

    def test_the_password_is_asked_for_before_anything_is_written(self):
        with mock.patch.dict(os.environ, {"PM_PASSWORD": "word"}):
            with self.assertRaises((urllib.error.HTTPError, OSError,
                                    AssertionError)):
                code, _got = self.send(A)
                self.assertEqual(200, code)
        self.assertFalse(os.path.exists(self.into))

    def test_what_is_here_already_is_told_by_fingerprint(self):
        self.send(A)
        r = urllib.request.Request(
            self.base + "api/upload/have", data=json.dumps({
                "into": self.into, "files": [
                    {"rel": "Camera/IMG_1.jpg", "size": len(A)},
                    {"rel": "Camera/IMG_2.jpg", "size": len(A)},
                    {"rel": "Camera/IMG_1.jpg", "size": 3},
                    {"rel": "../x.jpg", "size": 3}, "junk"]}).encode())
        with urllib.request.urlopen(r) as f:
            self.assertEqual({"Camera/IMG_1.jpg": sha(A)}, json.load(f)["have"])

    def test_a_client_is_told_this_server_takes_uploads(self):
        self.assertIn("upload", self.get("api/client")["can"])


if __name__ == "__main__":
    unittest.main()
