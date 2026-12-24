"""A photo sent to this server by another device, written down safely.

The phone app backs up its camera roll and its camera inbox here. Everything
else this app does moves files that are already on the disk; this is the one
place a file arrives over the network, so the rules are its own:

**Nothing is overwritten.** Cameras start again at DSC_0001, so two different
photos with one name is ordinary. The same bytes are kept once; different bytes
get a name of their own.

**Half a file is never seen.** It is written under a temporary name beside
where it is going and renamed only when every byte arrived and the fingerprint
is right. A phone leaves the Wi-Fi in the middle of a clip every day.

**A long clip goes on where it stopped.** A phone that asks for it (`held`) has
the first part kept, under a hidden name made of the whole file's fingerprint,
and sends only the rest. The fingerprint of all of it still decides: parts that
do not add up to the file are thrown away and it is sent from the start.

**An edit made on the phone after the first backup replaces its own copy, and
only that.** Rating a photo rewrites the file, so without this a rated photo
would be backed up twice. The phone says which copy it sent before, by its
fingerprint. That is not enough on its own: a camera that starts its numbers
again sends another photo under the same name, and the phone may have removed
the first one because "the server has it". So the two are compared: the same
picture is swapped, the same shot retouched goes over a copy kept in the
Recycle Bin, and anything else gets a name of its own.

**Marks given on both sides are joined, not kept as two photos.** A copy that
was rated here since takes the phone's stars, colour and tags. A sidecar is
never numbered: x_1.xmp would belong to nothing, or to another photo. Joining
never drops what else a copy says, a caption or develop settings
(`core/extras.py`): a photo that would lose some gets a name of its own, and of
two sidecars the later one stays with the other in the Recycle Bin.

A copy that was sorted into another folder here is found through History and
updated there.

**Only photos, videos and what travels with them.** An address that writes
whatever it is sent to a disk is an address that will be sent something else.

The answer carries the fingerprint of what is on the disk. That is what lets
the phone offer to free its own space: it compares, rather than hoping. And it
asks again at that moment (`still`), because a copy that was confirmed in May
may have been deleted here in June.
"""

from __future__ import annotations

import hashlib
import os
import shutil
import re
import threading
import time
import uuid

from . import extras, perms, photo
from .paths import already_at, ensure_folder, number_together
from .replace import replace_file, write_over

BLOCK = 1024 * 1024
MOST = 64 * 1024 ** 3              # one long clip; past this it is a mistake
SPARE = 200 * 1024 * 1024          # left free, so a backup cannot fill the disk
TEMP = ".part"
KINDS = ("jpeg", "image", "raw", "sidecar", "video")

# Names Windows cannot hold, made safe on every system: a library is copied
# between machines, and a file only one of them can store is a file lost later.
_BAD = set('<>:"|?*')
_NOT_A_PLACE = {"#recycle", "@recycle", "@eadir", "$recycle.bin",
                "system volume information", "_culled", "_duplicates"}
_DEVICES = re.compile(r"(con|prn|aux|nul|com\d|lpt\d)$", re.I)
LONGEST = 240                      # bytes in one name; most disks hold 255
LEFT = re.compile(r"\.[0-9a-f]{32}\.part(\.\w+)?$")
STALE = 24 * 3600                  # a half that old is nobody's upload
HELD = re.compile(r"\.[0-9a-f]{32}\.held\.part$")
WAITS = 14 * 24 * 3600             # a first part, for a phone that is away
_SHA = re.compile(r"[0-9a-f]{64}$")
QUIET = 90.0                       # a flow waits this long after the last file

# Choosing a free name and taking it is two steps. One at a time, so two
# uploads finishing together cannot both be given the same one.
_PLACING = threading.Lock()

# Where files arrived, and when. A flow that sorted a shot between its photo
# and its RAW left the RAW and the stars behind for good.
_LATELY: dict = {}

# Uploads under way, by the start of their temporary names. A whole one waiting
# for its place has the photo's own date already, which made it look like a half
# left behind years ago, and a second upload into the folder swept it away.
_COMING: set = set()


class _Part:
    """The first part of a long file, and the one connection writing to it."""

    def __init__(self):
        self.lock = threading.Lock()
        self.fh = None
        self.over = False
        self.at, self.hash = 0, hashlib.sha256()


_PARTS: dict = {}                  # path -> the _Part being written
_READ: dict = {}                   # path -> (bytes, their hash), as `held` read them
_PARTS_LOCK = threading.Lock()


def arriving(folder: str) -> bool:
    """Has a phone sent something into this folder in the last minute or so?"""
    here, now = os.path.normcase(os.path.abspath(folder)), time.monotonic()
    return any(now - at < QUIET and (one + os.sep).startswith(here + os.sep)
               for one, at in list(_LATELY.items()))


class Refused(RuntimeError):
    """Not taken, with a sentence that says why."""


def clean(rel: str) -> str:
    """The place asked for, inside the destination, or Refused."""
    parts = []
    for raw in str(rel or "").replace("\\", "/").split("/"):
        if raw in ("", "."):
            continue
        name = "".join("_" if c in _BAD or ord(c) < 32 else c for c in raw)
        name = name.rstrip(" .")
        if not name or raw == ".." or name.lower() in _NOT_A_PLACE:
            raise Refused(f"{rel} is not a place a photo can go")
        if _DEVICES.match(name.split(".")[0].strip()):
            name = "_" + name
        parts.append(_short(name))
    if not parts:
        raise Refused("no file name was sent")
    wanted = photo.kind(parts[-1])
    extra = os.path.splitext(parts[-1])[1].lower() in photo.VIDEO_COMPANION_EXTS
    if wanted not in KINDS and not extra:
        raise Refused(f"{parts[-1]} is not a photo or a video")
    return os.path.join(*parts)


def _short(name: str) -> str:
    """The name, cut to what a disk can hold with room for a number."""
    stem, ext = os.path.splitext(name)
    if len(ext.encode("utf-8", "replace")) > 20:
        stem, ext = name, ""
    room = LONGEST - len(ext.encode("utf-8", "replace"))
    raw = stem.encode("utf-8", "replace")
    if len(raw) <= room:
        return name
    return raw[:room].decode("utf-8", "ignore").rstrip(" .") + ext


def fingerprint(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        while True:
            block = fh.read(BLOCK)
            if not block:
                return h.hexdigest()
            h.update(block)


def inside(root: str, rel: str) -> str:
    """The full path, refused if a link on the way leads out of `root`."""
    where = os.path.join(os.path.abspath(root), rel)
    top = os.path.realpath(root)
    real = os.path.realpath(where)
    if os.path.commonpath([os.path.normcase(top), os.path.normcase(real)]) \
            != os.path.normcase(top):
        raise Refused(f"{rel} leads outside the folder chosen for backups")
    return where


def have(root: str, files, named: dict | None = None) -> dict:
    """Which of these are here already: {rel: fingerprint}.

    With `named`, copies that had to take a number are looked for too, and are
    put there as {rel: {fingerprint: the rel it has here}}.

    Asked before sending, so a phone that lost its own record does not send a
    whole camera roll again. The size is compared first; only a match is read.
    """
    out = {}
    for one in files:
        if not isinstance(one, dict):
            continue
        rel = str(one.get("rel") or "")
        try:
            path = inside(root, clean(rel))
            size = int(one.get("size"))
            stem, ext = os.path.splitext(path)
            n, here = 0, path
            while os.path.isfile(here):
                if os.path.getsize(here) == size:
                    got = fingerprint(here)
                    if not n:
                        out[rel] = got
                    elif named is not None:
                        named.setdefault(rel, {})[got] = os.path.relpath(
                            here, root).replace(os.sep, "/")
                n += 1
                here = f"{stem}_{n}{ext}"
        except (Refused, OSError, TypeError, ValueError):
            continue
    return out


def take(stream, length: int, root: str, rel: str, sha: str = "",
         replaces: str = "", mtime: float = 0.0, allowed=None,
         start: int | None = None) -> dict:
    """Read one file off `stream` and put it at `rel` inside `root`.

    With `start`, what comes is the file from that byte on, and what has come
    is kept if the connection is lost. Without it a half is never kept.

    `allowed` says whether a copy that was moved out of `root` since may be
    updated where it is now."""
    if not str(root or "").strip() or not os.path.isabs(root):
        raise Refused("Choose the folder on the server to back up to first.")
    if start is not None and (start < 0 or not _SHA.match(sha.lower())):
        raise Refused("A file sent in parts needs its fingerprint.")
    size = length + (start or 0)
    if length < 0 or size > MOST:
        raise Refused("That file is too large to send.")
    if size == 0:
        raise Refused("That file is empty.")
    path = inside(root, clean(rel))
    folder = os.path.dirname(path)
    try:
        ensure_folder(folder)
        _sweep(folder)
        free = shutil.disk_usage(folder).free
    except OSError as exc:
        raise Refused(f"{folder} cannot be written to "
                      f"({exc.strerror or exc})") from exc
    if free - length < SPARE:
        raise Refused("The server's disk is too full for this file.")
    coming = f".{uuid.uuid4().hex}"
    temp = os.path.join(folder, coming + TEMP)
    _COMING.add(coming)
    try:
        if start is None:
            got = _write(stream, length, temp)
        else:
            part = _part_of(path, sha)
            got = _go_on(stream, length, part, start)
            if got == sha.lower():
                os.replace(part, temp)
            else:
                os.remove(part)         # going on from it would fail for ever
        if sha and got != sha.lower():
            raise Refused("The file changed on the way, so it was not kept. "
                          "Send it again.")
        perms.like_parent(temp)
        # With its own ending, so that what it is and when it was taken can be
        # read before it is given a name.
        whole = temp + os.path.splitext(path)[1].lower()
        os.rename(temp, whole)
        temp = whole
        if 0 < mtime < 4102444800:          # 2100; a date past it is a mistake
            os.utime(temp, (mtime, mtime))
        with _PLACING:
            asked = path
            status, path = _place(temp, path, got, replaces.lower(), allowed)
            part = status == "partly"
            if part:
                status = "joined"
    finally:
        try:
            os.remove(temp)
        except FileNotFoundError:
            pass
        _COMING.discard(coming)
    _LATELY[os.path.normcase(os.path.dirname(os.path.abspath(path)))] = \
        time.monotonic()
    if status == "twin":
        status, asked = "same", path
    elif status != "same":
        _tell(path)
    # Moved since: the phone goes on asking for the name it knows, which is what
    # finds the copy again next time.
    known = asked if status in ("same", "replaced", "joined") else path
    said = {"status": status, "path": path, "sha256": got, "size": size,
            "rel": os.path.relpath(known, root).replace(os.sep, "/")}
    if part:
        said["left_out"] = True         # only its marks were taken
    return said


def _part_of(path: str, sha: str) -> str:
    return os.path.join(os.path.dirname(path), f".{sha.lower()[:32]}.held{TEMP}")


def held(root: str, rel: str, size: int, sha: str) -> int:
    """How much of this file came before the connection was lost.

    Whoever is still writing to it is stopped: a phone that asks has lost that
    connection, and this side may not notice for two minutes.

    The part is read through here, off the disk. It may have lain there for a
    week, so what was once received says nothing; and read later, while the
    phone is sending already, a long one would keep it waiting until it gave up."""
    if not os.path.isabs(str(root or "")) or not _SHA.match(str(sha).lower()):
        return 0
    part = _part_of(inside(root, clean(rel)), sha)
    with _PARTS_LOCK:
        _take_over(part)
        _READ.pop(part, None)
    try:
        if os.path.getsize(part) > size:
            return 0
        h, have = hashlib.sha256(), 0
        with open(part, "rb") as fh:
            while block := fh.read(BLOCK):
                h.update(block)
                have += len(block)
    except OSError:
        return 0
    with _PARTS_LOCK:
        if len(_READ) > 50:
            _READ.clear()               # only costs reading a part once more
        _READ[part] = (have, h)
    return have


def _take_over(part: str) -> None:
    """Close it for the connection that had it. Called with _PARTS_LOCK held."""
    was = _PARTS.pop(part, None)
    if was is None:
        return
    with was.lock:
        was.over = True
        if was.fh:
            was.fh.close()              # Windows renames nothing that is open


def _go_on(stream, length: int, part: str, start: int) -> str:
    """Add to the part from byte `start`. The fingerprint of all of it."""
    me = _Part()
    with _PARTS_LOCK:
        _take_over(part)
        read = _READ.pop(part, None)
        have = os.path.getsize(part) if os.path.isfile(part) else 0
        if have < start:
            raise Refused("The first part of this file is not here any more. "
                          "Send it from the start.")
        me.fh = open(part, "r+b" if start else "wb")
        _PARTS[part] = me
    try:
        me.fh.truncate(start)
        if start and read and read[0] == start:
            me.hash = read[1]
        else:
            with open(part, "rb") as fh:
                while me.at < start:
                    block = fh.read(min(BLOCK, start - me.at))
                    if not block:
                        raise Refused("The first part could not be read.")
                    with me.lock:
                        if me.over:
                            raise Refused("This file is being sent over "
                                          "another connection.")
                        me.hash.update(block)
                        me.at += len(block)
        me.at = start
        me.fh.seek(start)
        left = length
        while left > 0:
            block = stream.read(min(BLOCK, left))
            if not block:
                raise Refused("The connection was lost before the whole file "
                              "arrived. It goes on from there.")
            with me.lock:
                if me.over:
                    raise Refused("This file is being sent over another "
                                  "connection.")
                me.fh.write(block)
                me.hash.update(block)
                me.at += len(block)
            left -= len(block)
        with me.lock:
            if me.over:
                raise Refused("This file is being sent over another connection.")
            me.fh.flush()
            os.fsync(me.fh.fileno())
        return me.hash.hexdigest()
    finally:
        with _PARTS_LOCK:
            if _PARTS.get(part) is me:
                _take_over(part)


def _write(stream, length: int, temp: str) -> str:
    h = hashlib.sha256()
    left = length
    with open(temp, "wb") as fh:
        while left > 0:
            block = stream.read(min(BLOCK, left))
            if not block:
                raise Refused("The connection was lost before the whole file "
                              "arrived. Send it again.")
            fh.write(block)
            h.update(block)
            left -= len(block)
        fh.flush()
        os.fsync(fh.fileno())
    return h.hexdigest()


def _sweep(folder: str) -> None:
    """Halves of files left by a server that was stopped in the middle."""
    try:
        with os.scandir(folder) as found:
            for one in found:
                if HELD.match(one.name):
                    if time.time() - one.stat().st_mtime > WAITS:
                        os.remove(one.path)
                elif LEFT.match(one.name) and \
                        time.time() - one.stat().st_mtime > STALE \
                        and one.name[:33] not in _COMING:
                    os.remove(one.path)
    except OSError:
        pass


def _moved_to(path: str, replaces: str, allowed) -> str:
    """Where a run on this server put the copy sent before, or ""."""
    from . import runlog
    now = runlog.followed(path) if replaces and allowed else ""
    if (not now or not os.path.isfile(now) or not allowed(now)
            or "#recycle" in now.replace("\\", "/").split("/")):
        return ""
    return now


def _same_picture(one: str, two: str) -> bool:
    """Do these two JPEGs differ only in what is written about them?"""
    if photo.kind(one) != "jpeg" or photo.kind(two) != "jpeg":
        return False
    from . import jpegseg
    with open(one, "rb") as fh:
        a = fh.read()
    with open(two, "rb") as fh:
        return jpegseg.picture_unchanged(a, fh.read())[0]


def _same_shot(one: str, two: str) -> bool:
    """Taken by one camera at one moment, and both of them say so."""
    a, b = photo.read_capture(one), photo.read_capture(two)
    return bool(a.taken and b.taken and a.model == b.model
                and abs((a.taken - b.taken).total_seconds()) < 0.01)


def _aside(path: str) -> bool:
    """The copy about to be replaced, into the share's Recycle Bin."""
    from . import cleanup, moves
    bin_folder = cleanup.recycle_root(path)
    if not bin_folder:
        return False
    try:
        kept = cleanup.recycle_target(path, bin_folder)
        stem, ext = os.path.splitext(kept)
        n = 0
        while os.path.exists(kept):
            n += 1
            kept = f"{stem}_{n}{ext}"
        moves.copy_whole(path, kept)
        return True
    except OSError:
        return False


def _swap(temp: str, here: str, held: str, replaces: str) -> str:
    """Put the phone's edit in place of `here`: "replaced", "joined" or ""."""
    if photo.kind(here) == "sidecar":
        if held == replaces:
            replace_file(temp, here)
            return "replaced"
        return _join_sidecar(temp, here, bool(replaces))
    if _same_picture(temp, here):
        if held == replaces:
            replace_file(temp, here)
            return "replaced"
        return _join(temp, here, bool(replaces))
    if held == replaces and _same_shot(temp, here) and _aside(here):
        replace_file(temp, here)
        return "replaced"
    return ""


def _join(temp: str, here: str, edited: bool) -> str:
    """One picture marked on both sides: its marks here take the phone's.

    `edited`: the phone changed it since it was last sent, so where both say
    something the phone's is the later word. Otherwise only gaps are filled."""
    from . import exifwrite, labels, places, tags, tagwrite
    a, b = photo.read_capture(temp), photo.read_capture(here)
    if a.taken != b.taken:
        return ""                       # a clock corrected on one side only
    spot, own = places.written_place(temp), places.written_place(here)
    if (spot.country, spot.city) != (own.country, own.city):
        return ""
    if _where(temp) != _where(here):
        return ""
    with open(temp, "rb") as fh:
        sent = fh.read()
    with open(here, "rb") as fh:
        held = fh.read()
    mine, theirs = extras.in_jpeg(sent), extras.in_jpeg(held)
    over = extras.lost(mine, theirs)
    if over and extras.lost(theirs, mine):
        return ""                       # each says something the other does not
    stars, was = exifwrite.rating_of(temp), exifwrite.rating_of(here)
    colour, had = labels.colour_of(temp), labels.colour_of(here)
    # Where both say something: the phone's if it was edited since, else ours.
    stars = stars if stars and (edited or not was) else was
    colour = colour if colour and (edited or not had) else had
    words, own = tags.tags_of(temp), tags.tags_of(here)
    if over:
        # The phone's copy says more, so it is the one kept, with our marks.
        words, own = own, words
        replace_file(temp, here)
    try:
        if stars and stars != exifwrite.rating_of(here):
            exifwrite.set_rating(here, stars)
        if colour and colour != labels.colour_of(here):
            labels.set_label(here, colour)
        known = {w.lower() for w in own}
        words = [w for w in words if w.lower() not in known]
        if words:
            tagwrite.add(here, words)
    except (OSError, ValueError):
        if over:
            write_over(here, held, ".backtmp")
        raise
    return "joined"


def _where(path: str):
    got = photo.read_gps(path)
    return (round(got.lat, 5), round(got.lon, 5)) if got.has_gps else None


def _join_sidecar(temp: str, here: str, edited: bool) -> str:
    from . import sidecar
    try:
        new, old = sidecar.text_of(temp), sidecar.text_of(here)
    except OSError:
        return ""
    later = edited or os.path.getmtime(temp) > os.path.getmtime(here)
    mine, theirs = extras.in_xmp(new), extras.in_xmp(old)
    over = extras.lost(mine, theirs, extras.CARRIED)
    clash = over and extras.lost(theirs, mine, extras.CARRIED)
    # Two sets of develop settings are one photo developed twice, and half of
    # each is neither. The later one stays, once the other is safe in the bin.
    if clash and not (later and mine is not None and _aside(here)):
        over = False
    was_bytes = b""
    if over:
        with open(here, "rb") as fh:
            was_bytes = fh.read()
        replace_file(temp, here)
        sidecar.forget(os.path.dirname(here))
        new, old, later = old, new, not later      # ours are the ones to carry
    try:
        _carry(new, old, here, later)
    except (OSError, ValueError):
        if over:
            write_over(here, was_bytes, ".backtmp")
        raise
    return "partly" if clash and not over else "joined"


def _carry(new: str, old: str, here: str, later: bool) -> None:
    """The marks, place and time in `new`, into the sidecar `here` (`old`)."""
    from . import sidecar
    said, was = sidecar.values_in(new), sidecar.values_in(old)
    values = {k: v for k, v in said.items()
              if v and v != was.get(k) and (later or not was.get(k))}
    have = _words(old)
    known = {w.lower() for w in have}
    words = [w for w in _words(new) if w.lower() not in known]
    # Written through the photo it belongs to, which need not be here.
    owner = os.path.splitext(here)[0] + ".jpg"
    if values:
        sidecar.write(owner, **values)
    if words:
        sidecar.set_keywords(owner, have + words, added=words)


def _words(text: str) -> list:
    from . import sidecar
    return [w for part in sidecar.keyword_lists(text) for w in part]


# ------------------------------------------------- is it still here?

HERE, ASIDE, GONE = "here", "aside", ""
_ASIDE = {"#recycle", "_culled", "_duplicates"}
_SAME_NAME = 20                    # files of one name looked at in the library


def still(root: str, files, allowed=None) -> list:
    """For each {rel, size, sha, picture, text} the phone sent once: "here",
    "aside" (culled, or in the Recycle Bin), or "" when no copy was found.

    Asked before the phone removes its own copy, so it is answered from the
    files as they are now, read through, and never from what was once written
    down. A copy sorted since is found through History, and one moved by
    another program by its name in the library. A JPEG rated here since is the
    same `picture` with another header; a sidecar holds `text` when it says all
    of it. Whatever is not certain is "", and then the phone keeps its own.
    """
    from . import catalogue, runlog
    out, asked = [], []
    for one in files:
        out.append(GONE)
        if not isinstance(one, dict):
            continue
        try:
            path = inside(root, clean(str(one.get("rel") or "")))
        except (Refused, ValueError):
            continue
        asked.append((len(out) - 1, one, path))
    trail = runlog.places(p for _n, _one, p in asked)
    named: dict = {}
    if asked:
        want = {os.path.basename(p).lower() for _n, _one, p in asked}
        for path in list(catalogue.shared().files):
            low = os.path.basename(path).lower()
            if low in want:
                named.setdefault(low, []).append(path)
    for n, one, path in asked:
        for here in _candidates(path, trail.get(path, ()), named.get(
                os.path.basename(path).lower(), ())):
            if allowed and not allowed(here):
                continue
            try:
                if not _holds(here, one):
                    continue
            except (OSError, ValueError):
                continue
            parts = {p.lower() for p in here.replace("\\", "/").split("/")}
            out[n] = ASIDE if parts & _ASIDE else HERE
            if out[n] == HERE:
                break
    return out


def _candidates(path: str, moved, named):
    seen = set()
    stem, ext = os.path.splitext(path)
    numbered, n, at = [], 0, path
    while os.path.isfile(at):
        numbered.append(at)
        n += 1
        at = f"{stem}_{n}{ext}"
    for here in [*numbered, *moved, *list(named)[:_SAME_NAME]]:
        low = os.path.normcase(os.path.abspath(here))
        if low not in seen and os.path.isfile(here):
            seen.add(low)
            yield here


def _holds(here: str, one: dict) -> bool:
    """Is this file the one the phone means, with nothing of it missing?"""
    sha, picture = str(one.get("sha") or ""), str(one.get("picture") or "")
    if sha and os.path.getsize(here) == int(one.get("size") or -1) \
            and fingerprint(here) == sha.lower():
        return True
    kind = photo.kind(here)
    if picture and kind == "jpeg":
        from . import jpegseg
        with open(here, "rb") as fh:
            data = fh.read()
        at = jpegseg.scan_start(data)
        return at >= 0 and hashlib.sha256(data[at:]).hexdigest() == picture.lower()
    text = one.get("text")
    if kind == "sidecar" and isinstance(text, str) and text.strip():
        from . import sidecar
        held = sidecar.text_of(here)
        if extras.lost(extras.in_xmp(text), extras.in_xmp(held), extras.CARRIED):
            return False
        now = sidecar.values_in(held)
        known = {w.lower() for w in _words(held)}
        return all(now.get(k) for k, v in sidecar.values_in(text).items() if v) \
            and all(w.lower() in known for w in _words(text))
    return False


def _land(temp: str, path: str) -> None:
    """Give it its name, without ever landing on a file that got there first."""
    try:
        os.link(temp, path)
    except FileExistsError:
        raise
    except OSError:                     # a disk without links
        if os.path.exists(path):
            raise FileExistsError(path) from None
        os.rename(temp, path)


def _place(temp: str, path: str, got: str, replaces: str, allowed=None) -> tuple:
    here = path if os.path.exists(path) else _moved_to(path, replaces, allowed)
    if here and os.path.isfile(here):
        held = fingerprint(here)
        if held == got:
            return "same", here
        try:
            status = _swap(temp, here, held, replaces)
        except (OSError, ValueError):
            status = ""                 # another drive, or not to be written
        if status:
            return status, here
    if photo.kind(path) == "sidecar" and os.path.exists(path):
        raise Refused(f"{os.path.basename(path)} here could not be read, so "
                      f"it was not changed.")
    # Its name was taken the first time too, and the phone has forgotten.
    twin = already_at(temp, path)
    if twin:
        return "twin", twin
    for _try in range(5):
        # Numbered as the shot it belongs to, never beside another one's files.
        target = number_together([(temp, path)])[0]
        try:
            _land(temp, target)
            return "saved", target
        except FileExistsError:
            continue
    raise Refused(f"No free name was found for {os.path.basename(path)}.")


def _tell(path: str) -> None:
    """Photos shows it at once. Never worth failing a backup."""
    try:
        from . import browse, catalogue
        catalogue.changed(paths=[path])
        browse.forget_waiting()
    except Exception:                                      # noqa: BLE001
        pass
