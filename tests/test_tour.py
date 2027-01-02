"""The tour: the main tools, in the order real photos need them.

Its whole claim is that each step needs the one before it, so that is what is
tested first, against the sample itself: Geotag finds nothing for the camera
until its clock is right, and sorting by place finds nothing without locations
and town names. Then a browser goes through it, pressing what it says to press.
"""

import os
import re
import shutil
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import app.tasks                                           # noqa: E402,F401
from app import page as P                                  # noqa: E402
from app import registry as R                              # noqa: E402
from app import server as S                                # noqa: E402
from app import start                                      # noqa: E402
from core import catalogue, demo, places, settings         # noqa: E402
from core.store import store_path                          # noqa: E402
from tests.test_first_use import OnThePage           # noqa: E402
from tests.test_page_behaviour import a_browser            # noqa: E402

TOWN = "place_year_country_city"


class TheTowns(unittest.TestCase):
    def test_every_sample_town_is_read(self):
        at = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, at, True)
        dump = os.path.join(at, demo.TOWNS_FILE)
        with open(dump, "w", encoding="utf-8") as fh:
            fh.write(demo.towns_text())
        got = places.import_dump(dump, os.path.join(at, "places.tsv"))
        self.assertEqual(got["towns"], len(demo.TOWNS))
        table = places.load(os.path.join(at, "places.tsv"))
        for name, (lat, lon) in demo.PLACES.items():
            self.assertTrue(places.from_coordinates(table, lat, lon).country, name)


@unittest.skipUnless(demo.have_pillow(), "building pictures needs Pillow")
class EachStepNeedsTheLast(unittest.TestCase):
    def setUp(self):
        self.dir = os.path.realpath(tempfile.mkdtemp(prefix="tour-"))
        self.was = os.environ.get("PM_DATA")
        os.environ["PM_DATA"] = os.path.join(self.dir, "config")
        self.mine = os.path.join(self.dir, "Mine")
        os.makedirs(self.mine)
        settings.save({"library": self.mine})
        self.root = os.path.join(self.dir, "Sample")
        self.do("demo", folder=self.root, doing="build", size="small", point=True)
        self.t = start._tour(self.root)

    def tearDown(self):
        if self.was is None:
            os.environ.pop("PM_DATA", None)
        else:
            os.environ["PM_DATA"] = self.was
        shutil.rmtree(self.dir, ignore_errors=True)

    def plan(self, name, **opts):
        task = R.get(name)
        return task.make_plan(task.coerce(opts))

    def do(self, name, **opts):
        p = self.plan(name, **opts)
        self.assertEqual(p.blocked, "", name)
        got = R.get(name).apply(p)
        self.assertEqual(got.failed, 0, got.details)
        return p

    def geotag(self):
        return dict(folder=self.t["inbox"], phone=self.t["inbox"],
                    order="photos_only")

    def from_camera(self, p):
        return [r for r in p.rows if demo.WALK_CAMERA in r.source.replace(os.sep, "/")]

    def test_the_clock_then_the_place_then_the_folder(self):
        by_place = dict(folder=self.t["inbox"], into=self.t["library"], shape=TOWN)
        self.assertEqual(self.from_camera(self.plan("geotag", **self.geotag())), [])
        self.do("retime", folder=self.t["camera"], mode="amount", days=self.t["days"])
        self.assertEqual(len(self.from_camera(self.do("geotag", **self.geotag()))), 8)
        self.assertTrue(self.plan("bydate", **by_place).blocked, "no town names yet")
        self.do("import-places", dump=self.t["towns"])
        self.do("bydate", **by_place)
        self.assertEqual(len(os.listdir(os.path.join(
            self.t["library"], "2026", "Portugal - Lisbon"))), 16)

    def test_it_knows_a_sample_that_was_practised_on(self):
        self.assertTrue(self.t["untouched"])
        self.do("retime", folder=self.t["camera"], mode="amount", days=1)
        self.assertFalse(start._tour(self.root)["untouched"])

    def test_the_samples_towns_go_with_the_sample(self):
        store = store_path("places.tsv")
        self.do("import-places", dump=self.t["towns"])
        self.do("demo", folder=self.root, doing="remove")
        self.assertFalse(os.path.exists(store))
        self.assertEqual(settings.load()["library"], self.mine)
        self.assertFalse(os.path.exists(self.root))

    def test_and_when_setup_goes_back_to_your_own_library(self):
        self.do("import-places", dump=self.t["towns"])
        self.do("setup", library=self.mine)
        self.assertFalse(os.path.exists(store_path("places.tsv")))

    def test_a_real_table_of_towns_is_never_taken_away(self):
        real = os.path.join(self.dir, "cities15000.txt")
        shutil.copy(self.t["towns"], real)
        self.do("import-places", dump=real)
        self.assertTrue(start._tour(self.root)["named"])
        self.do("demo", folder=self.root, doing="remove")
        self.assertTrue(os.path.exists(store_path("places.tsv")))


class TheSteps(unittest.TestCase):
    """The page's list of steps, against the tools it opens."""

    def test_every_step_opens_a_tool_with_boxes_it_has(self):
        at = os.path.join(os.path.dirname(P.__file__), "web", "library", "js",
                          "27-tour.js")
        with open(at, encoding="utf-8") as fh:
            table = fh.read().split("const TOURSTEPS = [")[1].split("\n];")[0]
        steps = re.findall(r'tool: "([\w-]+)"(?:, fill: t => \(\{(.*?)\}\))?', table, re.S)
        self.assertEqual([s[0] for s in steps],
                         ["retime", "geotag", "import-places", "bydate", "bydate",
                          "duplicates", "cull", "history"])
        for tool, fill in steps:
            has = {o.name for o in R.get(tool).options}
            self.assertLessEqual(set(re.findall(r"(\w+):", fill)), has, tool)


@unittest.skipUnless(a_browser()[0] and demo.have_pillow(), "no browser or Pillow here")
class TakingIt(OnThePage):
    """From Get started to the last card, pressing only what the page offers."""

    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        settings.save({"library": "", "inbox": ""})
        catalogue.forget_all()
        S.ALLOWED_ROOTS[:] = [cls.dir]
        cls.real = R.get("demo").coerce
        R.get("demo").coerce = lambda raw: dict(cls.real(raw), size="small")

    @classmethod
    def tearDownClass(cls):
        del R.get("demo").coerce
        super().tearDownClass()

    def step(self, pg, n):
        pg.wait_for_function(f"() => TOUR && TOUR.at === {n}", timeout=10000)
        pg.click("#tour .tourgo")

    def apply(self, pg):
        pg.click("#go")
        pg.wait_for_function("() => TOURPHASE === 'list'", timeout=20000)
        self.assertIn("Nothing has changed yet", pg.inner_text("#tour"))
        pg.click("#doit")
        self.done(pg)

    def done(self, pg):
        pg.wait_for_function("() => TOURPHASE === 'done'", timeout=30000)

    def read(self):
        """What the server's own index thread does a moment after a run."""
        catalogue.shared().refresh([settings.load()["library"]])

    def next(self, pg):
        pg.click("#tour .tourgo")

    def test_the_whole_way_through(self):
        def work(pg):
            pg.evaluate("() => goScreen('start')")
            pg.wait_for_selector("#trysample", timeout=10000)
            pg.click("#start-library button:has-text('Take a tour')")
            pg.click("button:has-text('Build it')")
            pg.wait_for_function("() => TOUR && TOUR.at === 0", timeout=60000)
            for n in range(4):                 # clock, geotag, towns, place
                self.step(pg, n)
                pg.wait_for_function("() => TOURPHASE === 'open'", timeout=10000)
                self.apply(pg)
                self.next(pg)
            self.step(pg, 4)                   # the map
            self.done(pg)
            self.assertEqual(pg.evaluate("() => SCREEN"), "places")
            self.next(pg)
            for n in (5, 6):                   # by date, duplicates
                self.step(pg, n)
                pg.wait_for_function("() => TOURPHASE === 'open'", timeout=10000)
                self.apply(pg)
                self.next(pg)
            inbox = os.path.join(self.dir, start.SAMPLE, demo.INBOX)
            self.assertEqual([f for _h, _d, fs in os.walk(inbox) for f in fs],
                             ["scan-0014.jpg"])
            self.read()
            self.step(pg, 7)                   # one star
            # What the grid held when the sample was built (the library before it)
            # is still in SHOTS until Photos opens and asks again, so wait for the
            # tiles on that screen, which are what somebody would press.
            pg.wait_for_function("() => SCREEN === 'photos' && !LOADING"
                                 " && document.querySelector('#tiles .shot')", timeout=20000)
            pg.evaluate("() => openShot(SHOTS[0].path)")
            pg.wait_for_selector("#vstars .vstar", timeout=10000)
            pg.wait_for_function("() => viewItem(viewerPath()).fresh", timeout=10000)
            path = pg.evaluate("() => viewerPath()")
            self.assertIn("Lisbon", path, "the newest are the ones just sorted")
            pg.click("#vstars .vstar[data-n='1']")
            self.done(pg)
            pg.evaluate("() => viewerClose()")
            self.next(pg)
            self.step(pg, 8)                   # cull
            pg.wait_for_function("() => TOURPHASE === 'open'", timeout=10000)
            self.apply(pg)
            self.assertFalse(os.path.exists(path))
            self.next(pg)
            self.step(pg, 9)                   # and back
            pg.wait_for_selector("#out button:has-text('Put it back')", timeout=15000)
            pg.click("#out button:has-text('Put it back') >> nth=0")
            pg.wait_for_function("() => TOURPHASE === 'list'", timeout=20000)
            pg.click("#doit")
            self.done(pg)
            self.assertTrue(os.path.exists(path))
            self.next(pg)
            self.assertIn("That is the whole tour", pg.inner_text("#tour"))
            # a reload keeps it, and it goes away with the sample
            pg.reload()
            pg.wait_for_selector("#tour", timeout=20000)
            pg.click("#tour button:has-text('Remove the sample')")
            pg.wait_for_selector("#o_doing", timeout=10000)
            self.assertEqual(pg.input_value("#o_doing"), "remove")
            self.assertFalse(pg.query_selector("#tour"))
            # asked for again on a sample already used, it offers a new one
            pg.evaluate("() => { takeTour(); }")
            pg.click(".sure button:has-text('Build a new one')")
            pg.wait_for_function("() => TOUR && TOUR.at === 0", timeout=60000)
            self.assertTrue(start._tour(os.path.join(self.dir, start.SAMPLE))["untouched"])
            # a phone keeps every button on the screen, over its bottom bar
            pg.set_viewport_size({"width": 390, "height": 844})
            box = pg.eval_on_selector("#tour", "e => { const r = e.getBoundingClientRect();"
                " return [r.left, r.right, r.bottom, e.scrollWidth - e.clientWidth]; }")
            bar = pg.eval_on_selector("#bottom", "e => e.getBoundingClientRect().top")
            self.assertGreaterEqual(box[0], 0)
            self.assertLessEqual(box[1], 390)
            self.assertLessEqual(box[2], bar)
            self.assertLessEqual(box[3], 0)
        self.page(work)


# Its parent's page tests are about the parent's library.
for _name in [n for n in dir(OnThePage) if n.startswith("test_")]:
    setattr(TakingIt, _name, None)
del OnThePage


if __name__ == "__main__":
    unittest.main()
