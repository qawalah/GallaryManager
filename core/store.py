"""Where the app keeps its own files.

One folder, chosen once. On the NAS it is a mounted volume so it survives the
container being rebuilt; on a PC it sits beside the code. `PM_DATA` overrides
both, which is what the container sets.
"""

from __future__ import annotations

import contextlib
import itertools
import json
import os
import tempfile
import threading
import time

_DEFAULT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                        "config")


class Unwritable(RuntimeError):
    """The data folder cannot be written to. Said plainly, not as a traceback."""


# The folder is made once, not on every path lookup.
#
# `store_path` calls this, and `store_path` is called from inside per-photograph
# loops - so a screen that asked for a setting three hundred thousand times also
# asked the filesystem to create a folder that had existed since the app
# started, three hundred thousand times. On a mounted volume that was most of
# the cost. The check still happens on the first call, which is the one that has
# to fail clearly.
_MADE: set = set()


def data_dir(must_write: bool = True) -> str:
    """Where the app keeps its settings and its imported timeline.

    On the NAS the code is mounted read-only on purpose - it is a copy of what is
    on the PC and nothing should be writing into it - so the one folder that DOES
    have to be writable is worth failing clearly about. A traceback about
    makedirs, from inside a container, at the bottom of a log, is not a message
    anyone can act on.
    """
    folder = os.environ.get("PM_DATA") or _DEFAULT
    if folder in _MADE:
        return folder
    try:
        os.makedirs(folder, exist_ok=True)
        _MADE.add(folder)
    except OSError as exc:
        if must_write:
            raise Unwritable(
                f"Cannot write to {folder}.\n"
                f"    Set PM_DATA to a folder the app can write to. In the "
                f"container that is the /config volume;\n"
                f"    on a PC it is the 'config' folder beside the code."
            ) from exc
    return folder


def writable() -> tuple[bool, str]:
    """Whether settings can actually be saved, and where. Never raises."""
    folder = os.environ.get("PM_DATA") or _DEFAULT
    try:
        os.makedirs(folder, exist_ok=True)
        probe = os.path.join(folder, ".writable")
        with open(probe, "w", encoding="utf-8") as fh:
            fh.write("ok")
        os.remove(probe)
        return True, folder
    except OSError as exc:
        return False, f"{folder} ({exc.strerror or exc})"


_KEEPS: list = []


def cannot_save() -> str:
    """The folder settings cannot be kept in, or "". Asked once: the page asks
    every few seconds, and a probe each time would keep the disks awake."""
    if not _KEEPS:
        ok, where = writable()
        _KEEPS.append("" if ok else where)
    return _KEEPS[0]


def store_path(name: str) -> str:
    return os.path.join(data_dir(), name)


# ------------------------------------------------------------- writing safely
#
# A save is read, change, write. Two of them at once - a phone and the page, or
# the page and a scheduled command - each wrote the same `.part` file, and what
# landed was one JSON document with the tail of another after it. The next read
# gave up on it and answered with the defaults, so all of Setup was gone.
_LOCK = threading.RLock()
_HELD = threading.local()

# Damaged files put aside since this program started, for the page to say so.
BROKEN: list = []


@contextlib.contextmanager
def locked(path: str):
    """Only one writer of this file at a time, in this program or another one.

    The file lock is best effort: some network drives have none, and a save
    that cannot lock is still better than no save.
    """
    with _LOCK:
        deep = getattr(_HELD, "deep", 0)
        handle = None
        if not deep:
            try:
                handle = open(path + ".lock", "a+b")
                _file_lock(handle)
            except OSError:
                pass
        _HELD.deep = deep + 1
        try:
            yield
        finally:
            _HELD.deep = deep
            if handle is not None:
                handle.close()               # closing it lets go of the lock


def _file_lock(handle) -> None:
    if os.name == "nt":
        import msvcrt
        handle.seek(0)
        msvcrt.locking(handle.fileno(), msvcrt.LK_LOCK, 1)
    else:
        import fcntl
        fcntl.flock(handle.fileno(), fcntl.LOCK_EX)


def write_text(path: str, text: str) -> None:
    """Into place whole, through a temporary file nobody else is writing."""
    from .replace import replace_file
    fd, tmp = tempfile.mkstemp(prefix=os.path.basename(path) + ".", suffix=".part",
                               dir=os.path.dirname(path) or ".")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            fh.write(text)
        try:
            mode = os.stat(path).st_mode & 0o777
        except OSError:
            mask = os.umask(0)
            os.umask(mask)
            mode = 0o666 & ~mask             # mkstemp makes it private otherwise
        os.chmod(tmp, mode)
        replace_file(tmp, path)
    except BaseException:
        with contextlib.suppress(OSError):
            os.remove(tmp)
        raise


ROWS_AT_ONCE = 2000


def write_rows(fh, head: dict, name: str, rows: dict) -> None:
    """`{**head, name: rows}` as JSON, for the files with a row per photograph.

    `json.dump` into a file goes through the slow, pure Python writer. One
    `json.dumps` is the fast one, but nothing else in the program runs until it
    is done: a second or more, on a NAS, of a page that does not answer. So it
    is the fast one, a couple of thousand rows at a time.
    """
    def said(what) -> str:
        return json.dumps(what, separators=(",", ":"))
    fh.write(said(head)[:-1] + ("," if head else "") + said(name) + ":{")
    left, first = iter(rows.items()), True
    while True:
        some = dict(itertools.islice(left, ROWS_AT_ONCE))
        if not some:
            break
        fh.write(("" if first else ",") + said(some)[1:-1])
        first = False
    fh.write("}}")


def put_aside(path: str) -> str:
    """Rename a file that cannot be read, so the next save does not replace it."""
    stem, ext = os.path.splitext(path)
    base = f"{stem}.broken-{time.strftime('%Y-%m-%d-%H%M%S')}"
    where, n = base + ext, 1
    while os.path.exists(where):
        n += 1
        where = f"{base}-{n}{ext}"
    os.rename(path, where)
    BROKEN.append(where)
    return where
