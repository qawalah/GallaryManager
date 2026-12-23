"""Moving about: Back, Forward, a reload, a long library, and a phone.

The December 2026 audit found that most of what broke for a first-time user
broke BETWEEN two screens: the filter gone after Back, the viewer counting only
what had been loaded, a tool opened halfway down. Each test here is one of those
journeys, in a library long enough for the grid to have a second page.

Skips itself without a browser, like tests/test_page_behaviour.py.
"""

import datetime as dt
import http.server
import json
import os
import shutil
import sys
import tempfile
import threading
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from tests.test_page_behaviour import a_browser        # noqa: E402

FIX = os.path.join(os.path.dirname(__file__), "fixtures")
JUNE, MAY = 90, 260                     # newest month, and one longer than a page
PLACED = 6
HERE = "() => ({screen: SCREEN, stars: FILTER.stars_from || '', by: VIEWBY, where: WHERE})"


@unittest.skipUnless(a_browser()[0], "no browser here")
class Journeys(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.dir = tempfile.mkdtemp(prefix="journeys-")
        os.environ["PM_DATA"] = os.path.join(cls.dir, "config")
        cls.lib = os.path.join(cls.dir, "Photos")
        from core import catalogue, exifwrite as ew, settings
        n = 0
        for month, count in ((6, JUNE), (5, MAY)):
            where = os.path.join(cls.lib, "2024", f"{month:02d}")
            os.makedirs(where)
            for i in range(count):
                path = os.path.join(where, f"IMG_{n:04d}.JPG")
                shutil.copy(os.path.join(FIX, "plain.jpg"), path)
                ew.write_datetime(path, dt.datetime(2024, month, 20, 12)
                                  - dt.timedelta(minutes=i))
                if month == 6 and i < PLACED:
                    # Twelve kilometres apart, so one press takes in several pins
                    ew.write_gps(path, 41.38 + 0.03 * i, 2.17)
                if i < 100:
                    ew.set_rating(path, 5 if i < 30 else 2)
                n += 1
        settings.save({"library": cls.lib})
        catalogue.forget_all()
        catalogue.shared().refresh([cls.lib])
        from app import server as S
        import app.tasks                               # noqa: F401
        S.ALLOWED_ROOTS[:] = []
        cls.server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), S.Handler)
        cls.base = f"http://127.0.0.1:{cls.server.server_address[1]}/"
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        shutil.rmtree(cls.dir, ignore_errors=True)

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
            self.up(pg)
            try:
                work(pg)
            finally:
                b.close()
        self.assertEqual(errors, [])

    def up(self, pg):
        pg.wait_for_function("() => document.body.classList.contains('shell')",
                             timeout=20000)
        pg.wait_for_timeout(300)

    def photos(self, pg, stars=None):
        pg.evaluate("(f) => goScreen('photos', {filter: f, album: '', by: 'date'})",
                    {"stars_from": stars} if stars else {})
        pg.wait_for_function("() => !LOADING && SHOTS.length && "
                             "document.querySelector('#tiles .shot')", timeout=20000)

    def settle(self, pg, ms=600):
        pg.wait_for_timeout(ms)

    # ------------------------------------------------------- Back and Forward

    def test_forward_goes_back_to_where_back_came_from(self):
        def work(pg):
            self.photos(pg, "5")
            pg.evaluate("() => goScreen('albums')")
            self.settle(pg)
            pg.go_back()
            self.settle(pg)
            got = pg.evaluate(HERE)
            self.assertEqual((got["screen"], got["stars"]), ("photos", "5"))
            pg.go_forward()
            self.settle(pg)
            self.assertEqual(pg.evaluate("() => SCREEN"), "albums")
            pg.go_back()
            self.settle(pg)
            self.assertEqual(pg.evaluate("() => SCREEN"), "photos")
        self.page(work)

    def test_a_new_move_after_back_leaves_nothing_ahead(self):
        def work(pg):
            self.photos(pg)
            pg.evaluate("() => goScreen('albums')")
            self.settle(pg)
            pg.go_back()
            self.settle(pg)
            pg.evaluate("() => goScreen('places')")
            self.settle(pg)
            self.assertEqual(pg.evaluate("() => AHEAD.length"), 0)
            pg.go_back()
            self.settle(pg)
            self.assertEqual(pg.evaluate("() => SCREEN"), "photos")
        self.page(work)

    def test_each_change_of_what_the_grid_shows_is_a_step(self):
        def work(pg):
            self.photos(pg)
            pg.evaluate("() => viewBy('folder')")
            self.settle(pg)
            pg.evaluate("(p) => goFolder(p)", os.path.join(self.lib, "2024", "05"))
            self.settle(pg)
            pg.go_back()
            self.settle(pg)
            got = pg.evaluate(HERE)
            self.assertEqual((got["screen"], got["by"]), ("photos", "folder"))
            self.assertFalse(got["where"].endswith("05"), got)
            pg.go_back()
            self.settle(pg)
            got = pg.evaluate(HERE)
            self.assertEqual((got["screen"], got["by"]), ("photos", "date"))
        self.page(work)

    def test_the_browsers_back_closes_an_open_photo_and_nothing_else(self):
        def work(pg):
            self.photos(pg)
            pg.click("#tiles .shot")
            pg.wait_for_selector("#viewer")
            pg.go_back()
            self.settle(pg)
            self.assertIsNone(pg.query_selector("#viewer"))
            self.assertEqual(pg.evaluate("() => SCREEN"), "photos")
            # and closed by its own button, the next Back still goes one screen
            pg.click("#tiles .shot")
            pg.wait_for_selector("#viewer")
            pg.click("#vclose")
            pg.go_back()
            self.settle(pg)
            self.assertNotEqual(pg.evaluate("() => SCREEN"), "photos")
        self.page(work)

    def test_and_the_folder_picker_with_what_was_filled_in_kept(self):
        def work(pg):
            pg.evaluate("() => openFeature('rename')")
            pg.wait_for_selector("#o_folder")
            pg.fill("#o_folder", self.lib)
            pg.evaluate("() => browse('folder')")
            pg.wait_for_selector("#veil")
            pg.go_back()
            self.settle(pg)
            self.assertIsNone(pg.query_selector("#veil"))
            self.assertEqual(pg.input_value("#o_folder"), self.lib)
        self.page(work)

    def test_a_reload_keeps_the_place_and_the_way_back(self):
        def work(pg):
            pg.evaluate("() => goScreen('albums')")
            self.settle(pg)
            self.photos(pg, "5")
            pg.reload()
            self.up(pg)
            self.settle(pg)
            got = pg.evaluate(HERE)
            self.assertEqual((got["screen"], got["stars"]), ("photos", "5"))
            self.assertFalse(pg.eval_on_selector("#back", "e => e.hidden"))
            pg.go_back()
            self.settle(pg)
            self.assertEqual(pg.evaluate("() => SCREEN"), "albums")
        self.page(work)

    def test_a_page_opened_afresh_is_not_a_reload(self):
        def work(pg):
            self.photos(pg, "5")
            pg.goto("about:blank")
            pg.goto(self.base)
            self.up(pg)
            self.assertEqual(pg.evaluate("() => TRAIL.length"), 0)
        self.page(work)

    def test_a_screen_opens_at_its_top_and_back_where_you_were(self):
        def work(pg):
            pg.evaluate("() => goScreen('tools')")
            self.settle(pg)
            pg.evaluate("() => scrollTo({top: 500, behavior: 'instant'})")
            was = pg.evaluate("() => scrollY")
            self.assertGreater(was, 100)
            pg.evaluate("() => openFeature('geotag')")
            self.settle(pg)
            self.assertEqual(pg.evaluate("() => scrollY"), 0)
            pg.go_back()
            self.settle(pg, 1200)
            self.assertAlmostEqual(pg.evaluate("() => scrollY"), was, delta=3)
        self.page(work, phone=True)

    # ------------------------------------------- a library longer than a page

    def test_the_viewer_counts_and_walks_the_whole_answer(self):
        def work(pg):
            self.photos(pg)
            loaded = pg.evaluate("() => SHOTS.length")
            self.assertLess(loaded, JUNE + MAY)
            pg.click("#tiles .shot")
            pg.wait_for_selector("#viewer")
            self.assertEqual(pg.text_content("#vcount"), f"1 of {JUNE + MAY}")
            self.assertTrue(pg.eval_on_selector("#vprev", "e => e.hidden"))
            pg.evaluate("() => viewerStep(-1)")
            self.settle(pg, 300)
            self.assertEqual(pg.text_content("#vcount"), f"1 of {JUNE + MAY}")
            pg.evaluate("() => { VIEW.at = SHOTS.length - 1; viewerShow(0); }")
            pg.evaluate("() => viewerStep(1)")
            pg.wait_for_function("(n) => SHOTS.length > n", arg=loaded)
            self.settle(pg, 300)
            self.assertEqual(pg.text_content("#vcount"),
                             f"{loaded + 1} of {JUNE + MAY}")
        self.page(work)

    def test_after_a_jump_the_newer_photos_are_a_press_away(self):
        def work(pg):
            self.photos(pg)
            pg.evaluate("() => jumpGroup('2024-05')")
            pg.wait_for_function("() => BASE > 0 && !LOADING", timeout=15000)
            self.assertIn(f"showing {JUNE + 1} to", pg.text_content("#stage .sub"))
            pg.click("#newershots")
            pg.wait_for_function("() => BASE === 0 && !LOADING", timeout=15000)
            self.assertIsNone(pg.query_selector("#newershots"))
            twice = pg.evaluate("() => SHOTS.length - new Set(SHOTS.map(s => s.path)).size")
            self.assertEqual(twice, 0)
        self.page(work)

    def test_a_months_heading_selects_the_whole_month(self):
        def work(pg):
            self.photos(pg)
            pg.evaluate("() => pickGroup('2024-05')")
            pg.wait_for_function("(n) => PICK.size === n", arg=MAY, timeout=15000)
        self.page(work)

    def test_a_selection_is_still_there_after_the_tool_it_went_to(self):
        def work(pg):
            self.photos(pg)
            pg.evaluate("() => { document.body.classList.add('picking'); "
                        "SHOTS.slice(0, 3).forEach(s => PICK.add(s.path)); paintPicks(); }")
            pg.evaluate("() => openFeature('geotag')")
            self.settle(pg)
            pg.go_back()
            pg.wait_for_function("() => PICK.size === 3", timeout=10000)
        self.page(work)

    # -------------------------------------------------------------- the rest

    def test_enter_in_a_question_does_not_ask_it_again(self):
        def work(pg):
            self.photos(pg, "5")
            pg.evaluate("""() => {
              const b = document.createElement('button');
              b.id = 'asker'; window.ASKED = 0;
              b.onclick = async () => { ASKED++; window.GOT = await fmAsk({title: 'Name', yes: 'Keep'}); };
              document.getElementById('stage').append(b); b.focus(); b.click(); }""")
            pg.wait_for_selector("#askbox")
            pg.fill("#askbox", "Five stars")
            pg.keyboard.press("Enter")
            self.settle(pg, 300)
            self.assertEqual(pg.evaluate("() => [ASKED, GOT]"), [1, "Five stars"])
            self.assertIsNone(pg.query_selector(".sure"))
        self.page(work)

    def test_keep_as_an_album_keeps_what_the_panel_says(self):
        def work(pg):
            self.photos(pg)
            pg.evaluate("() => filterPanel()")
            pg.wait_for_selector("#filters [data-f=stars_from]")
            pg.eval_on_selector("#filters [data-f=stars_from]", "e => { e.value = '5'; }")
            sent = []
            pg.route("**/api/searches", lambda r: (sent.append(r.request.post_data_json)
                     if r.request.method == "POST" else None, r.continue_())[-1])
            pg.evaluate("() => { keepAsAlbum(); }")
            pg.wait_for_selector("#askbox")
            pg.fill("#askbox", "Best")
            pg.keyboard.press("Enter")
            self.settle(pg)
            self.assertTrue(sent and "5" in json.dumps(sent), sent)
        self.page(work)

    def test_the_picker_is_a_dialog_with_nothing_to_use_until_one_is_chosen(self):
        def work(pg):
            pg.evaluate("() => openFeature('rename')")
            pg.wait_for_selector("#o_folder")
            pg.evaluate("() => openPick('')")
            pg.wait_for_selector("#picklist button")
            self.settle(pg)
            if not pg.evaluate("() => pickAt"):
                self.assertTrue(pg.eval_on_selector("#usepick", "e => e.disabled"))
            self.assertEqual(pg.eval_on_selector(
                "#veil .pick", "e => e.getAttribute('role')"), "dialog")
            for _ in range(30):
                pg.keyboard.press("Tab")
            self.assertTrue(pg.evaluate(
                "() => document.getElementById('veil').contains(document.activeElement)"))
            pg.evaluate("(p) => listDir(p)", self.lib)
            pg.wait_for_function("() => pickAt && !document.getElementById('usepick').disabled")
            pg.keyboard.press("Escape")
            self.settle(pg, 200)
            self.assertIsNone(pg.query_selector("#veil"))
        self.page(work)

    def test_a_card_on_places_opens_as_many_as_it_says(self):
        def work(pg):
            pg.evaluate("() => goScreen('places')")
            self.settle(pg, 1200)
            pins = pg.evaluate("async () => (await (await fetch('api/places')).json())")
            spots = pins.get("places") or pins.get("pins") or []
            self.assertTrue(spots, pins)
            for one in spots:
                got = pg.evaluate("""async (o) => (await (await fetch('api/timeline?limit=1&near_lat='
                    + o.lat + '&near_lon=' + o.lon + '&within_km=' + PLACE_KM)).json()).total""", one)
                self.assertEqual(got, one["count"], one)
        self.page(work)

    def test_a_new_step_in_a_flow_says_what_it_would_use(self):
        from core import settings
        settings.save({"previews": os.path.join(self.dir, "Previews")})

        def work(pg):
            pg.evaluate("() => openFeature('flows')")
            pg.wait_for_function("() => typeof FLOWS !== 'undefined' && FLOWS && FLOWS.length"
                                 " && FLOWCAT.length", timeout=15000)
            got = pg.evaluate("""() => { const n = FLOWS[0].steps.length;
              addStep(0, 'previews'); return (FLOWS[0].steps[n] || {}).effective; }""")
            self.assertTrue(got and any(v["from"] == "setup" and v["value"]
                                        for v in got.values()), got)
        self.page(work)

    def test_a_group_on_a_phone_says_no_heading_over_its_count(self):
        def work(pg):
            got = pg.evaluate("() => groupHead({label: 'A', cells: ['12 photos', 'x']}, 0, 12,"
                              " ['File', 'Taken', 'Where'])")
            self.assertNotIn("Taken", got)
        self.page(work, phone=True)

    def test_the_folder_table_has_the_width_of_a_phone(self):
        def work(pg):
            pg.evaluate("() => goScreen('home')")
            pg.wait_for_selector("#homefolders table.tree", timeout=15000)
            self.assertGreater(pg.eval_on_selector(
                "#homefolders .scroll", "e => e.clientWidth"), 300)
            if os.environ.get("PM_SHOTS"):
                pg.locator("#homefolders").screenshot(
                    path=os.path.join(os.environ["PM_SHOTS"], "np5.png"))
        self.page(work, phone=True)

    def test_two_fingers_zoom_the_map_and_the_page_does_not_take_them(self):
        def work(pg):
            pg.evaluate("() => goScreen('places')")
            pg.wait_for_selector("#placemap .pmmap", timeout=15000)
            self.settle(pg, 800)
            self.assertEqual(pg.eval_on_selector(
                "#placemap .pmmap", "e => getComputedStyle(e).touchAction"), "none")
            was = pg.evaluate("() => MAPAT.z")
            box = pg.eval_on_selector("#placemap .pmmap", "e => { const r = "
                                      "e.getBoundingClientRect(); return [r.x + 150, r.y + 120]; }")
            cdp = pg.context.new_cdp_session(pg)
            for kind, gap in (("touchStart", 20), ("touchMove", 30), ("touchMove", 60)):
                cdp.send("Input.dispatchTouchEvent", {"type": kind, "touchPoints": [
                    {"x": box[0] - gap, "y": box[1], "id": 0},
                    {"x": box[0] + gap, "y": box[1], "id": 1}]})
            cdp.send("Input.dispatchTouchEvent", {"type": "touchEnd", "touchPoints": []})
            self.settle(pg)
            self.assertGreater(pg.evaluate("() => MAPAT.z"), was)
        self.page(work, phone=True)

    def test_a_run_that_ends_is_news_to_the_forms(self):
        def work(pg):
            asked = []
            pg.on("request", lambda r: asked.append(r.url) if "api/tasks" in r.url else None)
            pg.evaluate("""() => { noteFinished([]); noteFinished([{id: 'x', task: 'bydate',
                title: 'Sort', icon: 'calendar', by: '', ended: 1}]); }""")
            self.settle(pg)
            self.assertTrue(asked)
        self.page(work)

    def test_one_is_not_several(self):
        def work(pg):
            self.assertEqual(pg.evaluate("""() => ['photos', 'copies', 'RAW files',
                'edited versions'].map(u => unitFor(1, u))"""),
                ["photo", "copy", "RAW file", "edited version"])
            self.assertEqual(pg.evaluate("() => unitFor(2, 'copies')"), "copies")
        self.page(work)

    # ---------------------------------------- the second audit, 2026-12-22 (L2B)

    def test_back_answers_a_question_with_no(self):
        def work(pg):
            sent = []
            pg.on("request", lambda r: sent.append(r.url) if r.method == "POST"
                  and "api/photo" in r.url else None)
            self.photos(pg)
            pg.evaluate("() => { SHOTS.slice(0, 3).forEach(s => PICK.add(s.path)); "
                        "paintPicks(); deletePicked(); }")
            pg.wait_for_selector(".sure")
            pg.go_back()
            self.settle(pg)
            self.assertIsNone(pg.query_selector(".sure"))
            self.assertEqual(pg.evaluate("() => [SCREEN, PICK.size]"), ["photos", 3])
            self.assertEqual(sent, [])
        self.page(work)

    def test_back_under_a_question_over_a_photo_leaves_the_photo(self):
        def work(pg):
            self.photos(pg)
            pg.click("#tiles .shot")
            pg.wait_for_selector("#viewer")
            pg.evaluate("() => { askSure({title: 'Sure?'}); }")
            pg.wait_for_selector(".sure")
            pg.go_back()
            self.settle(pg)
            self.assertIsNone(pg.query_selector(".sure"))
            self.assertIsNotNone(pg.query_selector("#viewer"))
            pg.go_back()
            self.settle(pg)
            self.assertIsNone(pg.query_selector("#viewer"))
            self.assertEqual(pg.evaluate("() => SCREEN"), "photos")
        self.page(work)

    def test_photos_rated_out_of_the_filter_do_not_hide_the_next_ones(self):
        """Ten rated through "Not rated" moved the rest up by ten, and the next
        page, asked for by number, began ten photos too late."""
        def work(pg):
            pg.evaluate("() => goScreen('photos', {filter: {stars_to: '5'}, by: 'date'})")
            pg.wait_for_function("() => !LOADING && SHOTS.length === 240", timeout=20000)
            whole = pg.evaluate("""async () => (await (await fetch(
                'api/timeline?stars_to=5&limit=600')).json()).items.map(i => i.path)""")
            pg.evaluate("""() => { const real = fetch;
              const gone = new Set(SHOTS.slice(200, 210).map(s => s.path));
              gone.forEach(p => MARKED.add(p));
              window.fetch = async (u, o) => {
                if (!String(u).startsWith('api/timeline')) return real(u, o);
                const q = new URLSearchParams(String(u).split('?')[1]);
                const all = (await (await real('api/timeline?stars_to=5&limit=600')).json());
                const left = all.items.filter(i => !gone.has(i.path));
                const at = +q.get('offset');
                all.items = left.slice(at, at + +q.get('limit')); all.total = left.length;
                return new Response(JSON.stringify(all)); }; }""")
            pg.evaluate("() => loadShots(false)")
            pg.wait_for_function("() => !LOADING && !MORE", timeout=20000)
            self.assertEqual(pg.evaluate("() => SHOTS.map(s => s.path)"), whole)
        self.page(work)

    def test_show_everything_on_an_album_opened_from_a_folder(self):
        def work(pg):
            pg.evaluate("(p) => goFolder(p)", os.path.join(self.lib, "2024", "05"))
            pg.evaluate("(p) => goScreen('photos', {filter: {}, by: 'folder', where: p})",
                        os.path.join(self.lib, "2024", "05"))
            self.settle(pg)
            pg.evaluate("() => openAlbum('favourites')")
            pg.wait_for_selector("#showall")
            self.assertEqual(pg.evaluate("() => TOTAL"), 60)
            pg.click("#showall")
            pg.wait_for_function("(n) => !LOADING && TOTAL === n", arg=JUNE + MAY,
                                 timeout=20000)
        self.page(work)

    def test_an_album_keeps_its_name_over_a_reload_and_goes_when_forgotten(self):
        def work(pg):
            pg.evaluate("""async () => { await fetch('api/searches', {method: 'POST',
              headers: {'Content-Type': 'application/json'},
              body: JSON.stringify({name: 'Best', ask: {stars_from: 5}})}); }""")
            pg.evaluate("() => openAlbum('kept:Best')")
            self.settle(pg)
            pg.click("#reload")
            self.up(pg)
            pg.wait_for_function("() => SHOTS.length === 60", timeout=20000)
            self.assertEqual(pg.inner_text("#stage .phead h2"), "Best")
            self.assertGreater(pg.evaluate("() => TRAIL.length"), 0)
            pg.evaluate("() => { albumForget('Best'); }")
            pg.click(".sure [data-a='1']")
            pg.wait_for_function("() => ALBUM === ''")
            got = pg.evaluate("""async () => { const r = await fetch(
                'api/timeline?album=kept:Best'); return [r.status, (await r.json()).error]; }""")
            self.assertEqual(got[0], 400)
            self.assertIn("not kept", got[1])
        self.page(work)

    def test_searching_from_a_folder_searches_that_folder(self):
        def work(pg):
            may = os.path.join(self.lib, "2024", "05")
            pg.evaluate("(p) => goScreen('photos', {filter: {stars_from: '2', "
                        "country: 'Spain'}, by: 'folder', where: p})", may)
            self.settle(pg)
            pg.evaluate("() => searchInstead()")
            self.settle(pg)
            self.assertEqual(pg.input_value("#o_folders"), may)
            self.assertEqual(pg.input_value("#o_stars_from"), "2")
            self.assertIn("Country", pg.inner_text("#vtoast"))
        self.page(work)

    def test_a_selection_brought_back_leaves_out_what_is_gone(self):
        def work(pg):
            self.photos(pg)
            pg.evaluate("""() => { SHOTS.slice(0, 2).forEach(s => PICK.add(s.path));
                PICK.add('/gone/x.jpg'); SHOTS.push({path: '/gone/x.jpg', group: '2024-05'});
                goScreen('albums'); }""")
            self.settle(pg)
            pg.go_back()
            pg.wait_for_function("() => !LOADING && SHOTS.length")
            self.settle(pg)
            self.assertEqual(pg.evaluate("() => PICK.size"), 2)
        self.page(work)

    def test_photos_pressed_on_photos_is_not_a_step(self):
        def work(pg):
            self.photos(pg)
            was = pg.evaluate("() => TRAIL.length")
            pg.evaluate("() => goScreen('photos')")
            self.settle(pg)
            self.assertEqual(pg.evaluate("() => TRAIL.length"), was)
        self.page(work)

    def test_a_form_asks_only_what_its_answers_use(self):
        def work(pg):
            seen = "(n) => !document.getElementById('w_' + n).hidden"
            pg.evaluate("() => openFeature('retime')")
            pg.wait_for_selector("#o_mode")
            self.assertTrue(pg.evaluate(seen, "correct_time"))
            self.assertFalse(pg.evaluate(seen, "hours"))
            pg.select_option("#o_mode", "amount")
            self.assertFalse(pg.evaluate(seen, "correct_time"))
            self.assertTrue(pg.is_visible("#o_hours"))
            pg.evaluate("() => openFeature('exposure')")
            pg.wait_for_selector("#o_tag_over", state="attached")
            self.assertTrue(pg.evaluate(seen, "tag_over"))
            pg.evaluate("() => document.getElementById('o_find_over').click()")
            self.assertEqual([False, False, True], [pg.evaluate(seen, n) for n in
                             ("tag_over", "over_pct", "tag_under")])
        self.page(work)


if __name__ == "__main__":
    unittest.main()
