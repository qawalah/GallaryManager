"""Photos arriving from a phone: nothing overwritten, nothing half written."""

import hashlib
import io
import json
import os
import socket
import tempfile
import time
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


def _rated(data, stars):
    """The photo as it is after somebody rated it on the phone."""
    from core import exifwrite
    with tempfile.TemporaryDirectory() as d:
        path = os.path.join(d, "x.jpg")
        with open(path, "wb") as fh:
            fh.write(data)
        exifwrite.write_rating(path, stars)
        with open(path, "rb") as fh:
            return fh.read()


A5 = _rated(A, 5)


def xmp(stars, *words):
    from core import sidecar
    text = sidecar.TEMPLATE.format(body=f' xmp:Rating="{stars}"')
    return text.replace(">\n  </rdf:Description>", ">" + sidecar.subject_block(words)
                        + "</rdf:Description>").encode() if words else text.encode()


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
        self.assertEqual("replaced", self.send(A5, replaces=sha(A))[1]["status"])
        self.assertEqual(["Camera/IMG_1.jpg"], self.files())
        self.assertEqual(A5, self.held("Camera/IMG_1.jpg"))

    def test_another_photo_never_replaces_the_one_it_was_sent_as(self):
        """The camera starts again at DSC_0001 after the phone was cleared."""
        self.send(A)
        got = self.send(B, replaces=sha(A))[1]
        self.assertEqual(("saved", "Camera/IMG_1_1.jpg"), (got["status"], got["rel"]))
        self.assertEqual(A, self.held("Camera/IMG_1.jpg"))

    def test_a_shot_retouched_on_the_phone_goes_over_a_copy_in_the_bin(self):
        cut = A[:-6] + b"\x01\x02\x03\x04" + A[-2:]
        self.send(A)
        self.assertEqual("saved", self.send(cut, replaces=sha(A))[1]["status"],
                         "no bin to keep the old one in")
        os.makedirs(os.path.join(self.into, "#recycle"))
        self.send(A, rel="Camera/IMG_2.jpg")
        got = self.send(cut, rel="Camera/IMG_2.jpg", replaces=sha(A))[1]
        self.assertEqual("replaced", got["status"])
        binned = os.listdir(os.path.join(self.into, "#recycle"))
        self.assertEqual(1, len(binned))
        self.assertEqual(A, self.held("#recycle/" + binned[0]))

    def test_marks_given_on_both_sides_are_joined(self):
        from core import exifwrite, tags, tagwrite
        path = self.send(A)[1]["path"]
        tagwrite.add(path, ["Beach"])
        got = self.send(A5, replaces=sha(A))[1]
        self.assertEqual(("joined", path), (got["status"], got["path"]))
        self.assertEqual(sha(A5), got["sha256"])
        self.assertEqual(5, exifwrite.rating_of(path))
        self.assertEqual(["Beach"], tags.tags_of(path))
        self.assertEqual(1, len([f for f in self.files() if f.endswith(".jpg")]))

    def test_a_phone_that_forgot_does_not_undo_the_stars_given_here(self):
        from core import exifwrite
        path = self.send(A)[1]["path"]
        exifwrite.set_rating(path, 2)
        self.assertEqual("joined", self.send(A5)[1]["status"])
        self.assertEqual(2, exifwrite.rating_of(path))

    def test_a_sidecar_is_never_numbered(self):
        from core import exifwrite, tags
        raw = self.send(A, rel="Camera/IMG_9.dng")[1]["path"]
        self.send(xmp(3, "Boat"), rel="Camera/IMG_9.xmp")
        got = self.send(xmp(5, "Beach"), rel="Camera/IMG_9.xmp",
                        replaces=sha(b"something older"))[1]
        self.assertEqual("joined", got["status"])
        self.assertEqual(["Camera/IMG_9.dng", "Camera/IMG_9.xmp"], self.files())
        self.assertEqual(5, exifwrite.rating_of(raw))
        self.assertEqual({"Boat", "Beach"}, set(tags.tags_of(raw)))

    def test_a_raw_does_not_stand_beside_another_photo(self):
        self.send(A, rel="Camera/IMG_9.jpg")
        other = open(os.path.join(FIX, "burst1.jpg"), "rb").read()
        self.assertEqual("Camera/IMG_9_1.jpg",
                         self.send(other, rel="Camera/IMG_9.jpg")[1]["rel"])

    def test_halves_left_by_a_stopped_server_go(self):
        self.send(A)
        old = os.path.join(self.into, "Camera", "." + "a" * 32 + ".part")
        new = os.path.join(self.into, "Camera", "." + "b" * 32 + ".part")
        for path in (old, new):
            open(path, "wb").close()
        os.utime(old, (1, 1))
        self.send(B, rel="Camera/IMG_2.jpg")
        self.assertEqual((False, True), (os.path.exists(old), os.path.exists(new)))

    def test_names_no_disk_can_hold(self):
        got = self.send(A, rel="Camera/" + "\u0645" * 130 + ".jpg")
        self.assertEqual(200, got[0], got)
        again = self.send(B, rel="Camera/" + "\u0645" * 130 + ".jpg")
        self.assertEqual("saved", again[1]["status"])
        self.assertEqual("Camera/_con.jpg", self.send(A, rel="Camera/con.jpg")[1]["rel"])
        self.assertEqual(409, self.send(A, rel="_Culled/a.jpg")[0])

    def test_a_date_no_calendar_has(self):
        for when in ("inf", "nan", "1e30"):
            self.assertEqual(200, self.send(A, rel=f"{when}.jpg", mtime=when)[0])

    def test_an_empty_file_is_refused(self):
        self.assertEqual(409, self.send(b"")[0])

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
        got = self.send(A5, replaces=sha(A))[1]
        self.assertEqual(("replaced", last), (got["status"], got["path"]))
        self.assertEqual("Camera/IMG_1.jpg", got["rel"], "asked for by the same name next time")
        self.assertEqual([], self.files())
        with open(last, "rb") as fh:
            self.assertEqual(A5, fh.read())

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

    def test_a_flow_waits_until_the_phone_has_finished(self):
        self.send(A)
        self.assertTrue(receive.arriving(self.into))
        self.assertTrue(receive.arriving(self.lib))
        self.assertFalse(receive.arriving(self.lib + "2"))

    def test_a_numbered_copy_is_found_by_its_fingerprint(self):
        self.send(A)
        self.send(B)
        named = {}
        receive.have(self.into, [{"rel": "Camera/IMG_1.jpg", "size": len(B)}], named)
        self.assertEqual({"Camera/IMG_1.jpg": {sha(B): "Camera/IMG_1_1.jpg"}}, named)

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

    # ---------------------------------------------- nothing dropped by a join

    CRS = 'xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"'

    def _side(self, stars, more=""):
        from core import sidecar
        return sidecar.TEMPLATE.format(
            body=f' {self.CRS} xmp:Rating="{stars}" {more}').encode()

    @staticmethod
    def _caption(data, words):
        return (data[:2] + b"\xff\xfe" + (len(words) + 2).to_bytes(2, "big")
                + words + data[2:])

    def test_a_caption_from_the_phone_survives_the_join(self):
        from core import exifwrite, tags, tagwrite
        path = self.send(A)[1]["path"]
        tagwrite.add(path, ["Beach"])
        got = self.send(self._caption(A5, b"Our boat"), replaces=sha(A))[1]
        self.assertEqual(("joined", path), (got["status"], got["path"]))
        with open(path, "rb") as fh:
            self.assertIn(b"Our boat", fh.read())
        self.assertEqual((5, ["Beach"]), (exifwrite.rating_of(path), tags.tags_of(path)))

    def test_two_captions_are_two_photos(self):
        self.send(self._caption(A, b"Here"))
        got = self.send(self._caption(A, b"There"))[1]
        self.assertEqual(("saved", "Camera/IMG_1_1.jpg"), (got["status"], got["rel"]))

    def test_develop_settings_from_the_phone_survive_the_join(self):
        self.send(self._side(2), rel="Camera/IMG_9.xmp")
        got = self.send(self._side(4, 'crs:Exposure2012="+1.25"'),
                        rel="Camera/IMG_9.xmp", replaces=sha(b"older"))[1]
        self.assertEqual("joined", got["status"])
        self.assertNotIn("left_out", got)
        held = self.held("Camera/IMG_9.xmp")
        self.assertIn(b'crs:Exposure2012="+1.25"', held)
        self.assertIn(b'xmp:Rating="4"', held)

    def test_a_photo_developed_twice_keeps_both(self):
        here = self._side(2, 'crs:Exposure2012="-1.00"')
        phone = self._side(4, 'crs:Exposure2012="+1.25"')
        self.send(here, rel="Camera/IMG_9.xmp")
        got = self.send(phone, rel="Camera/IMG_9.xmp", replaces=sha(b"older"))[1]
        self.assertTrue(got["left_out"], "no bin, so ours stays and it says so")
        self.assertIn(b"-1.00", self.held("Camera/IMG_9.xmp"))
        self.assertIn(b'xmp:Rating="4"', self.held("Camera/IMG_9.xmp"))
        os.makedirs(os.path.join(self.into, "#recycle"))
        got = self.send(phone, rel="Camera/IMG_9.xmp", replaces=sha(b"older"))[1]
        self.assertNotIn("left_out", got)
        self.assertIn(b"+1.25", self.held("Camera/IMG_9.xmp"))
        binned = os.listdir(os.path.join(self.into, "#recycle"))
        self.assertIn(b"-1.00", self.held("#recycle/" + binned[0]))

    def test_an_upload_waiting_for_its_place_is_not_swept(self):
        real = receive._place

        def place(temp, *a):
            receive._sweep(os.path.dirname(temp))    # another one arrives
            return real(temp, *a)
        with mock.patch.object(receive, "_place", place):
            self.assertEqual("saved", self.send(A, mtime="1500000000")[1]["status"])

    def test_a_camera_heif_is_taken(self):
        self.assertEqual("saved", self.send(b"heif", rel="Camera/DSC1.HIF")[1]["status"])

    # ---------------------------------------------- a long file, in parts

    CLIP = bytes(range(256)) * 12288            # three megabytes

    def ask(self, data=None, rel="Camera/V.mp4", **more):
        data = self.CLIP if data is None else data
        r = urllib.request.Request(self.base + "api/upload/held", data=json.dumps(
            {"into": self.into, "rel": rel, "size": len(data),
             "sha256": sha(data), **more}).encode(),
            headers={"Content-Type": "application/json"})
        with urllib.request.urlopen(r, timeout=20) as f:
            return json.load(f)["held"]

    def cut(self, data=None, sent=2_000_000, start=0, close=True):
        """Send the beginning of it and go."""
        data = self.CLIP if data is None else data
        where = urllib.parse.urlparse(self.base)
        s = socket.create_connection((where.hostname, where.port), timeout=20)
        q = urllib.parse.urlencode({"into": self.into, "rel": "Camera/V.mp4",
                                    "sha256": sha(data), "from": start})
        s.sendall(f"POST /api/upload?{q} HTTP/1.1\r\nHost: {where.netloc}\r\n"
                  f"Content-Length: {len(data) - start}\r\n\r\n".encode()
                  + data[start:start + sent])
        if not close:
            return s
        s.shutdown(socket.SHUT_WR)
        s.recv(4096)                    # it has noticed
        s.close()

    def rest(self, start, data=None):
        data = self.CLIP if data is None else data
        return self.send(data[start:], "Camera/V.mp4", sha256=sha(data),
                         **{"from": start})

    def test_a_long_file_goes_on_where_it_stopped(self):
        self.assertEqual(0, self.ask())
        self.cut()
        had = self.ask()
        self.assertGreaterEqual(had, 1024 * 1024)
        self.cut(start=had, sent=1_100_000)     # and is cut off again
        more = self.ask()
        self.assertGreater(more, had)
        for forgotten in (False, True):
            if forgotten:                       # the server was restarted
                self.cut()
                more = self.ask()
                receive._READ.clear()
            code, got = self.rest(more)
            self.assertEqual((200, "saved", sha(self.CLIP), len(self.CLIP)),
                             (code, got["status"], got["sha256"], got["size"]))
            self.assertEqual(self.CLIP, self.held("Camera/V.mp4"))
            self.assertEqual(["Camera/V.mp4"], self.files())
            os.remove(got["path"])
        self.assertEqual(0, self.ask())

    def test_all_of_it_came_but_the_answer_did_not(self):
        self.cut()
        part = receive._part_of(os.path.join(self.into, "Camera", "V.mp4"),
                                sha(self.CLIP))
        with open(part, "wb") as fh:
            fh.write(self.CLIP)
        self.assertEqual(len(self.CLIP), self.ask())
        self.assertEqual("saved", self.rest(len(self.CLIP))[1]["status"])
        self.assertEqual(self.CLIP, self.held("Camera/V.mp4"))

    def test_a_part_that_does_not_fit_is_thrown_away(self):
        self.cut()
        had = self.ask()
        part = receive._part_of(os.path.join(self.into, "Camera", "V.mp4"),
                                sha(self.CLIP))
        with open(part, "r+b") as fh:
            fh.write(b"damaged")
        self.assertEqual(had, self.ask())
        self.assertEqual(409, self.rest(had)[0])
        self.assertEqual([], self.files())
        self.assertEqual("saved", self.rest(0)[1]["status"])

    def test_a_part_that_is_gone_is_not_guessed_at(self):
        self.assertEqual(409, self.rest(1000)[0])
        self.assertEqual([], self.files())

    def test_a_connection_nobody_closed_does_not_hold_it_up(self):
        """The phone is back a minute before this side notices it had gone."""
        old = self.cut(close=False)
        self.addCleanup(old.close)
        for _try in range(100):
            if receive._PARTS and next(iter(receive._PARTS.values())).at:
                break
            time.sleep(0.05)
        had = self.ask()
        self.assertGreater(had, 0)
        self.assertEqual("saved", self.rest(had)[1]["status"])
        old.sendall(self.CLIP[2_000_000:])      # and the old one wakes up
        old.recv(4096)
        self.assertEqual(self.CLIP, self.held("Camera/V.mp4"))
        self.assertEqual(["Camera/V.mp4"], self.files())

    def test_a_first_part_waits_two_weeks_and_no_longer(self):
        self.send(A)
        old, new = (os.path.join(self.into, "Camera", "." + c * 32 + ".held.part")
                    for c in "ab")
        for path, days in ((old, 15), (new, 3)):
            open(path, "wb").close()
            when = time.time() - days * 86400
            os.utime(path, (when, when))
        self.send(B)
        self.assertFalse(os.path.exists(old))
        self.assertTrue(os.path.exists(new))

    def test_parts_are_asked_about_only_where_photos_may_go(self):
        self.assertEqual(0, self.ask(rel="../../x.mp4"))
        self.assertEqual(0, self.ask(sha256="../../../etc/passwd"))
        self.assertEqual(409, self.send(A, sha256="x", **{"from": 0})[0])
        with self.assertRaises(urllib.error.HTTPError):
            self.ask(into=os.path.dirname(self.lib) + "-other")

    # ---------------------------------------------- is it still here?

    def still(self, *files, into=None):
        r = urllib.request.Request(
            self.base + "api/upload/still", data=json.dumps({
                "into": into or self.into, "files": list(files)}).encode())
        with urllib.request.urlopen(r) as f:
            return json.load(f)["still"]

    @staticmethod
    def _of(data, rel="Camera/IMG_1.jpg", **more):
        return {"rel": rel, "size": len(data), "sha": sha(data), **more}

    def test_a_copy_that_went_is_not_still_here(self):
        path = self.send(A)[1]["path"]
        self.assertEqual(["here", "", "", ""], self.still(
            self._of(A), self._of(B), self._of(A, rel="../x.jpg"), "junk"))
        os.remove(path)
        self.assertEqual([""], self.still(self._of(A)))

    def test_a_damaged_copy_is_not_still_here(self):
        path = self.send(A)[1]["path"]
        with open(path, "r+b") as fh:
            fh.seek(-60, 2)
            fh.write(b"\x55" * 40)
        self.assertEqual([""], self.still(self._of(A, picture=self._picture(A))))

    @staticmethod
    def _picture(data):
        from core import jpegseg
        return sha(data[jpegseg.scan_start(data):])

    def test_a_copy_rated_here_since_is_still_here(self):
        from core import exifwrite
        path = self.send(A)[1]["path"]
        exifwrite.set_rating(path, 3)
        self.assertEqual(["", "here"], self.still(
            self._of(A), self._of(A, picture=self._picture(A))))

    def test_a_copy_sorted_or_culled_since_is_found(self):
        from core import runlog
        from app.registry import Result
        path = self.send(A)[1]["path"]
        for folder, says in (("2024", "here"), ("_Culled", "aside"),
                             ("#recycle", "aside")):
            to = os.path.join(self.lib, folder, "renamed.jpg")
            os.makedirs(os.path.dirname(to))
            os.rename(path, to)
            res = Result(done=1)
            res.moves = [(path, to)]
            runlog.record("sort", {}, res)
            self.assertEqual([says], self.still(self._of(A)), folder)
            path = to

    def test_a_name_used_twice_is_followed_to_both(self):
        from core import runlog
        with mock.patch.object(runlog, "read_lines", lambda: [
                {"moves": [["/a", "/b"]]}, {"moves": [["/a", "/c"], ["/b", "/d"]]}]):
            self.assertEqual({"/a": ["/b", "/c", "/d"], "/z": []},
                             runlog.places(["/a", "/z"]))

    def test_a_copy_moved_by_another_program_is_found_by_name(self):
        from core import catalogue
        path = self.send(A)[1]["path"]
        to = os.path.join(self.lib, "Trip", "IMG_1.jpg")
        os.makedirs(os.path.dirname(to))
        os.rename(path, to)
        self.assertEqual([""], self.still(self._of(A)))
        with mock.patch.object(catalogue, "shared",
                               lambda: mock.Mock(files={to: []})):
            self.assertEqual(["here"], receive.still(self.into, [self._of(A)]))

    def test_a_sidecar_is_here_only_when_all_of_it_is(self):
        self.send(self._side(3), rel="Camera/IMG_9.xmp")
        def ask(data):
            return self.still(self._of(data, rel="Camera/IMG_9.xmp",
                                       text=data.decode()))
        self.assertEqual(["here"], ask(self._side(5)))
        self.assertEqual([""], ask(self._side(3, 'crs:Exposure2012="+1"')))
        self.assertEqual([""], ask(xmp(3, "Beach")))

    def test_asking_outside_the_allowed_folders(self):
        with mock.patch.object(S, "path_allowed", lambda p: False), \
                self.assertRaises(urllib.error.HTTPError) as e:
            self.still(self._of(A))
        self.assertEqual(403, e.exception.code)

    def test_a_client_is_told_this_server_takes_uploads(self):
        self.assertLessEqual({"upload", "still", "held"}, set(self.get("api/client")["can"]))


if __name__ == "__main__":
    unittest.main()
