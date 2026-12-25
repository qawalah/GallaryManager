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
        _heic()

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


# One picture at a time: twelve million pixels are fifty megabytes, twice over
# while they change hands, and the grid asks for several at once.
_DECODING = threading.Lock()
# A picture with more pixels than this is halved until it has not.
MOST_PIXELS = 16_000_000


def _heic():
    """Let Android open the HEIC photos, as pi-heif does on the NAS and the PC.

    pi-heif is not built for Python on Android, and every phone since Android 9
    has a decoder of its own. Nothing here on an older one, or on a PC: photos
    then keep their dates and places, and have no picture.
    """
    try:
        from java import jclass
        reader = jclass("com.photomanager.client.phone.Heic")
        if not reader.can():
            return
    except Exception:                                      # noqa: BLE001
        return
    from core import heif

    def register():
        from PIL import Image
        opener = _opener(reader)
        Image.register_open("HEIF", opener, lambda first: heif.is_heif(first))
        Image.register_extensions("HEIF", list(heif.EXTS))
        Image.register_mime("HEIF", "image/heif")

    heif.offer("Android's own", register)


def _opener(reader):
    """The Pillow file class that reads its pixels from `reader`."""
    from PIL import Image, ImageFile

    from core import heif

    class Heif(ImageFile.ImageFile):
        format = "HEIF"
        format_description = "HEIF, decoded by Android"

        def _open(self):
            self._whole = self.fp.read()
            try:
                wide, tall = list(reader.size(self._whole))
            except Exception as exc:                       # noqa: BLE001
                raise SyntaxError("Android cannot read this HEIC") from exc
            while wide * tall > MOST_PIXELS:
                wide, tall = wide // 2, tall // 2
            self._size, self._mode, self.tile = (wide, tall), "RGB", []
            self._exif_upright()

        def _exif_upright(self):
            # Android has turned the picture already, so the note that says to
            # turn it must not reach whoever reads the EXIF next.
            got = heif.exif_tiff("", self._whole)
            if got is None:
                return
            try:
                exif = Image.Exif()
                exif.load(b"Exif\0\0" + got[0][got[1]:])
                exif[0x0112] = 1
                self.info["exif"] = exif.tobytes()
            except Exception:                              # noqa: BLE001
                pass

        def load(self):
            if self._whole is not None:
                try:
                    with _DECODING:
                        got = bytes(reader.pixels(self._whole, *self._size))
                        self.im = Image.frombytes("RGB", self._size, got,
                                                  "raw", "RGBX").im
                except Exception as exc:                   # noqa: BLE001
                    raise OSError("Android could not decode this HEIC") from exc
                self._whole = None
            return super().load()

    return Heif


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


def _known():
    """Every position there is: ("photos" or "written", the position)."""
    from core import timeline
    from core.store import store_path
    for what, path in (("photos", _photos_store()),
                       ("written", store_path("timeline.tsv"))):
        if timeline.store_info(path).ok:
            for f in timeline.read_store(path):
                yield what, f


def day_track(day):
    """One day's way, for the scrubber: its stretches, each a list of
    [seconds since midnight, latitude, longitude].

    The rules are those of CrossedPaths, whose scrubber this is (`thin_track`
    there). Half an hour with nothing known ends a stretch, so that nobody draws
    a straight line through it. A position within 15 metres of the last adds
    nothing, unless ten minutes went by: standing still is something too. And a
    stretch may be a single position, which is all a day at home often is.
    """
    from core import geo
    here = sorted(((f.local, what, f) for what, f in _known()
                   if f.local.date().isoformat() == day), key=lambda one: one[0])
    parts, last, before = [], None, 0
    for when, _, f in here:
        at = when.hour * 3600 + when.minute * 60 + when.second
        if last is None or at - before > 1800:
            parts.append([])
        elif (at - before <= 600
              and geo.distance_m(last.lat, last.lon, f.lat, f.lon) < 15):
            continue
        parts[-1].append([at, round(f.lat, 6), round(f.lon, 6)])
        last, before = f, at
    every = -(-sum(map(len, parts)) // 2000)
    if every > 1:
        parts = [p[::every] + ([p[-1]] if (len(p) - 1) % every else [])
                 for p in parts]
    return json.dumps({"day": day, "parts": parts,
                       "photos": sum(1 for one in here if one[1] == "photos")})


def days(most="400"):
    """Where this phone was, a day at a time, newest first: from its photos and
    from the positions it wrote down (or a Timeline imported here). "all" names
    every day there is; only the newest `most` are described."""
    from core import geo
    by_day = {}
    count = {"photos": 0, "written": 0}
    for what, f in _known():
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
                           total=len(by_day), days=out,
                           all=[d.isoformat() for d in sorted(by_day)],
                           counts=[len(by_day[d]) for d in sorted(by_day)]))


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


_FLOWS_STOP = threading.Event()


def flows():
    """When the app has to be awake for a flow: {"next": seconds since 1970,
    "every": minutes}, both 0 when no flow runs by itself."""
    from app import server
    from core import flows as _f
    seen = _f.fired()
    mine = [(server.flow_due_at(f, seen), max(1, int(f.every or 15)))
            for f in _f.read() if server.flow_due_at(f, seen)]
    return json.dumps({"next": int(min((d for d, _ in mine), default=0)),
                       "every": min((e for _, e in mine), default=0)})


def run_flows(also=""):
    """Run the flows that are due, and wait for them.

    The server's own loop does this while the app is open. With the app closed
    Android starts it for a few minutes now and then, and stops it again: this
    is what it is started for, and `stop_flows` ends it between two photos.

    `also` is the ids of flows cut short last time, with commas between. As JSON:
    "cut", the ids of those cut short now, and "wrong", what failed, in words.
    """
    from app import server
    from core import catalogue
    _FLOWS_STOP.clear()
    # Ninety seconds early: the next time Android wakes the app may be long after.
    ran = server.run_due_flows(early=90, cancelled=_FLOWS_STOP.is_set,
                               also=[i for i in str(also).split(",") if i])
    if ran:
        catalogue.touch()
    if _FLOWS_STOP.is_set():
        # The last one was the one going on. Being stopped is no fault of it.
        return json.dumps({"cut": [flow.id for flow, _ in ran[-1:]], "wrong": []})
    return json.dumps({"cut": [], "wrong": [
        f"{flow.name}, {r.get('title')}: {r.get('said')}"
        for flow, reports in ran for r in reports if r.get("failed")]})


def stop_flows():
    _FLOWS_STOP.set()
