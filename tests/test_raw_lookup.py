"""Looking for the RAW files of a few photos without opening the whole RAW tree.

Every match needs the same base name, so a file with another name can never be
the answer and is not opened (`core/pairs.build_index`, `names`). Each tool is
run twice here, once reading everything, and has to say the same both times.
"""

import os
import shutil
import tempfile
import unittest
from unittest import mock

from app import registry as R
import app.tasks                                       # noqa: F401
from app.tasks import blur, brackets, bydate, retime, thin
from core import facts, pairs
from core import settings as S

FIX = os.path.join(os.path.dirname(__file__), "fixtures")
BRACKET = [os.path.join(FIX, f"aeb{n}.jpg") for n in (1, 2, 3)]


class OnlyTheNamesAskedAbout(unittest.TestCase):

    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix="rawlookup-")
        self.addCleanup(shutil.rmtree, self.dir, ignore_errors=True)
        env = mock.patch.dict(os.environ, PM_DATA=os.path.join(self.dir, "config"))
        env.start()
        self.addCleanup(env.stop)
        self.lib, self.raw = (os.path.join(self.dir, n) for n in ("Photos", "Raw"))
        self.shoot = os.path.join(self.lib, "shoot")
        for n in range(3):
            source = BRACKET[n]
            self.put(source, self.shoot, f"P000{n}.JPG")
            self.put(source, os.path.join(self.raw, "shoot"), f"p000{n}.RW2")
        for n in range(20):
            self.put(BRACKET[0], os.path.join(self.raw, "2019"), f"OLD{n}.RW2")
        S.save({"library": self.lib, "raw": self.raw})

    def put(self, source, folder, name):
        os.makedirs(folder, exist_ok=True)
        shutil.copy(source, os.path.join(folder, name))

    def look(self, module, name, opts, everything=False):
        opened, real, index = [], facts.read_capture, pairs.build_index

        def read(path):
            opened.append(os.path.basename(path))
            return real(path)

        def build(paths, want=("jpeg", "image"), progress=None, names=None, reader=None):
            return index(paths, want, progress, None, None)

        # Notes kept by one look would hide what the next one opens.
        with mock.patch.object(facts, "reader", lambda: facts.Reader()), \
                mock.patch.object(facts, "read_capture", read), \
                mock.patch.object(pairs, "read_capture", read), \
                mock.patch.object(module, "build_index", build if everything else index):
            p = R.get(name).make_plan(opts)
        self.assertFalse(p.blocked, p.blocked)
        return p, [o for o in opened if o.startswith("OLD")]

    def both(self, module, name, opts):
        p, old = self.look(module, name, opts)
        whole, all_old = self.look(module, name, opts, everything=True)
        self.assertEqual(old, [])
        self.assertEqual(len(all_old), 20)
        say = lambda q: ([(r.what, r.name, r.source, r.target, r.data) for r in q.rows],
                         q.skipped)
        self.assertEqual(say(p), say(whole))
        return p

    def test_sort_into_folders(self):
        p = self.both(bydate, "bydate", {"folder": self.shoot})
        self.assertEqual(sum(r.name.endswith(".RW2") for r in p.rows), 3)

    def test_change_the_time(self):
        p = self.both(retime, "retime", {"folder": self.shoot, "mode": "amount",
                                         "hours": "1"})
        self.assertEqual(sum(r.what == "RAW" for r in p.rows), 3)

    def test_blurry_photos(self):
        try:
            import PIL                                 # noqa: F401
        except ImportError:
            self.skipTest("measuring blur needs Pillow")
        p = self.both(blur, "blur", {"folder": self.shoot, "do": "aside",
                                     "below": "100000"})
        self.assertEqual(sum(r.name.endswith(".RW2") for r in p.rows), 3)

    def test_bracket_sets(self):
        p = self.both(brackets, "brackets", {"folder": self.shoot, "tag": "hdr"})
        self.assertEqual([len(r.data["mark"]) for r in p.rows], [6])

    def test_thin_out_brackets(self):
        p = self.both(thin, "thin", {"folder": self.shoot, "probable": "true"})
        self.assertTrue([r for r in p.rows if r.name.endswith(".RW2")])


if __name__ == "__main__":
    unittest.main()
