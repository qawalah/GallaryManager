"""The server as the phone app starts it: loopback, locked, and useful.

Run as a program of its own, the way the app runs it, because it sets the
environment the server reads once at import.
"""

import base64
import json
import os
import shutil
import subprocess
import sys
import tempfile
import time
import unittest
import urllib.error
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GLUE = os.path.join(HERE, "android", "app", "src", "main", "python")
FIX = os.path.join(HERE, "tests", "fixtures")

# Android's own HEIC decoder, as `Heic.kt` answers. {android} is its version.
SCRIPT = """
import os, sys, threading, types
class Heic:
    def can(): return {android} >= 9
    def size(file): return [400, 200]
    def pixels(file, wide, tall):
        half = wide // 2
        return (bytes([250, 0, 0, 255]) * half
                + bytes([0, 0, 250, 255]) * (wide - half)) * tall
sys.modules["java"] = types.SimpleNamespace(jclass=lambda name: Heic)
sys.path[:0] = [{here!r}, {glue!r}]

# Android's shared storage: no file there takes a time or a permission.
def refusing(real):
    def call(path, *a, **k):
        if str(path).startswith({top!r}):
            raise PermissionError(1, "Operation not permitted", str(path))
        return real(path, *a, **k)
    return call
os.utime, os.chmod = refusing(os.utime), refusing(os.chmod)

import pm_phone
print(pm_phone.start({data!r}, {top!r}, "word", "My phone"), flush=True)
for line in sys.stdin:
    what, _, rest = line.strip().partition(" ")
    print(getattr(pm_phone, what)(*([rest] if rest else [])), flush=True)
"""


class OnThePhone(unittest.TestCase):
    android = 11

    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix="phone-")
        self.top = os.path.join(self.dir, "storage")
        self.inbox = os.path.join(self.top, "DCIM", "Inbox")
        os.makedirs(self.inbox)
        shutil.copy(os.path.join(FIX, "aeb1.jpg"), self.inbox)
        self.run = subprocess.Popen(
            [sys.executable, "-W", "ignore", "-c", SCRIPT.format(
                here=HERE, glue=GLUE, data=os.path.join(self.dir, "data"),
                top=self.top, android=self.android)],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL, text=True, cwd=self.dir)
        self.said = json.loads(self.run.stdout.readline())
        self.base = f"http://127.0.0.1:{self.said['port']}/api/"

    def tearDown(self):
        self.run.kill()
        self.run.communicate()
        shutil.rmtree(self.dir, ignore_errors=True)

    def ask(self, path, body=None, word="word"):
        r = urllib.request.Request(
            self.base + path, None if body is None else json.dumps(body).encode())
        if word:
            r.add_header("Authorization", "Basic " + base64.b64encode(
                f"photos:{word}".encode()).decode())
        with urllib.request.urlopen(r, timeout=20) as f:
            return json.load(f)

    def tell(self, line):
        self.run.stdin.write(line + "\n")
        self.run.stdin.flush()
        return self.run.stdout.readline().strip()

    def tool(self, name, options, apply=True):
        job = self.ask("plan", {"task": name, "options": options})
        for step in ("ready", "done") if apply else ("ready",):
            for _ in range(400):
                state = self.ask("progress?id=" + job["id"])
                if state["phase"] == step:
                    break
                time.sleep(0.05)
            self.assertEqual("", state["error"])
            if step == "ready" and apply:
                self.assertEqual("", state["plan"]["blocked"])
                self.ask("apply", {"id": job["id"]})
        return state

    def test_it_is_a_server_like_any_other_with_its_own_name(self):
        said = self.ask("client", word="")
        self.assertEqual(("photo-manager", "My phone", self.said["id"], True),
                         (said["app"], said["name"], said["id"], said["locked"]))
        self.assertNotIn("trees", said)
        self.assertEqual(os.path.join(self.top, "DCIM"),
                         self.ask("client")["trees"][0]["path"])

    def test_another_app_on_the_phone_is_kept_out(self):
        for word in ("", "guess"):
            with self.assertRaises(urllib.error.HTTPError) as no:
                self.ask("dashboard", word=word)
            self.assertEqual(401, no.exception.code)

    def test_every_tool_but_the_two_for_a_nas(self):
        names = {t["name"] for t in self.ask("tasks")["tasks"]}
        self.assertTrue({"geotag", "blur", "cull", "pin", "duplicates"} <= names)
        self.assertFalse({"permissions", "reindex"} & names)

    def test_the_inbox_is_geotagged_from_where_the_phone_was(self):
        photo = os.path.join(self.inbox, "aeb1.jpg")
        from core.photo import read_capture, read_gps
        when = read_capture(photo).taken
        track = os.path.join(self.dir, "track.tsv")
        with open(track, "w", encoding="utf-8") as fh:
            fh.write(f"{when:%Y-%m-%dT%H:%M:%S}\t180\t24.5\t39.6\t8.0\n")
            fh.write("2022-01-01T1")                   # cut short
        self.assertEqual("1", self.tell("take_track " + track))
        self.assertFalse(os.path.exists(track))
        self.assertEqual("0", self.tell("take_track " + track))
        self.tool("geotag", {"folder": self.inbox})
        got = read_gps(photo)
        self.assertAlmostEqual(24.5, got.lat, 4)
        self.assertAlmostEqual(39.6, got.lon, 4)

    def picture(self, path):
        r = urllib.request.Request(self.base + "thumb?size=s&path="
                                   + urllib.parse.quote(path))
        r.add_header("Authorization", "Basic "
                     + base64.b64encode(b"photos:word").decode())
        with urllib.request.urlopen(r, timeout=20) as f:
            return f.read()

    def _heic(self):
        where = os.path.join(self.top, "DCIM", "Camera", "IMG_2.heic")
        os.makedirs(os.path.dirname(where), exist_ok=True)
        shutil.copy(os.path.join(FIX, "phone_doha.heic"), where)
        return where

    def test_a_heic_is_shown_by_androids_own_decoder(self):
        try:
            from PIL import Image
        except ImportError:
            self.skipTest("Pillow is not installed")
        import io
        with Image.open(io.BytesIO(self.picture(self._heic()))) as im:
            self.assertEqual(2, im.width // im.height)
            im = im.convert("RGB")
            left = im.getpixel((5, 5))
            right = im.getpixel((im.width - 5, 5))
        self.assertGreater(left[0], 200)
        self.assertGreater(right[2], 200)

    def test_the_tools_that_look_at_a_picture_read_a_heic(self):
        try:
            from PIL import Image
        except ImportError:
            self.skipTest("Pillow is not installed")
        photo = self._heic()
        out = os.path.join(self.top, "Previews")
        library = os.path.join(self.top, "DCIM")
        self.tool("previews", {"library": library, "folder": library,
                               "previews": out})
        made = [os.path.join(d, f) for d, _, fs in os.walk(out) for f in fs
                if f.startswith("IMG_2")]
        self.assertEqual(1, len(made))
        with Image.open(made[0]) as im:
            self.assertEqual((400, 200), im.size)
            # Its date came along, and nothing that would turn it twice.
            self.assertEqual("iPhone 15 Pro", im.getexif()[0x0110])
            self.assertIn(im.getexif().get(0x0112, 1), (1, None))
        for tool in ("blur", "exposure"):
            plan = self.tool(tool, {"folder": os.path.dirname(photo)},
                             apply=False)["plan"]
            self.assertEqual("", plan["blocked"])
            self.assertFalse(plan["errors"], tool)
            self.assertNotIn("could not", json.dumps(plan).lower(), tool)

    def _flow(self, folder, words="holiday", on=True):
        flow = {"id": "tag", "name": "Tag them", "on": on, "every": 60,
                "steps": [{"task": "tags", "on": True, "do": "run",
                           "opts": {"folder": folder, "words": words}}]}
        return self.ask("flows", {"flows": [flow]})

    def test_a_flow_runs_when_android_wakes_the_app_for_it(self):
        self.assertEqual({"next": 0, "every": 0}, json.loads(self.tell("flows")))
        self._flow(self.inbox)
        due = json.loads(self.tell("flows"))
        self.assertEqual(60, due["every"])
        self.assertLess(due["next"], time.time())
        self.assertEqual({"cut": [], "wrong": []}, json.loads(self.tell("run_flows")))
        with open(os.path.join(self.inbox, "aeb1.jpg"), "rb") as fh:
            self.assertIn(b"holiday", fh.read())
        due = json.loads(self.tell("flows"))
        self.assertAlmostEqual(time.time() + 3600, due["next"], delta=30)

    def test_a_flow_that_cannot_run_says_which_and_why(self):
        self._flow(self.inbox, words="")
        said = json.loads(self.tell("run_flows"))["wrong"]
        self.assertEqual(1, len(said), said)
        self.assertIn("Tag them", said[0])
        self.assertIn("Type some tags", said[0])

    def test_no_flow_no_waking(self):
        self._flow(self.inbox, on=False)
        self.assertEqual({"next": 0, "every": 0}, json.loads(self.tell("flows")))

    def _taken_by_the_phone(self, name="IMG_1.jpg", at=(24.5, 39.6)):
        """A photo in the phone's own camera folder, with its location in it."""
        from core.exifwrite import write_gps
        camera = os.path.join(self.top, "DCIM", "Camera")
        os.makedirs(camera, exist_ok=True)
        path = os.path.join(camera, name)
        shutil.copy(os.path.join(FIX, "aeb2.jpg"), path)
        write_gps(path, *at)
        return path

    def test_the_phones_own_photos_are_a_timeline_to_geotag_from(self):
        """Geotag said "Nothing to match against" on a phone full of photos
        with a location in each."""
        from core.photo import read_gps
        photo = os.path.join(self.inbox, "aeb1.jpg")
        state = self.tool("geotag", {"folder": self.inbox}, apply=False)
        self.assertIn("Nothing to match", state["plan"]["blocked"])
        self._taken_by_the_phone()                  # the index was not told
        got = json.loads(self.tell("places " + self.inbox))
        self.assertEqual({"photos": 1, "ready": True}, got)
        self.tool("geotag", {"folder": self.inbox})
        self.assertAlmostEqual(24.5, read_gps(photo).lat, 4)
        # What was placed by the timeline does not become part of it.
        self.assertEqual(1, json.loads(self.tell("places " + self.inbox))["photos"])

    def test_a_camera_on_another_time_zone_is_told_so(self):
        """Every photo was "left alone", and nothing said what to do about it."""
        track = os.path.join(self.dir, "track.tsv")
        for when in ("2022-07-14T11:03:22", "2022-05-14T11:03:22"):
            self.tell("forget_track")
            with open(track, "w", encoding="utf-8") as fh:
                fh.write(when + "\t180\t24.5\t39.6\t8.0\n")
            self.tell("take_track " + track)
            plan = self.tool("geotag", {"folder": self.inbox, "max_gap": "720"
                             if "05-14" in when else "60"}, apply=False)["plan"]
            self.assertEqual([], plan["rows"])
            notes = " ".join(plan["notes"])
            if "05-14" in when:                    # out of the range it looks in
                self.assertIn("no position within a day of these photos", notes)
            self.assertEqual("05-14" not in when, "Clock fast by" in notes)

    def test_the_timeline_a_day_at_a_time(self):
        self.assertEqual([], json.loads(self.tell("days"))["days"])
        self._taken_by_the_phone()
        self.tell("places " + self.inbox)
        track = os.path.join(self.dir, "track.tsv")
        with open(track, "w", encoding="utf-8") as fh:
            fh.write("2022-07-14T18:30:00\t180\t24.6\t39.6\t8.0\n")
            fh.write("2022-07-14T18:31:00\t180\t24.60001\t39.6\t8.0\n")
            fh.write("2022-07-16T09:00:00\t180\t24.6\t39.6\t8.0\n")
        self.tell("take_track " + track)
        got = json.loads(self.tell("days"))
        self.assertEqual((1, 3, "2022-07-14", 2), (got["photos"], got["written"],
                                                   got["first"], got["total"]))
        self.assertEqual(["2022-07-16", "2022-07-14"], [d["day"] for d in got["days"]])
        day = got["days"][1]
        self.assertEqual((1, 2, "18:03", "18:31"),
                         (day["photos"], day["written"], day["from"], day["to"]))
        self.assertAlmostEqual(11.1, day["km"], 0)
        self.assertEqual(2, len(day["path"]), "a metre of drift is no journey")
        self.assertEqual(["2022-07-14", "2022-07-16"], got["all"])
        self.assertEqual([3, 1], got["counts"])
        # Moment by moment, for the scrubber: a minute of drift adds nothing.
        way = json.loads(self.tell("day_track 2022-07-14"))
        self.assertEqual(1, way["photos"])
        self.assertEqual([[[18 * 3600 + 3 * 60 + 22, 24.5, 39.6],
                           [18 * 3600 + 30 * 60, 24.6, 39.6]]], way["parts"])
        self.assertEqual([], json.loads(self.tell("day_track 2024-01-01"))["parts"])
        # For a server, only the days asked for.
        self.assertIn("\t24.5000000\t39.6000000\t10.0",
                      self.tell("photo_lines 2022-07-15"))
        self.assertEqual("", self.tell("photo_lines 2024-01-01"))
        # Forgetting is of what was written down; the photos still know.
        self.assertEqual("3", self.tell("forget_track"))
        got = json.loads(self.tell("days"))
        self.assertEqual((1, 0), (got["photos"], got["written"]))

    def test_a_day_is_cut_where_nothing_was_recorded(self):
        track = os.path.join(self.dir, "track.tsv")
        with open(track, "w", encoding="utf-8") as fh:
            for at, lat in (("08:00", 24.5), ("08:05", 24.5), ("08:20", 24.5),
                            ("08:51", 24.5), ("08:52", 24.51), ("12:00", 24.9)):
                fh.write(f"2026-12-20T{at}:00\t180\t{lat}\t39.6\t8.0\n")
        self.tell("take_track " + track)
        parts = json.loads(self.tell("day_track 2026-12-20"))["parts"]
        clock = [[f"{s[0] // 3600:02}:{s[0] // 60 % 60:02}" for s in p] for p in parts]
        # 08:05 is the same place; 08:20 is too, but standing still is said.
        self.assertEqual([["08:00", "08:20"], ["08:51", "08:52"], ["12:00"]], clock)

    def test_storage_that_refuses_old_timestamps_is_not_a_failure(self):
        """It was: "0 done, 3 failed", for three photos that were written."""
        link = {"folder": self.inbox, "link": "24.5, 39.6"}
        got = self.tool("pin", dict(link, keep_originals="true"))["result"]
        self.assertEqual((1, 0), (got["done"], got["failed"]))
        got = self.tool("blur", {"folder": self.inbox, "below": "5000",
                                 "do": "tag"})["result"]
        self.assertEqual((1, 0), (got["done"], got["failed"]))
        photo = os.path.join(self.inbox, "aeb1.jpg")
        self.ask("photo", {"do": "stars", "path": photo, "value": 4})
        self.assertEqual(4, self.ask("photo?path=" + photo)["stars"])

    def test_a_delete_has_somewhere_to_go(self):
        photo = os.path.join(self.inbox, "aeb1.jpg")
        got = self.ask("photo", {"do": "delete", "path": photo})
        self.assertFalse(os.path.exists(photo))
        self.assertIn(os.path.join(self.top, "#recycle"), got["moves"][0][1])
        self.ask("photo", {"do": "undo", "moves": got["moves"]})
        self.assertTrue(os.path.exists(photo))

    def test_nothing_outside_the_storage(self):
        with self.assertRaises(urllib.error.HTTPError) as no:
            self.ask("file?path=" + os.path.join(FIX, "aeb1.jpg"))
        self.assertEqual(403, no.exception.code)


class OnAnOldPhone(OnThePhone):
    """Android 8 has no decoder this can use: what was, stays."""
    android = 8

    def test_a_heic_is_shown_by_androids_own_decoder(self):
        with self.assertRaises(urllib.error.HTTPError):
            self.picture(self._heic())

    def test_the_tools_that_look_at_a_picture_read_a_heic(self):
        photo = self._heic()
        plan = self.tool("blur", {"folder": os.path.dirname(photo)},
                         apply=False)["plan"]
        self.assertEqual("", plan["blocked"])


if __name__ == "__main__":
    unittest.main()
