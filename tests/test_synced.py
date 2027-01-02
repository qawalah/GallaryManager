"""Folders and marks shared with a phone or a tablet."""

import json
import os
import shutil
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer
from unittest import mock

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, ROOT)

from app import server, start                       # noqa: E402
from core import access, browse, catalogue, identity  # noqa: E402
from core import quickedit, settings as S, synced   # noqa: E402

FIX = os.path.join(ROOT, "tests", "fixtures")


class Trees(unittest.TestCase):
    def setUp(self):
        self.dir = os.path.realpath(tempfile.mkdtemp(prefix="synced-"))
        env = mock.patch.dict(os.environ, {"PM_DATA": os.path.join(self.dir, "config")})
        env.start()
        self.addCleanup(env.stop)
        self.addCleanup(shutil.rmtree, self.dir, True)
        self.addCleanup(synced.forget_lists)
        synced.forget_lists()
        self.at = {k: os.path.join(self.dir, v) for k, v in {
            "library": "Photos", "previews": "Photos Previews", "raw": "Photos Raw",
            "develop": "Photos Develop", "inbox": "Photos Developed",
            "arrivals": "Photos Inbox"}.items()}
        for p in self.at.values():
            os.makedirs(p)
        S.save(dict(self.at))

    def put(self, tree, rel, src="plain.jpg", when=None):
        path = os.path.join(self.at[tree], *rel.split("/"))
        os.makedirs(os.path.dirname(path), exist_ok=True)
        shutil.copyfile(os.path.join(FIX, src), path)
        if when:
            os.utime(path, (when, when))
        return path


class TheList(Trees):
    def test_photos_and_sidecars_newest_first_and_nothing_of_ours(self):
        self.put("previews", "2022/a.jpg", when=1000)
        self.put("previews", "2023/b.jpg", when=2000)
        self.put("previews", "_Culled/c.jpg")
        self.put("previews", ".hidden.jpg")
        self.put("previews", "notes.txt")
        got = synced.listing("previews")
        self.assertEqual([f[0] for f in got["files"]], ["2023/b.jpg", "2022/a.jpg"])
        self.assertEqual(got["files"][1][2], 1000 * 1000)

    def test_a_folder_that_is_gone_or_half_read_is_refused_not_empty(self):
        """A device would take its own copies for left over, and remove them."""
        shutil.rmtree(self.at["previews"])
        with self.assertRaises(synced.Refused):
            synced.listing("previews")
        os.makedirs(self.at["previews"])

        def walk(root, onerror=None):
            onerror(PermissionError(13, "Permission denied", root))
            return iter(())
        with mock.patch("os.walk", walk), self.assertRaises(synced.Refused):
            synced.listing("previews")

    def test_only_what_fits_the_newest_first_and_a_sidecar_with_its_photo(self):
        for n in (1, 2, 3):
            p = self.put("previews", f"{n}.jpg", when=n * 1000)
            with open(p, "wb") as f:
                f.truncate(400_000_000)
            os.utime(p, (n * 1000, n * 1000))
            with open(p[:-4] + ".xmp", "w") as f:
                f.write("<x/>")
        synced.hello("tab", "Tablet")
        synced.want("tab", {"previews": True}, room=1)
        got = synced.listing("previews", "tab")
        self.assertEqual(sorted(f[0] for f in got["files"]),
                         ["2.jpg", "2.xmp", "3.jpg", "3.xmp"])
        self.assertEqual(got["over"], 1)
        synced.want("tab", room=0)
        self.assertEqual(len(synced.listing("previews", "tab")["files"]), 6)


class TheDevices(Trees):
    def state(self, key, what):
        return next(d for d in synced.devices() if d["id"] == key)["state"][what]

    def test_previews_on_the_tablet_and_not_on_the_phone(self):
        synced.hello("tab", "Tablet")
        synced.hello("ph", "Phone")
        self.assertEqual(self.state("tab", "previews"), "off")
        synced.want("tab", {"previews": True})
        self.assertEqual(self.state("tab", "previews"), "waiting")
        self.assertEqual(self.state("ph", "previews"), "off")
        self.assertTrue(synced.one("ph")["wants"]["marks"])

    def test_in_sync_until_something_changes(self):
        self.put("previews", "a.jpg")
        synced.hello("tab", "Tablet")
        synced.want("tab", {"previews": True})
        done = synced.listing("previews", "tab")
        synced.hello("tab", "Tablet", {"previews": {
            "files": 1, "bytes": done["bytes"], "left": 0, "digest": done["digest"]}})
        self.assertEqual(self.state("tab", "previews"), "same")
        self.put("previews", "b.jpg")
        synced.forget_lists()
        self.assertEqual(self.state("tab", "previews"), "behind")
        shutil.rmtree(self.at["previews"])
        self.assertEqual(self.state("tab", "previews"), "gone")

    def test_a_forgotten_device_is_told_and_can_come_back(self):
        synced.hello("tab", "Tablet")
        synced.forget("tab")
        with self.assertRaises(synced.Refused):
            synced.want("tab", {"previews": True})
        self.assertEqual(synced.hello("tab", "Tablet")["wants"]["previews"], False)

    def test_a_list_written_by_hand_does_not_break_it(self):
        from core.store import store_path
        with open(store_path(synced.FILE), "w") as f:
            f.write('{"x": {"wants": 3, "has": [1], "room": "lots"}, "y": 4}')
        self.assertEqual([d["id"] for d in synced.devices()], ["x"])


class TheMarks(Trees):
    def index(self):
        cat = catalogue.shared()
        cat.refresh([self.at["library"]], deep=True)
        return cat

    def test_a_rating_reaches_the_library_from_a_copy_being_edited(self):
        lib = self.put("library", "2022/a.jpg")
        dev = self.put("develop", "2022/a.jpg")
        got = synced.mark(None, [{"tree": "develop", "rel": "2022/a.jpg",
                                  "stars": 4, "tags": ["Spain"]}])[0]
        self.assertEqual((got["stars"], got["tags"]), (4, ["Spain"]))
        self.assertEqual(got["file"][0], os.path.getsize(dev))
        self.assertEqual(quickedit.state(lib)["stars"], 4)

    def test_a_press_on_the_server_reaches_the_preview_on_the_tablet(self):
        lib = self.put("library", "2022/a.jpg")
        self.put("previews", "2022/a.jpg")
        before = synced.listing("previews")["files"][0]
        time.sleep(0.02)
        quickedit.set_stars(lib, 5)
        after = synced.listing("previews")["files"][0]
        self.assertEqual(before[2], after[2], "the photo's own date moved")
        self.assertGreater(after[3], before[3], "a device could not tell")
        self.assertEqual(synced.marks("previews", ["2022/a.jpg"])[0]["stars"], 5)

    def test_tags_are_made_the_same_and_what_is_not_said_is_left(self):
        p = self.put("previews", "a.jpg")
        quickedit.set_stars(p, 3)
        quickedit.add_tag(p, "Old")
        synced.mark(None, [{"tree": "previews", "rel": "a.jpg", "tags": ["New"]}])
        got = quickedit.state(p)
        self.assertEqual((got["stars"], got["tags"]), (3, ["New"]))

    def test_nothing_outside_the_folder(self):
        p = self.put("library", "a.jpg")
        for rel in ("../Photos/a.jpg", p, "", "x\0y", "gone.jpg"):
            self.assertEqual(synced.marks("previews", [rel]), [None], rel)
            self.assertIn("error", synced.mark(
                None, [{"tree": "previews", "rel": rel, "stars": 5}])[0])
        self.assertEqual(quickedit.state(p)["stars"], 0)

    def test_a_whole_path_only_inside_the_fence(self):
        p = self.put("library", "a.jpg")
        self.assertEqual(synced.marks("", [p], lambda _p: True)[0]["stars"], 0)
        self.assertEqual(synced.marks("", [p], lambda _p: False), [None])
        self.assertEqual(synced.marks("", [p]), [None])
        self.assertIn("error", synced.mark(None, [{"rel": p, "stars": 5}], lambda _p: False)[0])
        self.assertEqual(synced.mark(None, [{"rel": p, "stars": 5}], lambda _p: True)[0]["stars"], 5)

    def test_a_phones_own_photo_is_found_by_name_and_second(self):
        p = self.put("library", "2022/plain.jpg")
        quickedit.set_stars(p, 2)
        cat = self.index()
        shot = synced.shots(cat)
        self.assertEqual(len(shot), 1)
        name, second = shot[0]
        got = synced.match(cat, [[name.upper(), second], [name, "1999:01:01 00:00:00"], []])
        self.assertEqual(got[0]["stars"], 2)
        self.assertEqual(got[1:], [None, None])
        said = synced.mark(cat, [{"shot": [name, second], "stars": 5}])
        self.assertEqual(said[0]["stars"], 5)
        self.assertEqual(quickedit.state(p)["stars"], 5)


class TheRoute(Trees):
    def setUp(self):
        super().setUp()
        access.forget()
        self.srv = ThreadingHTTPServer(("127.0.0.1", 0), server.Handler)
        threading.Thread(target=self.srv.serve_forever, daemon=True).start()
        self.addCleanup(self.srv.server_close)
        self.addCleanup(self.srv.shutdown)

    def ask(self, route="/api/sync", **body):
        r = urllib.request.Request(
            f"http://127.0.0.1:{self.srv.server_port}{route}",
            data=json.dumps(body).encode() if body else None,
            headers={"Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(r, timeout=20) as f:
                return f.status, json.load(f)
        except urllib.error.HTTPError as e:
            return e.code, json.load(e)

    def test_hello_want_list_and_the_page(self):
        self.put("previews", "a.jpg")
        code, got = self.ask(do="hello", id="tab", name="Tablet")
        self.assertEqual(code, 200)
        self.assertEqual({f["key"]: f["path"] for f in got["folders"]},
                         {"arrivals": self.at["arrivals"], "previews": self.at["previews"],
                          "develop": self.at["develop"], "developed": self.at["inbox"]})
        self.assertTrue(self.ask(do="want", id="tab", wants={"previews": True})[1]
                        ["devices"][0]["wants"]["previews"])
        self.assertEqual(self.ask(do="list", id="tab", tree="previews")[1]["files"][0][0], "a.jpg")
        self.assertEqual(self.ask()[1]["devices"][0]["name"], "Tablet")
        self.assertEqual(self.ask(do="want", id="nobody")[0], 409)
        self.assertEqual(self.ask(do="list", id="tab", tree="library")[0], 409)
        self.assertEqual(self.ask(do="dance")[0], 400)

    def test_get_started_sends_the_folders_by_the_same_road(self):
        # "folders" has to be a list in any request, so the page's own answer was refused.
        S.save({"previews": "", "develop": ""})
        offer = {f["key"]: f["path"] for f in self.ask("/api/start")[1]["beside"]}
        code, got = self.ask("/api/start", beside=dict(offer, previews=self.at["previews"]))
        self.assertEqual(code, 200, got)
        self.assertEqual(S.load()["previews"], self.at["previews"])

    def test_a_phone_learns_that_this_server_can(self):
        self.assertIn("sync", identity.CAN)


class TheInboxOfItsOwn(Trees):
    def test_photos_wait_in_the_inbox_and_edits_do_not(self):
        self.put("arrivals", "DSC1.jpg")
        self.put("inbox", "DSC2.jpg")
        self.assertEqual(browse.waiting()["folder"], self.at["arrivals"])
        self.assertEqual({t["key"]: t["path"] for t in identity.trees()}["inbox"],
                         self.at["arrivals"])

    def test_one_folder_for_both_still_works(self):
        S.save({"arrivals": ""})
        self.assertEqual(S.arrivals(), self.at["inbox"])
        self.assertEqual(browse.waiting()["folder"], self.at["inbox"])
        self.assertEqual({t["key"]: t["path"] for t in identity.trees()}["inbox"],
                         self.at["inbox"])


class TheFirstDay(Trees):
    def setUp(self):
        super().setUp()
        for k, p in self.at.items():
            if k != "library":
                os.rmdir(p)
        S.save({k: "" for k in self.at if k != "library"})

    def offered(self, roots=None):
        return {f["key"]: f["path"] for f in
                start.beside(self.at["library"], [self.dir] if roots is None else roots)}

    def test_offered_beside_the_library_and_used_as_they_stand(self):
        offer = self.offered()
        self.assertEqual(offer["arrivals"], self.at["arrivals"])
        self.assertEqual(offer["inbox"], self.at["inbox"])
        self.assertEqual(offer["previews"], self.at["previews"])
        self.assertEqual(start.save({"beside": offer}), "")
        self.assertEqual(S.load()["develop"], self.at["develop"])
        self.assertTrue(os.path.isdir(self.at["arrivals"]))
        self.assertTrue(all(f["chosen"] for f in start.beside(self.at["library"], [self.dir])))

    def test_one_changed_one_emptied(self):
        offer = self.offered()
        offer["arrivals"] = os.path.join(self.dir, "Camera")
        offer["video"] = ""
        self.assertEqual(start.save({"beside": offer}), "")
        self.assertEqual(S.load()["arrivals"], offer["arrivals"])
        self.assertEqual(S.load()["video"], "")

    def test_two_the_same_are_refused_and_nothing_is_saved(self):
        offer = self.offered()
        offer["develop"] = offer["previews"]
        self.assertIn("same folder", start.save({"beside": offer}))
        self.assertEqual(S.load()["previews"], "")

    def test_nothing_is_offered_where_nothing_may_be_made(self):
        self.assertEqual(set(self.offered([self.at["library"]]).values()), {""})

    def test_the_one_folder_of_an_older_install_is_shown_and_kept(self):
        os.makedirs(self.at["inbox"])
        S.save({"inbox": self.at["inbox"]})
        offer = self.offered()
        self.assertEqual(offer["arrivals"], self.at["inbox"])
        self.assertEqual(start.save({"beside": offer}), "")
        self.assertEqual(S.arrivals(), self.at["inbox"])


if __name__ == "__main__":
    unittest.main()
