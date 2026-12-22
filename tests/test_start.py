"""Get started: one thing required, saved through the same rules as Setup."""

import json
import os
import re
import shutil
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer
from unittest import mock

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)

import app.tasks                              # noqa: E402,F401
from app import registry as R                 # noqa: E402
from app import server, start                 # noqa: E402
from app.tasks import checklist               # noqa: E402
from core import access, identity             # noqa: E402
from core import settings as S                # noqa: E402


class Fresh(unittest.TestCase):
    def setUp(self):
        self.dir = os.path.realpath(tempfile.mkdtemp(prefix="start-"))
        self.home = os.path.join(self.dir, "homes", "me")
        self.photos = os.path.join(self.home, "Photos")
        os.makedirs(os.path.join(self.photos, "2022"))
        os.makedirs(os.path.join(self.home, "Documents"))
        env = mock.patch.dict(os.environ,
                              {"PM_DATA": os.path.join(self.dir, "config")})
        env.start()
        self.addCleanup(env.stop)
        access.forget()
        self.addCleanup(access.forget)
        for name in ("PM_DESKTOP", "PM_PASSWORD"):
            os.environ.pop(name, None)
        self.addCleanup(shutil.rmtree, self.dir, True)

    def status(self, **over):
        return start.status(**{"roots": [self.home], "port": 8842,
                               "public_port": 8842, **over})


class WhatItOffers(Fresh):
    def test_a_folder_that_looks_like_photos_and_no_other(self):
        os.makedirs(os.path.join(self.home, "Pictures"))        # empty
        self.assertEqual(self.status()["suggest"], [self.photos])

    def test_browse_opens_inside_the_only_folder_there_is(self):
        self.assertEqual(self.status()["browse"], self.home)
        self.assertEqual(self.status(roots=[self.home, self.dir])["browse"], "")

    def test_on_a_pc_the_pictures_folder(self):
        pictures = os.path.join(self.home, "Pictures", "2020")
        os.makedirs(pictures)
        self.assertEqual(start.suggestions([], True, {"USERPROFILE": self.home}),
                         [os.path.dirname(pictures)])

    def test_nothing_once_there_is_a_library(self):
        self.assertEqual(start.save({"library": self.photos}), "")
        got = self.status()
        self.assertEqual((got["library"], got["there"], got["suggest"]),
                         (self.photos, True, []))

    def test_a_mapped_port_does_not_promise_that_the_phone_finds_it(self):
        self.assertTrue(self.status()["phone"]["findable"])
        self.assertFalse(self.status(port=8080)["phone"]["findable"])

    def test_the_windows_firewall_is_mentioned_on_windows_only(self):
        with mock.patch.dict(os.environ, {"PM_DESKTOP": "1"}):
            for windows in (True, False):
                with mock.patch("core.desktop.windows", lambda: windows):
                    self.assertIs(self.status()["phone"]["firewall"], windows)

    def test_everything_that_can_wait_opens_a_tool_that_exists(self):
        self.assertEqual(len(self.status()["later"]), len(start.LATER))


class WhatItSaves(Fresh):
    def test_the_library_alone_leaves_every_other_setting(self):
        S.save({"bracket_gap": 8, "server_name": "NAS"})
        self.assertEqual(start.save({"library": self.photos}), "")
        saved = S.load()
        self.assertEqual((saved["library"], saved["bracket_gap"],
                          saved["server_name"]), (self.photos, 8, "NAS"))

    def test_a_folder_that_is_not_there_is_refused(self):
        self.assertIn("typo", start.save({"library": self.photos + "x"}))
        self.assertTrue(start.save({"library": " "}))
        self.assertEqual(S.load()["library"], "")

    def test_the_password_answers_to_the_password_tools_rules(self):
        self.assertIn("not the same",
                      start.save({"password": "secret1", "again": "x"}))
        self.assertIn("Six", start.save({"password": "abc", "again": "abc"}))
        self.assertFalse(access.is_on())
        self.assertEqual(
            start.save({"password": "secret1", "again": "secret1"}), "")
        self.assertTrue(access.is_on())

    def test_an_emptied_name_is_the_machines_own_again(self):
        start.save({"server_name": "NAS"})
        self.assertEqual(identity.name(), "NAS")
        start.save({"server_name": ""})
        self.assertNotEqual(identity.name(), "NAS")


class OverHttp(Fresh):
    def setUp(self):
        super().setUp()
        self._roots = list(server.ALLOWED_ROOTS)
        server.ALLOWED_ROOTS[:] = [self.home]
        self.httpd = ThreadingHTTPServer(("127.0.0.1", 0), server.Handler)
        threading.Thread(target=self.httpd.serve_forever, daemon=True).start()

    def tearDown(self):
        self.httpd.shutdown()
        self.httpd.server_close()
        server.ALLOWED_ROOTS[:] = self._roots

    def call(self, body=None, cookie=""):
        req = urllib.request.Request(
            f"http://127.0.0.1:{self.httpd.server_address[1]}/api/start",
            data=None if body is None else json.dumps(body).encode(),
            headers={"Content-Type": "application/json", "Cookie": cookie})
        try:
            with urllib.request.urlopen(req, timeout=10) as r:
                return r.status, json.loads(r.read()), r.headers
        except urllib.error.HTTPError as bad:
            with bad:
                return bad.code, bad.read(), bad.headers

    def test_the_fence_holds_here_too(self):
        outside = os.path.join(self.dir, "elsewhere")
        os.makedirs(outside)
        code, said, _ = self.call({"library": outside})
        self.assertEqual(code, 400)
        self.assertIn(b"outside the folders", said)
        with mock.patch.object(server, "look_at_index") as looked:
            self.assertEqual(self.call({"library": self.photos})[0], 200)
        looked.assert_called_once()

    def test_setting_the_password_locks_everyone_but_whoever_set_it(self):
        code, _, headers = self.call({"password": "secret1", "again": "secret1"})
        self.assertEqual(code, 200)
        cookie = headers["Set-Cookie"].split(";")[0]
        self.assertEqual(self.call()[0], 401)
        self.assertEqual(self.call(cookie=cookie)[0], 200)


class WhatIsRequired(Fresh):
    def test_setup_marks_the_library_and_nothing_else(self):
        drawn = R.get("setup").describe()["options"]
        self.assertEqual([o["name"] for o in drawn if o["required"]], ["library"])

    def test_the_checklist_calls_what_was_never_set_up_optional(self):
        state = {c[0]: c[1] for c in checklist.checks(try_writing=False)}
        self.assertEqual(state["The library"], checklist.BAD)
        for name in ("The RAW tree", "The previews tree", "The video tree",
                     "Google Timeline", "Place names"):
            self.assertEqual(state[name], checklist.LATER, name)
        self.assertEqual(state["Password"], checklist.WARN)


class TheNameOnThePhone(Fresh):
    def test_a_docker_id_is_not_a_name(self):
        with mock.patch.object(identity, "host", lambda: "3319782846ea"):
            self.assertEqual(identity.name(), "Gallery Manager")
        with mock.patch.object(identity, "host", lambda: "DiskStation"):
            self.assertEqual(identity.name(), "DiskStation")


class TheReleasedComposeFile(unittest.TestCase):
    """Read as text, like nas/docker-compose.yml in test_compose."""

    def setUp(self):
        with open(os.path.join(ROOT, "docker-compose.yml"), encoding="utf-8") as fh:
            self.lines = [l for l in fh if not l.strip().startswith("#")]
        self.text = "".join(self.lines)

    def test_the_photo_folder_and_the_port_are_each_typed_once(self):
        self.assertEqual(self.text.count("/volume1/homes/YOU"), 1)
        self.assertEqual(self.text.count("8842"), 1)
        for line in ("source: *photos", "target: *photos", "PM_PUBLIC_PORT: *port"):
            self.assertIn(line, self.text)

    def test_the_phones_broadcast_can_reach_it(self):
        self.assertIn("network_mode: host", self.text)
        self.assertNotIn("ports:", self.text)

    def test_a_wrong_path_stops_it_instead_of_being_made_up(self):
        self.assertIn("create_host_path: false", self.text)

    def test_the_health_check_asks_on_the_port_it_was_given(self):
        with open(os.path.join(ROOT, "Dockerfile"), encoding="utf-8") as fh:
            check = re.search(r"(?m)^  CMD python -c .*$", fh.read()).group(0)
        self.assertIn("os.environ.get('PORT','8080')", check)


if __name__ == "__main__":
    unittest.main()
