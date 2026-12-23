"""Putting a rewritten photograph in place of the old one, on every platform.

Every metadata write here is "write a temp file beside it, then `os.replace`" -
so a crash half way leaves the photograph as it was, never half written. On
Linux that replace succeeds whoever has the file open. On Windows it does not:
Explorer building a thumbnail, an antivirus scan or a backup tool reading the
file holds it open for a moment, and the replace fails with PermissionError -
the same error as a real lack of rights, though it clears itself a fraction of
a second later.

So on Windows the replace is tried again a few times, waiting a little longer
each time, before it is reported; anywhere else it is a plain `os.replace`,
because there the error is never the passing kind and waiting would only make a
real failure slower to say so.
"""

from __future__ import annotations

import errno
import functools
import os
import shutil
import stat
import threading
import time
import uuid
import zlib

# Waits before each retry: five tries after the first, a little over six
# seconds in all - longer than a thumbnail or a scan holds a file, short enough
# that a file held for good is reported while somebody is still watching.
DELAYS = (0.2, 0.4, 0.8, 1.6, 3.2)


def _on_windows() -> bool:
    return os.name == "nt"


def replace_file(src: str, dst: str, retry: bool | None = None,
                 sleep=time.sleep) -> None:
    """`os.replace(src, dst)`, retried on Windows while another program has it.

    `retry` is worked out from the platform when not given; the tests pass it.
    The final failure names the file, because "Permission denied" alone does
    not say which of four hundred photographs was open somewhere.
    """
    if retry is None:
        retry = _on_windows()
    if not retry:
        os.replace(src, dst)
        return
    for wait in DELAYS:
        try:
            os.replace(src, dst)
            return
        except PermissionError:
            sleep(wait)
    try:
        os.replace(src, dst)
    except PermissionError as exc:
        raise PermissionError(
            exc.errno,
            f"{os.path.basename(dst)} is in use by another program and could "
            f"not be replaced after {len(DELAYS) + 1} tries",
            dst) from exc


# What a drive with no such thing as "write it down now" answers. Not an error in
# the file: some network drives cannot be asked, and a write there is as safe as
# it ever was. Anything else (a failing disk, no room left) is raised.
_CANNOT_ASK = {errno.EINVAL, errno.ENOSYS, errno.ENOTSUP, errno.EOPNOTSUPP}


def force(fh) -> None:
    """Have what was written to this open file on the disk before going on.

    A finished write is only in memory, for up to half a minute. Deleting the
    original in that time, or putting the new file in its place, and then losing
    the power could leave neither of the two."""
    fh.flush()
    try:
        os.fsync(fh.fileno())
    except OSError as exc:
        if exc.errno not in _CANNOT_ASK:
            raise


def force_folder(folder: str) -> None:
    """The name of a new file, on the disk too. Best effort: Windows has no way
    to ask, and neither have some network drives."""
    if _on_windows():
        return
    try:
        fd = os.open(folder or ".", os.O_RDONLY)
    except OSError:
        return
    try:
        os.fsync(fd)
    except OSError:
        pass
    finally:
        os.close(fd)


def copy_kept(source: str, target: str) -> str:
    """`shutil.copy2`, and the copy is on the disk when it returns. For a copy
    whose original is about to be deleted or changed."""
    shutil.copy2(source, target)
    if not _on_windows():
        with open(target, "rb") as fh:
            force(fh)
    else:
        # Windows only does this for a file open for writing, and a copy of a
        # read-only file is read-only.
        mode = os.stat(target).st_mode
        if not mode & stat.S_IWRITE:
            os.chmod(target, mode | stat.S_IWRITE)
        try:
            with open(target, "r+b") as fh:
                force(fh)
        finally:
            if not mode & stat.S_IWRITE:
                os.chmod(target, mode)
    force_folder(os.path.dirname(target))
    return target


# One edit to a shot at a time. Stars, a colour and a tag sent close together
# each read the file, changed their own part and put it back, and the last one
# won: 4 in 18 lost something. By name, because the copies of a shot share it.
# Here, in the writers themselves, because a tool working through a folder and
# the viewer open on one of its photos did the same to each other.
_LOCKS = [threading.RLock() for _ in range(64)]


def editing(path: str):
    """Held while this photo, or anything beside it with its name, is changed."""
    stem = os.path.splitext(os.path.basename(str(path or "")))[0].lower()
    return _LOCKS[zlib.crc32(stem.encode("utf-8", "replace")) % len(_LOCKS)]


def one_at_a_time(work):
    @functools.wraps(work)
    def inner(path, *args, **kw):
        with editing(path):
            return work(path, *args, **kw)
    return inner


def write_over(path: str, data: bytes, suffix: str) -> None:
    """These bytes beside the file, then swapped in. Nothing is left beside it
    when that fails: a photo's folder is not where a half-written copy belongs."""
    mark = f".{uuid.uuid4().hex[:8]}{suffix}"
    folder, name = os.path.split(path)
    while len((name + mark).encode("utf-8", "replace")) > 255:
        name = name[:-1]                 # a name that already fills a whole 255
    tmp = os.path.join(folder, name + mark)
    try:
        with open(tmp, "wb") as fh:
            fh.write(data)
            force(fh)
        replace_file(tmp, path)
    except BaseException:
        try:
            os.remove(tmp)
        except OSError:
            pass
        raise
