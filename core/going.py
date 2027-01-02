"""What is going on right now, besides the runs, and how hard the disk works.

A run started on the page was always on the page. Everything else was not: a
phone sending four hundred photos, files being copied in the File explorer, the
library being read. The disk was busy and nothing said why.

Two things are kept here, in memory only, because both are about this minute:

**What is being done.** A phone says how far it is (`/api/sending`), and every
file it sends is counted as it lands, so an app too old to say anything is shown
as well, without a total. Shorter work says so with `work(...)`.

**What the disk does.** Linux counts every block read and written, for each
drive and for this process. Both are asked, because the difference is the
answer to "what is doing that": this app, or something else on the machine.
Where a number cannot be had it is None, never 0. "Nothing is being read" and
"I could not tell" are different answers (`core/load.py` has the same rule).
"""

from __future__ import annotations

import contextlib
import os
import platform
import re
import shutil
import threading
import time
import uuid
from collections import deque

from . import load

QUIET = 90.0            # nothing heard for this long: the phone has gone
WAITING = 12.0          # and for this long it is only between two files
TOLD = 1800.0           # how long an ended one is still news
MOST = 60               # kept at once; a phone that invents names fills nothing
WINDOW = 8.0            # seconds a speed is taken over
SAMPLE = 1.5            # the disk is not asked more often than this
OLD = 15.0              # and a figure over a longer gap is not "now"
SECTOR = 512            # what /proc/diskstats counts in, whatever the drive is

_LOCK = threading.Lock()
_SENDING: dict = {}
_WORK: dict = {}


def _line(text, most: int = 120) -> str:
    """A name from another device: one line, and not a long one."""
    return " ".join(str(text or "").split())[:most]


def _count(given) -> int:
    try:
        return max(0, min(int(given), 1 << 53))
    except (TypeError, ValueError, OverflowError):
        return 0


class Sending:
    """One batch of photos on its way here from another device."""

    def __init__(self, key: str, device: str, into: str):
        self.id, self.key = uuid.uuid4().hex[:12], key
        self.device, self.into, self.what = device, into, ""
        self.began = self.heard = time.time()
        self.ended, self.why = 0.0, ""
        self.told = False               # the phone says how far it is
        self.done = self.total = 0
        self.here = self.saved = self.same = self.failed = 0
        self.bytes = self.all_bytes = self.came = 0
        self.now = ""
        self.recent: deque = deque()    # (when, bytes so far), for the speed

    def got(self, n: int) -> None:
        with _LOCK:
            self.heard = time.time()
            self.came += n
            if not self.recent or self.heard - self.recent[-1][0] > 0.25:
                self.recent.append((self.heard, self.came))
            while len(self.recent) > 2 and self.heard - self.recent[0][0] > WINDOW:
                self.recent.popleft()

    def speed(self, now: float) -> float:
        if len(self.recent) < 2 or now - self.heard > WINDOW:
            return 0.0
        when, was = self.recent[0]
        return (self.came - was) / max(0.5, now - when)

    def over(self, now: float) -> bool:
        return bool(self.ended) or now - self.heard > QUIET

    def line(self, now: float) -> dict:
        over = self.over(now)
        return {"id": self.id, "kind": "sending", "device": self.device,
                "what": self.what, "into": self.into, "now": self.now,
                "done": self.done if self.told else self.here,
                "total": self.total, "bytes": self.bytes if self.told else self.came,
                "all_bytes": self.all_bytes, "came": self.came,
                "speed": 0 if over else int(self.speed(now)),
                "waiting": not over and now - self.heard > WAITING,
                "saved": self.saved, "same": self.same, "failed": self.failed,
                "why": self.why or ("" if self.ended or not over or not self.told
                                    or self.done >= self.total else "lost"),
                "ended": self.ended or (self.heard if over else 0),
                "ago": int(now - (self.ended or self.heard)) if over else 0,
                "seconds": int((self.ended or (self.heard if over else now)) - self.began)}


def _find(batch: str, device: str, into: str) -> Sending:
    """The one this belongs to, or a new one. Called with _LOCK held."""
    key, now = batch or f"{device}|{into}", time.time()
    one = _SENDING.get(key)
    if one is None or one.over(now):
        # A phone that was away for a while goes on with the batch it named.
        if one is not None and batch and not one.ended:
            one.heard = now
            return one
        if one is not None:
            _SENDING[f"{key}#{one.id}"] = one
        one = _SENDING[key] = Sending(key, device, into)
        for old in sorted((k for k, s in _SENDING.items()
                           if s.over(now) and now - s.heard > TOLD)):
            _SENDING.pop(old, None)
        while len(_SENDING) > MOST:
            _SENDING.pop(min(_SENDING, key=lambda k: _SENDING[k].heard))
    return one


def coming(batch: str, device: str, into: str, name: str) -> Sending:
    """A file has begun to arrive."""
    with _LOCK:
        one = _find(_line(batch, 64), _line(device, 60), _line(into, 400))
        one.now, one.heard = _line(name), time.time()
        return one


def landed(one: Sending, status: str) -> None:
    """And is here, or was not taken (an empty status)."""
    with _LOCK:
        one.heard = time.time()
        if not status:
            one.failed += 1
            return
        one.here += 1
        if status == "same":
            one.same += 1
        else:
            one.saved += 1


def told(body: dict, device: str) -> dict:
    """What a phone says about its own batch: how far it is, or that it is over."""
    with _LOCK:
        one = _find(_line(body.get("batch"), 64), _line(device, 60),
                    _line(body.get("into"), 400))
        one.told, one.heard = True, time.time()
        one.what = _line(body.get("what"), 60) or one.what
        one.done, one.total = _count(body.get("done")), _count(body.get("total"))
        one.bytes = _count(body.get("bytes"))
        one.all_bytes = _count(body.get("all"))
        if body.get("now"):
            one.now = _line(body.get("now"))
        if body.get("over"):
            one.ended, one.now = time.time(), ""
            one.why = _line(body.get("why"), 200)
            one.saved = _count(body.get("sent"))
            one.same = _count(body.get("same"))
            one.failed = _count(body.get("failed"))
        return one.line(time.time())


@contextlib.contextmanager
def work(title: str, now: str = "", device: str = ""):
    """Something short that reads or writes, for as long as it lasts."""
    me = {"id": uuid.uuid4().hex[:12], "kind": "work", "title": title,
          "now": _line(now), "device": _line(device, 60), "began": time.time()}
    with _LOCK:
        _WORK[me["id"]] = me
    try:
        yield me
    finally:
        with _LOCK:
            _WORK.pop(me["id"], None)


def sendings() -> tuple:
    """(on their way, over lately), the newest of those first."""
    now = time.time()
    with _LOCK:
        every = [s.line(now) for s in _SENDING.values()]
    return ([s for s in every if not s["ended"]],
            sorted((s for s in every if s["ended"] and now - s["ended"] < TOLD),
                   key=lambda s: -s["ended"]))


def working() -> list:
    now = time.time()
    with _LOCK:
        return [{**{k: v for k, v in w.items() if k != "began"},
                 "seconds": int(now - w["began"])} for w in _WORK.values()]


# ------------------------------------------------------------------- the disk

# Whole drives. Not their partitions, nor the arrays and volumes made of them:
# each byte would be counted again in every one.
_DRIVE = re.compile(r"(sd[a-z]+|sata\d+|sas\d+|hd[a-z]|vd[a-z]+|xvd[a-z]+"
                    r"|nvme\d+n\d+|mmcblk\d+)$")


def _lines(path: str) -> list:
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as fh:
            return fh.read().splitlines()
    except OSError:
        return []


def drives(lines) -> dict:
    """name -> (bytes read, bytes written, ms busy), from /proc/diskstats."""
    out = {}
    for line in lines:
        bits = line.split()
        try:
            out[bits[2]] = (int(bits[5]) * SECTOR, int(bits[9]) * SECTOR,
                            int(bits[12]))
        except (IndexError, ValueError):
            continue
    return out


def volume(path: str, mounts, known, named=None) -> str:
    """Which line of diskstats the folder `path` is on, or "".

    Asked of the mounts, because Synology's own file system gives a folder no
    device number that leads anywhere. On an array this counts a photo once,
    where the drives under it count every copy of it.
    """
    best, source = -1, ""
    path = os.path.join(os.path.abspath(path), "")
    for line in mounts:
        left, _, right = line.partition(" - ")
        try:
            at = re.sub(r"\\([0-7]{3})", lambda m: chr(int(m[1], 8)),
                        left.split()[4])
            what = right.split()[1]
        except IndexError:
            continue
        if path.startswith(os.path.join(at, "")) and len(at) >= best:
            best, source = len(at), what
    name = os.path.basename(source) if source.startswith("/dev/") else ""
    if name and name not in known:
        name = (named or _mapped)(name)
    return name if name in known else ""


def _mapped(name: str) -> str:
    """dm-3 for /dev/mapper/cachedev_0."""
    try:
        for one in os.listdir("/sys/block"):
            if one.startswith("dm-") and \
                    _lines(f"/sys/block/{one}/dm/name")[:1] == [name]:
                return one
    except OSError:
        pass
    return ""


class Disk:
    """Speeds between two looks. One for the server, whoever asks: two open
    pages asking in turn must not halve each other's seconds."""

    def __init__(self, look=None, clock=time.monotonic):
        self.look, self.clock = look or _look, clock
        self.lock = threading.Lock()
        self.was: dict = {}
        self.said: dict = {}

    def now(self, folder: str) -> dict:
        with self.lock:
            at = self.clock()
            if self.was and self.was["folder"] == folder \
                    and at - self.was["at"] < SAMPLE:
                return dict(self.said)
            new = dict(self.look(folder), at=at, folder=folder)
            was, self.was = self.was, new
            self.said = speeds(was, new)
            return dict(self.said)


def _look(folder: str) -> dict:
    every = drives(_lines("/proc/diskstats"))
    one = volume(folder, _lines("/proc/self/mountinfo"), every) if folder else ""
    if one:
        read, wrote, busy = every[one]
    else:
        some = [v for k, v in every.items() if _DRIVE.match(k)]
        read, wrote = (sum(v[i] for v in some) if some else None for i in (0, 1))
        busy = None
    mine = load.snapshot()
    return {"where": "library" if one else "drives", "read": read,
            "write": wrote, "busy": busy,
            "app_read": mine.get("read_bytes", mine.get("own_bytes")),
            "app_write": mine.get("write_bytes", mine.get("own_written"))}


def speeds(was: dict, new: dict) -> dict:
    """Bytes a second since the last look. None where that is not known yet."""
    out = {"where": new.get("where", "drives")}
    gap = new["at"] - was["at"] if was else 0
    fresh = bool(was) and 0 < gap <= OLD and was["folder"] == new["folder"] \
        and was.get("where") == new.get("where")
    for key in ("read", "write", "app_read", "app_write"):
        a, b = was.get(key), new.get(key)
        out[key] = (int(max(0, b - a) / gap)
                    if fresh and a is not None and b is not None else None)
    a, b = was.get("busy"), new.get("busy")
    out["busy"] = (min(100, int(max(0, b - a) / gap / 10))
                   if fresh and a is not None and b is not None else None)
    out["measured"] = new.get("read") is not None
    return out


DISK = Disk()


def room(folder: str) -> dict:
    """Whether the library can be read and written, and how full its disk is."""
    out = {"folder": folder, "there": bool(folder) and os.path.isdir(folder)}
    if out["there"]:
        out["reads"] = os.access(folder, os.R_OK | os.X_OK)
        out["writes"] = os.access(folder, os.W_OK)
        try:
            use = shutil.disk_usage(folder)
            out["free"], out["size"] = use.free, use.total
        except OSError:
            pass
    return out


def host(desktop: bool = False) -> dict:
    """What this copy runs on, in words."""
    container = os.path.exists("/.dockerenv") or os.path.exists("/run/.containerenv")
    phone = "ANDROID_ROOT" in os.environ
    return {"kind": "phone" if phone else "container" if container
            else "pc" if desktop else "computer",
            "system": f"{platform.system()} {platform.release()}".strip(),
            "python": platform.python_version()}
