"""The high metadata bugs of the December 2026 audit, one test each (MD, LT7)."""

import datetime as dt
import os
import re
import shutil
import sys
import tempfile
import threading
import unittest
from unittest import mock

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)

import app.tasks                                    # noqa: E402,F401
from app import registry as R                       # noqa: E402
from core import (exifwrite as ew, jpegseg, labels as L, places, photo,  # noqa: E402
                  quickedit as Q, settings as S, sidecar as sc, tags, tagwrite as T,
                  timeline)

FIX = os.path.join(ROOT, "tests", "fixtures")
PACKET = ('<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org'
          '/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" '
          'xmlns:exif="http://ns.adobe.com/exif/1.0/" xmlns:crs="c" '
          'crs:Crop="7" exif:GPSLatitude="25,17.123N" '
          'exif:GPSLongitude="51,31.5E"/></rdf:RDF></x:xmpmeta>')


class Metadata(unittest.TestCase):
    def setUp(self):
        self.dir = os.path.realpath(tempfile.mkdtemp(prefix="highmeta-"))
        self._was = os.environ.get("PM_DATA")
        os.environ["PM_DATA"] = os.path.join(self.dir, "data")
        S.forget()
        self.lib = os.path.join(self.dir, "Photos")
        self.raw = os.path.join(self.dir, "Raw")
        os.makedirs(self.lib)
        os.makedirs(self.raw)
        S.save({"library": self.lib, "raw": self.raw, "previews": ""})

    def tearDown(self):
        if self._was is None:
            os.environ.pop("PM_DATA", None)
        else:
            os.environ["PM_DATA"] = self._was
        S.forget()
        shutil.rmtree(self.dir, ignore_errors=True)

    def put(self, name="a.jpg", fixture="plain.jpg", root=None):
        path = os.path.join(root or self.lib, name)
        shutil.copy(os.path.join(FIX, fixture), path)
        return path

    def with_packet(self, name="p.jpg", fixture="plain.jpg"):
        path = self.put(name, fixture)
        with open(path, "rb") as fh:
            buf = fh.read()
        with open(path, "wb") as fh:
            fh.write(ew._with_packet(buf, PACKET))
        return path

    def run_task(self, name, **opts):
        task = R.get(name)
        plan = task.make_plan(opts)
        self.assertFalse(plan.blocked, plan.blocked)
        return plan, task.apply(plan)


class Sidecars(Metadata):
    def text(self, path):
        with open(path, encoding="utf-8") as fh:
            return fh.read()

    def test_an_empty_sidecar_takes_the_write(self):                  # MD5
        raw = self.put("r.RW2")
        for hold in ("", "\ufeff\n"):
            with open(sc.sidecar_path(raw), "w", encoding="utf-8") as fh:
                fh.write(hold)
            Q.set_stars(raw, 4)
            Q.set_colour(raw, "red")
            got = Q.add_tag(raw, "travel")
            self.assertEqual((got["stars"], got["colour"]), (4, "red"))
            self.assertIn("travel", got["tags"])

    def test_one_that_is_not_xmp_says_so_and_is_left(self):           # MD5
        raw = self.put("r.RW2")
        side = sc.sidecar_path(raw)
        with open(side, "w") as fh:
            fh.write("<note>mine</note>")
        for write in (lambda: Q.set_stars(raw, 4), lambda: Q.set_colour(raw, "red"),
                      lambda: Q.add_tag(raw, "travel")):
            with self.assertRaisesRegex(Q.Refused, "r.xmp is not a sidecar"):
                write()
        self.assertEqual(self.text(side), "<note>mine</note>")

    def test_a_write_that_fails_leaves_the_old_one_whole(self):       # MD14
        raw = self.put("r.RW2")
        sc.write(raw, **{"xmp:Rating": "3", "exif:GPSLatitude": "1,2N"})
        was = self.text(sc.sidecar_path(raw))
        real = open

        def full(path, mode="r", *a, **k):
            fh = real(path, mode, *a, **k)
            if "w" in mode:
                fh.write = mock.Mock(side_effect=OSError(28, "No space left"))
            return fh
        for write in (lambda: sc.write(raw, **{"xmp:Rating": "5"}),
                      lambda: sc.set_keywords(raw, ["x"]),
                      lambda: sc.drop(raw, "exif:GPS")):
            with mock.patch("builtins.open", full), self.assertRaises(OSError):
                write()
            self.assertEqual(self.text(sc.sidecar_path(raw)), was)
        self.assertEqual(sorted(os.listdir(self.lib)), ["r.RW2", "r.xmp"])

    def test_a_rating_carried_back_beats_an_older_sidecar(self):      # LT7
        path = self.put()
        sc.write(path, **{"xmp:Rating": "3"})
        ew.set_rating(path, 1)
        self.assertEqual((ew.rating_of(path), ew.read_rating(path)), (1, 1))

    def test_edits_that_overlap_all_land(self):                       # MD10
        path, lost = self.put(), []
        for n in range(12):
            work = [lambda: Q.set_stars(path, 1 + n % 5),
                    lambda: Q.set_colour(path, "red" if n % 2 else "blue"),
                    lambda: Q.add_tag(path, f"tag{n}")]
            threads = [threading.Thread(target=w) for w in work]
            [t.start() for t in threads]
            [t.join() for t in threads]
            got = Q.state(path)
            if (got["stars"], got["colour"], f"tag{n}" in got["tags"]) != (
                    1 + n % 5, "red" if n % 2 else "blue", True):
                lost.append(got)
        self.assertEqual(lost, [])


class Tags(Metadata):
    def big_endian(self, name):
        """The fixture's own block is little-endian; this one is the other."""
        import struct
        path = self.put(name)
        tiff = (b"MM" + struct.pack(">HIH", 42, 8, 1)
                + struct.pack(">HHIHH", 0x0112, 3, 1, 1, 0) + struct.pack(">I", 0))
        with open(path, "rb") as fh:
            buf = fh.read()
        with open(path, "wb") as fh:
            fh.write(T._splice_exif(buf, tiff))
        return path

    def test_the_last_tag_off_and_a_tag_of_one_letter(self):          # MD2
        for path in (self.put("ii.jpg"), self.big_endian("mm.jpg")):
            T.add(path, ["zoo"])
            self.assertEqual(tags.windows_tags(path), ["zoo"])
            T.remove(path, ["zoo"])
            self.assertEqual(tags.windows_tags(path), [])
            T.add(path, ["5"])
            self.assertEqual(tags.windows_tags(path), ["5"])
            T.add(path, ["later"])
            for read in (tags.windows_tags, tags.embedded_xmp, tags.tags_of):
                self.assertEqual(list(read(path)), ["5", "later"])

    def test_a_character_xml_cannot_hold_never_reaches_the_packet(self):   # MD2
        import xml.etree.ElementTree as ET
        path = self.put()
        T.add(path, ["a\x00b\x08c"])
        text = jpegseg.xmp_packet(path)
        ET.fromstring(re.sub(r"<\?xpacket.*?\?>", "", text))
        self.assertEqual(tags.tags_of(path), ["abc"])


class Places(Metadata):
    def test_strip_takes_it_out_of_the_photos_own_xmp(self):          # MD6
        both, only = self.with_packet("both.jpg", "phone_doha.jpg"), self.with_packet()
        plan, result = self.run_task("unlocate", folder=self.lib)
        self.assertEqual((len(plan.rows), result.done, result.failed), (2, 2, 0))
        for path in (both, only):
            with open(path, "rb") as fh:
                self.assertNotIn(b"exif:GPS", fh.read())
            self.assertIn('crs:Crop="7"', jpegseg.xmp_packet(path))
            self.assertIsNone(places.coordinates_of(path))

    def test_so_does_the_viewer(self):                                # MD6
        path = self.with_packet()
        self.assertTrue(Q.about(path)["located"])
        self.assertEqual(Q.unlocate(path)["taken"], 1)
        self.assertFalse(Q.about(path)["located"])

    def timeline_at(self, lat, lon, when):
        from core.store import store_path
        fix = timeline.Fix(lat=lat, lon=lon, local=when, offset_minutes=0,
                           kind="visit", accuracy=None)
        timeline.write_store(store_path("timeline.tsv"), [fix])

    def test_a_location_held_beside_or_in_the_xmp_is_a_location(self):    # MD7
        beside, inside, none = (self.put("s.jpg"), self.with_packet(),
                                self.put("n.jpg"))
        ew.write_gps_sidecar(beside, 25.0, 51.0)
        self.assertAlmostEqual(places.coordinates_of(inside)[0], 25.28538, 3)
        link = "https://maps.google.com/?q=10.0,20.0"
        plan, _r = self.run_task("pin", folder=self.lib, link=link,
                                 sidecar_only=True)
        self.assertEqual([r.source for r in plan.rows], [none])
        again = R.get("pin").make_plan({"folder": self.lib, "link": link,
                                        "sidecar_only": True})
        self.assertEqual(again.rows, [], "the second run has nothing left to do")

    def test_replacing_one_replaces_it_everywhere(self):              # MD7
        path = self.with_packet()
        ew.write_gps_sidecar(path, 25.0, 51.0)
        ew.write_gps(path, 10.0, 20.0)
        self.assertIn('GPSLatitude="10,0.00000N"', jpegseg.xmp_packet(path))
        self.assertEqual(sc.read(path)["exif:GPSLongitude"], "20,0.00000E")

    def test_the_map_reads_the_corrected_clock(self):                 # MD8
        path = self.put("x.HEIC", "plain.heic")
        when = photo.read_capture(path).taken + dt.timedelta(hours=5)
        ew.set_datetime(path, when)
        self.assertEqual(photo.read_gps(path).taken, when.replace(microsecond=0))
        self.assertEqual(photo.read_gps(path).taken, photo.read_capture(path).taken)


class Colours(Metadata):
    def test_a_partner_with_a_colour_of_its_own_keeps_it(self):       # MD9
        jpg = [self.put(n + ".JPG") for n in "abc"]
        raw = [self.put(n + ".RW2", root=self.raw) for n in "abc"]
        L.set_label(raw[0], "green")
        sc.write(raw[1], **{"xmp:Label": "Winner"})
        plan, _r = self.run_task("label", folder=self.lib, raw=self.raw,
                                 previews="", colour="red", replace=False)
        self.assertEqual([L.written_label(p) for p in raw],
                         ["Green", "Winner", "Red"])
        self.assertEqual({L.written_label(p) for p in jpg}, {"Red"})
        self.assertEqual({p for p, _w in plan.skipped}, set(raw[:2]))


if __name__ == "__main__":
    unittest.main()
