"""The medium and low bugs of the December 2026 audit in the server, the flows,
the settings and the backup (PL12 to PL31, LT13)."""

import http.client
import json
import os
import re
import shutil
import sys
import time
import unittest
import zipfile
from http.server import ThreadingHTTPServer
import threading
from unittest import mock

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)

import app.tasks                                    # noqa: E402,F401
from app import registry as R, server as SV         # noqa: E402
from app.tasks import backup                        # noqa: E402
from core import (access, flows, runlog, settings as S, store)  # noqa: E402
from tests.test_high_files import Files             # noqa: E402


class Kept(Files):
    """What is written down, and what is made of it when it is damaged."""

    def write(self, name, text):
        with open(store.store_path(name), "w", encoding="utf-8") as fh:
            fh.write(text)
        S.forget()

    def test_wrong_values_do_not_stop_the_app(self):                # PL25
        self.write("flows.json", json.dumps({"v": flows.VERSION, "flows": [
            {"id": "a", "name": "A", "every": "x", "exclude": 5, "steps": "no"}]}))
        got = flows.read()
        self.assertEqual([f.id for f in got], ["a"])
        self.assertIsInstance(got[0].every, int)
        saved = {"library": self.lib, "bracket_gap": "wide", "auto_every": "x"}
        self.write("settings.json", json.dumps(saved))
        self.assertIsInstance(S.load()["bracket_gap"], (int, float))
        self.put("S", "a.jpg")
        self.assertFalse(R.get("cull").make_plan({"folder": self.lib}).errors)

    def test_no_flows_is_an_answer(self):                           # PL30
        flows.write([])
        self.assertEqual(flows.read(), [])

    def test_a_weekly_flow_is_not_due_after_every_restart(self):    # PL19
        flows.note_fired({"a": 123.0})
        self.assertEqual(flows.fired(), {"a": 123.0})

    def test_pairs_that_only_tidy_are_not_a_ring(self):             # PL13
        for first, second in (("cull", "thin"), ("cull", "previews"),
                              ("remirror", "remirror_previews")):
            flow = flows.Flow(id="x", name="X", steps=[
                flows._as_flow({"id": "x", "steps": [{"task": t, "on": True}]}).steps[0]
                for t in (first, second)])
            rings = [t for t in flows.trouble(flow) if "loop" in str(t).lower()
                     or "round" in str(t).lower()]
            self.assertEqual(rings, [], (first, second))

    def test_a_byte_that_is_not_text_does_not_break_history(self):  # PL26
        runlog.record("cull", {}, R.Result(done=2))
        with open(store.store_path("runs.jsonl"), "ab") as fh:
            fh.write(b'{"task": "caf\xe9"\n')
        runlog.record("cull", {}, R.Result(done=3))
        self.assertEqual(len([r for r in runlog.recent() if r["task"] == "cull"]), 2)

    def test_a_run_cut_off_is_in_history(self):                     # PL31
        runlog.began("job1", "previews", {"folder": self.lib})
        runlog.began("job2", "cull", {})
        runlog.ended("job2")
        runlog.cut_off()
        got = runlog.recent()
        self.assertEqual([r["task"] for r in got], ["previews"])
        self.assertTrue(got[0]["cancelled"])
        runlog.cut_off()
        self.assertEqual(len(runlog.recent()), 1)

    def test_a_backup_knows_every_file_the_app_keeps(self):         # PL16
        known = {n for n, _what in backup.KEPT} | set(backup.NEVER) | set(backup.REBUILT)
        named = re.compile(r'(?:^[A-Z_]+ *= *|store_path\()"([\w.-]+\.'
                           r'(?:json|jsonl|tsv|txt|sh|count))"', re.M)
        found = set()
        for top in ("core", "app"):
            for where, _d, files in os.walk(os.path.join(ROOT, top)):
                for f in files:
                    if f.endswith(".py"):
                        with open(os.path.join(where, f), encoding="utf-8") as fh:
                            found.update(named.findall(fh.read()))
        self.assertGreater(len(found), 12)
        self.assertEqual(sorted(found - known), [])

    def test_a_damaged_file_in_a_backup_is_not_put_back(self):      # PL16
        where = os.path.join(self.dir, "b.zip")
        with zipfile.ZipFile(where, "w") as z:
            z.writestr("settings.json", '{"library": ')
            z.writestr("flows.json", "{}")
        self.assertTrue(backup._unusable(where, "settings.json"))
        self.assertEqual(backup._unusable(where, "flows.json"), "")

    def test_setup_refuses_a_raw_tree_in_the_library(self):         # PL22
        inside = os.path.join(self.lib, "RAW")
        os.makedirs(inside)
        opts = {o.name: S.load()[o.name] for o in R.get("setup").options}
        plan = R.get("setup").make_plan(dict(opts, raw=inside))
        self.assertTrue(plan.blocked)


class Asked(Files):
    """The server, over HTTP."""

    def setUp(self):
        super().setUp()
        access.forget()
        access.forget_misses()
        self.httpd = ThreadingHTTPServer(("127.0.0.1", 0), SV.Handler)
        threading.Thread(target=self.httpd.serve_forever,
                         kwargs={"poll_interval": 0.02}, daemon=True).start()

    def tearDown(self):
        self.httpd.shutdown()
        self.httpd.server_close()
        access.set_password("")
        access.forget()
        with SV.JOBS_LOCK:
            SV.JOBS.clear()
        super().tearDown()

    def ask(self, how, path, body=None):
        c = http.client.HTTPConnection("127.0.0.1", self.httpd.server_address[1],
                                       timeout=20)
        c.request(how, path, None if body is None else json.dumps(body),
                  {"Content-Type": "application/json"} if body is not None else {})
        r = c.getresponse()
        data = r.read()
        c.close()
        return r, data

    def test_nothing_asked_wrongly_is_a_crash(self):                # PL23
        gets = ["/api/timeline?offset=x&limit=y", "/api/timeline?offset=-5",
                "/api/places?zoom=near", "/api/item?path=%00"]
        for path in gets:
            r, data = self.ask("GET", path)
            self.assertLess(r.status, 500, (path, data[:200]))
        for path, body in (("/api/plan", {"task": "cull", "options": 5}),
                           ("/api/save", {"task": "setup", "options": True}),
                           ("/api/files", {"do": "delete", "paths": 7}),
                           ("/api/files-of", {"paths": True}),
                           ("/api/rename", {"do": "apply", "rows": 3}),
                           ("/api/flows", {"flows": "all"})):
            r, data = self.ask("POST", path, body)
            self.assertLess(r.status, 500, (path, data[:200]))

    def test_raws_of_their_own_folder_come_when_asked_for(self):
        """What the phone's Show RAW files sends; the web page never does."""
        from core import catalogue as C
        tree = os.path.join(self.dir, "Raw")
        for where, name in ((self.lib, "A1.JPG"), (tree, "A1.RW2"), (tree, "ALONE.RW2")):
            os.makedirs(where, exist_ok=True)
            shutil.copy(os.path.join(ROOT, "tests", "fixtures", "aeb1.jpg"), os.path.join(where, name))
        S.save({"raw": tree})
        C.forget_all()
        self.addCleanup(C.forget_all)
        C.shared().refresh([self.lib])

        def names(path):
            return [i["name"] for i in json.loads(self.ask("GET", path)[1])["items"]]
        self.assertNotIn("A1.RW2", names("/api/timeline"))
        got = names("/api/timeline?raws=1")
        self.assertEqual(got[got.index("A1.JPG") + 1], "A1.RW2")
        self.assertNotIn("ALONE.RW2", got)
        self.assertEqual(names("/api/inside?raws=1")[-1], "ALONE.RW2")
        self.assertNotIn("A1.RW2", names("/api/inside"))

    def test_apply_before_the_list_is_there(self):                  # PL24
        job = SV.Job(R.get("cull"))
        with SV.JOBS_LOCK:
            SV.JOBS[job.id] = job
        r, data = self.ask("POST", "/api/apply", {"job": job.id, "id": job.id})
        self.assertIn(r.status, (400, 404, 409), data)
        self.assertNotIn(b"Traceback", data)

    def test_head(self):                                            # PL29
        r, data = self.ask("HEAD", "/")
        self.assertEqual((r.status, data), (200, b""))
        self.assertGreater(int(r.getheader("Content-Length")), 1000)

    def test_the_icon_and_the_worker_are_there_signed_out(self):    # PL29
        access.set_password("a good long one")
        r, data = self.ask("GET", "/icon-192.png")
        self.assertTrue(data.startswith(b"\x89PNG"), data[:60])
        r, data = self.ask("GET", "/sw.js")
        self.assertIn("javascript", r.getheader("Content-Type"))

    def test_a_password_changed_by_the_command_line(self):          # PL27
        access.set_password("the first one here")
        self.assertTrue(access.correct("the first one here"))
        # as another process would: the file changes, this one's memory does not
        code = ("import sys; sys.path.insert(0, %r); from core import access; "
                "access.set_password('the second one here')" % ROOT)
        import subprocess
        time.sleep(0.02)
        subprocess.run([sys.executable, "-c", code], check=True, env=dict(os.environ))
        self.assertFalse(access.correct("the first one here"))
        self.assertTrue(access.correct("the second one here"))

    def test_a_list_to_rename_needs_a_folder(self):                 # PL28
        r, data = self.ask("GET", "/api/rename-list")
        self.assertEqual(r.status, 400, data[:200])

    def test_two_tabs_do_not_save_over_each_other(self):            # PL18
        _r, data = self.ask("GET", "/api/flows")
        at = json.loads(data)["at"]
        mine = {"flows": [{"id": "a", "name": "A", "steps": []}], "at": at}
        self.assertEqual(self.ask("POST", "/api/flows", mine)[0].status, 200)
        r, data = self.ask("POST", "/api/flows", dict(mine, flows=[]))
        self.assertEqual(r.status, 409, data)
        self.assertEqual([f.id for f in flows.read()], ["a"])

    def test_by_hand_waits_for_a_run_in_the_same_tree(self):        # PL20, LT13
        photo = self.put("S", "a.jpg")
        os.makedirs(os.path.join(self.lib, "To"))
        other = SV._Hands()
        SV.take_hold(other, [photo])
        try:
            r, data = self.ask("POST", "/api/files", {
                "do": "move", "paths": [photo], "into": os.path.join(self.lib, "To")})
            for _ in range(20):
                if r.status == 409 or b"error" in data:
                    break
                time.sleep(0.05)
            self.there(photo)
        finally:
            SV.release_trees(other)
        self.assertTrue(r.status == 409 or b"error" in data, data)

    def test_a_folder_that_cannot_be_written_is_said(self):         # PL17
        with mock.patch.object(store, "_KEEPS", ["/data"]):
            _r, data = self.ask("GET", "/api/health")
        self.assertIn(b"/data", data)


if __name__ == "__main__":
    unittest.main()
