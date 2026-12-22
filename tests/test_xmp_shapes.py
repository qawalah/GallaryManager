"""XMP as other programs write it, edited by every writer here.

After each edit the document must still parse, hold what it held, and read back
what was written. One mistake in it and Lightroom reads none of it.
"""

import os
import shutil
import tempfile
import threading
import unittest
from xml.etree import ElementTree

from core import exifwrite, labels, sidecar, tags, tagwrite

FIX = os.path.join(os.path.dirname(__file__), "fixtures")
HEAD = ('<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF '
        'xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">')
NS = ('xmlns:xmp="http://ns.adobe.com/xap/1.0/" '
      'xmlns:dc="http://purl.org/dc/elements/1.1/" '
      'xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"')
TAIL = "</rdf:RDF></x:xmpmeta>"


def doc(inside="", attrs="", ns=NS):
    return (f'{HEAD}<rdf:Description rdf:about="" {ns} {attrs}>{inside}'
            f'</rdf:Description>{TAIL}')


SHAPES = {
    "a > in a value": doc(attrs='crs:Name="Fuji > Velvia" crs:Exposure2012="+0.50"'),
    "empty elements": doc("<xmp:Rating/><xmp:Label/><dc:subject/>"),
    "a comment": doc('<!-- xmp:Rating="1" <xmp:Label>Red</xmp:Label> -->'
                     "<xmp:Rating>2</xmp:Rating>"),
    "another prefix": doc(
        "<d:subject><rdf:Bag><rdf:li>Boat</rdf:li></rdf:Bag></d:subject>",
        ns=NS.replace("xmlns:dc", "xmlns:d")),
}


class EveryShape(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix="xmp-")
        self.addCleanup(shutil.rmtree, self.dir, True)

    def raw(self, text):
        path = os.path.join(self.dir, "a.ARW")
        open(path, "wb").close()
        with open(os.path.join(self.dir, "a.xmp"), "w", encoding="utf-8") as fh:
            fh.write(text)
        sidecar.forget(self.dir)
        return path

    def test_stars_colour_and_tags_into_each(self):
        for name, text in SHAPES.items():
            with self.subTest(name):
                path = self.raw(text)
                exifwrite.set_rating(path, 4)
                labels.set_label(path, "green")
                tagwrite.add(path, ["Beach"])
                after = sidecar.text_of(os.path.join(self.dir, "a.xmp"))
                ElementTree.fromstring(after)
                self.assertEqual(4, exifwrite.rating_of(path))
                self.assertEqual("green", labels.colour_of(path))
                self.assertIn("Beach", tags.tags_of(path))
                if "Fuji" in text:
                    self.assertIn('crs:Name="Fuji > Velvia"', after)
                if "<!--" in text:
                    self.assertIn('<!-- xmp:Rating="1"', after)
                if "Boat" in text:
                    self.assertEqual({"Boat", "Beach"}, set(tags.tags_of(path)))

    def test_a_tag_kept_as_cdata_is_a_tag(self):
        path = self.raw(doc("<dc:subject><rdf:Bag><rdf:li><![CDATA[R&B]]></rdf:li>"
                            "</rdf:Bag></dc:subject>"))
        self.assertEqual(["R&B"], tags.tags_of(path))
        tagwrite.add(path, ["Jazz"])
        self.assertEqual({"R&B", "Jazz"}, set(tags.tags_of(path)))

    def test_a_shape_it_cannot_add_to_is_refused_and_left(self):
        odd = doc('<xmp:Label rdf:parseType="Resource"><rdf:value>Red</rdf:value>'
                  "</xmp:Label>")
        path = self.raw(odd)
        got = labels.set_label(path, "green", in_file=False)
        after = sidecar.text_of(os.path.join(self.dir, "a.xmp"))
        ElementTree.fromstring(after)
        self.assertTrue(got["sidecar"] or after == odd)

    def test_a_packet_inside_a_photo(self):
        path = os.path.join(self.dir, "p.jpg")
        for name, text in SHAPES.items():
            with self.subTest(name):
                shutil.copy(os.path.join(FIX, "plain.jpg"), path)
                with open(path, "rb") as fh:
                    data = fh.read()
                data = tagwrite._replace_segment(
                    data, 0xE1, tagwrite.jpegseg.XMP_NS + b"\0" + text.encode(),
                    lambda d: d.startswith(tagwrite.jpegseg.XMP_NS))
                with open(path, "wb") as fh:
                    fh.write(data)
                exifwrite.write_rating(path, 4)
                labels.write_label_in_jpeg(path, "Green")
                tagwrite.write_xmp_keywords(path, ["Beach"])
                ElementTree.fromstring(tagwrite.jpegseg.xmp_packet(path))
                self.assertEqual(4, exifwrite.packet_rating(path))

    def test_a_colour_taken_off_beside_the_photo_is_off(self):
        path = os.path.join(self.dir, "p.jpg")
        shutil.copy(os.path.join(FIX, "plain.jpg"), path)
        labels.set_label(path, "red", in_sidecar=False)
        labels.set_label(path, "", in_file=False)
        self.assertEqual("", labels.colour_of(path))

    def test_a_shared_sidecar_moves_once(self):
        import datetime as dt
        jpg, raw = (os.path.join(self.dir, "s" + e) for e in (".jpg", ".ARW"))
        for one in (jpg, raw):
            shutil.copy(os.path.join(FIX, "plain.jpg"), one)
        with open(os.path.join(self.dir, "s.xmp"), "w", encoding="utf-8") as fh:
            fh.write(doc(attrs='xmp:CreateDate="2022-07-14T18:03:22"'))
        when = exifwrite.read_capture(jpg).taken + dt.timedelta(hours=1)
        for one in (jpg, raw):
            exifwrite.set_datetime(one, when)
        said = sidecar.values_in(sidecar.text_of(os.path.join(self.dir, "s.xmp")),
                                 ("xmp:CreateDate",))
        self.assertEqual("2022-07-14T19:03:22", said["xmp:CreateDate"])


class TwoAtOnce(unittest.TestCase):
    def test_a_tool_and_the_viewer_on_one_photo(self):
        from core import places, quickedit
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "a.jpg")
            for n in range(25):
                shutil.copy(os.path.join(FIX, "plain.jpg"), path)
                side = os.path.join(folder, "a.xmp")
                if os.path.exists(side):
                    os.remove(side)
                sidecar.forget(folder)
                at = [threading.Thread(target=t) for t in (
                    lambda: exifwrite.write_gps(path, 25.0, 51.0),
                    lambda: tagwrite.add(path, ["Tool"]),
                    lambda: quickedit._each.__wrapped__(
                        path, lambda p: exifwrite.set_rating(p, 5)))]
                for one in at:
                    one.start()
                for one in at:
                    one.join()
                self.assertEqual((25.0, 51.0), tuple(
                    round(v, 3) for v in places.coordinates_of(path)))
                self.assertEqual(5, exifwrite.read_rating(path))
                self.assertEqual(["Tool"], tags.tags_of(path))
                self.assertEqual({"a.jpg", "a.xmp"}, set(os.listdir(folder)))


if __name__ == "__main__":
    unittest.main()
