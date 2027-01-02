"""The first hour with the app.

The December 2026 audit watched somebody who had never seen it: the sample
library was built and then invisible, Sort into folders opened on the folders
already in order, a cull moved no photo, and Undo was three screens away
(docs/audit/2026-12-22/newuser-desktop.md and newuser-phone.md). Each of those
is one test here.
"""

import http.server
import os
import shutil
import sys
import tempfile
import threading
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import app.tasks                                           # noqa: E402,F401
from app import registry as R                              # noqa: E402
from app import server as S                                # noqa: E402
from app import start                                      # noqa: E402
from app.tasks import flows as flows_task                  # noqa: E402
from core import browse as B, catalogue, demo              # noqa: E402
from core import exifwrite as ew, flows as F               # noqa: E402
from core import quickedit as QE, recent, settings         # noqa: E402
from tests.test_page_behaviour import a_browser            # noqa: E402

FIX = os.path.join(os.path.dirname(__file__), "fixtures")


class Base(unittest.TestCase):
    INBOX = 3

    def setUp(self):
        self.build(self)
        self.addCleanup(self.teardown, self)

    @staticmethod
    def build(at):
        at.dir = os.path.realpath(tempfile.mkdtemp(prefix="first-"))
        at.was = os.environ.get("PM_DATA")
        os.environ["PM_DATA"] = os.path.join(at.dir, "config")
        at.roots = list(S.ALLOWED_ROOTS)
        S.ALLOWED_ROOTS[:] = []
        at.lib = os.path.join(at.dir, "Photos")
        at.inbox = os.path.join(at.dir, "Inbox")
        for i in range(4):
            Base.photo(os.path.join(at.lib, "2023", "Doha Corniche", f"A{i}.JPG"),
                       stars=1 if i < 2 else 5, lat=25.3 if i == 0 else None)
        for i in range(at.INBOX):
            Base.photo(os.path.join(at.inbox, f"NEW{i}.JPG"))
        settings.save({"library": at.lib, "inbox": at.inbox})
        catalogue.forget_all()
        catalogue.shared().refresh([at.lib])
        B._WAITING["key"] = B._USED["cat"] = None

    @staticmethod
    def teardown(at):
        S.ALLOWED_ROOTS[:] = at.roots
        if at.was is None:
            os.environ.pop("PM_DATA", None)
        else:
            os.environ["PM_DATA"] = at.was
        catalogue.forget_all()
        B._WAITING["key"] = B._USED["cat"] = None
        shutil.rmtree(at.dir, ignore_errors=True)

    @staticmethod
    def photo(path, stars=None, lat=None, dated=True):
        import datetime as dt
        os.makedirs(os.path.dirname(path), exist_ok=True)
        shutil.copy(os.path.join(FIX, "plain.jpg" if dated else "noexif.jpg"), path)
        if dated:
            ew.write_datetime(path, dt.datetime(2023, 5, 20, 12, len(os.listdir(
                os.path.dirname(path)))))
        if stars is not None:
            ew.set_rating(path, stars)
        if lat is not None:
            ew.write_gps(path, lat, 51.5)
        return path

    def opens(self, name):
        return {o["name"]: o["default"] for o in R.get(name).describe()["options"]}


class SortOpensOnTheInbox(Base):
    def test_with_photos_waiting_it_is_the_inbox_into_the_library(self):
        got = self.opens("bydate")
        self.assertEqual((got["folder"], got["into"]), (self.inbox, self.lib))

    def test_an_empty_inbox_leaves_the_form_as_it_was(self):
        shutil.rmtree(self.inbox)
        got = self.opens("bydate")
        self.assertEqual((got["folder"], got["into"]), (self.lib, ""))

    def test_the_folder_last_worked_on_wins(self):
        shoot = os.path.join(self.lib, "2023")
        recent.remember("bydate", {"folder": shoot})
        got = self.opens("bydate")
        self.assertEqual((got["folder"], got["into"]), (shoot, ""))

    def test_a_flow_and_the_command_line_keep_their_defaults(self):
        got = R.get("bydate").coerce({})
        self.assertEqual((got["folder"], got["into"]), (self.lib, ""))
        cat = next(c for c in flows_task.catalogue() if c["name"] == "bydate")
        self.assertEqual({o["name"]: o["default"] for o in cat["options"]}["folder"],
                         self.lib)

    def test_the_plan_says_where_the_folders_are_built(self):
        task = R.get("bydate")
        p = task.make_plan(task.coerce({"folder": self.inbox, "into": self.lib}))
        self.assertEqual(p.blocked, "")
        self.assertEqual(dict(p.stats)["New folders built in"], self.lib)
        blank = task.make_plan(task.coerce({"folder": self.inbox, "into": ""}))
        self.assertTrue(any("inside the Inbox" in n for n in blank.notes), blank.notes)


class CullSaysWhatItMoves(Base):
    def test_both_questions_are_open_and_in_words(self):
        said = R.get("cull").describe()
        self.assertIn("Thresholds", said["open_groups"])
        by = {o["name"]: o for o in said["options"]}
        for name in ("raw_at_or_below", "jpeg_at_or_below"):
            self.assertEqual(by[name]["kind"], "choice")
        self.assertEqual(by["jpeg_at_or_below"]["choices"][0]["label"], "None")

    def test_a_number_from_a_saved_flow_or_the_command_line_still_counts(self):
        task = R.get("cull")
        for two in (2, "2"):
            p = task.make_plan(task.coerce({"folder": self.lib,
                                            "jpeg_at_or_below": two}))
            self.assertEqual(p.impact["count"], 2)
        self.assertEqual(task.coerce({})["jpeg_at_or_below"], -1)
        self.assertEqual(task.coerce({})["raw_at_or_below"], 2)


class WhatTheLibraryKnows(Base):
    def test_photos_waiting_are_counted(self):
        got = B.waiting()
        self.assertEqual((got["photos"], got["folder"]), (self.INBOX, self.inbox))

    def test_no_inbox_is_nothing_waiting(self):
        settings.save({"inbox": ""})
        self.assertEqual(B.waiting()["photos"], 0)

    def test_undated_photos_come_last_under_their_own_heading(self):
        self.photo(os.path.join(self.lib, "scans", "old.JPG"), dated=False)
        cat = catalogue.shared()
        cat.refresh([self.lib])
        got = B.timeline(cat)
        self.assertEqual(got["items"][-1]["name"], "old.JPG")
        self.assertEqual(got["groups"][-1]["label"], "No date")
        self.assertTrue(got["groups"][-1]["key"], "the phone groups by it")

    def test_a_narrowed_grid_knows_the_whole(self):
        from core import find
        cat = catalogue.shared()
        got = B.timeline(cat, find.from_dict({"stars_from": "5"}))
        self.assertEqual((got["total"], got["whole"]), (2, 4))

    def test_a_place_without_a_town_wears_its_folder(self):
        got = B.named_places(catalogue.shared())[0]
        self.assertEqual((got["name"], got["named"]), ("Doha Corniche", False))
        self.assertIn("25.3", got["at"])

    def test_a_dated_folder_is_not_a_place(self):
        self.assertEqual(B._folder_name("/p/2024/01/a.jpg", ["/p"]), "")
        self.assertEqual(B._folder_name("/p/a.jpg", ["/p"]), "")

    def test_the_librarys_own_tags_come_first(self):
        got = QE.vocabulary((), ["beach", "sunset"])
        self.assertEqual(got[:2], ["beach", "sunset"])
        self.assertIn("Edit", got, "the colours' words are still there")


class AfterARun(Base):
    def run_job(self, name, **opts):
        task = R.get(name)
        job = S.Job(task, raw=opts)
        job.look()
        job.run()
        return job.state()["result"]

    def test_the_result_can_be_put_back_and_looked_at(self):
        got = self.run_job("bydate", folder=self.inbox, into=self.lib)
        self.assertGreaterEqual(got["moved"], self.INBOX)
        self.assertEqual(got["photos_in"], os.path.join(self.lib, "2023", "05"))
        task = R.get("undo")
        p = task.make_plan(task.coerce({"no": got["no"]}))
        self.assertEqual(p.blocked, "")
        self.assertEqual(len(p.rows), self.INBOX)

    def test_a_pile_is_not_a_place_to_look_at_photos(self):
        got = self.run_job("cull", folder=self.lib, jpeg_at_or_below=2)
        self.assertGreater(got["moved"], 0)
        self.assertEqual(got["photos_in"], "")


class TheSample(Base):
    def test_it_has_a_folder_of_its_own_outside_the_library(self):
        got = start.sample_folder([self.lib, self.dir])
        self.assertEqual(got, os.path.join(self.dir, start.SAMPLE))
        os.makedirs(got)
        self.photo(os.path.join(got, "mine.JPG"))
        self.assertEqual(start.sample_folder([self.dir]), got + " 2",
                         "a folder with something in it is not taken")

    def test_nowhere_to_write_is_said(self):
        self.assertEqual(start.sample_folder([self.lib]), "")


class ReadyMadeFlows(Base):
    def test_each_is_made_of_tools_a_flow_can_run(self):
        can = {t.name for t in flows_task.usable()}
        for r in F.RECIPES:
            for step in r["steps"]:
                self.assertIn(step["task"], can)

    def test_folders_are_filled_in_and_what_is_missing_named(self):
        got = {r["key"]: r for r in flows_task.recipes()}
        self.assertEqual(got["inbox"]["missing"], [])
        self.assertEqual(got["inbox"]["steps"][0]["opts"],
                         {"folder": self.inbox, "into": self.lib})
        self.assertTrue(got["previews"]["missing"])

    def test_the_duplicates_one_moves_nothing(self):
        steps = {r["key"]: r for r in F.RECIPES}["duplicates"]["steps"]
        self.assertEqual([s["do"] for s in steps], ["report"])


@unittest.skipUnless(a_browser()[0], "no browser here")
class OnThePage(unittest.TestCase):
    INBOX = 3

    @classmethod
    def setUpClass(cls):
        Base.build(cls)
        cls.server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), S.Handler)
        cls.base = f"http://127.0.0.1:{cls.server.server_address[1]}/"
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        Base.teardown(cls)

    def page(self, work, phone=False):
        maker, exe = a_browser()
        errors = []
        with maker() as pw:
            b = pw.chromium.launch(**({"executable_path": exe} if exe else {}))
            pg = b.new_page(viewport={"width": 390, "height": 844} if phone
                            else {"width": 1280, "height": 900},
                            has_touch=phone, is_mobile=phone)
            pg.on("pageerror", lambda e: errors.append(str(e)))
            pg.goto(self.base)
            pg.wait_for_function("() => document.body.classList.contains('shell')",
                                 timeout=20000)
            pg.wait_for_timeout(300)
            try:
                work(pg)
            finally:
                b.close()
        self.assertEqual(errors, [])

    def photos(self, pg):
        pg.evaluate("() => goScreen('photos', {filter: {}, album: '', by: 'date'})")
        pg.wait_for_function("() => !LOADING && document.querySelector('#tiles .shot')",
                             timeout=20000)

    def test_home_and_photos_say_what_waits(self):
        def work(pg):
            pg.evaluate("() => goScreen('home')")
            pg.wait_for_selector("#waiting .card", timeout=10000)
            self.assertIn("3 photos wait in Inbox", pg.inner_text("#waiting"))
            self.assertFalse(pg.eval_on_selector("#homemore", "e => e.open"))
            self.photos(pg)
            pg.wait_for_selector("#waitchip", timeout=10000)
            pg.click("#waitchip")
            pg.wait_for_selector("#o_into", timeout=10000)
            self.assertEqual(pg.input_value("#o_into"), self.lib)
            # another folder is not the Inbox: its destination is blank again
            pg.evaluate("(f) => fillFolders([f])", os.path.join(self.lib, "2023"))
            self.assertEqual(pg.input_value("#o_into"), "")
        self.page(work)

    def test_a_filter_says_so_and_has_a_way_out(self):
        def work(pg):
            self.photos(pg)
            self.assertFalse(pg.is_visible("#showline"))
            pg.evaluate("() => quickPick('stars_from=5')")
            pg.wait_for_selector("#showline:not([hidden])", timeout=10000)
            self.assertIn("Showing 2 of 4 photos", pg.inner_text("#showline"))
            pg.click("#showall")
            pg.wait_for_function("() => !LOADING && TOTAL === 4", timeout=10000)
            self.assertFalse(pg.is_visible("#showline"))
        self.page(work)

    def test_the_button_is_above_the_list_and_on_the_screen(self):
        def work(pg):
            pg.evaluate("() => openFeature('cull')")
            pg.wait_for_selector("#o_jpeg_at_or_below", timeout=10000)
            self.assertTrue(pg.is_visible("#o_jpeg_at_or_below"))
            pg.select_option("#o_jpeg_at_or_below", "2")
            pg.click("#go")
            pg.wait_for_selector("#doit", timeout=20000)
            pg.wait_for_timeout(900)
            top, high = pg.evaluate("() => [document.getElementById('doit')"
                                    ".getBoundingClientRect().top, innerHeight]")
            self.assertTrue(0 < top < high, (top, high))
            self.assertTrue(pg.evaluate("() => !!(document.getElementById('apply')"
                ".compareDocumentPosition(document.querySelector('#out table')) & 4)"))
        self.page(work)

    def test_history_lists_itself(self):
        def work(pg):
            pg.evaluate("() => show('history')")
            pg.wait_for_selector("#out .card", timeout=15000)
            self.assertEqual(pg.inner_text("#go").strip(), "Check the list")
        self.page(work)

    def test_put_it_back_is_on_the_result(self):
        def work(pg):
            extra = Base.photo(os.path.join(self.inbox, "UNDO", "U.JPG"))
            pg.evaluate("() => openFeature('bydate')")
            pg.wait_for_selector("#o_into", timeout=10000)
            pg.evaluate("(f) => { fillFolders([f[0]]);"
                        " document.getElementById('o_into').value = f[1]; }",
                        [os.path.dirname(extra), self.lib])
            pg.click("#go")
            pg.wait_for_selector("#doit", timeout=20000)
            pg.click("#doit")
            pg.wait_for_selector("#undothis", timeout=20000)
            self.assertTrue(pg.is_visible("#seephotos"))
            self.assertFalse(os.path.exists(extra))
            pg.click("#undothis")
            pg.wait_for_function("() => CURRENT && CURRENT.name === 'undo' &&"
                                 " document.getElementById('doit')", timeout=20000)
            pg.click("#doit")
            pg.wait_for_selector(".outcome", timeout=20000)
            self.assertTrue(os.path.exists(extra))
            shutil.rmtree(os.path.dirname(extra))
        self.page(work)

    def test_a_ready_made_flow_is_added_off_and_saved_says_so(self):
        def work(pg):
            pg.evaluate("() => show('flows')")
            pg.wait_for_selector("#recipes button", timeout=15000)
            pg.click("#recipes .recipe:has-text('from the Inbox') button")
            got = pg.evaluate("() => FLOWS[FLOWS.length - 1]")
            self.assertFalse(got["on"])
            self.assertEqual(got["steps"][0]["opts"],
                             {"folder": self.inbox, "into": self.lib})
            pg.click("#saveflows")
            pg.wait_for_function("() => document.getElementById('flowsaid')"
                                 ".textContent === 'Saved.'", timeout=10000)
            pg.evaluate("() => openStep(FLOWS[FLOWS.length - 1].steps[0].id)")
            self.assertTrue(pg.query_selector(".stepopt button:has-text('Browse')"))
            self.assertTrue(pg.query_selector(".stepopt .info[data-tip]"))
        self.page(work)

    def test_a_phone_gets_smaller_bars_with_nothing_missing(self):
        def work(pg):
            self.photos(pg)
            self.assertFalse(pg.is_visible("#autobar"), "no flow is on")
            pg.evaluate("() => { document.body.classList.add('picking');"
                        " PICK.add(SHOTS[0].path); paintPicks(); }")
            box = pg.eval_on_selector("#picked", "e => [e.offsetHeight,"
                                      " e.scrollWidth - e.clientWidth]")
            self.assertLess(box[0], 70)
            self.assertLessEqual(box[1], 0)
            self.assertIn("1 selected", pg.inner_text("#picked b"))
            self.assertGreater(pg.eval_on_selector("#picked b", "e => e.clientWidth"), 60)
            pg.click("#picked [data-act='More']")
            menu = pg.inner_text(".pmenu")
            for one in ("All on screen", "Geotag", "Sort into folders",
                        "Send to develop", "Tools", "Delete to the Recycle Bin"):
                self.assertIn(one, menu)
            pg.click(".pmenu button:has-text('Tools')")
            pg.wait_for_selector(".pmenu:has-text('Cull')", timeout=5000)
            pg.evaluate("() => { closePageMenu(); pickClear(); openShot(SHOTS[0].path); }")
            pg.wait_for_selector("#viewer", timeout=8000)
            self.assertIn("2023", pg.inner_text("#vday"))
            self.assertFalse(pg.is_visible("#vhistb"))
            pg.click("#vmore")
            for one in ("Exposure", "Histogram", "Full size"):
                self.assertTrue(pg.is_visible(f".vsmall button:has-text('{one}')"))
            was = pg.evaluate("() => OVER.hist")
            pg.click(".vsmall button:has-text('Histogram')")
            self.assertNotEqual(pg.evaluate("() => OVER.hist"), was)
        self.page(work, phone=True)

    def test_bigger_touch_areas_leave_the_map_pins_where_they_are(self):
        def work(pg):
            pg.evaluate("() => goScreen('places')")
            pg.wait_for_selector(".pmpin", state="attached", timeout=15000)
            self.assertEqual(pg.eval_on_selector(
                ".pmpin", "e => getComputedStyle(e).position"), "absolute")
            self.assertGreaterEqual(pg.eval_on_selector(
                ".pmzoom button", "e => e.offsetHeight"), 44)
            self.assertIn("Doha Corniche", pg.inner_text("#placelist"))
            self.assertTrue(pg.is_visible("#townnames"))
        self.page(work, phone=True)

    def test_setup_on_a_phone_opens_on_the_trees_alone(self):
        def work(pg):
            pg.evaluate("() => show('setup')")
            pg.wait_for_selector("#o_library", timeout=10000)
            self.assertTrue(pg.is_visible("#o_library"))
            self.assertFalse(pg.is_visible("#o_bracket_gap"))
        self.page(work, phone=True)

    def test_get_started_offers_the_other_folders_and_keeps_a_changed_one(self):
        was = {k: settings.load()[k] for k in ("arrivals", "raw", "previews", "video",
                                               "develop", "inbox")}
        self.addCleanup(settings.save, was)
        settings.save({k: "" for k in was})
        other = os.path.join(self.dir, "Camera")

        def work(pg):
            pg.evaluate("() => goScreen('start')")
            pg.wait_for_selector("#startf-previews", timeout=10000)
            self.assertEqual(pg.input_value("#startf-previews"), self.lib + " Previews")
            pg.fill("#startf-arrivals", other)
            pg.fill("#startf-video", "")
            pg.click("#start-folders button[type=submit]")
            pg.wait_for_function("() => START.beside.filter(f => f.chosen).length === 5",
                                 timeout=10000)
            self.assertEqual(settings.load()["arrivals"], other)
            self.assertEqual(settings.load()["video"], "")
            self.assertTrue(os.path.isdir(self.lib + " Develop"))
        self.page(work, phone=True)

    def test_a_device_is_switched_from_activity(self):
        from core import synced
        self.addCleanup(synced.forget, "tab")
        synced.hello("tab", "Tablet")
        synced.hello("ph", "Phone")
        self.addCleanup(synced.forget, "ph")

        def work(pg):
            pg.evaluate("() => goScreen('activity')")
            pg.wait_for_selector("[aria-label='Previews on Tablet']", state="attached", timeout=10000)
            pg.click("label.switch:has([aria-label='Previews on Tablet'])")
            pg.wait_for_function("() => DEVICES.devices.find(d => d.id === 'tab').wants.previews",
                                 timeout=10000)
            self.assertTrue(synced.one("tab")["wants"]["previews"])
            self.assertFalse(synced.one("ph")["wants"]["previews"])
            self.assertTrue(pg.is_checked("[aria-label='Previews on Tablet']"))
        self.page(work)


@unittest.skipUnless(a_browser()[0] and demo.have_pillow(), "no browser or Pillow here")
class TryingItOut(OnThePage):
    """Get started, one press and a yes, and Photos shows the sample."""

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

    def test_one_press_ends_in_photos(self):
        def work(pg):
            pg.evaluate("() => goScreen('start')")
            pg.wait_for_selector("#trysample", timeout=10000)
            pg.click("#trysample")
            pg.click("button:has-text('Build it')")
            pg.wait_for_function("() => SCREEN === 'photos' && SHOTS.length",
                                 timeout=60000)
            self.assertEqual(settings.load()["library"], os.path.join(
                self.dir, start.SAMPLE, demo.LIBRARY))
        self.page(work)


# Its parent's page tests are about the parent's library.
for _name in [n for n in dir(OnThePage) if n.startswith("test_")]:
    setattr(TryingItOut, _name, None)


if __name__ == "__main__":
    unittest.main()
