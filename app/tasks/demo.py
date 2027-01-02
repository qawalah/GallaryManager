"""Sample library - somewhere to learn this app that is not your photographs.

Every other tab in here moves somebody's real files. That makes this app a bad
one to learn by trying things, and a guide can only describe: the first run of
Sort into folders is on four hundred photographs that matter, with the plan on
screen and the person reading it hoping they have worked out what the pattern
does. They press Apply anyway, and if they have misunderstood it they find
out afterwards.

This builds a library to practise on - with the faults a real one has, because a
feature with nothing to find teaches nothing. What is in it is `core/demo.py`'s
business; this tab is the two decisions:

    WHERE       a folder of your choosing, inside whatever this copy is allowed
                to touch. Never a path this app picked for you.
    POINT AT IT whether Setup should borrow the boxes while you are practising.

The second one is the part worth being careful about, and it is why there is a
stash: pointing Setup at the sample writes down where your own trees were, and
removing the sample puts them back. Without that, "have a go with the sample"
would end with five paths to retype from memory.

It never overwrites. A file already there is left alone and counted as left
alone, so pressing Build twice costs nothing. It will not build in a folder that
holds anything else. And it will only DELETE files it wrote itself, in a folder
carrying its marker - pointing Remove at the real library does nothing at all,
and says why.
"""

from __future__ import annotations

import contextlib
import json
import os

from app.registry import Choice, Flag, Folder, Plan, Result, Row, Task, register
from core import demo, demoart, places, settings as S
from core.paths import under
from core.store import store_path

PLACES = "places.tsv"

# Which Setup boxes the sample borrows, and what it puts in each.
TREES = [("library", demo.LIBRARY), ("raw", demo.RAWTREE),
         ("previews", "Previews"), ("video", "Video"),
         ("develop", "Develop"), ("inbox", demo.INBOX),
         ("arrivals", demo.INBOX)]


def _root(opts) -> str:
    return str(opts.get("folder") or "").strip()


def _size(opts) -> str:
    return "small" if str(opts.get("size") or "") == "small" else "full"


def _stashed() -> dict:
    try:
        got = json.loads(str(S.load()["demo_stash"] or "") or "{}")
        return got if isinstance(got, dict) else {}
    except ValueError:
        return {}


def plan(opts) -> Plan:
    p = Plan(task="demo", opts=dict(opts))
    root = _root(opts)
    doing = str(opts.get("doing") or "build")
    size = _size(opts)
    recipe = demo.recipe(size)
    # Two of them; the page adds "Where" itself, and a row with a `target` would
    # make it add "From" and "To" as well and slide every value one column over.
    p.columns = ["Folder", "What goes in it"]

    if not root:
        p.blocked = ("Choose the folder the sample was built in."
                     if doing == "remove" else
                     "Choose a folder to build it in first - somewhere of your "
                     "own, not inside your library. A folder that does not "
                     "exist yet is fine; it is made.")
        return p

    here = demo.present(root)
    if doing == "remove":
        why = demo.removable(root)
        p.stats = [("Folder", root), ("Files in it", f"{here['files']:,}")]
        if why:
            p.blocked = why
            return p
        what = demo.sort_out(root)
        ours, theirs = len(what["ours"]), what["theirs"]
        p.stats.append(("Left alone", f"{len(theirs):,}"))
        p.impact = {"verb": "Remove", "unit": "files", "risk": "high",
                    # The rows are folders; the number worth confirming is files.
                    "count": ours,
                    "undo": "The sample's own files are deleted outright. They "
                            "do not go to a recycle bin, and Build makes "
                            "another. A file the sample did not make is left."}
        p.rows = [Row(what="remove", name="The sample's own files",
                      cells=[f"{ours:,} files", root])]
        for path in theirs:
            p.skipped.append((os.path.relpath(path, root),
                              "not made by the sample, so it stays"))
        if theirs:
            p.notes.append(f"{len(theirs):,} files in there were not made by "
                           f"the sample. They stay where they are, and so do "
                           f"the folders holding them.")
        if _stashed():
            p.notes.append("Your own folders go back into Setup when this is "
                           "removed - they were written down when the sample "
                           "was pointed at.")
        return p

    if not demo.have_pillow():
        p.blocked = ("Building photos needs Pillow, which is not installed in "
                     "this copy. Everything else works without it; this is the "
                     "one tool that cannot.")
        return p

    why = demo.buildable(root)
    if why:
        p.blocked = why
        return p

    p.stats = [("Folder", root),
               ("Photos", f"{recipe['pictures']:,}"),
               ("RAW files", f"{recipe['negatives']:,}"),
               ("Videos", f"{recipe['clips']:,}")]
    p.notes = list(recipe["notes"])
    p.impact = {"verb": "Build", "unit": "files",
                # One row is a folder. What is being written is files, and that
                # is the number the button should say.
                "count": recipe["files"], "from_label": "Built in",
                "undo": "Nothing of yours is touched. Remove deletes the files "
                        "the sample made, and only those."}
    if here["there"] and here["files"]:
        p.notes.append(f"There is already something in that folder "
                       f"({here['files']:,} files). Nothing in it is "
                       f"overwritten - anything missing is added.")
    for folder in recipe["folders"]:
        n, raws, clips = recipe["in"][folder]
        what = ", ".join(f"{m} {word}{'' if m == 1 else 's'}" for m, word in
                         ((n, "photo"), (raws, "RAW file"), (clips, "video")) if m)
        p.rows.append(Row(what="build", name=folder, cells=[what, root]))
    if opts.get("point"):
        p.notes.append("Setup will be pointed at the sample while you practise. "
                       "Where your own folders are now is written down first, "
                       "and put back when the sample is removed.")
    return p


def _point_at(root: str, size: str = "full") -> None:
    """Borrow the Setup boxes, remembering what was in them."""
    saved = S.load()
    # Pointed at the sample already: what is in the boxes is the sample's, and
    # writing that down would lose the real folders for good.
    # Asked of each box: one of them may have been given a folder since.
    old = str(saved["demo_folder"] or "")
    kept = _stashed()
    was = {key: kept.get(key, "") if _on_sample(saved[key], old)
           else str(saved[key] or "") for key, _rel in TREES}
    was["people_tags"] = kept.get("people_tags", "") if kept \
        else str(saved["people_tags"] or "")
    people = ", ".join(demoart.WHO) if size == "full" else ""
    S.save({"demo_folder": root, "demo_stash": json.dumps(was),
            "people_tags": people or was.get("people_tags", ""),
            **{key: os.path.join(root, *rel.split("/")) for key, rel in TREES}})


def _hand_back() -> list:
    """Put the person's own folders back. Says what it restored."""
    forget_towns()
    was = _stashed()
    if not was:
        S.save({"demo_folder": "", "demo_stash": ""})
        return []
    saved = S.load()
    old = str(saved["demo_folder"] or "")
    mine = {key: was.get(key, "") for key, _rel in TREES
            if _on_sample(saved[key], old)}
    S.save({"demo_folder": "", "demo_stash": "",
            "people_tags": was.get("people_tags", str(saved["people_tags"] or "")),
            **mine})
    return [key for key, folder in mine.items() if folder]


def forget_towns() -> None:
    """Take away the sample's short list of towns, if that is the one imported.

    Left behind, it would name a real photo after the nearest of seventeen
    towns. A table of the person's own is never the sample's, so it stays."""
    store = store_path(PLACES)
    if places.store_info(store)["source"] == demo.TOWNS_FILE:
        with contextlib.suppress(OSError):
            os.remove(store)


def shown(saved) -> bool:
    """Is the library Setup points at the sample's?"""
    return _on_sample(saved["library"], str(saved["demo_folder"] or ""))


def _on_sample(folder, sample: str) -> bool:
    return bool(sample and str(folder or "").strip()
                and under(str(folder), sample))


def leaving(values: dict) -> dict:
    """What Setup is about to save, once the library is your own again: every
    other box still on the sample goes back to what it was before it."""
    saved = S.load()
    old = str(saved["demo_folder"] or "")
    library = str(values.get("library") or "").strip()
    if not old or not library or _on_sample(library, old) \
            or not _on_sample(saved["library"], old):
        return values
    was = _stashed()
    out = dict(values, demo_stash="",
               people_tags=was.get("people_tags", ""))
    for key, _rel in TREES:
        if _on_sample(values.get(key, saved[key]), old):
            out[key] = was.get(key, "")
    return out


def apply(plan: Plan, progress=None, cancelled=None) -> Result:
    result = Result()
    if plan.blocked:
        result.details.append(plan.blocked)
        return result
    root = _root(plan.opts or {})
    doing = str((plan.opts or {}).get("doing") or "build")

    if doing == "remove":
        out = demo.remove(root)
        if out["why"]:
            result.blame(root, out["why"])
            return result
        result.done, result.action = out["gone"], "remove"
        for line in out["failed"]:
            result.blame(line.split(":")[0], line)
        result.stats = [("Files deleted", f"{out['gone']:,}"),
                        ("Left alone", f"{len(out['left']):,}")]
        back = _hand_back()
        if back:
            result.stats.append(("Your folders put back", ", ".join(back)))
        if out["failed"]:
            result.details.append("Some of the sample could not be deleted. Run "
                                  "Remove again to finish it.")
        elif out["left"]:
            result.details.append(
                f"The sample's own files are gone. {len(out['left']):,} files it "
                f"did not make are still in {root}.")
        else:
            result.details.append("The sample library is gone. Every file in it "
                                  "was one the sample made.")
        return result

    out = demo.build(root, progress=progress, size=_size(plan.opts or {}))
    result.done = len(out["made"])
    for line in out["failed"]:
        result.blame(line.split(":")[0], line)
    result.stats = [("Files written", f"{len(out['made']):,}"),
                    ("Already there", f"{len(out['kept']):,}"),
                    ("Built in", root)]
    if (plan.opts or {}).get("point"):
        _point_at(root, _size(plan.opts or {}))
        result.stats.append(("Setup now points at", root))
        result.details.append(
            "Every tool opens on the sample now. Remove it when you are "
            "finished and your own folders come back.")
        result.photos_in = os.path.join(root, demo.LIBRARY)
    else:
        S.save({"demo_folder": root})
    result.details.append(
        "Take the tour from Get started: it goes through the main tools in the "
        "order you would use them. Or start with Library, then Sort into "
        "folders on the Inbox.")
    return result


register(Task(
    name="demo",
    line="A library of drawn photos with real EXIF, to practise every tool on.",
    verb="Build",
    unit="files",
    title="Sample library",
    tab="Sample library",
    parent="setup",
    icon="play",
    order=99,
    summary="Builds a sample library to try every tool on, without "
            "touching your own photos.",
    options=[
        Folder("folder", "Sample folder", default="", must_exist=False,
               setting="demo_folder",
               help="A new or empty folder, outside the library. It does not "
                    "need to exist yet. Everything the sample needs is made "
                    "inside it. Remove deletes only the files the sample made."),
        Choice("doing", "Build or remove", default="build",
               choices=[("build", "Build the sample"),
                        ("remove", "Remove the sample")],
               help="Build makes the sample. Remove deletes a sample this "
                    "app built. It checks for the marker file the build "
                    "left, and does nothing in any other folder."),
        Choice("size", "Sample size", default="full",
               choices=[("full", "Full"), ("small", "Small")],
               only_when="doing=build",
               help="Full is several hundred photos of things you can tell "
                    "apart, over seven years of trips. Small is 48 photos, "
                    "with one or two of each kind of problem."),
        Flag("point", "Show the sample", default=True,
             only_when="doing=build",
             help="Points Setup at the sample. It writes the sample's folders into Setup, so every tool "
                  "opens on the sample. Your own folders are saved first and "
                  "put back when you remove the sample. With it off, Photos "
                  "and Home do not show the sample."),
    ],
    plan=plan,
    apply=apply,
    writes=True,
    reads=(),
    copies_to=(),
    moves_to=(),
))
