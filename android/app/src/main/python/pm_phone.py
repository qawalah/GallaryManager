"""The Photo Manager server, running inside the phone app.

The same `app` and `core` packages the NAS runs, copied into the APK at build
time (`stageServer` in app/build.gradle.kts) and never changed for the phone.
This file is the whole of what differs: where the folders are, who may connect,
and the few things a server on a phone must not do.

Two of those matter. It listens on 127.0.0.1 only, so nothing on the Wi-Fi can
reach it; and since every other app on the phone CAN reach 127.0.0.1, it always
has a password, a new random one each time the app starts.

Nothing here needs Android, so `tests/test_phone.py` runs it on a PC.
"""

import json
import os
import sys
import threading
import time

_LOCK = threading.Lock()
_ON = {}


def start(data, roots, password, name, port=0):
    """Start it once. Returns {"port", "id", "release"} as JSON."""
    with _LOCK:
        if _ON:
            return json.dumps(_ON["said"])
        folders = [r for r in str(roots).split("\n") if r.strip()]
        if not folders or not str(password):
            raise ValueError("a folder and a password are needed")
        os.makedirs(data, exist_ok=True)
        _forgive_stamps()
        # Set before anything of the server is imported: it reads them once.
        os.environ["PM_DATA"] = data
        os.environ["ALLOWED_ROOTS"] = os.pathsep.join(folders)
        os.environ["PM_PASSWORD"] = password
        os.environ["PM_USERNAME"] = "photos"
        # "A program on the machine you are holding" - it takes the NAS-only
        # tools off the page, which are as meaningless here as on a PC.
        os.environ["PM_DESKTOP"] = "1"

        from core import settings
        saved = settings.load()
        first = {}
        if not str(saved["library"] or "").strip():
            first["library"] = os.path.join(folders[0], "DCIM")
        if not str(saved["server_name"] or "").strip():
            first["server_name"] = name
        if first:
            settings.save(first)
        _bin(folders)

        from http.server import ThreadingHTTPServer

        from app import server, version
        from core import catalogue, identity
        server.seed_automation_results()
        httpd = ThreadingHTTPServer(("127.0.0.1", int(port)), server.Handler)
        httpd.daemon_threads = True
        for work in (httpd.serve_forever, server.automation_loop,
                     server.index_loop):
            threading.Thread(target=work, daemon=True).start()
        found = catalogue.wanted_roots()
        if found:
            catalogue.shared().start(found)
        _ON["httpd"] = httpd
        _ON["said"] = {"port": httpd.server_address[1],
                       "id": identity.my_id(), "release": version.RELEASE}
        return json.dumps(_ON["said"])


def _forgive_stamps():
    """Let a photo keep a new timestamp where Android will not take the old one.

    The phone's shared storage refuses to set a file's time or permissions,
    even to the app that just wrote it. Every tool that rewrites or copies a
    photo puts both back as its last step, so without this each one reported a
    failure for a photo it had finished. Only that refusal is let pass, and
    only here: on the NAS and the PC it still means something is wrong.
    """
    def forgiving(real):
        def quiet(*args, **more):
            try:
                return real(*args, **more)
            except PermissionError:
                return None
        quiet.__wrapped__ = real
        return quiet

    for name in ("utime", "chmod"):
        real = getattr(os, name)
        if not hasattr(real, "__wrapped__"):
            setattr(os, name, forgiving(real))


def _bin(folders):
    """A bin for deletes to go to, at the top of each storage.

    On the NAS the server never makes this folder, because DSM empties the one
    it makes and nothing would empty ours. Here something does: the app shows
    how much is in it and has a button to empty it.
    """
    for top in folders:
        try:
            where = os.path.join(top, "#recycle")
            os.makedirs(where, exist_ok=True)
            # Keeps deleted photos out of every other gallery on the phone.
            with open(os.path.join(where, ".nomedia"), "a", encoding="utf-8"):
                pass
        except OSError:
            continue


def changed():
    """Files arrived that the index has not been told about."""
    from core import catalogue
    catalogue.touch()
    if _ON:
        from app import server
        server.INDEX_NUDGE.set()


def busy():
    """Is a run going on? The app keeps itself awake while one is."""
    from app import server
    with server.JOBS_LOCK:
        return any(j.busy() for j in server.JOBS.values())


def take_track(path):
    """Add the positions the phone wrote down to the server's Timeline.

    `path` holds one line per position: local time, minutes from UTC, latitude,
    longitude, metres of accuracy, separated by tabs. It becomes part of the
    same store Import Timeline fills, so Geotag needs to know nothing new.

    The file is renamed before it is read, so positions written meanwhile start
    a new one; and it is removed only once the store holds them.
    """
    from core import timeline
    from core.store import store_path
    taken = path + ".taken"
    if not os.path.exists(taken):
        if not os.path.exists(path):
            return 0
        os.replace(path, taken)
    with open(taken, encoding="utf-8") as fh:
        n = timeline.add_positions(store_path("timeline.tsv"), fh, "this phone")
    os.remove(taken)
    return n


_PLACES = threading.Lock()


def _photos_store():
    from app.tasks.timeline import PHOTOS
    from core.store import store_path
    return store_path(PHOTOS)


def _under(path, folder):
    folder = os.path.normcase(os.path.abspath(folder))
    path = os.path.normcase(os.path.abspath(path))
    return path == folder or path.startswith(folder + os.sep)


def places(leave_out="", seconds="120"):
    """Build the Timeline out of the photos on this phone.

    A phone writes where it was into every photo it takes, so its camera roll is
    a record of where its owner was. This is what Location timeline does on its
    page, done here without being asked: Geotag had nothing to go by on a phone
    until somebody found that tool, and only said so.

    `leave_out` is the camera's inbox. A photo in there got its location from
    this same record, and a guess must not become the evidence for the next one.

    The index is asked which photos have a location, so it looks at the disk
    first: the phone's own camera tells nobody that it took a photo. A first
    look over a large phone takes minutes; `ready` says whether it was over
    within `seconds`, and what was found by then is used.
    """
    from app.tasks.timeline import _located
    from core import catalogue, geo, timeline
    with _PLACES:
        index = catalogue.shared()
        roots = catalogue.wanted_roots()
        if roots:
            until = time.monotonic() + float(seconds)
            # A look that is on its way may have passed the newest photo already.
            index.wait(float(seconds))
            index.start(roots)
            index.wait(max(0.0, until - time.monotonic()))
        found = [p for p in _located([])
                 if not (leave_out and _under(p, leave_out))]
        fixes = geo.fixes_from_photos(found)
        timeline.write_store(_photos_store(), fixes, "the photos on this phone")
        return json.dumps({"photos": len(fixes), "ready": not index.busy()})


def days(most="400"):
    """Where this phone was, a day at a time, newest first: from its photos and
    from the positions it wrote down (or a Timeline imported here)."""
    from core import geo, timeline
    from core.store import store_path
    by_day = {}
    count = {"photos": 0, "written": 0}
    for what, path in (("photos", _photos_store()),
                       ("written", store_path("timeline.tsv"))):
        if not timeline.store_info(path).ok:
            continue
        for f in timeline.read_store(path):
            count[what] += 1
            by_day.setdefault(f.local.date(), []).append((f.local, what, f))
    out = []
    for day in sorted(by_day, reverse=True)[:int(most)]:
        here = sorted(by_day[day], key=lambda one: one[0])
        # A phone lying still wanders by some metres; that is not a journey.
        path, metres = [here[0][2]], 0.0
        for _, _, f in here[1:]:
            step = geo.distance_m(path[-1].lat, path[-1].lon, f.lat, f.lon)
            if step >= 100:
                metres += step
                path.append(f)
        every = max(1, -(-len(path) // 60))
        drawn = path[::every] + ([path[-1]] if (len(path) - 1) % every else [])
        out.append({"day": day.isoformat(),
                    "photos": sum(1 for one in here if one[1] == "photos"),
                    "written": sum(1 for one in here if one[1] == "written"),
                    "from": f"{here[0][0]:%H:%M}", "to": f"{here[-1][0]:%H:%M}",
                    "km": round(metres / 1000, 1),
                    "path": [[round(f.lat, 6), round(f.lon, 6)] for f in drawn]})
    return json.dumps(dict(count, first=min(by_day).isoformat() if by_day else "",
                           total=len(by_day), days=out))


def photo_lines(wanted):
    """The positions of the phone's photos on these days (2026-12-23, commas
    between them) and the day either side, as the lines a server is sent. No
    more than one a minute, like the log the phone writes."""
    import datetime as dt

    from core import timeline
    near = set()
    for one in str(wanted).split(","):
        if one.strip():
            day = dt.date.fromisoformat(one.strip())
            near |= {day + dt.timedelta(days=n) for n in (-1, 0, 1)}
    path = _photos_store()
    if not near or not timeline.store_info(path).ok:
        return ""
    got = {}
    for f in timeline.read_store(path):
        if f.local.date() in near:
            got.setdefault(f"{f.local:%Y-%m-%dT%H:%M}",
                           f"{f.local:%Y-%m-%dT%H:%M:%S}\t{f.offset_minutes}\t"
                           f"{f.lat:.7f}\t{f.lon:.7f}\t10.0")
    return "\n".join(got.values())


def forget_track():
    """Take what the phone wrote down out of its own library's Timeline too. An
    imported Google Timeline and the photos' own positions stay."""
    from core import timeline
    from core.store import store_path
    path = store_path("timeline.tsv")
    info = timeline.store_info(path)
    if not info.ok:
        return 0
    held = timeline.read_store(path)
    left = [f for f in held if f.kind != timeline.PHONE]
    if left:
        timeline.write_store(path, left, info.source)
    else:
        os.remove(path)
    return len(held) - len(left)


if __name__ == "__main__":                 # python pm_phone.py <data> <folder>
    sys.path.insert(0, os.path.abspath(os.path.join(
        os.path.dirname(__file__), "..", "..", "..", "..", "..")))
    print(start(sys.argv[1], sys.argv[2], "word", "Test phone",
                int(sys.argv[3]) if len(sys.argv) > 3 else 0), flush=True)
    threading.Event().wait()
