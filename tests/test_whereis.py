"""Asking the server what of a card it has, after the photos have moved on."""

import json
import os
import shutil
import urllib.error
import urllib.request
from unittest import mock

from core import exifwrite, photo, whereis
from tests.test_server import FIX, Served

A = os.path.join(FIX, "aeb1.jpg")
B = os.path.join(FIX, "aeb2.jpg")


class Asking(Served):
    def setUp(self):
        super().setUp()
        for one in os.listdir(self.lib):        # it holds these photos already
            shutil.rmtree(os.path.join(self.lib, one))
        whereis.forget()
        self.addCleanup(whereis.forget)

    def put(self, rel, source=A):
        to = os.path.join(self.lib, *rel.split("/"))
        os.makedirs(os.path.dirname(to), exist_ok=True)
        shutil.copyfile(source, to)
        whereis.forget()
        return to

    def ask(self, name="DSC_0001.JPG", size=None, **more):
        one = dict(name=name, size=os.path.getsize(A) if size is None else size, **more)
        return whereis.known([one], [self.lib])[0]

    def taken(self, path=A):
        cap = photo.read_capture(path)
        return dict(taken=cap.taken.strftime("%Y-%m-%d %H:%M:%S"), camera=cap.model or "")

    def test_a_photo_sorted_and_renamed_is_known_by_its_bytes(self):
        at = self.put("2026/12/Riyadh 14.jpg")
        self.assertEqual({whereis.quick(A): at}, self.ask()["prints"])

    def test_a_photo_that_is_not_here(self):
        self.put("2026/12/other.jpg", B)
        got = self.ask()
        self.assertNotIn(whereis.quick(A), got["prints"])
        self.assertFalse(got["named"])

    def test_a_culled_photo_does_not_come_back(self):
        self.put("2026/_Culled/x.jpg")
        self.assertIn(whereis.quick(A), self.ask()["prints"])

    def test_a_deleted_photo_is_not_counted_as_here(self):
        self.put("#recycle/DSC_0001.JPG")
        self.assertEqual({"prints": {}, "named": False, "shot": ""}, self.ask())

    def test_a_photo_rated_since_is_known_by_its_shot(self):
        at = self.put("2026/12/2026-12-20_DSC_0001_1.jpg")
        exifwrite.write_rating(at, 5)
        with open(at, "rb") as one, open(A, "rb") as two:
            self.assertNotEqual(one.read(), two.read())
        whereis.forget()
        first = self.ask("DSC_0001.jpg")
        self.assertNotIn(whereis.quick(A), first["prints"])
        self.assertTrue(first["named"])
        self.assertEqual(at, self.ask("DSC_0001.jpg", **self.taken())["shot"])

    def test_the_counter_starting_again_is_another_photo(self):
        self.put("2026/12/DSC_0001.jpg", B)
        when = self.taken()
        when["taken"] = "2031-01-01 10:00:00"
        got = self.ask("DSC_0001.jpg", **when)
        self.assertTrue(got["named"])
        self.assertEqual("", got["shot"])

    def test_another_camera_at_the_same_moment(self):
        self.put("DSC_0001.jpg")
        self.assertEqual("", self.ask("DSC_0001.jpg", taken=self.taken()["taken"],
                                      camera="Somebody else's")["shot"])

    def test_an_export_of_the_shot_is_not_the_shot(self):
        self.put("Developed/DSC_0001.jpg")
        size = os.path.getsize(A) + whereis.WORDS + 1
        self.assertEqual("", self.ask("DSC_0001.jpg", size=size, **self.taken())["shot"])

    def test_a_longer_number_is_another_name(self):
        self.put("DSC_00012.jpg", B)
        self.assertFalse(self.ask("DSC_0001.jpg")["named"])

    def test_many_files_of_one_size_are_not_all_read(self):
        for n in range(40):
            self.put(f"raw/X{n:04}.jpg")
        at = self.put("raw/DSC_0001.jpg")
        read = []
        with mock.patch.object(whereis, "_print_of",
                               side_effect=lambda p: read.append(p) or p):
            self.ask("DSC_0001.jpg")
        self.assertEqual(at, read[0])
        self.assertEqual(whereis.STRANGERS + 1, len(read))

    def test_quick_reads_both_ends(self):
        path = os.path.join(self.lib, "long.mp4")
        seen = set()
        for at in (None, 0, 3 * whereis.EDGE - 1):
            data = bytearray(3 * whereis.EDGE)
            if at is not None:
                data[at] = 1
            with open(path, "wb") as fh:
                fh.write(data)
            seen.add(whereis.quick(path))
        self.assertEqual(3, len(seen))

    def test_over_the_wire_and_only_where_the_page_may_look(self):
        at = self.put("a/b.jpg")

        def post(into, **more):
            r = urllib.request.Request(
                self.base + "api/upload/known", headers={"Content-Type": "application/json"},
                data=json.dumps({"into": into, **more, "files": [
                    {"name": "b.jpg", "size": os.path.getsize(A)}, "nonsense"]}).encode())
            with urllib.request.urlopen(r, timeout=20) as f:
                return json.load(f)["files"]
        got = post(self.lib)
        moved = os.path.join(self.lib, "c.jpg")
        os.rename(at, moved)
        self.assertEqual({}, post(self.lib)[0]["prints"], "an old listing")
        self.assertEqual({whereis.quick(A): moved},
                         post(self.lib, fresh=True)[0]["prints"])
        os.rename(moved, at)
        self.assertEqual({whereis.quick(A): at}, got[0]["prints"])
        self.assertEqual(2, len(got))
        with self.assertRaises(urllib.error.HTTPError) as no:
            post(os.path.abspath(os.sep + "etc"))
        self.assertEqual(403, no.exception.code)
        no.exception.close()
