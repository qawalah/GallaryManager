"""Repair the .xmp files this app wrote wrongly up to release 4.0.1.

Every new sidecar it made held its rating, colour, place and time just outside
the tag they belong in. This app read them, so nothing looked wrong; Lightroom,
darktable and anything else that reads XML saw an unmarked photo. A sidecar is
put right whenever it is next written to, and this does the rest in one go.

Nothing is guessed: `sidecar.mend` knows the one shape this app wrote, and any
other file comes back from it unchanged and is not listed.
"""

from __future__ import annotations

import os

from app.registry import Folder, Plan, Result, Row, Task, register
from core import perms, walk
from core import sidecar as sc
from core.paths import without_nested
from core.replace import replace_file


def _read(path: str) -> str:
    with open(path, "r", encoding="utf-8", newline="") as fh:
        return fh.read()


def plan(opts, progress=None) -> Plan:
    p = Plan(task="mend_xmp")
    roots = without_nested([one for key in ("folder", "raw")
                            for one in str(opts.get(key) or "").splitlines()
                            if one and os.path.isdir(one)])
    if not roots:
        p.blocked = "Give it a folder that is there."
        return p
    looked = 0
    for root in roots:
        found = walk.walk(root, include_ours=True)
        p.errors += [f"could not read {path}: {why}" for path, why in found.errors]
        sides = [f for f in found.files if f.lower().endswith(".xmp")]
        for n, path in enumerate(sides, 1):
            looked += 1
            if progress and n % 200 == 0:
                progress(n, len(sides), os.path.basename(path), "OK")
            try:
                text = _read(path)
            except (OSError, UnicodeDecodeError):
                p.skipped.append((path, "it could not be read as text"))
                continue
            if sc.mend(text) == text:
                continue
            held = ", ".join(name.split(":")[1] for name in sc.values_in(text))
            p.rows.append(Row(
                what="mend", name=os.path.basename(path), source=path, target=path,
                detail=f"holds {held}, which other programs cannot see",
                cells=[held], data={"path": path}))
    p.columns = ["File", "What it holds"]
    p.stats = [("Sidecars read", f"{looked:,}"),
               ("To repair", f"{len(p.rows):,}")]
    p.notes.append("The values stay as they are. Only their place in the file "
                   "changes, so other programs can read them.")
    return p


def apply(plan: Plan, progress=None, cancelled=None) -> Result:
    result = Result()
    for i, row in enumerate(plan.rows, 1):
        if cancelled and cancelled():
            result.cancelled = True
            break
        path, status = row.data["path"], "OK"
        tmp = path + ".part"
        try:
            text = _read(path)
            mended = sc.mend(text)
            if sc.values_in(mended) != sc.values_in(text):
                raise ValueError("repairing it would change a value")
            was, acl = perms.stat_of(path), perms.xattrs_of(path)
            with open(tmp, "w", encoding="utf-8", newline="") as fh:
                fh.write(mended)
            replace_file(tmp, path)
            perms.restore(path, was, acl)
            # The date has to move, or this app and a sync would both take the
            # file for the one they already have.
            os.utime(path)
            result.done += 1
        except Exception as exc:                    # noqa: BLE001
            status = result.blame(path, exc)
            if os.path.exists(tmp):
                os.remove(tmp)
        if progress:
            progress(i, len(plan.rows), row.name, status)
    result.stats = [("Repaired", f"{result.done:,}"),
                    ("Failed", f"{result.failed:,}")]
    return result


register(Task(
    name="mend_xmp",
    line="Make the ratings in older .xmp files readable by other programs.",
    verb="Repair",
    unit="sidecars",
    undo="There is no undo, and none is needed: every value stays the same.",
    reads=("library", "raw"),
    title="Repair sidecars",
    summary="Repairs .xmp files made by 4.0.1 or older, whose ratings, colours and "
            "places other programs could not read.",
    icon="tag",
    order=61,
    options=[
        Folder("folder", "Folders to check", setting="library", many=True,
               help="The folders whose .xmp files are checked. Only a file "
                    "with the fault is listed. The photos themselves are not "
                    "opened."),
        Folder("raw", "RAW tree", tree=True, default="", must_exist=False,
               setting="raw",
               help="The top of the RAW tree, checked as well. Most sidecars "
                    "are there, because a rating of a RAW file is kept in "
                    "one. Blank leaves it out."),
    ],
    plan=plan,
    apply=apply,
))
