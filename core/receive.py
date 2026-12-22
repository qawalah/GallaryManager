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

**An edit made on the phone after the first backup replaces its own copy, and
only that.** Rating a photo rewrites the file, so without this a rated photo
would be backed up twice. The phone says which copy it sent before, by its
fingerprint, and a copy that has changed here since is left alone. A copy that
was sorted into another folder here is found through History and updated there.

**Only photos, videos and what travels with them.** An address that writes
whatever it is sent to a disk is an address that will be sent something else.

The answer carries the fingerprint of what is on the disk. That is what lets
the phone offer to free its own space: it compares, rather than hoping.
"""

from __future__ import annotations

import hashlib
import os
import shutil
import threading
import uuid

from . import perms, photo
from .paths import already_at, ensure_folder, safe_target
from .replace import replace_file

BLOCK = 1024 * 1024
MOST = 64 * 1024 ** 3              # one long clip; past this it is a mistake
SPARE = 200 * 1024 * 1024          # left free, so a backup cannot fill the disk
TEMP = ".part"
KINDS = ("jpeg", "image", "raw", "sidecar", "video")

# Names Windows cannot hold, made safe on every system: a library is copied
# between machines, and a file only one of them can store is a file lost later.
_BAD = set('<>:"|?*')
_NOT_A_PLACE = {"#recycle", "@recycle", "@eadir"}

# Choosing a free name and taking it is two steps. One at a time, so two
# uploads finishing together cannot both be given the same one.
_PLACING = threading.Lock()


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
        parts.append(name)
    if not parts:
        raise Refused("no file name was sent")
    wanted = photo.kind(parts[-1])
    extra = os.path.splitext(parts[-1])[1].lower() in photo.VIDEO_COMPANION_EXTS
    if wanted not in KINDS and not extra:
        raise Refused(f"{parts[-1]} is not a photo or a video")
    return os.path.join(*parts)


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


def have(root: str, files) -> dict:
    """Which of these are here already: {rel: fingerprint}.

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
            if os.path.isfile(path) and os.path.getsize(path) == int(one.get("size")):
                out[rel] = fingerprint(path)
        except (Refused, OSError, TypeError, ValueError):
            continue
    return out


def take(stream, length: int, root: str, rel: str, sha: str = "",
         replaces: str = "", mtime: float = 0.0, allowed=None) -> dict:
    """Read one file off `stream` and put it at `rel` inside `root`.

    `allowed` says whether a copy that was moved out of `root` since may be
    updated where it is now."""
    if not str(root or "").strip() or not os.path.isabs(root):
        raise Refused("Choose the folder on the server to back up to first.")
    if length < 0 or length > MOST:
        raise Refused("That file is too large to send.")
    path = inside(root, clean(rel))
    folder = os.path.dirname(path)
    try:
        ensure_folder(folder)
        free = shutil.disk_usage(folder).free
    except OSError as exc:
        raise Refused(f"{folder} cannot be written to "
                      f"({exc.strerror or exc})") from exc
    if free - length < SPARE:
        raise Refused("The server's disk is too full for this file.")
    temp = os.path.join(folder, f".{uuid.uuid4().hex}{TEMP}")
    try:
        got = _write(stream, length, temp)
        if sha and got != sha.lower():
            raise Refused("The file changed on the way, so it was not kept. "
                          "Send it again.")
        perms.like_parent(temp)
        if mtime > 0:
            os.utime(temp, (mtime, mtime))
        with _PLACING:
            asked = path
            status, path = _place(temp, path, got, replaces.lower(), allowed)
    finally:
        try:
            os.remove(temp)
        except FileNotFoundError:
            pass
    if status == "twin":
        status, asked = "same", path
    elif status != "same":
        _tell()
    # Moved since: the phone goes on asking for the name it knows, which is what
    # finds the copy again next time.
    known = asked if status in ("same", "replaced") else path
    return {"status": status, "path": path, "sha256": got, "size": length,
            "rel": os.path.relpath(known, root).replace(os.sep, "/")}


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


def _moved_to(path: str, replaces: str, allowed) -> str:
    """The copy sent before, where a run on this server put it since, or ""."""
    from . import runlog
    now = runlog.followed(path) if replaces and allowed else ""
    if (not now or not os.path.isfile(now) or not allowed(now)
            or "#recycle" in now.replace("\\", "/").split("/")):
        return ""
    return now if fingerprint(now) == replaces else ""


def _place(temp: str, path: str, got: str, replaces: str, allowed=None) -> tuple:
    if not os.path.exists(path):
        now = _moved_to(path, replaces, allowed)
        if now:
            try:
                replace_file(temp, now)
                return "replaced", now
            except OSError:
                pass                       # another drive: kept as a new file
        os.rename(temp, path)
        return "saved", path
    held = fingerprint(path) if os.path.isfile(path) else ""
    if held == got:
        return "same", path
    if replaces and held == replaces:
        replace_file(temp, path)
        return "replaced", path
    # Its name was taken the first time too, and the phone has forgotten.
    twin = already_at(temp, path)
    if twin:
        return "twin", twin
    path = safe_target(path)
    os.rename(temp, path)
    return "saved", path


def _tell() -> None:
    """The index looks again on its next pass. Never worth failing a backup."""
    try:
        from . import catalogue
        catalogue.touch()
    except Exception:                                      # noqa: BLE001
        pass
