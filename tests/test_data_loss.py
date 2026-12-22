"""The ways the December 2026 audit found to lose photos, edits or settings.

One class for each, named after what must be true now. The ids are the ones in
docs/AUDIT.md.
"""

import json
import os
import shutil
import sys
import tempfile
import threading
import time
import unittest
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)

import app.tasks                                    # noqa: E402,F401
from app import cli, fence, registry as R           # noqa: E402
from core import exifwrite as ew                    # noqa: E402
from core import filesops, flows, moves, settings as S, sidecar as sc, store  # noqa: E402
from core import labels as L                        # noqa: E402

FIX = os.path.join(ROOT, "tests", "fixtures")
RDF = "{http://www.w3.org/1999/02/22-rdf-syntax-ns#}"
XMP = "{http://ns.adobe.com/xap/1.0/}"
YEARS_AGO = time.time() - 3 * 365 * 86400

try:
    from PIL import Image
except ImportError:
    Image = None


class Base(unittest.TestCase):
    def setUp(self):
        self.dir = os.path.realpath(tempfile.mkdtemp(prefix="loss-"))
        self._env = {k: os.environ.get(k) for k in ("PM_DATA",)}
        os.environ["PM_DATA"] = os.path.join(self.dir, "data")
        self._roots = list(fence.ALLOWED_ROOTS)
        fence.ALLOWED_ROOTS[:] = []
        self._broken = list(store.BROKEN)
        S.forget()
        self.lib = os.path.join(self.dir, "Photos")
        os.makedirs(self.lib)

    def tearDown(self):
        for k, v in self._env.items():
            os.environ.pop(k, None) if v is None else os.environ.__setitem__(k, v)
        fence.ALLOWED_ROOTS[:] = self._roots
        store.BROKEN[:] = self._broken
        S.forget()
        shutil.rmtree(self.dir, ignore_errors=True)

    def photo(self, *parts, fixture="rated.jpg", age=None, stars=None):
        path = os.path.join(self.lib, *parts)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        shutil.copy(os.path.join(FIX, fixture), path)
        if stars is not None:
            ew.write_rating(path, stars)
        if age:
            os.utime(path, (age, age))
        return path

    def run_task(self, name, **opts):
        task = R.get(name)
        plan = task.make_plan(opts)
        self.assertEqual(plan.blocked, "", plan.blocked)
        return plan, task.apply(plan)

    @staticmethod
    def bytes_of(path):
        with open(path, "rb") as fh:
            return fh.read()


class CleanUpTakesOnlyWhatWasAgreedTo(Base):
    OPTS = dict(confirm=True, recycle=False)

    def test_rm1_a_photo_culled_a_minute_ago_is_recent_whatever_its_own_date(self):
        for n in range(3):
            self.photo("2021", f"{n}.jpg", stars=1, age=YEARS_AGO)
        _p, done = self.run_task("cull", folder=self.lib, jpeg_at_or_below=2,
                                 raw_at_or_below=-1)
        self.assertEqual(done.done, 3)
        plan = R.get("cleanup").make_plan(
            dict(self.OPTS, folder=self.lib, older_than=30, empty=False))
        self.assertEqual(plan.rows, [])
        self.assertEqual(len(plan.skipped), 1)

    def test_rm2_a_pile_in_a_skipped_folder_is_left(self):
        self.photo("2023", "Keep", "_Culled", "a.jpg")
        self.photo("2023", "Other", "_Culled", "b.jpg")
        keep = os.path.join(self.lib, "2023", "Keep")
        os.makedirs(os.path.join(keep, "empty"))
        _p, done = self.run_task("cleanup", folder=self.lib, skip_here=keep, **self.OPTS)
        self.assertGreater(done.done, 0)
        self.assertTrue(os.path.isfile(os.path.join(keep, "_Culled", "a.jpg")))
        self.assertTrue(os.path.isdir(os.path.join(keep, "empty")))
        self.assertFalse(os.path.exists(os.path.join(self.lib, "2023", "Other",
                                                     "_Culled")))

    def test_rm2_a_pile_is_left_when_the_skipped_folder_is_inside_it(self):
        path = self.photo("_Culled", "2020", "a.jpg")
        S.save({"exclude": os.path.dirname(path)})
        plan = R.get("cleanup").make_plan(dict(self.OPTS, folder=self.lib))
        self.assertEqual([r.source for r in plan.rows], [])

    def test_rm6_a_file_that_arrived_after_the_list_is_not_deleted(self):
        self.photo("_Culled", "a.jpg")
        task = R.get("cleanup")
        plan = task.make_plan(dict(self.OPTS, folder=self.lib))
        new = self.photo("_Culled", "new.jpg")
        done = task.apply(plan)
        self.assertEqual((done.done, done.failed), (0, 1))
        self.assertTrue(os.path.isfile(new))


class AValueNobodyCanReadIsRefused(Base):
    def setUp(self):
        super().setUp()
        S.save({"library": self.lib})
        self.pile = self.photo("_Culled", "a.jpg")

    def cleanup(self, *more):
        return cli.main(["cleanup", "--confirm", "true", "--apply", *more])

    def test_rm4_each_bad_value_exits_2_and_leaves_the_pile(self):
        os.makedirs(os.path.join(self.dir, "#recycle"))
        for bad in (["--recycle", "maybe"], ["--older_than", "30d"],
                    ["--older_than", "1,000"], ["--older_than"],
                    ["--older_than", "nan"], ["--older_than", "-5"],
                    ["--culled", "ja"], ["stray"]):
            with self.subTest(bad=bad):
                self.assertEqual(self.cleanup(*bad), 2)
                self.assertTrue(os.path.isfile(self.pile))

    def test_rm4_y_means_yes(self):
        os.makedirs(os.path.join(self.dir, "#recycle"))
        self.assertEqual(self.cleanup("--recycle", "Y"), 0)
        inside = [n for _h, _d, names in os.walk(os.path.join(self.dir, "#recycle"))
                  for n in names]
        self.assertEqual(inside, ["a.jpg"])

    def test_a_word_the_api_sends_that_means_nothing_is_the_default(self):
        flag = R.Flag("x", "X", default=True)
        self.assertTrue(flag.coerce("maybe"))
        self.assertFalse(flag.coerce("no"))


class ALinkIsNotACopy(Base):
    @unittest.skipIf(os.name == "nt", "links need a right on Windows")
    def test_rm3_the_photo_stays_and_so_does_the_link(self):
        real = self.photo("a", "b", "P1.JPG")
        os.symlink(real, os.path.join(self.lib, "P1.JPG"))
        os.link(real, os.path.join(self.lib, "hard.JPG"))
        plan = R.get("duplicates").make_plan({"folder": self.lib})
        self.assertEqual(plan.rows, [])
        self.assertEqual(len(plan.skipped), 2, "and it says so")
        self.assertTrue(os.path.isfile(real))

    def test_rm3_a_real_copy_is_still_found(self):
        self.photo("a", "P1.JPG")
        self.photo("b", "P1.JPG")
        self.assertEqual(len(R.get("duplicates").make_plan(
            {"folder": self.lib}).rows), 1)


class AShotIsNumberedAsOne(Base):
    def setUp(self):
        super().setUp()
        S.save({"library": self.lib})
        self.plain = self.photo("A", "x.JPG", stars=1)
        self.rated = self.photo("B", "x.JPG", stars=2)
        sc.write(self.rated, **{"xmp:Rating": "5"})
        self.raw = os.path.join(self.lib, "B", "x.RW2")
        with open(self.raw, "wb") as fh:
            fh.write(b"the RAW file of B")
        self.five = self.bytes_of(self.rated)

    def the_five_star_one(self, where):
        names = [n for n in os.listdir(where) if n.lower().endswith(".jpg")]
        mine = [n for n in names
                if self.bytes_of(os.path.join(where, n)) == self.five]
        self.assertEqual(len(mine), 1, names)
        return os.path.join(where, mine[0]), [os.path.join(where, n) for n in names
                                              if n != mine[0]]

    def check(self, where):
        mine, others = self.the_five_star_one(where)
        self.assertEqual(ew.rating_of(mine), 5)
        self.assertEqual([ew.rating_of(o) for o in others], [1])
        self.assertTrue(os.path.isfile(os.path.splitext(mine)[0] + ".RW2"))

    def test_od1_sort_into_folders(self):
        plan, done = self.run_task("bydate", folder=self.lib)
        self.assertEqual(done.failed, 0)
        targets = [r.target for r in plan.rows]
        self.assertEqual(len(targets), len(set(targets)), "the plan shows real names")
        self.assertTrue(all(os.path.isfile(t) for t in targets))
        self.check(os.path.dirname(targets[0]))
        back = moves.put_back(done.moves)
        self.assertEqual((back["failed"], back["refused"]), (0, []))
        self.assertEqual(ew.rating_of(self.rated), 5)

    def test_od1_a_file_that_arrives_after_the_list(self):
        shutil.rmtree(os.path.join(self.lib, "A"))
        task = R.get("bydate")
        plan = task.make_plan({"folder": self.lib})
        home = os.path.dirname(plan.rows[0].target)
        os.makedirs(home)
        shutil.copy(os.path.join(FIX, "rated.jpg"), os.path.join(home, "x.JPG"))
        ew.write_rating(os.path.join(home, "x.JPG"), 1)
        self.assertEqual(task.apply(plan).failed, 0)
        self.check(home)

    def test_od1_file_explorer(self):
        for move in (False, True):
            with self.subTest(move=move):
                got = filesops.run(filesops.gather([self.rated, self.raw],
                                                   os.path.dirname(self.plain)), move)
                self.assertEqual(got["failed"], 0)
                self.check(os.path.dirname(self.plain))
                for n in ("x_1.JPG", "x_1.xmp", "x_1.RW2"):
                    os.remove(os.path.join(self.lib, "A", n))


class DevelopTakesBackOnlyItsOwnCopies(Base):
    def setUp(self):
        super().setUp()
        self.out = os.path.join(self.dir, "Develop")
        S.save({"library": self.lib, "develop": self.out})
        self.a = self.photo("A", "a.jpg", stars=5)
        self.b = self.photo("A", "b.jpg", stars=5)
        self.c = self.photo("A", "c.jpg", stars=5)
        self.go()
        self.sent = {n: os.path.join(self.out, "A", n + ".jpg") for n in "abc"}
        for path in self.sent.values():
            self.assertTrue(os.path.isfile(path))

    def go(self):
        return self.run_task("develop", folder=self.lib, develop=self.out)

    def test_od2_work_done_in_the_tree_outlives_a_rerun(self):
        mine = []
        for name in ("a-Edit.jpg", "a.dng", "a.xmp", "notes.txt", ".stignore"):
            mine.append(os.path.join(self.out, "A", name))
            with open(mine[-1], "w") as fh:
                fh.write("mine")
        plan, done = self.go()
        self.assertEqual(done.failed, 0)
        self.assertEqual([p for p in mine if not os.path.isfile(p)], [])
        self.assertTrue(any("left in the develop tree" in why
                            for _p, why in plan.skipped))

    def test_od2_an_edited_copy_and_the_last_copy_are_kept(self):
        with open(self.sent["a"], "ab") as fh:
            fh.write(b"edited on the tablet")
        os.remove(self.b)
        for path in (self.a, self.c):
            ew.write_rating(path, 1)
        self.go()
        self.assertTrue(os.path.isfile(self.sent["a"]), "edited in place")
        self.assertTrue(os.path.isfile(self.sent["b"]), "its original is gone")
        self.assertFalse(os.path.exists(self.sent["c"]), "a finished copy goes")

    def test_od2_a_copy_sent_before_the_list_was_kept(self):
        os.remove(store.store_path("develop_sent.json"))
        ew.write_rating(self.c, 1)
        self.go()
        self.assertFalse(os.path.exists(self.sent["c"]))

    def test_od2_a_copy_edited_after_the_list_was_made(self):
        ew.write_rating(self.c, 1)
        task = R.get("develop")
        plan = task.make_plan({"folder": self.lib, "develop": self.out})
        with open(self.sent["c"], "ab") as fh:
            fh.write(b"edited just now")
        self.assertEqual(task.apply(plan).failed, 1)
        self.assertTrue(os.path.isfile(self.sent["c"]))


@unittest.skipIf(Image is None, "Make previews needs Pillow")
class ARemadePreviewKeepsItsRating(Base):
    def setUp(self):
        super().setUp()
        self.prev = os.path.join(self.dir, "Previews")
        S.save({"library": self.lib, "previews": self.prev})
        self.src = self.photo("A", "a.jpg", stars=0)
        with Image.open(self.src) as im:
            exif = im.info["exif"]
            im.convert("RGB").resize((900, 600)).save(self.src, "JPEG", exif=exif)
        self.go(400)
        self.made = os.path.join(self.prev, "A", "a.jpg")

    def go(self, edge):
        return self.run_task("previews", folder=self.lib, profile="custom",
                             long_edge=edge)

    def test_od3_another_size(self):
        ew.write_rating(self.made, 5)
        L.write_label_in_jpeg(self.made, "Red")
        plan, done = self.go(350)
        self.assertEqual((len(plan.rows), done.failed), (1, 0))
        with Image.open(self.made) as im:
            self.assertEqual(max(im.size), 350)
        self.assertEqual(ew.rating_of(self.made), 5)
        self.assertEqual(L.written_label(self.made), "Red")

    def test_od3_a_newer_photo(self):
        ew.write_rating(self.made, 4)
        later = time.time() + 100
        os.utime(self.src, (later, later))
        self.go(400)
        self.assertEqual(ew.rating_of(self.made), 4)

    def test_od3_rated_after_the_list_was_made(self):
        task = R.get("previews")
        plan = task.make_plan({"folder": self.lib, "profile": "custom",
                               "long_edge": 350})
        ew.write_rating(self.made, 3)
        self.assertEqual(task.apply(plan).failed, 0)
        self.assertEqual(ew.rating_of(self.made), 3)

    def test_od3_two_different_ratings_are_left_for_a_person(self):
        ew.write_rating(self.made, 5)
        ew.write_rating(self.src, 2)
        later = time.time() + 100
        os.utime(self.src, (later, later))
        plan, _done = self.go(400)
        self.assertEqual(plan.rows, [])
        self.assertIn("marked differently", plan.skipped[0][1])
        self.assertEqual(ew.rating_of(self.made), 5)


# Exactly what this app wrote for a new sidecar up to 4.0.2.
BROKEN = """<?xpacket begin="\ufeff" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/">
 <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
  <rdf:Description rdf:about=""
    xmlns:exif="http://ns.adobe.com/exif/1.0/"
    xmlns:xmp="http://ns.adobe.com/xap/1.0/"
    xmlns:dc="http://purl.org/dc/elements/1.1/">
    exif:GPSLatitude="25,17.12300N"
    xmp:Label="R&B"
    xmp:Rating="4"
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>
<?xpacket end="w"?>
"""


class ASidecarOtherProgramsCanRead(Base):
    def attrs(self, path):
        """As an XML parser sees it, which is how every other program does."""
        with open(path, encoding="utf-8") as fh:
            return ET.fromstring(fh.read()).find(f".//{RDF}Description").attrib

    def raw(self, name="r.ARW"):
        path = os.path.join(self.lib, name)
        with open(path, "wb") as fh:
            fh.write(b"raw")
        return path

    def test_md1_every_kind_of_new_sidecar(self):
        import datetime as dt
        exif = "{http://ns.adobe.com/exif/1.0/}"
        for name, write, key, value in (
                ("1.ARW", lambda p: ew.set_rating(p, 4), XMP + "Rating", "4"),
                ("2.ARW", lambda p: L.set_label(p, "red"), XMP + "Label", "Red"),
                ("3.ARW", lambda p: ew.write_gps_sidecar(p, 25.5, 51.5),
                 exif + "GPSLatitude", "25,30.00000N"),
                ("4.ARW", lambda p: ew.set_datetime(p, dt.datetime(2024, 5, 1, 9)),
                 exif + "DateTimeOriginal", "2024-05-01T09:00:00"),
                ("5.ARW", lambda p: sc.write(p, **{"xmp:Label": 'R&B "x"'}),
                 XMP + "Label", 'R&B "x"')):
            with self.subTest(name=name):
                path = self.raw(name)
                write(path)
                self.assertEqual(self.attrs(sc.sidecar_path(path))[key], value)

    def test_md1_the_next_write_repairs_an_old_one(self):
        for n, write in enumerate((lambda p: ew.set_rating(p, 2),
                                   lambda p: sc.set_keywords(p, ["sea"]),
                                   lambda p: sc.drop(p, "exif:GPS"))):
            path = self.raw(f"{n}.ARW")
            with open(sc.sidecar_path(path), "w", encoding="utf-8") as fh:
                fh.write(BROKEN)
            sc.forget()
            write(path)
            got = self.attrs(sc.sidecar_path(path))
            self.assertEqual(got[XMP + "Label"], "R&B")
            self.assertEqual(got[XMP + "Rating"], "2" if n == 0 else "4")

    def test_md1_repair_sidecars_does_the_rest_and_only_those(self):
        path = self.raw()
        side = sc.sidecar_path(path)
        with open(side, "w", encoding="utf-8") as fh:
            fh.write(BROKEN)
        good = self.raw("good.ARW")
        ew.set_rating(good, 3)
        was = self.bytes_of(sc.sidecar_path(good))
        plan, done = self.run_task("mend_xmp", folder=self.lib)
        self.assertEqual([r.source for r in plan.rows], [side])
        self.assertEqual((done.done, done.failed), (1, 0))
        self.assertEqual(self.attrs(side)[XMP + "Rating"], "4")
        self.assertEqual(self.bytes_of(sc.sidecar_path(good)), was)
        self.assertEqual(R.get("mend_xmp").make_plan({"folder": self.lib}).rows, [])

    def test_md1_somebody_elses_text_is_not_touched(self):
        for text in ("", "not xml", sc.TEMPLATE.format(body=""),
                     '<rdf:Description rdf:about="">\n   <dc:x>a="b"</dc:x>'):
            self.assertEqual(sc.mend(text), text)


class SettingsSurvive(Base):
    def test_pl2_two_saves_at_once_both_count(self):
        S.save({"library": self.lib})
        trouble = []

        def many(key):
            try:
                for n in range(120):
                    S.save({key: f"{key}-{n}"})
            except Exception as exc:                 # noqa: BLE001
                trouble.append(exc)
        threads = [threading.Thread(target=many, args=(k,))
                   for k in ("server_name", "bracket_tag", "filed_into")]
        for t in threads:
            t.start()
        while any(t.is_alive() for t in threads):
            with open(store.store_path(S.FILE), encoding="utf-8") as fh:
                json.load(fh)                        # whole, every time
        self.assertEqual(trouble, [])
        got = S.load()
        self.assertEqual([got[k] for k in ("library", "server_name", "bracket_tag",
                                           "filed_into")],
                         [self.lib, "server_name-119", "bracket_tag-119",
                          "filed_into-119"])
        self.assertEqual([n for n in os.listdir(os.environ["PM_DATA"])
                          if n.endswith(".part")], [])

    def test_pl3_a_damaged_file_is_kept_and_said(self):
        from app import server
        S.save({"library": self.lib})
        path = store.store_path(S.FILE)
        half = self.bytes_of(path)[:60]
        with open(path, "wb") as fh:
            fh.write(half)
        self.assertIn("settings.json could not be read", server.health()["trouble"])
        S.save({"server_name": "NAS"})
        kept = [n for n in os.listdir(os.environ["PM_DATA"]) if ".broken-" in n]
        self.assertEqual(len(kept), 1)
        self.assertEqual(self.bytes_of(os.path.join(os.environ["PM_DATA"], kept[0])),
                         half)
        self.assertIn(kept[0], server.health()["trouble"])

    def test_pl3_a_setting_from_a_newer_version_is_kept(self):
        path = store.store_path(S.FILE)
        with open(path, "w", encoding="utf-8") as fh:
            json.dump({"library": self.lib, "from_the_future": 7}, fh)
        S.save({"server_name": "NAS"})
        with open(path, encoding="utf-8") as fh:
            got = json.load(fh)
        self.assertEqual((got["from_the_future"], got["library"]), (7, self.lib))

    def test_pl3_flows_from_a_newer_version_are_kept(self):
        path = store.store_path(flows.FILE)
        with open(path, "w", encoding="utf-8") as fh:
            json.dump({"v": 99, "flows": []}, fh)
        self.assertTrue(flows.write([flows.Flow(id="a", name="A")]))
        self.assertEqual([f.id for f in flows.read()], ["a"])
        self.assertEqual(len([n for n in os.listdir(os.environ["PM_DATA"])
                              if n.startswith("flows.broken-")]), 1)


class TheSameFoldersForEveryWayIn(Base):
    """The page, the command line and a flow's steps keep to one limit."""

    def setUp(self):
        super().setUp()
        self.other = os.path.join(self.dir, "Documents")
        for n in ("a", "b"):
            os.makedirs(os.path.join(self.other, n))
            shutil.copy(os.path.join(FIX, "rated.jpg"),
                        os.path.join(self.other, n, "x.jpg"))
        S.save({"library": self.lib})

    def duplicates(self, folder):
        return cli.main(["duplicates", "--folder", folder, "--apply"])

    def test_with_no_limit_set_it_is_the_folders_in_setup(self):
        self.assertTrue(fence.path_allowed(os.path.join(self.lib, "x")))
        self.assertFalse(fence.path_allowed(self.other))
        self.assertFalse(fence.path_allowed("/etc/hostname"))

    def test_the_command_line_keeps_to_it(self):
        self.assertEqual(self.duplicates(self.other), 2)
        self.assertEqual(len(os.listdir(self.other)), 2)
        self.assertEqual(self.duplicates(self.lib), 0)

    def test_and_to_allowed_roots(self):
        fence.ALLOWED_ROOTS[:] = [self.lib]
        self.assertEqual(self.duplicates(self.other), 2)
        fence.ALLOWED_ROOTS[:] = [os.path.realpath(os.sep)]
        self.assertEqual(self.duplicates(self.other), 0, "/ is the whole machine")

    def test_also_allowed_lets_a_folder_in_from_the_command_line(self):
        self.assertEqual(cli.main(["setup", "--also_allowed", self.other,
                                   "--apply"]), 0)
        self.assertEqual(self.duplicates(self.other), 0)

    def test_every_box_on_setup_is_saved(self):
        """Also allowed was drawn, filled in, and dropped without a word."""
        from app.tasks import setup
        self.assertEqual([o.name for o in R.get("setup").options
                          if getattr(o, "setting", "") and o.name not in setup.FIELDS],
                         [])

    def test_a_new_install_can_choose_its_first_folder(self):
        S.save({"library": ""})
        self.assertTrue(fence.nothing_chosen())
        self.assertEqual(self.duplicates(self.lib), 2)
        self.assertEqual(cli.main(["setup", "--library", self.lib, "--apply"]), 0)
        self.assertEqual(self.duplicates(self.lib), 0)

    def test_pl5_a_flow_step_keeps_to_it_when_it_runs(self):
        from app.tasks import automation
        flow = flows.Flow(id="f", name="F", on=True, steps=[flows.Step(
            id="s", task="duplicates", watch="library",
            opts={"folder": self.other})])
        got = automation.one_pass(flow, force="s")
        self.assertTrue(got[0]["failed"])
        self.assertIn("outside the folders", got[0]["said"])
        self.assertEqual(len(os.listdir(self.other)), 2)


if __name__ == "__main__":
    unittest.main()
