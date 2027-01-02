"""Is this photo on the server already, whatever it is called and wherever it is?

A phone with a camera's card in it asks this before sending. The place a photo
arrived at says nothing: by the next shoot it has been sorted into a month,
renamed, rated, its RAW moved to another tree, or put aside in `_Culled`. So the
trees are listed by size and by the number in the name, and a photo is known by:

**Its bytes.** The size, with a fingerprint of the first and the last megabyte.
A whole fingerprint of a card would be an hour of reading on both sides, and two
different files that agree on all three do not come out of a camera.

**Its shot**, for a photo that was written into since: a star or a location makes
a JPEG some other size. The name still holds the camera's, the moment and the
camera are the same, and it is no further off in size than words can make it. An
export of the same shot is, which is what that last one is for.

Anything less is "not here". Sending a photo twice costs a duplicate that Find
duplicates finds; saying it is here when it is not costs the photo, because the
card is formatted next.

Not the index (`core/catalogue.py`): that leaves out the RAW tree and the piles,
and a photo somebody culled must not come back with the next card.
"""

from __future__ import annotations

import hashlib
import os
import re
import threading
import time

from . import photo

EDGE = 1024 * 1024
WORDS = 128 * 1024                 # what stars, tags and a place can add
MOST = 500                         # files in one question
STRANGERS = 20                     # of one size and another name, looked into
FRESH = 60.0
TREES = ("library", "raw", "video", "inbox", "arrivals")
_NOT_HERE = {"#recycle", "@recycle", "@eadir", "$recycle.bin",
             "system volume information"}
_NUMBER = re.compile(r"\d{3,}")

_LOCK = threading.Lock()
_LIST: dict = {}                   # the last listing, with what it was made of
_PRINTS: dict = {}                 # path -> (size, mtime_ns, fingerprint)


def quick(path: str) -> str:
    """The size, the first megabyte and the last, as one fingerprint."""
    size = os.path.getsize(path)
    h = hashlib.sha256(str(size).encode())
    with open(path, "rb") as fh:
        h.update(fh.read(EDGE))
        if size > EDGE:
            fh.seek(max(EDGE, size - EDGE))
            h.update(fh.read(EDGE))
    return h.hexdigest()


def roots() -> list:
    """The trees that hold originals. Previews and exports are not a backup."""
    from . import settings
    saved = settings.load()
    return [str(saved[k] or "").strip() for k in TREES]


def _keys(name: str) -> list:
    stem = os.path.splitext(name)[0].casefold()
    return _NUMBER.findall(stem) or [stem]


def _listing(folders) -> dict:
    """Every photo, RAW and video under `folders`, by size and by number."""
    tops: list = []
    for one in sorted({os.path.realpath(f) for f in folders if f}, key=len):
        if os.path.isdir(one) and not any(
                (one + os.sep).startswith(t.rstrip(os.sep) + os.sep) for t in tops):
            tops.append(one)
    now = time.monotonic()
    if _LIST.get("tops") == tops and now < _LIST["until"]:
        return _LIST
    sizes: dict = {}
    names: dict = {}
    for top in tops:
        waiting = [top]
        while waiting:
            try:
                with os.scandir(waiting.pop()) as found:
                    for e in found:
                        if e.name.startswith("."):
                            continue
                        if e.is_dir(follow_symlinks=False):
                            if e.name.lower() not in _NOT_HERE:
                                waiting.append(e.path)
                        elif e.is_file(follow_symlinks=False) and photo.kind(
                                e.name) in ("jpeg", "image", "raw", "video"):
                            sizes.setdefault((e.stat().st_size, photo.kind(e.name)),
                                             []).append(e.path)
                            for key in _keys(e.name):
                                names.setdefault(key, []).append(e.path)
            except OSError:
                continue
    took = time.monotonic() - now
    _LIST.clear()
    # A library that takes a minute to list is not listed again every minute.
    _LIST.update(tops=tops, sizes=sizes, names=names,
                 until=time.monotonic() + max(FRESH, took * 10))
    return _LIST


def forget() -> None:
    with _LOCK:
        _LIST.clear()


def _print_of(path: str) -> str:
    try:
        st = os.stat(path)
        had = _PRINTS.get(path)
        if not had or had[:2] != (st.st_size, st.st_mtime_ns):
            had = _PRINTS[path] = (st.st_size, st.st_mtime_ns, quick(path))
        return had[2]
    except OSError:
        return ""


def _holds_name(path: str, name: str) -> bool:
    """DSC_0001 is still in 2026-12-20_DSC_0001_1, and is not in DSC_00012."""
    (stem, ext), (here, end) = (os.path.splitext(n.casefold())
                                for n in (name, os.path.basename(path)))
    return ext == end and re.search(
        rf"(?<![^\W_]){re.escape(stem)}(?![^\W_])", here) is not None


def _is_shot(path: str, size: int, taken: str, camera: str) -> bool:
    try:
        if abs(os.path.getsize(path) - size) > WORDS:
            return False
    except OSError:
        return False
    cap = photo.read_capture(path)
    if not cap.taken or cap.taken.strftime("%Y-%m-%d %H:%M:%S") != taken:
        return False
    mine = (cap.model or "").strip().casefold()
    return not (mine and camera) or mine == camera.strip().casefold()


def known(files, folders) -> list:
    """For each {name, size, taken?, camera?}, in order:

    `prints`  {quick fingerprint: path} of files here with that size. The phone
              compares: only it can read the card.
    `named`   something here carries that name, so it is worth reading when it
              was taken and asking again.
    `shot`    where the same shot is, when `taken` was given and it is here.
    """
    out = []
    with _LOCK:
        listed = _listing(folders)
        for one in list(files)[:MOST]:
            said: dict = {"prints": {}, "named": False, "shot": ""}
            out.append(said)
            try:
                name, size = str(one["name"]), int(one["size"])
            except (KeyError, TypeError, ValueError):
                continue
            key = max(_keys(name), key=len)
            named = [p for p in listed["names"].get(key, ())
                     if _holds_name(p, name)]
            said["named"] = bool(named)
            taken = str(one.get("taken") or "")
            if taken:
                camera = str(one.get("camera") or "")
                said["shot"] = next((p for p in named
                                     if _is_shot(p, size, taken, camera)), "")
                continue
            # Uncompressed RAWs are all one size: its own name first, then a few.
            same = listed["sizes"].get((size, photo.kind(name)), ())
            mine = set(named)
            near = [p for p in same if p in mine]
            near += [p for p in same if p not in mine][:STRANGERS]
            for path in near:
                got = _print_of(path)
                if got:
                    said["prints"][got] = path
    return out
