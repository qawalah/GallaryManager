"""What Send to develop put in the develop tree, so it takes back only that.

The develop tree is a working set, and people work in it: a virtual copy, a
finished edit, a note. "Everything in here is a copy the library still has" was
true of what this app sent and of nothing else, and it deleted on the strength
of it. So each copy is written down as it is sent, with its size and date, and a
file is only ever taken back while it is still exactly that copy.
"""

from __future__ import annotations

import json
import os

from . import store

FILE = "develop_sent.json"


def _key(path: str) -> str:
    return os.path.normcase(os.path.abspath(path))


def read() -> dict:
    """{copy: [size, mtime_ns, original]}. Empty when there is no list."""
    try:
        with open(store.store_path(FILE), "r", encoding="utf-8") as fh:
            got = json.load(fh)
        return got if isinstance(got, dict) else {}
    except (OSError, ValueError):
        return {}


def record(copies, gone=()) -> None:
    """Add these (copy, original) pairs, and forget the copies taken back."""
    copies, gone = list(copies), list(gone)
    if not copies and not gone:
        return
    path = store.store_path(FILE)
    with store.locked(path):
        all_of_it = read()
        for one in gone:
            all_of_it.pop(_key(one), None)
        for copy, original in copies:
            try:
                st = os.stat(copy)
            except OSError:
                continue
            all_of_it[_key(copy)] = [st.st_size, st.st_mtime_ns, original]
        store.write_text(path, json.dumps(all_of_it, indent=0))


def moved(old: str, new: str, original: str) -> None:
    """A copy now at `new`. What was sent is kept as it was, so a copy that has
    been worked on is still known to have been."""
    path = store.store_path(FILE)
    with store.locked(path):
        all_of_it = read()
        entry = all_of_it.pop(_key(old), None)
        if isinstance(entry, list) and len(entry) == 3:
            all_of_it[_key(new)] = [entry[0], entry[1], original]
            store.write_text(path, json.dumps(all_of_it, indent=0))


class Originals:
    """The files in the library and the RAW tree, by name and date, read once
    and only if something has to be looked for."""

    def __init__(self, *roots):
        self.roots = [r for r in roots if r and os.path.isdir(r)]
        self._found = None

    def has(self, name: str, mtime: float) -> bool:
        if self._found is None:
            from . import walk
            self._found = {}
            for root in self.roots:
                for path in walk.walk(root).files:
                    self._found.setdefault(os.path.basename(path).lower(),
                                           []).append(path)
        for path in self._found.get(name.lower(), ()):
            try:
                if abs(os.stat(path).st_mtime - mtime) < 2:
                    return True
            except OSError:
                continue
        return False


def why_not(copy: str, sent: dict, originals: Originals) -> str:
    """Why this file must not be taken back, or "" when it may be.

    A copy from before the list was kept has no entry. It was made with its
    original's date and an edit moves that date, so the date is what tells.
    """
    try:
        st = os.stat(copy)
    except OSError:
        return "it could not be read"
    entry = sent.get(_key(copy))
    if isinstance(entry, list) and len(entry) == 3:
        if [st.st_size, st.st_mtime_ns] != entry[:2]:
            return "it was changed after it was sent"
        if os.path.isfile(str(entry[2])):
            return ""
    if originals.has(os.path.basename(copy), st.st_mtime):
        return ""
    if entry:
        return "its original is no longer in the library, so this may be the last copy"
    return "this tool did not send it, or it was changed since"
