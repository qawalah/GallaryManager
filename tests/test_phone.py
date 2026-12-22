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
import urllib.request

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GLUE = os.path.join(HERE, "android", "app", "src", "main", "python")
FIX = os.path.join(HERE, "tests", "fixtures")

SCRIPT = """
import os, sys, threading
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
    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix="phone-")
        self.top = os.path.join(self.dir, "storage")
        self.inbox = os.path.join(self.top, "DCIM", "Inbox")
        os.makedirs(self.inbox)
        shutil.copy(os.path.join(FIX, "aeb1.jpg"), self.inbox)
        self.run = subprocess.Popen(
            [sys.executable, "-W", "ignore", "-c", SCRIPT.format(
                here=HERE, glue=GLUE, data=os.path.join(self.dir, "data"),
                top=self.top)],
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


if __name__ == "__main__":
    unittest.main()
