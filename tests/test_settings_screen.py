"""The app's own settings: a screen of them, and a tool for the ones on the server.

Until 4.5.0 there was none. "Settings" was a group of tools about the library,
and what belonged to the program lay in five places: the header's moon, the foot
of the menu, three headings of Setup, and nowhere at all for the page it opens on.
"""

import contextlib
import io
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import app.tasks                                           # noqa: E402,F401
from app import cli, registry as R                         # noqa: E402
from app.tasks import appsettings, setup                   # noqa: E402
from core import settings                          # noqa: E402
from tests.test_first_use import OnThePage                 # noqa: E402
from tests.test_page_behaviour import a_browser            # noqa: E402

MOVED = ["server_name", "discovery", "public_port", "key_info", "key_histogram",
         "quick_tags", "thumb_keep", "developer"]


class WhereTheyWent(unittest.TestCase):
    def test_what_left_setup_is_all_in_app_settings(self):
        here = {o.name: o for o in R.get("app").options}
        self.assertEqual(sorted(here), sorted(MOVED))
        self.assertEqual(sorted(appsettings.FIELDS), sorted(MOVED))
        there = {o.name for o in R.get("setup").options}
        for name in MOVED:
            self.assertEqual(here[name].setting, name, "saved under another name")
            self.assertNotIn(name, there)
            self.assertNotIn(name, setup.FIELDS)

    def test_an_old_command_is_told_where_the_option_went(self):
        said = cli.problems(R.get("setup"), {"server_name": "NAS"})
        self.assertEqual(said, ["--server_name is an option of 'app' now"])
        self.assertEqual(cli.problems(R.get("app"), {"server_name": "NAS"}), [])
        # Not said of an ordinary tool's typing mistake.
        self.assertIn("there is no option",
                      cli.problems(R.get("cull"), {"server_name": "x"})[0])

    def test_and_nothing_is_saved_by_it(self):
        with contextlib.redirect_stderr(io.StringIO()), \
                contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(cli.main(["setup", "--server_name", "X", "--apply"]), 2)
        self.assertNotEqual(settings.load().get("server_name"), "X")

    def test_a_password_is_one_press(self):
        t = R.get("password")
        self.assertTrue(t.settings)
        self.assertFalse(t.writes)


@unittest.skipUnless(a_browser()[0], "no browser here")
class TheScreen(OnThePage):
    def settings(self, pg):
        pg.evaluate("() => goScreen('settings')")
        pg.wait_for_selector("#fam-here .setlines", timeout=10000)

    def test_it_is_one_press_from_anywhere_and_in_its_sections(self):
        def work(pg):
            self.assertEqual(pg.eval_on_selector_all(
                '#rail [data-fam="settings"]', "e => e.length"), 1)
            pg.click('#rail [data-fam="settings"]')
            pg.wait_for_selector("#fam-here", timeout=10000)
            heads = pg.eval_on_selector_all("#cats .cat h3", "e => e.map(x => x.textContent)")
            self.assertEqual(heads, ["This browser", "The app", "Your library",
                                     "Checks and practice", "About"])
            # The rail keeps to one line for them: the screen is the list.
            self.assertEqual(pg.eval_on_selector_all(
                "#rail .railkids button", "e => e.length"), 0)
            # Each section has the width of the page: beside another, the
            # choices ran into what stood next to them.
            wide = pg.eval_on_selector_all("#cats .cat", "e => e.map(x => x.offsetWidth)")
            self.assertEqual(len(set(wide)), 1)
        self.page(work)

    def test_what_this_browser_keeps_is_in_force_at_once_and_after_a_reload(self):
        def work(pg):
            self.settings(pg)
            pg.click("#fam-here .seg button:has-text('Large')")
            pg.click("#fam-here .seg button:has-text('Less')")
            pg.select_option("#fam-here select", "albums")
            root = "() => ({...document.documentElement.dataset})"
            self.assertEqual(pg.evaluate(root)["tiles"], "large")
            self.assertEqual(pg.evaluate(root)["motion"], "less")
            # Opened again, not reloaded: a reload keeps the page it is on.
            pg.goto("about:blank")
            pg.goto(self.base)
            pg.wait_for_function("() => SCREEN === 'albums'", timeout=20000)
            self.assertEqual(pg.evaluate(root)["tiles"], "large")
            self.assertEqual(pg.evaluate(root)["motion"], "less")
            self.settings(pg)
            pg.click("#fam-here button:has-text('Reset')")
            self.assertNotEqual(pg.evaluate(root).get("tiles"), "large")
            self.assertNotEqual(pg.evaluate(root).get("motion"), "less")
            self.assertEqual(pg.input_value("#fam-here select"), "last")
        self.page(work)

    def test_photo_size_changes_how_many_fit(self):
        def work(pg):
            across = ("() => getComputedStyle(document.querySelector('.shots'))"
                      ".gridTemplateColumns.split(' ').length")
            self.photos(pg)
            seen = []
            for size in ("small", "medium", "large"):
                pg.evaluate("(s) => setLook('pm-tiles', s)", size)
                seen.append(pg.evaluate(across))
            self.assertGreater(seen[0], seen[1])
            self.assertGreater(seen[1], seen[2])
        self.page(work)

    def test_a_setting_is_found_by_its_own_name(self):
        """Nobody knows that the public port is in App settings."""
        def work(pg):
            self.settings(pg)
            pg.fill("#findtool", "public port")
            pg.wait_for_timeout(300)
            shown = pg.eval_on_selector_all(
                "#cats .list button[data-t]",
                "e => e.filter(x => x.offsetParent).map(x => x.dataset.t)")
            self.assertEqual(shown, ["app"])
        self.page(work)

    def test_a_heading_of_setup_is_one_press_away(self):
        def work(pg):
            self.settings(pg)
            pg.click(".setrow .fchip:has-text('Brackets')")
            pg.wait_for_selector("#o_bracket_gap", timeout=10000)
            self.assertTrue(pg.is_visible("#o_bracket_gap"))
            at = pg.evaluate("""() => {
              const h = document.querySelector('#form [data-g="Brackets"]')
                .querySelector('legend, summary').getBoundingClientRect();
              return [h.top, document.querySelector('header').getBoundingClientRect().bottom];
            }""")
            self.assertGreaterEqual(at[0], at[1], "the heading is behind the header")
        self.page(work)
        self.page(work, phone=True)

    def test_the_old_address_still_leads_there(self):
        def work(pg):
            pg.evaluate("() => goScreen('tools', {fam: 'settings'})")
            pg.wait_for_selector("#fam-here", timeout=10000)
            self.assertEqual(pg.evaluate("() => SCREEN"), "settings")
        self.page(work)

    def test_its_own_boxes_do_not_say_from_setup(self):
        def work(pg):
            pg.evaluate("() => openFeature('app')")
            pg.wait_for_selector("#o_key_info", timeout=10000)
            self.assertNotIn("from Setup", pg.inner_text("#form"))
        self.page(work)

    def test_removing_the_password_is_asked_about(self):
        def work(pg):
            pg.evaluate("() => { askSure = async w => { window.ASKED = w.title; return false; }; }")
            pg.evaluate("() => openFeature('password')")
            pg.wait_for_selector("#o_off", state="attached", timeout=10000)
            self.assertEqual(pg.query_selector_all("#form #go"), [], "two buttons for one press")
            pg.evaluate("() => { document.getElementById('o_off').checked = true; }")
            pg.click("#save")
            pg.wait_for_timeout(300)
            self.assertTrue(pg.evaluate("() => window.ASKED"), "it did not ask")
            self.assertEqual(pg.inner_text("#saidsaved"), "", "it saved without a yes")
        self.page(work)

    def test_home_shows_what_is_asked_of_it_and_in_that_order(self):
        def work(pg):
            pg.evaluate("() => goScreen('home')")
            pg.wait_for_selector("#homestrip", timeout=10000)
            pg.click("#homeeditbtn")
            pg.click('[data-part="latest"] input')
            self.assertEqual(pg.query_selector_all("#homestrip"), [])
            pg.click('[data-part="folders"] [data-by="-1"]')
            pg.click('[data-part="folders"] [data-by="-1"]')
            order = ("() => document.getElementById('homefolders').compareDocumentPosition("
                     "document.querySelector('.bigtiles')) & 4")
            self.assertTrue(pg.evaluate(order), "the folders are still under the figures")
            pg.click("#homeedit .act button:has-text('Done')")
            pg.goto("about:blank")
            pg.goto(self.base + "/#home")
            pg.wait_for_selector(".bigtiles", timeout=20000)
            self.assertEqual(pg.query_selector_all("#homestrip"), [])
            self.assertTrue(pg.evaluate(order))
            pg.click("#homeeditbtn")
            pg.click("#homeedit .act button:has-text('Reset')")
            self.assertEqual(len(pg.query_selector_all("#homestrip")), 1)
        self.page(work)
        self.page(work, phone=True)

    def test_a_kept_order_that_is_nonsense_is_not_an_empty_home(self):
        def work(pg):
            for junk in ("{", "[]", "null", '{"order":["gone"],"off":7}'):
                pg.evaluate("(j) => localStorage.setItem('pm-home', j)", junk)
                self.assertEqual(pg.evaluate("() => homeKept()"), {
                    "order": ["waiting", "latest", "figures", "details", "folders"],
                    "off": []})
        self.page(work)

    def test_either_pane_goes_away_and_comes_back(self):
        def work(pg):
            seen = lambda what: pg.is_visible(what)           # noqa: E731
            pg.evaluate("() => goScreen('home')")
            self.assertFalse(seen("#paneright"), "nothing is on the right of Home")
            pg.click("#paneleft")
            self.assertFalse(seen("#rail"))
            pg.evaluate("() => openFeature('geotag')")
            self.assertTrue(seen("#toolside"))
            wide = "() => document.getElementById('form').offsetWidth"
            before = pg.evaluate(wide)
            pg.click("#paneright")
            self.assertFalse(seen("#toolside"))
            self.assertGreaterEqual(pg.evaluate(wide), before)
            pg.reload()
            pg.wait_for_selector("#form h2", timeout=20000)
            self.assertFalse(seen("#rail"))
            self.assertFalse(seen("#toolside"))
            pg.click("#paneleft")
            pg.click("#paneright")
            self.assertTrue(seen("#rail"))
            self.assertTrue(seen("#toolside"))
        self.page(work)

    def test_a_pane_put_away_is_no_loss_on_a_phone(self):
        def work(pg):
            pg.evaluate("() => { setLook('pm-rail', 'hide'); setLook('pm-side', 'hide'); }")
            pg.evaluate("() => openFeature('geotag')")
            self.assertFalse(pg.is_visible("#paneleft"))
            self.assertTrue(pg.is_visible("#toolside"))
        self.page(work, phone=True)

    def test_the_explorer_reads_its_whole_path_on_a_tablet(self):
        """Four folders were cut to two letters each, beside a list nobody asked for."""
        def work(pg):
            pg.set_viewport_size({"width": 1086, "height": 634})
            pg.evaluate("() => openFeature('files')")
            pg.wait_for_selector("#fileman .crumb.on", timeout=15000)
            pg.wait_for_timeout(600)
            self.assertFalse(pg.is_visible("#toolside"))
            cut = pg.eval_on_selector_all("#fileman .crumb",
                "e => e.filter(x => x.scrollWidth > x.clientWidth + 1).map(x => x.textContent)")
            self.assertEqual(cut, [])
            pin = pg.eval_on_selector(".pinbtn", """b => { b.classList.add('on');
              const s = getComputedStyle(b); return [s.color, s.backgroundColor]; }""")
            self.assertNotEqual(pin[0], pin[1], "the pin is a blank disc")
        self.page(work)


if __name__ == "__main__":
    unittest.main()
