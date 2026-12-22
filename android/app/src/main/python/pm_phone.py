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
    new = []
    with open(taken, encoding="utf-8") as fh:
        for line in fh:
            bits = line.rstrip("\n").split("\t")
            try:
                when = timeline.parse_time(bits[0])
                point = timeline.parse_point(f"{bits[2]},{bits[3]}")
                if when is None or point is None:
                    continue
                new.append(timeline.Fix(
                    local=when[0], offset_minutes=int(bits[1]), lat=point[0],
                    lon=point[1], kind="phone", accuracy_m=float(bits[4])))
            except (ValueError, IndexError):
                continue               # a line cut short by a dead battery
    if new:
        store = store_path("timeline.tsv")
        held = (timeline.read_store(store)
                if timeline.store_info(store).ok else [])
        seen = {(f.local, round(f.lat, 6), round(f.lon, 6)) for f in held}
        held += [f for f in new
                 if (f.local, round(f.lat, 6), round(f.lon, 6)) not in seen]
        held.sort(key=lambda f: f.local)
        source = timeline.store_info(store).source or "this phone"
        _write_whole(timeline, store, held, source)
    os.remove(taken)
    return len(new)


def _write_whole(timeline, store, fixes, source):
    """Through a temporary file: an imported Timeline may be years long, and a
    phone can stop at any moment."""
    timeline.write_store(store + ".new", fixes, source)
    os.replace(store + ".new", store)


if __name__ == "__main__":                 # python pm_phone.py <data> <folder>
    sys.path.insert(0, os.path.abspath(os.path.join(
        os.path.dirname(__file__), "..", "..", "..", "..", "..")))
    print(start(sys.argv[1], sys.argv[2], "word", "Test phone",
                int(sys.argv[3]) if len(sys.argv) > 3 else 0), flush=True)
    threading.Event().wait()
