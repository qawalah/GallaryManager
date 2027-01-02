"""Get started: the few things a new install needs, and nothing else.

A new install used to open on the Checklist, with a button to press before it
said anything, and that sent you to Setup, which is some forty boxes with
nothing to say that only the first one matters. So this is the short way in:
the library, which is REQUIRED; a password, which is recommended; and the
phone, which is optional. Everything else is named, with what it is for, so
nobody has to wonder whether they skipped something.

Nothing here is a second way of saving. The library and the name go through
the Setup task and the password through the Password task, with the same
checks, so a rule added to either is a rule here as well.
"""

from __future__ import annotations

import os

from app import registry as R
from core import access, desktop, discovery, identity
from core import settings as S

# A folder with one of these names is offered as the library. Offered, never
# chosen: the person presses it.
LIKELY = ("photos", "photo", "pictures", "images")
MOST = 3
SAMPLE = "Gallery Manager sample"

# What can wait, what it is for, and the tool that sets it up.
LATER = [
    ("Google Timeline", "Lets Geotag work out where a photo was taken.",
     "import-timeline"),
    ("Place names", "Puts town names into folder names.", "import-places"),
    ("Automation", "Runs tools by themselves when new photos arrive.",
     "automation"),
    ("Backup", "Keeps a copy of this app's own settings.", "backup"),
]


def _has_something(path: str) -> bool:
    """The Pictures folder of a PC whose photos live elsewhere is empty, and
    offering it would be offering the wrong answer."""
    try:
        with os.scandir(path) as found:
            return any(e.name.lower() != "desktop.ini" for e in found)
    except OSError:
        return False


def _folders_in(root: str) -> list:
    try:
        return sorted(e.path for e in os.scandir(root) if e.is_dir())
    except OSError:
        return []


def suggestions(roots: list, on_pc: bool, env=None) -> list:
    """Folders that look like a photo library, for one press instead of a hunt.

    On a NAS that is inside the folders the container was given. On a PC
    nothing has been given yet, so it is the Pictures folder Windows makes.
    """
    env = os.environ if env is None else env
    if on_pc and not roots:
        found = [os.path.join(base, "Pictures")
                 for base in (env.get("USERPROFILE", ""), env.get("OneDrive", ""))
                 if str(base or "").strip()]
    else:
        found = []
        for root in roots:
            if os.path.basename(root.rstrip("/\\")).lower() in LIKELY:
                found.append(root)
            found += [p for p in _folders_in(root)
                      if os.path.basename(p).lower() in LIKELY]
    out = []
    for path in found:
        if path not in out and _has_something(path):
            out.append(path)
    return out[:MOST]


# The folders beside the library: the Setup key, the word added to the
# library's own name, what it is for, and whether it is made at once. The trees
# the tools fill are made by the first tool that writes there.
BESIDE = [
    ("arrivals", "Inbox", "New photos from a camera, a card or a phone wait here.", True),
    ("raw", "Raw", "RAW files, apart from the photos you browse.", False),
    ("previews", "Previews", "Smaller photos, for rating on a tablet.", False),
    ("video", "Video", "Videos, apart from photos.", False),
    ("develop", "Develop", "Copies of the best photos, waiting to be edited.", True),
    ("inbox", "Developed", "Finished edits from Lightroom arrive here.", True),
]


def _may_hold(folder: str, roots: list) -> bool:
    """Could folders be made in here? Inside what the app was given, and writable."""
    from core.paths import under
    inside = not roots or any(
        os.path.realpath(folder) == os.path.realpath(r)
        or under(os.path.realpath(folder), os.path.realpath(r)) for r in roots)
    return inside and os.path.isdir(folder) and os.access(folder, os.W_OK)


def beside(library: str, roots: list) -> list:
    """Each folder a library is used with: the one chosen, or the one offered.

    Offered beside the library, named after it, because one inside it would be
    read as photos. Nowhere to put it is an empty offer, and the box stays
    there to choose a folder by hand."""
    saved = S.load()
    library = str(library or "").strip().rstrip("/\\")
    up = os.path.dirname(library)
    may = bool(library and up and up != library) and _may_hold(up, roots)
    out = []
    for key, word, what, _make in BESIDE:
        # An older install has one folder for both the Inbox and Lightroom's
        # exports. Photos may be waiting in it, so it is shown as it is.
        has = S.tree(key, saved)
        offer = os.path.join(up, f"{os.path.basename(library)} {word}") if may else ""
        out.append({"key": key, "name": word, "what": what, "path": has or offer,
                    "chosen": bool(has)})
    return out


def _keep_beside(given, refuse=None) -> str:
    """Save the folders as the person left them. A blank one is not used."""
    from core.paths import ensure_folder
    given = given if isinstance(given, dict) else {}
    raw = {key: str(given.get(key) or "").strip() for key, *_rest in BESIDE if key in given}
    if not raw:
        return "Nothing to save."
    if raw.get("arrivals") and raw.get("arrivals") == raw.get("inbox"):
        raw["arrivals"] = ""             # one folder for both, as before 4.10.0
    chosen = [os.path.normcase(os.path.abspath(p)) for p in raw.values() if p]
    if len(chosen) != len(set(chosen)):
        return "Two of these are the same folder. Give each its own."
    said = _through("setup", raw, refuse)
    if said:
        return said
    for key, _word, _what, make in BESIDE:
        if make and raw.get(key):
            try:
                ensure_folder(raw[key])
            except OSError as exc:
                return f"{raw[key]} could not be made: {exc.strerror or exc}"
    return ""


def sample_folder(roots: list) -> str:
    """A new folder the sample library can be built in, or "" with nowhere.

    So that trying the app out is one press: the form asked a person who had
    never seen it to type a path. Beside the photos and never inside a library
    already chosen. On a PC that is the person's own folder."""
    from core import demo
    from core.paths import under
    built = str(S.load()["demo_folder"] or "").strip()
    if built and demo.built(built):
        return built
    library = str(S.load()["library"] or "").strip()
    for root in roots or [os.path.expanduser("~")]:
        if library and (under(root, library) or
                        os.path.realpath(root) == os.path.realpath(library)):
            continue
        if not os.path.isdir(root) or not os.access(root, os.W_OK):
            continue
        for n in range(1, 10):
            path = os.path.join(root, SAMPLE + (f" {n}" if n > 1 else ""))
            if not demo.buildable(path):
                return path
    return ""


def status(roots: list, port: int, public_port: int,
           may_choose: bool = True) -> dict:
    """Everything the Get started screen draws, in one answer."""
    on_pc = desktop.as_program()
    library = str(S.load()["library"] or "").strip()
    lan = desktop.lan_address() if on_pc else ""
    return {
        "desktop": on_pc,
        "library": library,
        "there": bool(library) and os.path.isdir(library),
        "suggest": [] if library else suggestions(roots, on_pc),
        # Where Browse opens: inside the one folder a container was given,
        # rather than on a list of it and the container's own folders.
        "browse": library or (roots[0] if len(roots) == 1 else ""),
        # On a PC another device may not choose the folders until a password
        # is set. Said up front rather than after the press.
        "may_choose": bool(may_choose) or not on_pc,
        "beside": beside(library, roots) if library else [],
        "sample": _sample(roots, library),
        "password": {"on": access.is_on(), "fixed": access.from_environment()},
        "phone": {
            "name": identity.name(),
            # A container cannot see the NAS's address, so the page uses the
            # one it was opened at. A PC opens its page on 127.0.0.1, which is
            # no use to a phone, so there the server says.
            "address": desktop.address(public_port, lan) if lan else "",
            # Not every copy started as a program is on Windows.
            "firewall": on_pc and desktop.windows(),
            # A mapped port means Docker's own network, and Docker does not
            # carry the phone's broadcast across it: only the address works.
            "findable": discovery.wanted() and port == public_port,
        },
        "later": [{"title": t, "what": w, "tool": tool}
                  for t, w, tool in LATER if R.get(tool)],
    }


def _sample(roots: list, library: str) -> dict:
    from core import demo
    folder = sample_folder(roots) if demo.have_pillow() else ""
    built = bool(folder) and demo.built(folder)
    shown = built and library == os.path.join(folder, demo.LIBRARY)
    return {"folder": folder, "built": built,
            # Is the app showing it now, rather than the person's own photos?
            "shown": shown,
            # What the tour fills its forms in with.
            "tour": _tour(folder) if shown else None}


def _tour(root: str) -> dict:
    """The sample's folders, and whether anybody has practised on it yet."""
    from core import demo, places
    from core.store import store_path

    def at(rel: str) -> str:
        return os.path.join(root, *rel.split("/"))

    return {"inbox": at(demo.INBOX), "library": at(demo.LIBRARY),
            "camera": at(demo.WALK_CAMERA), "towns": at(demo.TOWNS_FILE),
            "days": demo.WALK_DAYS_BEHIND,
            "named": places.store_info(store_path("places.tsv"))["ok"],
            "untouched": demo.untouched(root)}


def _through(task_name: str, raw: dict, refuse=None) -> str:
    """Plan and apply one settings task. The reason it was refused, or ""."""
    task = R.get(task_name)
    opts = task.coerce(raw)
    said = refuse(task, opts) if refuse else None
    if said:
        return said
    plan = task.make_plan(opts)
    if plan.blocked:
        return plan.blocked
    result = task.apply(plan)
    if result.failed:
        return result.details[0] if result.details else "That could not be saved."
    return ""


def save(body: dict, refuse=None) -> str:
    """Save the one thing that was pressed. The reason it was refused, or "".

    `refuse` is the server's fence check, handed in so this file does not
    have to import the server.
    """
    if "library" in body:
        library = str(body.get("library") or "").strip()
        if not library:
            return "Choose a folder first."
        return _through("setup", {"library": library}, refuse)
    if "folders" in body:
        return _keep_beside(body.get("folders"), refuse)
    if "server_name" in body:
        # Straight to the settings: Setup reads a blank box as "leave it", and
        # here an emptied name means the machine's own name again.
        try:
            S.save({"server_name":
                    str(body.get("server_name") or "").strip()[:60]})
        except OSError as exc:
            return f"The name could not be saved: {exc.strerror or exc}"
        return ""
    if "password" in body:
        return _through("password", {"word": str(body.get("password") or ""),
                                     "again": str(body.get("again") or "")})
    return "Nothing to save."
