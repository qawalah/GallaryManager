"""Moving a file, written down so the run can be taken back.

Eleven features in this app move photographs, and until now each of them did it
the same way in its own words:

    ensure_folder(dirname(dst)); shutil.move(src, safe_target(dst))

Three lines, repeated eleven times, and nowhere in the app that knew a file had
moved. So "I sorted the wrong folder" had one answer - sort it back by hand,
working out from the plan where four hundred files came from.

This is that line, once, with the one thing it was missing: it writes the move
down on the `Result`, which `core/runlog.py` keeps, which is what lets History
offer **Put it back**.

**It is not an undo stack and does not pretend to be.** It records what this run
moved, in order. Putting it back is itself a plan you read first, and it refuses
every move whose destination has since changed - because a photograph you rated,
renamed or moved again afterwards is not one this should quietly drag backwards.

**A copy is not a move.** Sending to develop leaves the original where it is;
"undoing" that means deleting the copy, which is a different decision with a
different risk, and this does not make it look like the same one. The one
exception is a sidecar two files share: a run that takes one of them away copies
it, and that copy is noted apart (`Result.copies`), so putting the run back does
not leave it behind to be read again with an old rating in it.

**A shot is what moves, not a file.** A photo, its RAW and its sidecar are only
one shot while they stay together, so `Shots` is how every tool walks its list:
Stop waits for the end of a shot, and when a photo cannot be moved nothing that
belongs to it goes without it.
"""

from __future__ import annotations

import contextlib
import os
import shutil
import threading
import uuid

from .paths import (Claimed, ensure_folder, number_together, safe_target,
                    same_content, shot_of)
from .photo import kind
from .replace import copy_kept, force, force_folder

# How many moves one run keeps. A sort of a whole library is tens of thousands,
# and a log line that big is one nobody can open - but the run is still recorded
# and still says what it did, it simply cannot be put back in one press.
CAP = 20_000


class Interrupted(Exception):
    """Stop was pressed part-way through copying one file. The file is still
    where it was, and nothing half-copied was left behind."""


# A clip moved between two drives is copied in pieces this big, so the bar can
# say how far through it is and Stop does not have to wait for the whole file.
CHUNK = 8 * 1024 * 1024


# What the run in this thread is moving, so that a sidecar two photos share can
# be told apart from one whose photos are all going. Set by `leaving`.
_RUN = threading.local()


@contextlib.contextmanager
def leaving(sources):
    """Everything moved inside this block, said before any of it goes."""
    was = getattr(_RUN, "going", None)
    _RUN.going = {os.path.normcase(os.path.abspath(str(s))) for s in sources if s}
    try:
        yield
    finally:
        _RUN.going = was


class Shots:
    """Walks a run's rows a shot at a time.

        shots = Shots(rows)
        for row in rows:
            if shots.starts(row) and cancelled and cancelled(): break
            try:
                shots.check(row); ...move it to shots.to(row)...
            except Exception as exc:
                shots.stayed(row); ...
    """

    def __init__(self, rows=()):
        self.key, self.first, self.lost = None, "", ""
        self.lands: dict = {}
        self.beside: dict = {}                # the files that share a name
        for row in rows:
            if (row.data or {}).get("to"):
                self.beside.setdefault(_named(row), []).append(row)

    def starts(self, row) -> bool:
        """True at the first file of a shot, the only place a run may stop."""
        data = row.data or {}
        source = data.get("from") or row.source
        key = str(data.get("shot") or data.get("photo") or "") or source
        key = os.path.normcase(shot_of(key))
        if key == self.key:
            return False
        self.key, self.first, self.lost = key, source, ""
        return True

    def to(self, row) -> str:
        """Where this file lands. Asked again now, for the whole shot: a file may
        have taken the name since the list was made."""
        rows = self.beside.pop(_named(row), ())
        if rows:
            self.lands.update(zip(
                (r.data["from"] for r in rows),
                number_together([(r.data["from"], r.data["to"]) for r in rows])))
        return self.lands.get(row.data["from"], row.data["to"])

    def check(self, row) -> None:
        if self.lost:
            raise RuntimeError(f"{os.path.basename(self.lost)} stayed where it is, "
                               f"so this stayed with it")

    def stayed(self, row) -> None:
        source = (row.data or {}).get("from") or row.source
        going = getattr(_RUN, "going", None)
        if going is not None:
            going.discard(os.path.normcase(os.path.abspath(str(source))))
        if source == self.first:
            self.lost = source


def _named(row) -> str:
    return os.path.normcase(shot_of(row.data["from"]))


def number(rows) -> int:
    """Give all the files of a shot one number when a name is taken where they
    go, over a whole list, so the list shows the names they will really have.
    Returns how many files got one."""
    claimed, leaving, shots = Claimed(), set(), {}
    for row in rows:
        if (row.data or {}).get("to"):
            shots.setdefault(_named(row), []).append(row)
    changed = 0
    for mine in shots.values():
        lands = number_together([(r.data["from"], r.data["to"]) for r in mine],
                                claimed, leaving)
        for row, target in zip(mine, lands):
            changed += target != row.data["to"]
            row.data["to"] = row.target = target
            leaving.add(os.path.normcase(os.path.abspath(row.data["from"])))
    return changed


def copy_whole(source: str, target: str) -> None:
    """Copy a file so that `target` is the whole of it or is not there.

    A copy cut off half way, by a full disk or a share that went away, kept the
    file's own name, and the next run took it for the real one.
    """
    mark = f".{uuid.uuid4().hex[:8]}.part"
    folder, name = os.path.split(target)
    while len((name + mark).encode("utf-8", "replace")) > 255:
        name = name[:-1]
    tmp = os.path.join(folder, name + mark)
    try:
        copy_kept(source, tmp)
        if os.path.getsize(tmp) != os.path.getsize(source):
            raise OSError("the copy came out a different size, so it was not kept")
        os.replace(tmp, target)
        force_folder(folder)
    except BaseException:
        try:
            os.remove(tmp)
        except OSError:
            pass
        raise


def stays_needed(side: str, going=None) -> bool:
    """Is this the sidecar of a photo that is staying where it is?

    A JPEG and a RAW side by side share one .xmp. Moving either used to take it,
    and the one left behind lost its stars and tags without a word.
    """
    if not side.lower().endswith(".xmp"):
        return False
    if going is None:
        going = getattr(_RUN, "going", None) or ()
    folder, name = os.path.split(os.path.abspath(side))
    stem = os.path.normcase(os.path.splitext(name)[0])
    try:
        names = os.listdir(folder)
    except OSError:
        return False
    return any(os.path.normcase(os.path.splitext(n)[0]) == stem
               and kind(n) in ("jpeg", "image", "raw", "video")
               and os.path.normcase(os.path.join(folder, n)) not in going
               for n in names)


def shift(result, source: str, target: str, on_bytes=None, cancelled=None) -> str:
    """Move one file, and write it down. Returns where it actually landed.

    The destination is made safe first - a name already taken gets a number -
    so what is recorded is where the file IS, not where it was aimed.

    `on_bytes(done, total)` and `cancelled()` are for files big enough to matter.
    A move inside one drive is a rename and over at once. A move to ANOTHER
    drive - on Windows, a library on one share and the video tree on another,
    which is how a Synology hands out `photo` and `video` - is a copy through
    this machine, and a 4 GB clip copied without a word looked exactly like a
    run that had hung.
    """
    if os.path.abspath(source) == os.path.abspath(target):
        return target                    # already there; it is not its own rival
    target = safe_target(target)
    new = _missing_above(target)
    ensure_folder(os.path.dirname(target))
    try:
        return _shift(result, source, target, on_bytes, cancelled)
    except Exception:
        # Refused, so the folders made for it have nothing to hold.
        for folder in new:
            try:
                os.rmdir(folder)
            except OSError:
                break
        raise


def _missing_above(target: str) -> list:
    """The folders that have to be made for this file, deepest first."""
    out, here = [], os.path.dirname(os.path.abspath(target))
    while here and not os.path.exists(here):
        out.append(here)
        here = os.path.dirname(here)
    return out


def _shift(result, source: str, target: str, on_bytes, cancelled) -> str:
    if stays_needed(source):
        # Copied, so both photos keep it. Not written down as a move: undoing the
        # run puts the photo back beside the sidecar that never left.
        copy_whole(source, target)
        copies = getattr(result, "copies", None)
        if copies is not None and len(copies) < CAP:
            copies.append([source, target])
        return target
    if os.path.isdir(source):
        shutil.move(source, target, copy_function=copy_kept)
    else:
        # Never shutil.move: refused the right to remove the original, it leaves
        # the copy it had made, and one more on every run after that.
        points = _points_at(source)
        _move_watched(source, target, on_bytes, cancelled)
        _repoint(target, points)
    note(result, source, target)
    return target


def _points_at(path: str) -> str:
    """Where a link written relative to its own folder really leads, or ""."""
    try:
        if not os.path.islink(path) or os.path.isabs(os.readlink(path)):
            return ""
        return os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(path)),
                                             os.readlink(path)))
    except OSError:
        return ""


def _repoint(path: str, points: str) -> None:
    """A link moved to another folder still leads where it led."""
    if not points:
        return
    try:
        tmp = path + ".link"
        os.symlink(os.path.relpath(points, os.path.dirname(os.path.abspath(path))),
                   tmp)
        os.replace(tmp, path)
    except OSError:
        pass


def _move_watched(source: str, target: str, on_bytes, cancelled) -> None:
    """shutil.move, with the copy it falls back to done in pieces it reports."""
    try:
        os.rename(source, target)
        return
    except OSError:
        # Another drive (EXDEV, or WinError 17 on Windows). Anything else - the
        # file is open elsewhere, the folder is read-only - fails the copy too,
        # with a clearer error, and the source is never touched.
        pass
    total = os.path.getsize(source)
    done = 0
    made = False
    try:
        with open(source, "rb") as src, open(target, "xb") as dst:
            made = True
            while True:
                if cancelled is not None and cancelled():
                    raise Interrupted()
                piece = src.read(CHUNK)
                if not piece:
                    break
                dst.write(piece)
                done += len(piece)
                if on_bytes is not None:
                    on_bytes(done, total)
            force(dst)
        shutil.copystat(source, target)
        force_folder(os.path.dirname(target))
        # Only once the copy is whole, and on the disk rather than in memory. If the original cannot be removed - on
        # Windows, because another program has it open - the copy goes instead,
        # so the clip is in exactly one place either way.
        os.remove(source)
    except BaseException:
        try:
            if made and os.path.exists(source) and os.path.exists(target):
                os.remove(target)
        except OSError:
            pass
        raise


def note(result, source: str, target: str) -> None:
    """Record a move somebody else made. Never raises: a run must not fail
    because its own history could not be written."""
    try:
        moves = getattr(result, "moves", None)
        if moves is None:
            return
        if len(moves) >= CAP:
            result.moves_unlisted = getattr(result, "moves_unlisted", 0) + 1
            return
        moves.append([source, target])
    except Exception:                                      # noqa: BLE001
        return


def taken_since(moves, later) -> dict:
    """{which move: why not}, where a LATER run put another file at that place.

    `later` is the runs since, oldest first. Once a pile is emptied the next
    file of that name gets the same place in it, and undoing the old run moved
    that one, to a folder it never came from."""
    at = {}                                   # place now -> which move
    for n, m in enumerate(moves or []):
        if isinstance(m, (list, tuple)) and len(m) == 2:
            at[str(m[1])] = n
    no = {}
    for run in later:
        steps = [(str(m[0]), str(m[1])) for m in run.get("moves") or ()
                 if isinstance(m, (list, tuple)) and len(m) == 2]
        away = {a for a, _b in steps}
        for was, now in steps:
            if was in at:
                at[now] = at.pop(was)
            elif now in at and now not in away:
                no[at.pop(now)] = (f"run #{int(run.get('no') or 0)} put another "
                                   f"file there since")
            else:
                for place in [p for p in at if p.startswith(was + os.sep)]:
                    at[now + place[len(was):]] = at.pop(place)
    return no


def can_put_back(moves, no=None) -> tuple:
    """(what can go back, in the order it would be done, and why the rest cannot).

    The refusals are the useful half: a file that is not where the run left it
    has been touched since, and dragging it backwards is how an afternoon's work
    is lost to a button that said Undo.
    """
    pairs = [[str(m[0]), str(m[1])] for m in moves or []
             if isinstance(m, (list, tuple)) and len(m) == 2]
    no = dict(no or {})                        # which of them, and why not
    while True:
        good, refused, waits = _simulate(pairs, no)
        more = _left_with_its_photo(pairs, good, refused, no)
        kept = {n for n, _s, _t in good}
        for n, on in waits.items():
            if n in kept and on not in kept:
                more[n] = "something is back at the old name already"
        if not more:
            return ([[s, t] for _n, s, t in good],
                    [(t, why) for _n, _s, t, why in refused])
        no.update(more)


def _left_with_its_photo(pairs, good, refused, no) -> dict:
    """A shot whose photo cannot go back stays whole. Its stars, put back on
    their own, became the stars of whatever photo has that name now."""
    stuck = {os.path.normcase(shot_of(source)) for _n, source, _t, why in refused
             if kind(source) in ("jpeg", "image", "raw", "video")}
    if not stuck:
        return {}
    return {n: "its photo stays where it is, so this stays with it"
            for n, source, _t in good if n not in no
            and not os.path.isdir(pairs[n][1])
            and os.path.normcase(shot_of(source)) in stuck}


def _simulate(pairs, no) -> tuple:
    """Walked NEWEST FIRST and simulated as it goes, because a run can move the
    same file twice - out of the library, and then into a pile - and judging
    each move against the disk on its own would refuse the first one for the
    crime of having been followed by the second."""
    good, refused, waits = [], [], {}
    will_be, will_go = set(), set()
    folders: list = []            # (where it is now, where it will have gone)
    # What is still to be put back, by where it is now. A name one of those is
    # standing on will be free by the end: a and b that swapped names each hold
    # the other's.
    holder: dict = {}
    for n, (_source, target) in enumerate(pairs):
        holder[target] = n

    def on_disk(path: str) -> str:
        """Where this is TODAY, before any of it is put back, or "" for nowhere.

        Putting a folder back takes what is inside with it. Without that, a run
        that renamed 2022 and the folders in it gave back only 2022.
        """
        for was, back in reversed(folders):
            if path == back or path.startswith(back + os.sep):
                path = was + path[len(back):]
            elif path == was or path.startswith(was + os.sep):
                return ""
        return path

    def there(path: str) -> bool:
        path = on_disk(path)
        if not path or path in will_go:
            return False
        return path in will_be or os.path.lexists(path)

    for n in range(len(pairs) - 1, -1, -1):
        source, target = pairs[n]
        if n in no:
            refused.append((n, source, target, no[n]))
            continue
        if not there(target):
            refused.append((n, source, target, "it is not where the run left it"))
            continue
        if there(source):
            if holder.get(source, n) >= n:
                refused.append((n, source, target,
                                "something is back at the old name already"))
                continue
            waits[n] = holder[source]
        good.append((n, source, target))
        here, home = on_disk(target), on_disk(source) or source
        if os.path.isdir(here):
            if n not in waits:
                folders.append((target, source))
        else:
            will_go.add(here)
            will_be.discard(here)
            if n not in waits:
                will_be.add(home)
                will_go.discard(home)
    return good, refused, waits


def put_back(moves, result=None, progress=None, cancelled=None, copies=(),
             no=None) -> dict:
    """Move each file back to where it came from.

    Takes the run's own list, in the order the run made it, and works out the
    order to reverse it in - so every caller hands over the same thing and only
    one place knows that it has to be done backwards.
    """
    good, refused = can_put_back(moves, no)
    done, failed, stopped = 0, 0, False
    parked: list = []          # (the name it has for now, was at, its old name)

    def move(now, back):
        points = _points_at(now)
        shutil.move(now, back, copy_function=copy_kept)
        _repoint(back, points)

    def settle(last=False):
        """Whatever waited for a name that is free now takes it."""
        nonlocal done, failed
        moved = True
        while moved:
            moved = False
            for one in list(parked):
                held, target, source = one
                if os.path.exists(source) and not last:
                    continue
                parked.remove(one)
                moved = True
                if os.path.exists(source):
                    failed += 1
                    if not os.path.exists(target):
                        move(held, target)
                    if hasattr(result, "blame"):
                        result.blame(target, "that name is taken")
                    continue
                move(held, source)
                done += 1
                note(result, target, source)

    for n, (source, target) in enumerate(good, 1):
        if cancelled and cancelled() and not parked:
            stopped = True
            break
        if progress and n % 20 == 0:
            progress(n, len(good), os.path.basename(target))
        try:
            ensure_folder(os.path.dirname(source))
            if os.path.exists(source) and not _same_place(source, target):
                held = f"{source}.putting-back-{uuid.uuid4().hex[:6]}"
                move(target, held)
                parked.append((held, target, source))
            else:
                move(target, source)
                done += 1
                note(result, target, source)
        except OSError as exc:
            failed += 1
            if result is not None and hasattr(result, "blame"):
                result.blame(target, exc)
        settle()
    settle(last=True)
    if not stopped:
        _take_copies_back(copies, result)
    return {"done": done, "failed": failed, "refused": refused, "stopped": stopped}


def _same_place(a: str, b: str) -> bool:
    """One file under two spellings, on a disk that does not tell case apart."""
    try:
        return os.path.samefile(a, b)
    except OSError:
        return False


def _take_copies_back(copies, result) -> None:
    """Remove the sidecar copies a run made, where nothing is lost by it: only
    one that still says exactly what the sidecar it was copied from says."""
    for pair in copies or ():
        try:
            source, target = str(pair[0]), str(pair[1])
            if source != target and target.lower().endswith(".xmp") \
                    and os.path.isfile(target) and same_content(source, target):
                os.remove(target)
        except (OSError, IndexError, TypeError):
            continue
