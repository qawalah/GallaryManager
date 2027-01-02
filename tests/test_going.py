"""What the server says it is doing besides the runs, and what its disk does."""

import json
import os
import threading
import time
import unittest
import urllib.parse
import urllib.request

from core import going
from tests.test_receive import A, B, sha
from tests.test_server import Served


class APhoneSending(Served):
    def setUp(self):
        super().setUp()
        going._SENDING.clear()
        self.into = os.path.join(self.lib, "From phone")

    def call(self, path, data, device="Pixel%209%20Pro"):
        r = urllib.request.Request(self.base + path, data=data,
                                   headers={"X-PM-Device": device} if device else {})
        try:
            with urllib.request.urlopen(r, timeout=20) as f:
                return f.status, json.load(f)
        except urllib.error.HTTPError as e:
            return e.code, json.load(e)

    def upload(self, data, rel, device="Pixel%209%20Pro", **more):
        return self.call("api/upload?" + urllib.parse.urlencode(
            dict(into=self.into, rel=rel, **more)), data, device)

    def says(self, **more):
        return self.call("api/sending", json.dumps(dict(
            {"batch": "b1", "into": self.into, "what": "Camera photos"}, **more)).encode())

    def sending(self):
        return [d for d in self.get("api/jobs")["doing"] if d["kind"] == "sending"]

    def test_the_page_is_told_how_far_the_phone_is(self):
        self.assertEqual(200, self.says(done=181, total=422, bytes=10, all=100)[0])
        self.upload(A, "Inbox/A7C05192.ARW", batch="b1", sha256=sha(A))
        self.says(done=182, total=422, bytes=10 + len(A), all=9999)
        one, = self.sending()
        self.assertEqual(("Pixel 9 Pro", "Camera photos", 182, 422, "A7C05192.ARW"),
                         (one["device"], one["what"], one["done"], one["total"], one["now"]))
        self.assertEqual((len(A), 1), (one["came"], one["saved"]))

    def test_an_app_that_says_nothing_is_shown_by_what_lands(self):
        self.upload(A, "a.jpg", device="")
        self.upload(A, "a.jpg", device="")
        self.upload(B, "b.jpg", device="")
        one, = self.sending()
        self.assertEqual((3, 0, 2, 1, ""), (one["done"], one["total"], one["saved"],
                                            one["same"], one["device"]))

    def test_the_end_is_told_and_then_it_is_not_going_on(self):
        from app import server
        self.says(done=1, total=2)
        self.assertEqual(1, server.work_in_flight())
        self.says(done=2, total=2, over=True, sent=1, same=1, failed=0)
        self.assertEqual(0, server.work_in_flight())
        got = self.get("api/jobs")
        self.assertEqual([], [d for d in got["doing"] if d["kind"] == "sending"])
        self.assertEqual((1, 1, ""), tuple(got["sent"][0][k] for k in ("saved", "same", "why")))

    def test_a_phone_that_stopped_answering_is_not_shown_for_ever(self):
        self.says(done=1, total=9)
        going._SENDING["b1"].heard -= going.QUIET + 1
        self.assertEqual([], self.sending())
        self.assertEqual("lost", self.get("api/jobs")["sent"][0]["why"])
        self.says(done=2, total=9)
        self.assertEqual(2, self.sending()[0]["done"], "and goes on when it is back")

    def test_a_folder_outside_the_fence_is_refused(self):
        code, _ = self.call("api/sending", json.dumps({"into": "/etc", "total": 1}).encode())
        self.assertEqual(403, code)
        self.assertEqual([], self.sending())

    def test_what_a_phone_says_cannot_fill_the_server(self):
        for n in range(going.MOST + 20):
            self.says(batch=str(n), what="x" * 5000, done="many", total=-4)
        self.assertLessEqual(len(going._SENDING), going.MOST)
        one = self.sending()[0]
        self.assertEqual((60, 0, 0), (len(one["what"]), one["done"], one["total"]))

    def test_a_tool_started_on_a_phone_says_so(self):
        from app import server
        _, got = self.call("api/plan", json.dumps(
            {"task": "library", "options": {"folder": self.lib}}).encode())
        self.assertEqual("Pixel 9 Pro", server.JOBS[got["id"]].line()["device"])

    def test_the_answer_says_what_it_runs_on_and_whether_it_can_write(self):
        got = self.get("api/jobs")
        self.assertTrue(got["host"]["python"])
        self.assertIn("read", got["disk"])
        self.assertIn("there", got["room"])
        for word in ("sending", "going"):
            self.assertIn(word, self.get("api/client")["can"])


class Speed(unittest.TestCase):
    def test_a_speed_is_of_the_last_seconds_and_ends_with_the_sending(self):
        one = going.Sending("k", "", "/x")
        now = time.time()
        one.recent.extend([(now - 4, 0), (now, 40_000_000)])
        one.came, one.heard = 40_000_000, now
        self.assertAlmostEqual(10_000_000, one.speed(now), delta=10)
        self.assertEqual(0, one.speed(now + going.WINDOW + 1))

    def test_short_work_is_listed_while_it_lasts(self):
        with self.assertRaises(ValueError):
            with going.work("Making thumbnails", "a.jpg"):
                self.assertIn("a.jpg", [w["now"] for w in going.working()])
                raise ValueError
        self.assertNotIn("a.jpg", [w["now"] for w in going.working()])


STATS = """   8       0 sata1 10 0 1000 5 20 0 4000 9 0 700 14
   8       1 sata1p1 10 0 1000 5 20 0 4000 9 0 700 14
   8      16 sata2 10 0 1000 5 20 0 4000 9 0 700 14
   7       0 loop0 1 0 8 0 0 0 0 0 0 0 0
   9       2 md2 30 0 2000 0 20 0 4000 0 0 0 0
 249       3 dm-3 30 0 2000 5 20 0 4000 9 0 500 14
   1       0 ram0 short""".splitlines()
MOUNTS = [
    "1 0 0:40 / / rw - overlay overlay rw",
    "2 1 0:41 /homes /volume1/homes rw - btrfs /dev/mapper/cachedev_0 rw",
    "3 1 0:42 / /volume1/My\\040Photos rw - ext4 /dev/sata2 rw",
    "4 1 0:43 / /mnt/nas rw - cifs //nas/share rw"]


class TheDisk(unittest.TestCase):
    def test_the_library_is_found_on_its_volume(self):
        known = going.drives(STATS)
        ask = lambda p: going.volume(p, MOUNTS, known, {"cachedev_0": "dm-3"}.get)
        self.assertEqual("dm-3", ask("/volume1/homes/me/Photos"))
        self.assertEqual("sata2", ask("/volume1/My Photos/2026"))
        self.assertEqual("", ask("/volume1/homesick"), "another folder that begins alike")
        self.assertEqual("", ask("/mnt/nas/Photos"), "a share is on no drive here")
        self.assertEqual((2000 * 512, 4000 * 512, 500), known["dm-3"])

    def test_whole_drives_only_when_no_volume_is_known(self):
        self.assertEqual({"sata1", "sata2"},
                         {k for k in going.drives(STATS) if going._DRIVE.match(k)})

    def test_a_speed_needs_two_looks_and_everybody_shares_them(self):
        at, seen = [100.0], []
        def look(_folder):
            seen.append(at[0])
            n = len(seen) * 1_000_000
            return {"where": "library", "read": n, "write": n * 2, "busy": len(seen) * 500,
                    "app_read": None, "app_write": n}
        disk = going.Disk(look, lambda: at[0])
        first = disk.now("/p")
        self.assertIsNone(first["read"])
        self.assertTrue(first["measured"])
        at[0] += 2
        got = disk.now("/p")
        self.assertEqual((500_000, 1_000_000, 25, None), (got["read"], got["write"],
                                                          got["busy"], got["app_read"]))
        at[0] += 0.5
        self.assertEqual(got, disk.now("/p"))
        self.assertEqual(2, len(seen), "a second page does not halve the seconds")
        at[0] += 600
        self.assertIsNone(disk.now("/p")["read"], "ten minutes ago is not now")

    def test_a_machine_that_says_nothing_is_not_called_idle(self):
        got = going.speeds({}, {"at": 1, "folder": "", "read": None, "write": None})
        self.assertFalse(got["measured"])
        self.assertIsNone(got["write"])


if __name__ == "__main__":
    unittest.main()
