"""The medium and low metadata bugs of the December 2026 audit (MD15 to MD41)."""

import datetime as dt
import json
import os
import struct
import sys
import unittest
import xml.dom.minidom as xml
from unittest import mock

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)

from core import (exif as E, exifwrite as ew, jpegseg, labels as L, maplink,  # noqa: E402
                  quickedit as Q, runlog, sidecar as sc, tags, tagwrite as T,
                  timeline)
from app.tasks.label import CLEAR                   # noqa: E402
from core.photo import read_capture, read_gps        # noqa: E402
from tests.test_high_metadata import Metadata, PACKET  # noqa: E402

HEAD = ('<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org'
        '/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" ')
TAIL = "</rdf:Description></rdf:RDF></x:xmpmeta>"


class Base(Metadata):
    def side(self, path, body, raw=None):
        out = os.path.splitext(path)[0] + ".xmp"
        with open(out, "wb") as fh:
            fh.write(raw if raw is not None else body.encode("utf-8"))
        return out

    def bytes(self, path):
        with open(path, "rb") as fh:
            return fh.read()

    def packet(self, path, text):
        buf = self.bytes(path)
        with open(path, "wb") as fh:
            fh.write(ew._with_packet(buf, text))

    def parses(self, text):
        return xml.parseString(text.lstrip("\ufeff").encode("utf-8"))


class SidecarText(Base):
    def test_every_encoding_survives_an_edit(self):                       # MD15
        body = (HEAD + 'xmlns:dc="http://purl.org/dc/elements/1.1/">\r\n<dc:creator>'
                "Zoë</dc:creator>\r\n" + TAIL)
        said = '<?xml version="1.0" encoding="iso-8859-1"?>\r\n' + body
        for name, raw, how in (
                ("u16.rw2", body.encode("utf-16"), "utf-16"),
                ("be.rw2", b"\xfe\xff" + body.encode("utf-16-be"), "utf-16"),
                ("latin.rw2", said.encode("latin-1"), "latin-1"),
                ("utf8.rw2", body.encode("utf-8"), "utf-8")):
            with self.subTest(name):
                path = self.put(name)
                side = self.side(path, "", raw)
                ew.set_rating(path, 4)
                text = self.bytes(side).decode(how)
                self.assertIn("Zoë", text)
                self.assertIn("\r\n", text)
                self.assertNotIn("\n\n", text.replace("\r", ""))
                self.assertEqual(ew.rating_of(path), 4)
                Q.add_tag(path, "بحر")
                self.assertEqual(tags.tags_of(path), ["بحر"])

    def test_an_encoding_nothing_names_is_left_alone(self):               # MD15
        path = self.put("x.rw2")
        raw = (HEAD + ">Zoë" + TAIL).encode("latin-1")
        side = self.side(path, "", raw)
        with self.assertRaises(ValueError):
            ew.set_rating(path, 4)
        self.assertEqual(self.bytes(side), raw)

    def test_single_quotes_and_the_old_prefix_are_the_same_rating(self):  # MD16
        for body in ("xmlns:xmp='http://ns.adobe.com/xap/1.0/' xmp:Rating='2'>",
                     'xmlns:xap="http://ns.adobe.com/xap/1.0/" xap:Rating="2">'):
            with self.subTest(body):
                path = self.put("q.rw2")
                side = self.side(path, HEAD + body + TAIL)
                self.assertEqual(ew.rating_of(path), 2)
                ew.set_rating(path, 5)
                text = self.bytes(side).decode()
                self.parses(text)
                self.assertEqual(text.count("Rating="), 1)
                self.assertEqual(ew.rating_of(path), 5)
                L.set_label(path, "red", in_file=False)
                self.parses(self.bytes(side).decode())
                os.remove(side)
                photo = self.put("q.jpg")
                self.packet(photo, HEAD + body + TAIL)
                ew.set_rating(photo, 5)
                self.parses(jpegseg.xmp_packet(photo))
                self.assertEqual(ew.rating_of(photo), 5)

    def test_an_apostrophe_goes_into_single_quotes(self):                 # MD16
        got = sc.merge(HEAD + "xmlns:xmp='http://ns.adobe.com/xap/1.0/' "
                       "xmp:Label='Red'>" + TAIL, {"xmp:Label": "Ali's"})
        self.parses(got)
        self.assertEqual(sc.values_in(got)["xmp:Label"], "Ali's")

    def test_a_location_in_single_quotes_is_removed(self):                # MD16
        got, n = sc.without(PACKET.replace('"25,17.123N"', "'25,17.123N'"),
                            "exif:GPS")
        self.assertEqual(n, 2)
        self.assertNotIn("25,17", got)

    def test_a_new_sidecar_is_the_photos_owners(self):                    # MD31
        path = self.put("o.rw2")
        with mock.patch("core.perms.like") as like:
            sc.set_keywords(path, ["sea"])
        like.assert_called_once()

    def test_coordinates_never_hold_sixty(self):                          # MD37
        near = 25 + 59.9999999 / 60
        self.assertEqual(sc.dms_text(near, "N", "S"), "26,0.00000N")
        self.assertEqual(ew.to_rationals(53.9 + 1e-10)[1:], [(54, 1), (0, 10000)])

    def test_a_failed_write_leaves_nothing_beside_the_photo(self):        # MD35
        path = self.put("f.jpg")
        for write in (lambda: ew.write_rating(path, 3),
                      lambda: ew.write_gps(path, 25.3, 51.5),
                      lambda: ew.write_datetime(path, dt.datetime(2020, 1, 1)),
                      lambda: T.write_xmp_keywords(path, ["sea"])):
            with mock.patch("core.replace.os.replace", side_effect=OSError("full")), \
                    self.assertRaises(OSError):
                write()
        self.assertEqual(os.listdir(self.lib), ["f.jpg"])


class Ratings(Base):
    def test_a_sidecar_that_says_no_stars_wins(self):                     # MD29
        path = self.put("z.jpg")
        ew.write_rating(path, 3)
        ew.write_rating_sidecar(path, 0)
        self.assertIsNone(ew.rating_of(path))
        L.set_label(path, "red", in_file=False)          # says nothing of stars
        self.assertIsNone(ew.rating_of(path))
        other = self.put("y.jpg")
        ew.write_rating(other, 3)
        L.set_label(other, "red", in_file=False)
        self.assertEqual(ew.rating_of(other), 3)

    def test_ratings_reach_a_photo_with_a_sidecar_and_one_with_no_exif(self):
        prev = os.path.join(self.dir, "Prev")                             # MD22
        os.makedirs(prev)
        for name, fixture in (("s.jpg", "plain.jpg"), ("n.jpg", "noexif.jpg")):
            self.put(name, fixture)
            ew.set_rating(self.put(name, fixture, prev), 5)
        ew.write_rating_sidecar(os.path.join(self.lib, "s.jpg"), 3)
        ask = dict(folder=prev, library=self.lib, raw="", brackets=False)
        _p, got = self.run_task("ratings", **ask)
        self.assertEqual((got.done, got.failed), (2, 0))
        plan, _r = self.run_task("ratings", **ask)
        self.assertEqual(plan.rows, [])

    def test_a_rating_stored_as_a_long_is_replaced_whole(self):           # MD38
        path = self.put("m.jpg")
        end = ">"
        table = [(E.T_RATING, 4, 1, struct.pack(end + "I", 2)),
                 (ew.RATING_PERCENT, 3, 1, struct.pack(end + "HH", 25, 0))]
        tiff = b"MM\0*" + struct.pack(end + "IH", 8, 2) + b"".join(
            struct.pack(end + "HHI", *row[:3]) + row[3] for row in table) + b"\0" * 4
        buf = ew._splice(self.bytes(path), tiff)
        with open(path, "wb") as fh:
            fh.write(buf)
        self.assertEqual(ew.read_rating(path), 2)
        ew.write_rating(path, 5)
        self.assertEqual(ew.read_rating(path), 5)
        t = E.exif_block(path)
        self.assertEqual(t.directory(t.first_ifd())[ew.RATING_PERCENT], 99)

    def test_rejected_is_said(self):                                      # MD41
        path = self.put("r.rw2")
        self.side(path, HEAD + 'xmlns:xmp="http://ns.adobe.com/xap/1.0/" '
                  'xmp:Rating="-1">' + TAIL)
        got = Q.state(path)
        self.assertEqual((got["stars"], got["rejected"]), (0, True))
        self.assertFalse(Q.set_stars(path, 2)["rejected"])


class Tags(Base):
    LR = (HEAD + 'xmlns:dc="http://purl.org/dc/elements/1.1/" '
          'xmlns:lr="http://ns.adobe.com/lightroom/1.0/"><dc:subject><rdf:Bag>'
          "<rdf:li>Rome</rdf:li></rdf:Bag></dc:subject><lr:hierarchicalSubject>"
          "<rdf:Bag><rdf:li>Travel|Italy|Rome</rdf:li></rdf:Bag>"
          "</lr:hierarchicalSubject>" + TAIL)

    def test_a_hierarchy_stays_one_and_can_be_removed(self):              # MD17
        path = self.put("h.jpg")
        self.packet(path, self.LR)
        side = self.side(path, self.LR)
        Q.add_tag(path, "sea")
        for text in (self.bytes(side).decode(), jpegseg.xmp_packet(path)):
            self.assertEqual(sc.keyword_lists(text),
                             (["Rome", "sea"], ["Travel|Italy|Rome"]))
        self.assertEqual(tags.windows_tags(path), ["Rome", "sea"])
        got = Q.remove_tag(path, "Travel|Italy|Rome")
        self.assertEqual(got["tags"], ["Rome", "sea"])
        os.remove(side)
        self.assertEqual(tags.tags_of(path), ["Rome", "sea"])

    def test_a_new_sidecar_keeps_the_photos_hierarchy(self):              # MD17
        path = self.put("h.jpg")
        self.packet(path, self.LR)
        Q.add_tag(path, "sea")
        self.assertIn("Travel|Italy|Rome", tags.tags_of(path))
        with open(sc.beside(path), encoding="utf-8") as fh:
            self.assertNotIn("Travel", str(sc.keyword_lists(fh.read())[0]))

    def test_a_hierarchy_you_type_is_a_tag(self):                         # MD17
        path = self.put("t.jpg")
        Q.add_tag(path, "Travel|Italy")
        Q.add_tag(path, "sea")
        self.assertEqual(tags.tags_of(path), ["Travel|Italy", "sea"])
        self.assertEqual(Q.remove_tag(path, "Travel|Italy")["tags"], ["sea"])

    def test_numeric_escapes_are_letters(self):                           # MD18
        path = self.put("c.rw2")
        self.side(path, self.LR.replace("Rome</rdf:li></rdf:Bag></dc",
                                        "Caf&#233; &amp;lt;</rdf:li></rdf:Bag></dc"))
        self.assertIn("Café &lt;", tags.tags_of(path))
        Q.add_tag(path, "sea")
        self.assertIn("Café &lt;", tags.tags_of(path))

    def test_a_tag_with_a_semicolon_is_one_tag(self):                     # MD33
        path = self.put("s.jpg")
        T.add(path, ["a;b"], in_sidecar=False)
        self.assertEqual(tags.tags_of(path), ["a;b"])
        T.remove(path, ["a;b"], in_sidecar=False)
        self.assertEqual(tags.tags_of(path), [])

    def test_the_viewer_reads_commas_as_tag_photos_does(self):            # MD33
        path = self.put("v.jpg")
        self.assertEqual(Q.add_tag(path, "one, two")["tags"], ["one", "two"])

    def test_sixty_edits_do_not_grow_the_file(self):                      # MD39
        path = self.put("g.jpg")
        T.add(path, ["first tag"], in_sidecar=False)
        size, before = os.path.getsize(path), read_capture(path)
        for _ in range(30):
            T.add(path, ["another"], in_sidecar=False)
            T.remove(path, ["another"], in_sidecar=False)
        self.assertLessEqual(os.path.getsize(path), size)
        self.assertEqual(read_capture(path), before)
        self.assertEqual(tags.windows_tags(path), ["first tag"])


class Clock(Base):
    def shift(self, **opts):
        opts.setdefault("mode", "amount")
        return self.run_task("retime", folder=self.lib, raw="", mirror=False, **opts)

    def test_fractions_do_not_swap_two_frames(self):                      # MD19
        paths = [self.put("a.jpg"), self.put("b.jpg")]
        real = read_capture
        times = {paths[0]: dt.datetime(2024, 5, 1, 10, 0, 0, 900000),
                 paths[1]: dt.datetime(2024, 5, 1, 10, 0, 1, 100000)}

        def said(path):
            cap = real(path)
            cap.taken = times.get(path, cap.taken)
            return cap
        from app import registry as R
        with mock.patch("app.tasks.retime.read_capture", said):
            plan = R.get("retime").make_plan(dict(
                folder=self.lib, raw="", mirror=False, mode="photo",
                correct_time="2024-05-01 12:00:00"))
        self.assertEqual([r.target[-8:] for r in plan.rows], ["12:00:00", "12:00:01"])

    def test_each_date_moves_by_the_same_and_keeps_its_own(self):         # MD20
        path = self.put("scan.jpg")
        ew.write_datetime(path, dt.datetime(1987, 6, 1, 12, 0, 0))
        buf = self.bytes(path)
        # the digitised date, a different day from the one it was taken
        at, length, _ = ew._find_exif_segment(buf)
        tiff = bytearray(buf[at + 10:at + length])
        t = E.Tiff(bytes(tiff), 0)
        sub = int(t.directory(t.first_ifd())[E.T_EXIF_IFD])
        slots = ew._datetime_slots(bytes(tiff), t)
        self.assertGreaterEqual(len(slots), 2)
        first = next(t.u32(sub + 2 + e * 12 + 8) for e in range(t.u16(sub))
                     if t.u16(sub + 2 + e * 12) == E.T_DATE_ORIGINAL)
        other = next(s for s in slots if s != first)
        tiff[other:other + 19] = b"2015:03:04 08:00:00"
        with open(path, "wb") as fh:
            fh.write(ew._splice(buf, bytes(tiff)))
        dates = ('xmlns:exif="http://ns.adobe.com/exif/1.0/" '
                 'xmlns:photoshop="http://ns.adobe.com/photoshop/1.0/" '
                 'exif:DateTimeOriginal="1987-06-01T12:00:00+03:00" '
                 'photoshop:DateCreated="1987-06-01T12:00">')
        self.packet(path, HEAD + dates + TAIL)
        side = self.side(path, HEAD + dates + TAIL)
        self.shift(hours=1)
        self.assertEqual(read_capture(path).taken, dt.datetime(1987, 6, 1, 13))
        self.assertIn(b"2015:03:04 09:00:00", self.bytes(path))
        for text in (jpegseg.xmp_packet(path), self.bytes(side).decode()):
            self.assertIn('"1987-06-01T13:00:00+03:00"', text)
            self.assertIn('"1987-06-01T13:00"', text)

    def test_the_record_holds_the_shift(self):                            # MD21
        self.put("a.jpg")
        plan, result = self.shift(hours=3)
        kept = runlog.record("retime", plan.opts, result)
        self.assertIn("forward by 3 hours", " ".join(kept["details"]))

    def test_lone_raws_follow_and_videos_are_named(self):                 # MD25
        self.put("a.jpg")
        lone = self.put("b.rw2")
        was = read_capture(lone).taken
        clip = self.put("c.mp4", "tiny.mp4")
        plan, _r = self.shift(hours=2)
        self.assertEqual(read_capture(lone).taken - was, dt.timedelta(hours=2))
        self.assertIn(clip, [s[0] for s in plan.skipped])


class Places(Base):
    def test_geotag_and_pin_reach_a_raw(self):                            # MD24
        raw = self.put("only.rw2")
        when = read_capture(raw).taken
        os.makedirs(os.environ["PM_DATA"], exist_ok=True)
        timeline.write_store(os.path.join(os.environ["PM_DATA"], "timeline.tsv"),
                             [timeline.Fix(when, 0, 25.3, 51.5)])
        _p, got = self.run_task("geotag", folder=self.lib, phone="",
                                order="timeline_only")
        self.assertEqual(got.done, 1)
        self.assertIn("exif:GPSLatitude", sc.read(raw))
        self.assertNotIn("Every location", " ".join(got.details))         # MD28
        os.remove(sc.beside(raw))
        _p, got = self.run_task("pin", folder=self.lib, link="25.3, 51.5")
        self.assertEqual(got.done, 1)

    def test_nothing_claims_every_when_one_failed(self):                  # MD28
        self.put("a.jpg")
        self.put("b.jpg")
        real = ew.write_gps

        def some(path, *a, **k):
            if path.endswith("b.jpg"):
                raise OSError("read only")
            return real(path, *a, **k)
        with mock.patch("app.tasks.pin.write_gps", some):
            _p, got = self.run_task("pin", folder=self.lib, link="25.3, 51.5")
        self.assertEqual((got.done, got.failed), (1, 1))
        self.assertNotIn("Every location", " ".join(got.details))

    def test_the_satellite_time_survives_a_geotag(self):                  # MD34
        path = self.put("d.jpg", "phone_doha.jpg")
        was = E.exif_block(path)
        gps = was.directory(was.base + int(was.directory(
            was.first_ifd())[E.T_GPS_IFD]))
        self.assertTrue(gps.get(E.G_TIME))
        ew.write_gps(path, 48.85, 2.35)
        now = E.exif_block(path)
        after = now.directory(now.base + int(now.directory(
            now.first_ifd())[E.T_GPS_IFD]))
        self.assertEqual((after[E.G_TIME], after[E.G_DATE]),
                         (gps[E.G_TIME], gps[E.G_DATE]))
        self.assertAlmostEqual(read_gps(path).lat, 48.85, 5)

    def test_a_heic_that_keeps_its_place_says_so(self):                   # MD30
        path = self.put("h.heic", "phone_doha.heic")
        got = Q.unlocate(path)
        self.assertEqual((got["located"], got["taken"]), (True, 0))

    def test_links_in_every_shape(self):                                  # MD36
        for link in ("https://maps.google.com/?q=24.467%2C39.611",
                     "https://www.google.com/maps/search/24.467,+39.611?x=1",
                     "https://maps.apple.com/place?coordinate=24.467,39.611&n=A",
                     "24.467 39.611", "24.467\u00b0 N, 39.611\u00b0 E",
                     "24\u00b028'01.2\"N 39\u00b036'39.6\"E",
                     "https://www.openstreetmap.org/?mlat=24.467&mlon=39.611"
                     "#map=12/10.0/20.0"):
            with self.subTest(link):
                got = maplink.read(link)
                self.assertTrue(got.ok, got.why)
                self.assertAlmostEqual(got.lat, 24.467, 3)
                self.assertAlmostEqual(got.lon, 39.611, 3)
        self.assertEqual(maplink.read("https://x/maps?q=24,39").lat, 24)
        self.assertFalse(maplink.read("https://x/maps?q=24 39 High Street").ok)
        self.assertLess(maplink.read("33.86\u00b0 S, 151.2\u00b0 E").lat, 0)


class Timelines(Base):
    def test_the_last_day_is_included(self):                              # MD26
        from app.tasks.timeline import _day
        for text, last in (("2024-12-31", (2024, 12, 31)), ("2024-02", (2024, 2, 29)),
                           ("2024", (2024, 12, 31))):
            self.assertEqual(_day(text, last=True), dt.datetime(*last, 23, 59, 59))
        self.assertEqual(_day("2024"), dt.datetime(2024, 1, 1))

    def test_an_unreadable_date_is_refused(self):                         # MD26
        from app import registry as R
        plan = R.get("timeline").make_plan({"since": "junk"})
        self.assertIn("junk", plan.blocked)

    def export(self, doc, encoding="utf-8"):
        path = os.path.join(self.dir, "T.json")
        with open(path, "w", encoding=encoding) as fh:
            fh.write(doc if isinstance(doc, str) else json.dumps(doc))
        return path

    def test_one_odd_entry_costs_only_itself(self):                       # MD27
        at = "2024-05-01T10:00:00.000+03:00"
        spot = {"point": "24.4\u00b0, 39.6\u00b0", "time": at}
        doc = {"semanticSegments": [
            {"startTime": at, "endTime": at, "timelinePath": [None, spot]},
            {"startTime": at, "visit": {"topCandidate": "home"}}, 7],
            "rawSignals": [None, {"wifiScan": {}}]}
        odd = []
        got = timeline.read_export(self.export(doc, "utf-8-sig"), odd=odd)
        self.assertEqual((len(got), len(odd)), (1, 4))
        store = os.path.join(self.dir, "s.tsv")
        self.assertEqual(timeline.import_export(self.export(doc), store).odd, 4)

    def test_a_cut_off_export_is_explained(self):                         # MD27
        with self.assertRaisesRegex(ValueError, "cut short"):
            timeline.read_export(self.export('{"semanticSegments": ['))

    def test_repeats_are_kept_when_asked(self):                           # MD40
        fix = timeline.Fix(dt.datetime(2024, 5, 1), 0, 24.4, 39.6)
        self.assertEqual(len(timeline.merge([fix], [fix])), 1)
        self.assertEqual(len(timeline.merge([fix], [fix], repeats=True)), 2)


class Labels(Base):
    def colour(self, **opts):
        from core import settings
        settings.save({"label_red_name": "Edit"})
        ask = dict(folder=self.lib, raw=self.raw, previews="", colour="red",
                   mirror=False)
        ask.update(opts)
        return ask

    def test_a_half_finished_run_can_be_finished(self):                   # MD23
        photo, raw = self.put("c.jpg"), self.put("c.rw2", root=self.raw)
        L.set_label(photo, "red")
        ask = self.colour()
        plan, _r = self.run_task("label", **ask)
        self.assertEqual([r.source for r in plan.rows], [raw])
        self.assertEqual(L.colour_of(raw), "red")
        plan, _r = self.run_task("label", **ask)
        self.assertEqual(plan.rows, [])

    def test_no_colour_means_nothing_to_take_off(self):                   # MD32
        plain, red = self.put("p.jpg"), self.put("r.jpg")
        L.set_label(red, "red")
        ask = self.colour(colour=CLEAR)
        plan, _r = self.run_task("label", **ask)
        self.assertEqual([r.source for r in plan.rows], [red])
        self.assertIsNone(sc.beside(plain))
        plan, _r = self.run_task("label", **ask)
        self.assertEqual(plan.rows, [])


del Metadata, Base


if __name__ == "__main__":
    unittest.main()
