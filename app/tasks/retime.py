"""Correct a camera clock across a whole shoot, from one photo you got right.

The situation this exists for: the battery came out, or you crossed two time
zones and never touched the camera, and now a day's shooting is filed under the
wrong date. It sorts wrongly beside the phone's photos, and it cannot be matched
against a timeline, because every comparison this app makes about *where* you
were starts from *when* the shutter fired.

You do not work out the offset. You take one photo you can date - usually the
first of the day - say what time it was really taken, and everything else in the
folder moves by the same amount. The gaps between frames are preserved exactly,
because a clock that is wrong is wrong by a constant: it did not also run fast.

Two things it insists on:

**THE RAWS MOVE TOO.** A RAW is tied to its JPEG by capture time. Retime the
JPEGs of a shoot and leave the RAWs on the old clock and every pair in it breaks
at once - and it surfaces much later, as RAWs that look orphaned, in a task that
has nothing to do with clocks. A RAW is never opened for writing, so its
corrected time goes in the .xmp beside it, which is where every other tool looks.

**THE WHOLE FOLDER, OR NONE OF IT.** A half-applied offset is worse than no
offset: the shoot is then in two different times and nothing about the mixture is
recoverable without knowing which half moved.
"""

from __future__ import annotations

import contextlib
import datetime as dt
import json
import os

from app.registry import FilePath, Choice, Flag, Folder, Number, Option, Plan, Result, Row, Task, register
from core import perms
from core import walk
from core.exifwrite import set_datetime
from core.pairs import build_index, find_partner, names_of
from core.paths import BEFORE_RETIME, ensure_folder, safe_target, under
from core.photo import is_picture, is_video, kind, read_capture
from core.replace import copy_kept
from core.store import locked, store_path, write_text

BACKUP = BEFORE_RETIME

# What a correction still had to do, written down before it starts. A shoot
# corrected half way is in two times at once, and only this says which half.
UNFINISHED = "retime-unfinished.json"

MODES = [
    ("photo", "From one photo's real time"),
    ("amount", "By a fixed amount"),
]

FORMATS = ("%Y-%m-%d %H:%M:%S", "%Y-%m-%d %H:%M", "%Y-%m-%dT%H:%M:%S",
           "%Y-%m-%dT%H:%M", "%Y:%m:%d %H:%M:%S", "%d/%m/%Y %H:%M:%S",
           "%d/%m/%Y %H:%M", "%Y-%m-%d")


def parse_when(text: str):
    """A date and time as a person would type one. None when it is not one."""
    text = (text or "").strip().replace("  ", " ")
    for form in FORMATS:
        try:
            return dt.datetime.strptime(text, form)
        except ValueError:
            continue
    return None


def say_offset(delta: dt.timedelta) -> str:
    """A shift in words, because "-25200 seconds" tells you nothing."""
    total = int(round(delta.total_seconds()))
    if total == 0:
        return "no change at all"
    sign = "forward" if total > 0 else "back"
    total = abs(total)
    days, rest = divmod(total, 86400)
    hours, rest = divmod(rest, 3600)
    minutes, seconds = divmod(rest, 60)
    bits = [f"{n} {word}{'s' if n != 1 else ''}"
            for n, word in ((days, "day"), (hours, "hour"),
                            (minutes, "minute"), (seconds, "second")) if n]
    return f"{sign} by " + ", ".join(bits)


def _reference(opts, pictures, p: Plan):
    """The photo the correction is measured from, and what it currently says."""
    given = (opts.get("reference") or "").strip()
    wanted = given.lower()
    if wanted and ("/" in given or "\\" in given):
        # A whole path: what the page's file picker and the command line hand
        # over. Compared as a path, so two photographs of the same name in
        # different subfolders cannot be confused with each other.
        want = os.path.normcase(os.path.abspath(given))
        for path, cap in pictures:
            if os.path.normcase(os.path.abspath(path)) == want:
                return path, cap
        p.blocked = (f"{given!r} is not one of the photos in that folder. Pick "
                     f"the reference from inside the folder being corrected, or "
                     f"leave it blank to use the earliest photo.")
        return None, None
    if wanted:
        for path, cap in pictures:
            name = os.path.basename(path).lower()
            if name == wanted or os.path.splitext(name)[0] == os.path.splitext(wanted)[0]:
                return path, cap
        p.blocked = (f"There is no photo called {opts['reference']!r} in that folder. "
                     f"Leave it blank to use the earliest photo instead.")
        return None, None
    # earliest by the clock as it stands, which is the one you would have opened
    dated = [(path, cap) for path, cap in pictures if cap.taken]
    if not dated:
        p.blocked = "None of the photos in that folder carry a capture time."
        return None, None
    return min(dated, key=lambda pc: pc[1].taken)


def _near(a, b) -> bool:
    if a is None or b is None:
        return a is b
    return abs((a - b).total_seconds()) <= 1


def _unfinished() -> dict:
    """{folder: the rows its correction was going to write}, for every folder
    left half done. One note for all of them was lost at the next correction."""
    try:
        with open(store_path(UNFINISHED), encoding="utf-8") as fh:
            got = json.load(fh)
        if isinstance(got.get("folder"), str):            # as 4.0.6 wrote it
            got = {"folders": {got["folder"]: got.get("rows")}}
        return {str(home): [r for r in rows if isinstance(r, dict)]
                for home, rows in got["folders"].items()
                if home and isinstance(rows, list)}
    except (OSError, ValueError, AttributeError, KeyError, TypeError):
        return {}


def _note(folder: str, rows) -> None:
    """Write down what is still to do here; with no rows, that nothing is."""
    where = store_path(UNFINISHED)
    with contextlib.suppress(OSError):
        with locked(where):
            left = {home: some for home, some in _unfinished().items()
                    if not (under(folder, home) or under(home, folder))}
            if rows:
                left[folder] = rows
            if left:
                write_text(where, json.dumps({"folders": left}))
            elif os.path.exists(where):
                os.remove(where)


def _still_to_do(folder: str) -> list:
    """The rows a stopped correction of this folder never reached.

    Only files that still say what they said then. One already corrected, or
    changed since by something else, is not touched again.
    """
    rows = [row for home, some in _unfinished().items()
            if under(folder, home) or under(home, folder) for row in some]
    out = []
    for row in rows:
        try:
            when = dt.datetime.fromisoformat(row["when"])
            was = dt.datetime.fromisoformat(row["was"]) if row.get("was") else None
        except (KeyError, TypeError, ValueError):
            continue
        if not os.path.isfile(row["path"]):
            continue
        now = read_capture(row["path"]).taken
        if _near(now, was) and not _near(now, when):
            out.append((row["path"], was, when))
    return out


def _finish(p: Plan, folder: str, left: list) -> Plan:
    for path, was, when in left:
        said = f"{was:%Y-%m-%d %H:%M:%S}" if was else "no time"
        p.rows.append(Row(
            what="photo" if is_picture(path) else "RAW",
            name=os.path.basename(path), source=path,
            target=f"{when:%Y-%m-%d %H:%M:%S}",
            detail=f"{said}  ->  {when:%Y-%m-%d %H:%M:%S}",
            data={"path": path, "when": when.isoformat(),
                  "was": was.isoformat() if was else ""}))
    p.stats = [("Files left to correct", f"{len(left):,}")]
    p.notes.append(
        "The last correction of this folder did not finish, so this list finishes "
        "it: the files it never reached, and the times it was giving them. The "
        "correction set above is not used this time. The files already corrected "
        "are not touched again.")
    return p


def plan(opts) -> Plan:
    p = Plan(task="retime")
    folder = opts["folder"]
    if not folder:
        p.blocked = "Say which folder to correct."
        return p
    if not os.path.isdir(folder):
        p.blocked = f"There is no folder at {folder!r}"
        return p

    left = _still_to_do(folder)
    if left:
        return _finish(p, folder, left)

    found = walk.walk(folder)
    for path, why in found.errors:
        p.errors.append(f"could not read {path}: {why}")

    pictures, lone, no_time = [], [], 0
    for path in sorted(found.files):
        if is_video(path):
            p.skipped.append((path, "a video - its time is inside the file, which "
                                    "this app does not rewrite"))
            continue
        if kind(path) == "raw":
            lone.append(path)
            continue
        if not is_picture(path):
            continue
        cap = read_capture(path)
        if not cap.taken:
            no_time += 1
            p.skipped.append((path,
                              "no capture time in the file - nothing to correct"))
            continue
        pictures.append((path, cap))

    if not pictures:
        p.blocked = "No photos with a capture time were found in that folder."
        return p

    # ------------------------------------------------------ what the shift is
    if opts["mode"] == "amount":
        delta = dt.timedelta(days=int(opts["days"]), hours=int(opts["hours"]),
                             minutes=int(opts["minutes"]), seconds=int(opts["seconds"]))
        ref_path, ref_cap = _reference({}, pictures, p)
        if not delta:
            p.blocked = ("The amount is zero, so nothing would change. Set the days, "
                         "hours, minutes or seconds to shift by.")
            return p
        how = f"the amount you gave: {say_offset(delta)}"
    else:
        ref_path, ref_cap = _reference(opts, pictures, p)
        if ref_path is None:
            return p
        correct = parse_when(opts["correct_time"])
        if correct is None:
            p.blocked = (
                f"'{opts['correct_time']}' is not a date and time I can read. "
                f"{os.path.basename(ref_path)} currently says "
                f"{ref_cap.taken:%Y-%m-%d %H:%M:%S} - write the true one the same way.")
            return p
        # Whole seconds. A fraction in the shift is cut off again as each time is
        # written, and two frames a moment apart could change places.
        delta = correct - ref_cap.taken.replace(microsecond=0)
        if not delta:
            p.blocked = (f"{os.path.basename(ref_path)} already says "
                         f"{correct:%Y-%m-%d %H:%M:%S}, so nothing would change.")
            return p
        how = (f"{os.path.basename(ref_path)} says {ref_cap.taken:%Y-%m-%d %H:%M:%S} "
               f"and you say {correct:%Y-%m-%d %H:%M:%S}")

    # ------------------------------------------------------------- the RAWs
    raw_root = (opts.get("raw") or "").strip()
    raw_index = None
    names = names_of(f for f, _c in pictures)
    if raw_root:
        if not os.path.isdir(raw_root):
            p.blocked = f"There is no RAW tree at {raw_root!r}"
            return p
        raw_walk = walk.walk(raw_root)
        for path, why in raw_walk.errors:
            p.errors.append(f"could not read {path}: {why}")
        raw_index = build_index(raw_walk.files, want=("raw",), names=names)

    # The previews carry the same clock, and it is how their stars find the way
    # back to the photo they were made from.
    pv_index = None
    pv_root = str(opts.get("previews") or "").strip()
    if pv_root and os.path.isdir(pv_root):
        pv_walk = walk.walk(pv_root)
        for path, why in pv_walk.errors:
            p.errors.append(f"could not read {path}: {why}")
        pv_index = build_index(pv_walk.files, want=("jpeg", "image"), names=names)

    raws, pvs, listed = 0, 0, {os.path.realpath(f) for f, _c in pictures}

    def follow(path, says, after, why):
        listed.add(os.path.realpath(path))
        p.rows.append(Row(
            what="RAW", name=os.path.basename(path), source=path,
            target=f"{after:%Y-%m-%d %H:%M:%S}",
            detail=f"{why}  (into the .xmp beside it)",
            data={"path": path, "when": after.isoformat(),
                  "was": says.isoformat() if says else ""}))

    for path, cap in pictures:
        after = cap.taken + delta
        p.rows.append(Row(
            what="photo", name=os.path.basename(path), source=path,
            target=f"{after:%Y-%m-%d %H:%M:%S}",
            detail=f"{cap.taken:%Y-%m-%d %H:%M:%S}  ->  {after:%Y-%m-%d %H:%M:%S}",
            data={"path": path, "when": after.isoformat(),
                  "was": cap.taken.isoformat()}))
        if raw_index is not None:
            m = find_partner(path, cap, raw_index)
            if m.jpeg and not m.confident:
                p.skipped.append((path, f"{os.path.basename(m.jpeg)} may not be its "
                                        f"RAW ({m.how}), so that file was left"))
            elif m.jpeg:
                raws += 1
                follow(m.jpeg, raw_index.captures[m.jpeg].taken, after,
                       f"follows {os.path.basename(path)}")
            elif m.candidates > 1:
                p.skipped.append((path,
                                  f"its RAW is ambiguous - {m.how}, so it was left"))
        if pv_index is not None:
            m = find_partner(path, cap, pv_index)
            if m.jpeg and m.confident and os.path.realpath(m.jpeg) not in listed:
                pvs += 1
                says = pv_index.captures[m.jpeg].taken
                listed.add(os.path.realpath(m.jpeg))
                p.rows.append(Row(
                    what="preview", name=os.path.basename(m.jpeg), source=m.jpeg,
                    target=f"{after:%Y-%m-%d %H:%M:%S}",
                    detail=f"the preview of {os.path.basename(path)}",
                    data={"path": m.jpeg, "when": after.isoformat(),
                          "was": says.isoformat() if says else ""}))

    # The RAWs in the folder itself. They came off the same camera, so they are out
    # by the same amount, whether or not there is a JPEG of them.
    for path in lone:
        if os.path.realpath(path) in listed:
            continue
        says = read_capture(path).taken
        if says is None:
            no_time += 1
            p.skipped.append((path, "no capture time in the file - nothing to correct"))
            continue
        raws += 1
        follow(path, says, says + delta, "a RAW in this folder, moved by as much")

    p.data["shift"] = f"{say_offset(delta)}, from {how}"
    p.stats = [
        ("Photos to correct", f"{len(pictures):,}"),
        ("RAWs following them", f"{raws:,}"),
        ("Previews following them", f"{pvs:,}"),
        ("The shift", say_offset(delta)),
        ("No capture time", f"{no_time:,}"),
        ("Folders unreadable", f"{len(found.errors):,}"),
    ]
    p.notes.append(f"Worked out from {how}.")
    p.notes.append("Every photo in the folder moves by the same amount, so the gaps "
                   "between frames are exactly as they were. A clock that is wrong is "
                   "wrong by a constant.")
    if raw_index is None:
        p.notes.append("NO RAW TREE WAS GIVEN. A RAW is tied to its JPEG by capture "
                       "time, so moving the JPEGs alone would break every pair in this "
                       "shoot. Point at the RAW tree unless you know there are none.")
    else:
        p.notes.append("Each RAW's corrected time goes in the .xmp beside it - the "
                       "RAW file is never opened for writing - which keeps it paired.")
    if p.errors:
        p.blocked = (f"{len(p.errors)} folder(s) could not be read. Half a shoot "
                     f"corrected is worse than none of it, so nothing will be written "
                     f"until that is fixed.")
    return p


def apply(plan: Plan, progress=None, cancelled=None) -> Result:
    result = Result()
    if plan.blocked:
        result.details.append(plan.blocked)
        return result

    keep = bool(plan.opts.get("keep_originals"))
    photos = sidecars = 0
    # Before the first file, not when Stop is pressed: a restart half way leaves
    # the shoot in two times just the same.
    folder = str(plan.opts.get("folder") or "")
    _note(folder, [r.data for r in plan.rows])

    for i, row in enumerate(plan.rows, 1):
        if cancelled and cancelled():
            result.cancelled = True
            break
        path = row.data["path"]
        when = dt.datetime.fromisoformat(row.data["when"])
        status = "OK"
        try:
            if keep and kind(path) == "jpeg":
                spare = os.path.join(os.path.dirname(path), BACKUP)
                ensure_folder(spare)
                # Numbered when there is one: a second correction kept its own
                # "original" over the only copy of the real one.
                kept = safe_target(os.path.join(spare, os.path.basename(path)))
                copy_kept(path, kept)
                perms.like(kept, path)
            where = set_datetime(path, when)
            back = read_capture(path).taken
            if back is None or abs((back - when).total_seconds()) > 1:
                raise ValueError(f"read back {back} instead of {when}")
            photos += 1 if where == "photo" else 0
            sidecars += 1 if where == "sidecar" else 0
            result.done += 1
        except Exception as exc:                    # noqa: BLE001
            status = result.blame(path, exc)
        if progress:
            progress(i, len(plan.rows), row.name, status)

    # Failures are kept for the next run as well. Only a run that stopped or
    # failed leaves the note; a file that fails every time has failed on its own.
    if not result.cancelled and (not result.failed or not result.done):
        _note(folder, [])

    # Into the record of the run: with the amount written down, the opposite one
    # puts every time back.
    shift = str((plan.data or {}).get("shift") or "")
    if shift and result.done:
        result.details.append(f"Every time went {shift}. The same amount the other "
                              f"way, with Correction method set to a fixed amount, "
                              f"puts them back.")

    result.stats = [("Times written into photos", f"{photos:,}"),
                    ("Times written into a .xmp", f"{sidecars:,}"),
                    ("Failed", f"{result.failed:,}")]
    if result.cancelled and result.done:
        result.details.insert(0, (
            "STOPPED PART WAY. This folder is now in two different times: the first "
            f"{result.done} file(s) were corrected and the rest were not. Check "
            "this folder again and the list will hold only the files left to do. "
            "Apply it to finish."))
    elif result.failed and result.done:
        result.details.insert(0, (
            f"{result.failed} file(s) could not be corrected and still have the old "
            "time. Check this folder again to list only those."))
    elif result.done and not result.failed:
        result.details.append(
            "Every capture time was read back from the file after it was written. The "
            "pixel data in each JPEG was verified unchanged before it was replaced.")
    return result


register(Task(
    name="retime",
    fold_groups=True,
    open_groups=("Correction", "Fixed amount"),
    line="Correct the time a camera recorded, for a whole shoot at once.",
    verb="Fix the time on",
    unit="photos",
    risk="medium",
    undo="The new time is written into the file. History records what "
         "the shift was, and the opposite shift puts it back.",
    reads=('library', 'raw', 'previews'),
    title="Fix the clock",
    summary="Corrects the capture time of a whole shoot, from one photo "
            "whose real time you know.",
    icon="clock",
    # a wrong clock poisons dates, pairing and geotagging,
    # so it is fixed before anything is decided from a timestamp
    parent="geotag",
    order=10,
    options=[
        Folder("folder", "Folder to correct", setting="library",
               group="Folders",
               help="The folder of photos to correct, usually one shoot. A "
                    "clock is wrong for a stretch of time, not for a whole "
                    "library."),
        Flag("mirror", "Trees from Setup", default=True,
             group="Folders",
             help="On, the trees come "
                  "from Setup, so files land where every other tool puts "
                  "them. Off, the folders you type below are used for this "
                  "run only. Turning this off does not stop RAW files being "
                  "corrected."),
        Folder("raw", "RAW tree", tree=True, default="", must_exist=False, setting="raw",
               group="Folders",
               help="The top of the RAW tree, so the RAW files are corrected "
                    "too, in the .xmp sidecar beside each one. Strongly "
                    "recommended: RAW files are paired to JPEGs by capture "
                    "time, so correcting JPEGs alone breaks every pair. "
                    "Blank leaves RAW files alone."),
        Folder("previews", "Previews tree", tree=True, default="",
               must_exist=False, setting="previews", group="Folders",
               help="The top of the previews tree, so the previews of these "
                    "photos are corrected too. The stars you give a preview find "
                    "its photo by capture time. Blank leaves previews alone."),
        Choice("mode", "Correction method", default="photo",
               choices=MODES, group="Correction",
             help="How the correction is worked out: from one photo whose "
                  "real time you know, or by an amount you type. Every photo "
                  "in the folder moves by the same difference either way."),
        FilePath("reference", "Reference photo", default="", beside="folder",
               group="Correction",
               only_when="mode=photo",
               help="The photo whose real time you know. Blank uses the "
                    "earliest photo in the folder. A file name alone is "
                    "looked for in the folder. Only used by the first "
                    "method."),
        Option("correct_time", "Real capture time", default="",
               group="Correction",
               only_when="mode=photo",
               help="The real time the reference photo was taken, for "
                    "example 2024-05-01 09:00:00. Every photo in the folder "
                    "moves by the difference between this and the recorded "
                    "time. Only used by the first method."),
        Number("days", "Shift by (days)", default=0, minimum=-3650, maximum=3650,
               group="Fixed amount",
               only_when="mode=amount",
               help="Days to add to every capture time, for the fixed-amount "
                    "method. -3650 to 3650, default 0. A negative number "
                    "moves time backwards. Added to the hours, minutes and "
                    "seconds below."),
        Number("hours", "Shift by (hours)", default=0, minimum=-48, maximum=48,
               group="Fixed amount",
               only_when="mode=amount",
               help="Hours to add to every capture time, for the "
                    "fixed-amount method. -48 to 48, default 0. A negative "
                    "number moves time backwards."),
        Number("minutes", "Shift by (minutes)", default=0, minimum=-1440, maximum=1440,
               group="Fixed amount",
               only_when="mode=amount",
               help="Minutes to add to every capture time, for the "
                    "fixed-amount method. -1440 to 1440, default 0. A "
                    "negative number moves time backwards."),
        Number("seconds", "Shift by (seconds)", default=0, minimum=-3600, maximum=3600,
               group="Fixed amount",
               only_when="mode=amount",
               help="Seconds to add to every capture time, for the "
                    "fixed-amount method. -3600 to 3600, default 0. A "
                    "negative number moves time backwards. The total of "
                    "days, hours, minutes and seconds must not be zero."),
        Flag("keep_originals", "Keep originals", group="Safety", advanced=True,
             help=f"Copies each photo into a {BACKUP} folder beside it before "
                  f"its time is changed. Off by default: the correction is "
                  f"written into the photo and read back to verify it, so a "
                  f"copy is extra safety."),
    ],
    plan=plan,
    apply=apply,
))
