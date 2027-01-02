"""Which folders this app may touch, asked by every way in.

The page asked this from the start; the command line and the steps of a flow did
not, so the limit held for whoever pressed a button and for nothing else. The
rule lives here now, away from the server, so all three ask the same question.
"""

from __future__ import annotations

import os

from app import registry as R

ALLOWED_ROOTS = [os.path.realpath(p) for p in
                 os.environ.get("ALLOWED_ROOTS", "").split(os.pathsep) if p.strip()]

# The Setup boxes that draw the fence where ALLOWED_ROOTS does not.
FENCE_KEYS = ("library", "raw", "previews", "video", "develop", "inbox",
              "arrivals",
              "also_allowed")
# The fence of a copy where nothing is chosen yet. Not a path anything can be
# under, and never shown: an empty list would mean "anywhere", the opposite.
NOWHERE = "<nothing chosen in Setup yet>"
_FENCE_SEEN: tuple = ("", [])


def fence() -> list:
    """The folders paths are checked against right now. Never empty.

    ALLOWED_ROOTS wins wherever it is set, as the compose files do. Left unset
    it used to mean anywhere: File explorer would move a file of the operating
    system as readily as a photo. So a copy with no ALLOWED_ROOTS is limited to
    the folders chosen in Setup and the ones added under Also allowed. Before
    any are chosen that is nothing at all, which is the honest answer: the
    folder picker still lists the disk so the first one can be chosen. Somebody
    who does want the whole machine says so: ALLOWED_ROOTS=/
    """
    global _FENCE_SEEN
    if ALLOWED_ROOTS:
        return ALLOWED_ROOTS
    from core import settings as _s
    saved = _s.load()
    stamp = saved.path + "|" + _s.stamp(saved.path)
    if _FENCE_SEEN[0] == stamp:
        return _FENCE_SEEN[1]
    roots = []
    for key in FENCE_KEYS:
        value = saved[key]
        # Only Also allowed is a list; a library called "Photos, 2020" is one
        # folder, and splitting it at the comma would fence it out.
        chosen = (R.Folders.chosen(value) if key == "also_allowed"
                  else [str(value or "").strip()])
        for one in chosen:
            if not one:
                continue
            try:
                real = os.path.realpath(one)
            except (OSError, ValueError):
                continue
            if real not in roots:
                roots.append(real)
    roots = roots or [NOWHERE]
    _FENCE_SEEN = (stamp, roots)
    return roots


def nothing_chosen() -> bool:
    return fence() == [NOWHERE]


def shown_fence() -> list:
    """The fence as folders a person can read: NOWHERE left out."""
    return [r for r in fence() if r != NOWHERE]


def fence_said() -> str:
    """The fence in words, for a refusal and for Setup."""
    if ALLOWED_ROOTS:
        return ", ".join(ALLOWED_ROOTS)
    shown = shown_fence()
    if not shown:
        return "nothing yet: choose your folders in Setup first"
    return ", ".join(shown) + " - the folders chosen in Setup, and Also allowed"


def path_allowed(p: str, roots: list | None = None) -> bool:
    roots = fence() if roots is None else roots
    if not roots:
        return True
    try:
        rp = os.path.normcase(os.path.realpath(p))
    except (OSError, ValueError):
        return False
    # normcase: on a PC `N:\\photos` and the `N:\\Photos` chosen in Setup are
    # one folder. It changes nothing on Linux, where they are two.
    for r in roots:
        r = os.path.normcase(r).rstrip(os.sep)
        if rp == r or rp.startswith(r + os.sep):
            return True
    return False


def paths_in(option, value) -> list:
    """The paths in one box, split exactly the way the task will split them.

    `check_paths` used to split on newlines while `Folders.chosen` also split
    on commas, so "/allowed/x,/elsewhere" was checked as one folder under
    the allowed root and then walked as two. One splitter, so the check and the
    task can never read a box differently.
    """
    if option.kind == "folders":
        return R.Folders.chosen(value)
    if option.kind == "folder" and getattr(option, "many", False):
        return option.chosen(value)
    text = str(value or "").strip()
    return [text] if text else []


def chooses_fence(task: R.Task, option) -> bool:
    """Is this the box that decides where the fence is?

    Setup's trees and the sample library's folder. Checked against the fence
    they draw, they could never be moved anywhere new - the library could only
    ever be where it already was.
    """
    if task.settings and option.setting in FENCE_KEYS:
        return True
    return task.name == "demo" and option.name == "folder"


def check_paths(task: R.Task, opts: dict, choosing: bool = False) -> str | None:
    """Every folder and file a task was given, against the fence. Lists included.

    The lists used to be skipped, which is the wrong way round for a check like
    this: a box holding twenty paths is more of a way out of the allowed folders
    than a box holding one, not less. File boxes were skipped as well, so a
    Reference photo or a Backup to restore could name anything on the disk.

    `choosing`: the person asking may move the fence itself (they are at the
    machine, or signed in), so the boxes that draw it answer to ALLOWED_ROOTS
    alone.
    """
    for o in task.options:
        if o.kind not in ("folder", "folders", "file"):
            continue
        value = opts.get(o.name)
        if not value:
            continue
        roots = ALLOWED_ROOTS if (choosing and chooses_fence(task, o)) else None
        for one in paths_in(o, value):
            if getattr(o, "beside", "") and os.path.basename(one) == one:
                continue                # only a name, looked for in that box
            if not path_allowed(one, roots):
                said = ", ".join(roots) if roots is not None else fence_said()
                how = ("" if ALLOWED_ROOTS or not chooses_fence(task, o) else
                       " To change your folders from another device, set a "
                       "password first.")
                return (f"{one} is outside the folders this is allowed to touch "
                        f"({said}).{how}")
    return None


def check_step(task: R.Task, raw: dict) -> str | None:
    """A flow step's folders, as the step will read them when it runs."""
    return check_paths(task, task.settle_trees(task.coerce(raw)))
