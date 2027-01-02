"""Which device holds which folder, and whether it is up to date.

Four folders of Setup are about a device as much as about the server: the Inbox
(photos come from a phone or a camera), the previews (rated on a tablet), the
develop tree (edited in Lightroom) and Lightroom's export folder (the finished
edits coming home). Something else used to carry them, and the app knew nothing
of it: whether the tablet had the previews was for a person to remember.

**The device does the copying, this remembers.** A device says who it is and how
far it got (`hello`), asks what a folder holds (`listing`) and fetches what it
lacks. What each device takes is kept HERE, one answer for the web page and the
app both, so previews can go to the tablet and not to the phone, and the switch
can be pressed from either end.

**Up to date is compared, never assumed.** A device hands back the fingerprint
of the listing it finished. The same listing fingerprinted now says whether
anything changed since, also while that device is switched off.

**Stars, colours and tags go both ways** and do not need the photo to travel.
A photo is asked about by its folder and place (`marks`), or, for a phone's own
photos, by its name and the second it was taken (`match`): a phone's copy and
the one on the server sit in different folders, and sorting moves them again.
Two photos with one name and one second are the same shot.
"""

from __future__ import annotations

import hashlib
import json
import os
import threading
import time

from . import settings as S
from .paths import skip_folder
from .photo import kind
from .store import store_path, write_text

FILE = "devices.json"
KEPT = 60.0                    # seconds a listing is good for
MOST = 500                     # photos in one question
DEVICES = 50
GB = 1_000_000_000

# What a device may take or give: the name of each, its Setup key, and the way
# it goes. "down" is fetched by the device, "up" is sent by it.
FOLDERS = (("arrivals", "arrivals", "up"), ("previews", "previews", "down"),
           ("develop", "develop", "down"), ("developed", "inbox", "up"))
WANTS = ("previews", "develop", "developed", "marks")
# The room previews may take on a device, in GB. 0 is no limit.
ROOM = 10

_LOCK = threading.RLock()
_LISTS: dict = {}


class Refused(Exception):
    """Said to the device as it is."""


def _line(text, most: int = 80) -> str:
    return " ".join(str(text or "").split())[:most]


def _whole(given, low: int = 0, high: int = 1 << 53) -> int:
    try:
        return max(low, min(int(given), high))
    except (TypeError, ValueError, OverflowError):
        return low


# ------------------------------------------------------------- the folders

def folder_of(name: str) -> str:
    key = next((k for n, k, _way in FOLDERS if n == name), "")
    return S.tree(key) if key else ""


def folders(allowed=None) -> list:
    """The four, and where each is. One not in Setup has no path."""
    out = []
    for name, _key, way in FOLDERS:
        path = folder_of(name)
        if path and allowed is not None and not allowed(path):
            path = ""
        out.append({"key": name, "path": path, "way": way,
                    "there": bool(path) and os.path.isdir(path)})
    return out


def _read(root: str) -> list:
    """[place, size, changed, touched] for each file, the newest first.

    `changed` is the photo's own date, which every tool here puts back after
    writing stars into it. `touched` moves all the same, so a device can tell
    "look at its stars again" from "fetch it again"."""
    out = []

    def broken(exc):
        # A share that went away in the middle is not an emptier folder: a
        # device would take its own copies for left over.
        raise Refused(f"{root} could not be read whole: {exc.strerror or exc}")

    for here, dirs, names in os.walk(root, onerror=broken):
        dirs[:] = sorted(d for d in dirs if not skip_folder(d))
        for name in names:
            if name.startswith(".") or kind(name) not in (
                    "jpeg", "image", "raw", "video", "sidecar"):
                continue
            path = os.path.join(here, name)
            try:
                st = os.stat(path)
            except OSError:
                continue                 # taken away since it was listed
            out.append([os.path.relpath(path, root).replace(os.sep, "/"),
                        st.st_size, int(st.st_mtime * 1000),
                        int(st.st_ctime * 1000)])
    out.sort(key=lambda f: (-f[2], f[0]))
    return out


def _shot(rel: str) -> str:
    """The place without its endings: DSC1.ARW, DSC1.xmp and DSC1.ARW.xmp."""
    stem = os.path.splitext(rel)[0]
    return (os.path.splitext(stem)[0] if kind(rel) == "sidecar"
            and kind(stem) != "other" else stem).lower()


def _within(files: list, room_gb: int) -> tuple:
    """(what fits in so much room, how many photos do not). Newest first, and a
    sidecar goes with its photo or stays with it."""
    if not room_gb:
        return files, 0
    left, took, out, over = room_gb * GB, set(), [], 0
    for f in files:
        if kind(f[0]) == "sidecar":
            continue
        if f[1] > left:
            over += 1
            left = 0                     # older ones after it do not slip in
            continue
        left -= f[1]
        took.add(_shot(f[0]))
        out.append(f)
    out += [f for f in files if kind(f[0]) == "sidecar" and _shot(f[0]) in took]
    return out, over


def digest(files) -> str:
    h = hashlib.sha1()
    for rel, size, changed, _touched in sorted(files):
        h.update(f"{rel}|{size}|{changed}\n".encode("utf-8", "replace"))
    return h.hexdigest()[:16]


def forget_lists() -> None:
    with _LOCK:
        _LISTS.clear()


def listing(name: str, device: str = "", fresh: bool = True) -> dict:
    """Everything a device should hold of this folder."""
    root = folder_of(name)
    if not root:
        raise Refused("That folder is not chosen in Setup.")
    if not os.path.isdir(root):
        raise Refused(f"There is no folder at {root} right now.")
    with _LOCK:
        kept = _LISTS.get(root)
    if fresh or kept is None or time.monotonic() - kept[0] > KEPT:
        kept = (time.monotonic(), _read(root))
        with _LOCK:
            _LISTS[root] = kept
    room = one(device)["room"] if name == "previews" and device else 0
    files, over = _within(kept[1], room)
    return {"path": root, "files": files, "digest": digest(files), "over": over,
            "bytes": sum(f[1] for f in files)}


# ------------------------------------------------------------- the devices

def _load() -> dict:
    try:
        with open(store_path(FILE), encoding="utf-8") as fh:
            got = json.load(fh)
        return {str(k): v for k, v in got.items() if isinstance(v, dict)}
    except (OSError, ValueError, AttributeError):
        return {}


def _save(all_: dict) -> None:
    write_text(store_path(FILE), json.dumps(all_, ensure_ascii=False))


def _as_device(key: str, got: dict) -> dict:
    wants = got.get("wants") if isinstance(got.get("wants"), dict) else {}
    has = got.get("has") if isinstance(got.get("has"), dict) else {}
    return {"id": key, "name": _line(got.get("name")) or "A device",
            "seen": float(got.get("seen") or 0),
            # Only marks go by themselves. A folder is gigabytes on somebody's
            # phone, so each is asked for.
            "wants": {w: bool(wants.get(w, w == "marks")) for w in WANTS},
            "room": _whole(got.get("room", ROOM), 0, 100_000),
            "has": {k: v for k, v in has.items()
                    if isinstance(v, dict) and k in WANTS + ("arrivals",)},
            "said": _line(got.get("said"), 300)}


def one(key: str) -> dict:
    got = _load().get(str(key))
    if got is None:
        raise Refused("This device is not in the list. Turn sync on again on it.")
    return _as_device(key, got)


def hello(key: str, name: str, has=None, said=None) -> dict:
    """A device says it is there, and how far it is. Returns what it is to take."""
    key = _line(key, 64)
    if not key:
        raise Refused("The device did not say which one it is.")
    with _LOCK:
        all_ = _load()
        if key not in all_ and len(all_) >= DEVICES:
            oldest = min(all_, key=lambda k: float(all_[k].get("seen") or 0))
            del all_[oldest]
        d = _as_device(key, all_.get(key, {}))
        d["name"], d["seen"] = _line(name) or d["name"], time.time()
        for what, how in (has or {}).items() if isinstance(has, dict) else ():
            if what in WANTS + ("arrivals",) and isinstance(how, dict):
                d["has"][what] = {
                    "files": _whole(how.get("files")), "bytes": _whole(how.get("bytes")),
                    "left": _whole(how.get("left")), "digest": _line(how.get("digest"), 40),
                    "at": time.time()}
        if said is not None:
            d["said"] = _line(said, 300)
        all_[key] = d
        _save(all_)
    return d


def want(key: str, wants=None, room=None) -> dict:
    """What a device takes, changed from the page or from the device."""
    with _LOCK:
        d = one(key)
        for what, yes in (wants or {}).items() if isinstance(wants, dict) else ():
            if what not in WANTS:
                raise Refused(f"There is nothing called {_line(what)} to sync.")
            d["wants"][what] = bool(yes)
        if room is not None:
            d["room"] = _whole(room, 0, 100_000)
        all_ = _load()
        all_[key] = d
        _save(all_)
    return d


def forget(key: str) -> None:
    with _LOCK:
        all_ = _load()
        if all_.pop(str(key), None) is not None:
            _save(all_)


def _state(d: dict, name: str, there: bool) -> str:
    """off, waiting (asked for and never done), behind, or same."""
    if not d["wants"].get(name):
        return "off"
    how = d["has"].get(name)
    if not there and name != "marks":
        return "gone"
    if not how:
        return "waiting"
    if how["left"]:
        return "behind"
    if name in ("previews", "develop"):
        try:
            return "same" if listing(name, d["id"], fresh=False)["digest"] == how["digest"] \
                else "behind"
        except Refused:
            return "gone"
    return "same"


def devices(allowed=None) -> list:
    """Every device, and how each of its folders stands. Last seen first."""
    there = {f["key"]: f["there"] for f in folders(allowed)}
    out = []
    for key, got in _load().items():
        d = _as_device(key, got)
        d["state"] = {w: _state(d, w, there.get(w, False)) for w in WANTS}
        out.append(d)
    return sorted(out, key=lambda d: -d["seen"])


# --------------------------------------------------------------- the marks

def _inside(name: str, rel: str) -> str:
    """The file at this place of this folder, and never one outside it."""
    from .paths import under
    root = folder_of(name)
    rel = str(rel or "")
    if not root or not rel or "\0" in rel or os.path.isabs(rel):
        raise Refused("There is no such photo.")
    path = os.path.normpath(os.path.join(root, *rel.split("/")))
    if not under(os.path.realpath(path), os.path.realpath(root)):
        raise Refused("There is no such photo.")
    return path


def _touched(path: str) -> int:
    """When anything was last written into it or into the .xmp beside it."""
    from .sidecar import beside
    at = 0
    for p in (path, beside(path)):
        try:
            if p:
                at = max(at, int(os.stat(p).st_ctime * 1000))
        except OSError:
            pass
    return at


def _said(path: str) -> dict | None:
    from . import quickedit
    try:
        got = quickedit.state(path)
    except quickedit.Refused:
        return None
    return {"stars": got["stars"], "colour": got["colour"],
            "tags": sorted(got["tags"]), "at": _touched(path)}


def _place(name: str, rel, allowed=None) -> str:
    """The photo meant: by its place in one of the folders, or, with no folder
    named, by its whole path. That is how the app on a phone asks the library
    beside it, whose folders are not in any Setup."""
    if name:
        return _inside(name, rel)
    path = str(rel or "")
    if "\0" in path or not os.path.isabs(path) or allowed is None or not allowed(path):
        raise Refused("There is no such photo.")
    return path


def marks(name: str, rels, allowed=None) -> list:
    """What these photos say: stars, colour and tags, or None for one that is gone."""
    out = []
    for rel in list(rels or [])[:MOST]:
        try:
            out.append(_said(_place(name, rel, allowed)))
        except Refused:
            out.append(None)
    return out


def _by_name(cat) -> dict:
    """(name, second) -> its paths, for every photo of the index that says when.

    Made again only when the index changed: a phone asks a few hundred at a time."""
    key = (id(cat), cat.when, len(cat.files))
    with _LOCK:
        kept = _LISTS.get("names")
        if kept and kept[0] == key:
            return kept[1]
    from .catalogue import UNDATED
    out: dict = {}
    for taken, path in cat.rows():
        e = cat.entry(path)
        if e is None or not e[0] or str(e[0]).startswith(UNDATED[:4]) or e[1] == "raw":
            continue
        out.setdefault((os.path.basename(path).lower(), str(e[0])[:19]), []).append(path)
    with _LOCK:
        _LISTS["names"] = (key, out)
    return out


def shots(cat) -> list:
    """[name, second] of every photo the library knows both of."""
    return [list(k) for k in _by_name(cat)]


def match(cat, asked, when: bool = False) -> list:
    """The marks of the library's copy of each of these shots, out of the index.

    Nothing is opened, and without `when` nothing is even looked at on the disk:
    every phone asks about all of its photos each time, and a NAS that is asleep
    may stay so. With several copies, the one that carries marks answers."""
    known, out = _by_name(cat), []
    for shot in list(asked or [])[:MOST]:
        try:
            paths = known.get((str(shot[0]).lower(), str(shot[1])[:19]), [])
        except (TypeError, IndexError):
            paths = []
        best = None
        for path in paths:
            e = cat.entry(path)
            if e is None:
                continue
            got = {"stars": max(0, int(e[9] or 0)), "colour": str(e[10] or ""),
                   "tags": sorted(str(t) for t in e[11] or ()),
                   "at": _touched(path) if when else 0}
            if best is None or (bool(got["stars"] or got["colour"] or got["tags"])
                                and not (best["stars"] or best["colour"] or best["tags"])):
                best = got
        out.append(best)
    return out


def _write(path: str, item: dict) -> None:
    """Only what differs, through the same road as a press in the viewer, so
    every copy of the shot hears of it."""
    from . import quickedit as Q
    now = Q.state(path)
    if item.get("stars") is not None and int(item["stars"]) != now["stars"]:
        Q.set_stars(path, item["stars"])
    if item.get("colour") is not None and str(item["colour"]) != now["colour"]:
        Q.set_colour(path, item["colour"])
    if item.get("tags") is not None:
        wanted = {str(t).strip() for t in item["tags"] if str(t).strip()}
        have = {t.lower() for t in Q.state(path)["tags"]}
        for t in sorted(t for t in wanted if t.lower() not in have):
            Q.add_tag(path, t)
        low = {t.lower() for t in wanted}
        for t in [t for t in Q.state(path)["tags"] if t.lower() not in low]:
            Q.remove_tag(path, t)


def mark(cat, items, allowed=None) -> list:
    """Write marks. For each: what the photo says now, or {"error": why}."""
    from . import quickedit
    out = []
    for item in list(items or [])[:MOST]:
        try:
            if not isinstance(item, dict):
                raise Refused("There is no such photo.")
            if item.get("shot") is None:
                paths = [_place(str(item.get("tree") or ""), item.get("rel"), allowed)]
            else:
                shot = item["shot"]
                paths = _by_name(cat).get((str(shot[0]).lower(), str(shot[1])[:19]), [])
            if not paths or any(allowed is not None and not allowed(p) for p in paths):
                raise Refused("There is no such photo.")
            for path in paths:
                _write(path, item)
            got = _said(paths[0]) or {"error": "There is no such photo."}
            # What the file is now, so the device that sent its stars does not
            # fetch the whole photo again to hear them back.
            st = os.stat(paths[0])
            got["file"] = [st.st_size, int(st.st_mtime * 1000), int(st.st_ctime * 1000)]
            out.append(got)
        except (Refused, quickedit.Refused, OSError, ValueError, TypeError, IndexError) as exc:
            out.append({"error": str(exc) or "That could not be written."})
    return out
