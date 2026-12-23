"""A sample library, so the app can be learned without risking real photographs.

Everything in this app is destructive in the sense that matters: it moves
somebody's photographs. That makes it a bad thing to learn by trying, and the
guide can only describe - so the first run of Sort into folders is on four
hundred real files, with the person reading the plan hoping they have understood
what "the pattern" does. Of course they press Go ahead anyway.

So the app can build its own library to practise on. Not a few blank files: a
library with the faults a real one has, because a feature with nothing to find
teaches nothing.

It comes in two sizes. **Full** is several hundred photos over seven years, big
enough that filters, places, albums and people have something to narrow, and
every picture is of a thing you can name (`core/demoart.py`). **Small** is the
hand-written table below, quick to build and quick to read through. Full holds
everything in small, and the list that follows is true of both.

    an unsorted heap            with years and shoots mixed together
    RAWs lying beside JPEGs     some of them, not all - that is the realistic case
    a bracketed set             three frames, one second, EV -1 0 +1
    two pairs of duplicates     identical pixels, different names
    two blurry frames           for the blur check to find
    a camera whose clock is wrong   two hours fast, with GPS to prove it
    a walk on two devices       the phone located, the camera a day behind
    a list of towns             so photos can be sorted by place offline
    one photograph with no EXIF at all
    two clips                   so Separate video has something to move
    an already-tidy tree        with stars and a matching RAW tree

The EXIF is REAL - written with Pillow, which is not the code under test here -
so every feature that reads a photograph reads the same thing it would read from
a camera: capture time, make, model, lens, ISO, aperture, shutter, focal length,
stars, and a position for the ones that have one.

**The negatives are JPEG bytes under a .RW2 or .ARW name.** No library here can
write a real RAW file, and the realistic half is what matters: this app cannot
read EXIF out of a RW2 either, so a demo negative behaves exactly like a real
one - it is matched to its JPEG by name and position, not by what is inside it -
while still drawing a thumbnail rather than a broken image.

**It will only remove files it made.** `MARK` is written at the top when the
library is built and checked before anything is deleted, so "Remove the sample
library" pointed at the wrong folder does nothing at all. And every file carries
`SIGNATURE`, so a photo of your own that ended up in there is left where it is.
"""

from __future__ import annotations

import datetime as dt
import functools
import os
import random
import struct
import time

from . import demoart

# Written at the top of a sample library. Checked before removal - a folder
# without it is somebody's own, whatever the box says.
MARK = ".photo-manager-sample"

# Written inside every photo, RAW and video of a sample, as a comment no viewer
# shows. Removal deletes files that carry it and nothing else.
SIGNATURE = b"Photo Manager sample library"

# What an operating system leaves in a folder by itself. Not somebody's file.
LITTER = {".DS_Store", "Thumbs.db", "desktop.ini"}

# The towns the sample's photos were taken near, in the layout GeoNames uses, so
# that sorting by place can be practised without a download. The name is also
# how `app/tasks/demo.py` knows the imported table is the sample's own: a real
# one is never taken away. Annotated, so the test that lists what a backup has to
# keep does not take a file of the sample's for one of the app's own settings.
TOWNS_FILE: str = "sample-towns.txt"

INBOX = "Inbox"
LIBRARY = "Photos"
RAWTREE = "Photos Raw"


# --------------------------------------------------------------------- the shots
#
# One row is one photograph. Written out rather than generated from a loop so
# that the awkward cases are visible as awkward cases - a reader can see that
# there are exactly three bracketed frames and exactly two wrong clocks.
#
# (path, when, camera, lens, iso, f, shutter-denominator, focal,
#  {extras})
GH4 = ("Panasonic", "DMC-GH4", "LUMIX G VARIO 12-35mm F2.8")
A7C = ("Sony", "ILCE-7C", "FE 24-105mm F4 G OSS")
A7P = ("Sony", "ILCE-7C", "FE 55mm F1.8 ZA")
PHONE = ("Samsung", "SM-G991B", "")

# A corniche, a desert, and a courtyard in Spain. Real coordinates, so the map
# and the place lookup have something true to say.
DOHA = (25.3089, 51.5310)
DESERT = (24.6300, 51.1500)
SPAIN = (37.1760, -3.5881)
LISBON = (38.7139, -9.1334)

# One walk through Lisbon on two devices, for the tour (library/js/27-tour.js).
# The phone knows where it was. The camera does not, and its clock is a day
# behind, so Geotag finds nothing for it until Fix the clock has run.
WALK_PHONE = f"{INBOX}/Lisbon phone"
WALK_CAMERA = f"{INBOX}/Lisbon camera"
WALK_DAYS_BEHIND = 1
_WALK = ("train", "castle", "coffee", "bridge", "cat", "skyline", "dhow", "beach")


def _walk() -> list:
    out = []
    for i, subject in enumerate(_WALK):
        lat, lon = LISBON[0] - i * .0021, LISBON[1] - i * .0063
        out.append((f"{WALK_PHONE}/20260509_{10 + i:02d}0500.jpg",
                    f"2026:05:09 {10 + i:02d}:05:00", PHONE, 50, 1.8, 500, 26,
                    {"subject": subject, "light": "day", "gps": (lat, lon)}))
        out.append((f"{WALK_CAMERA}/P{1020501 + i}.JPG",
                    f"2026:05:08 {10 + i:02d}:{12 + i:02d}:30", GH4, 200, 5.6,
                    400, 25, {"subject": subject, "light": "day"}))
    return out


SHOTS: list[tuple] = [
    # ---- the heap: a card copied off in one go, three shoots deep
    (f"{INBOX}/P1010431.JPG", "2024:11:16 17:42:08", GH4, 200, 5.6, 400, 25, {"raw": ".RW2"}),
    (f"{INBOX}/P1010432.JPG", "2024:11:16 17:43:55", GH4, 200, 5.6, 320, 25, {"raw": ".RW2"}),
    (f"{INBOX}/P1010433.JPG", "2024:11:16 17:51:02", GH4, 400, 4.0, 160, 35, {"raw": ".RW2"}),
    (f"{INBOX}/P1010434.JPG", "2024:11:16 18:02:17", GH4, 800, 2.8, 60, 35, {}),
    (f"{INBOX}/P1010435.JPG", "2024:11:16 18:04:40", GH4, 1600, 2.8, 30, 12, {"blur": 7.2}),
    (f"{INBOX}/P1010436.JPG", "2024:11:16 18:09:12", GH4, 1600, 2.8, 25, 12, {}),
    (f"{INBOX}/P1010437.JPG", "2024:11:16 18:15:33", GH4, 3200, 2.8, 15, 12, {"blur": 9.3}),
    (f"{INBOX}/P1010438.JPG", "2024:11:16 18:22:01", GH4, 3200, 2.8, 10, 12, {}),
    # ---- a second trip, nine months later, same card
    (f"{INBOX}/DSC01184.JPG", "2025:03:02 07:12:44", A7C, 100, 8.0, 500, 24,
     {"raw": ".ARW", "gps": DESERT}),
    (f"{INBOX}/DSC01185.JPG", "2025:03:02 07:14:09", A7C, 100, 8.0, 640, 35,
     {"raw": ".ARW", "gps": DESERT}),
    (f"{INBOX}/DSC01186.JPG", "2025:03:02 07:31:50", A7C, 125, 5.6, 800, 105, {}),
    (f"{INBOX}/DSC01187.JPG", "2025:03:02 09:48:30", A7P, 100, 1.8, 2000, 55,
     {"stars": 4}),
    (f"{INBOX}/DSC01188.JPG", "2025:03:02 09:49:02", A7P, 100, 1.8, 2000, 55,
     {"stars": 2}),
    (f"{INBOX}/DSC01189.JPG", "2025:03:02 09:52:18", A7P, 160, 2.8, 1600, 55, {}),
    # ---- three frames, one second, one stop apart: a bracket
    (f"{INBOX}/DSC01190.JPG", "2025:03:02 16:20:11", A7C, 100, 11.0, 500, 24,
     {"ev": -1, "subsec": "10", "mode": 2}),
    (f"{INBOX}/DSC01191.JPG", "2025:03:02 16:20:11", A7C, 100, 11.0, 250, 24,
     {"ev": 0, "subsec": "45", "mode": 2}),
    (f"{INBOX}/DSC01192.JPG", "2025:03:02 16:20:12", A7C, 100, 11.0, 125, 24,
     {"ev": 1, "subsec": "10", "mode": 2}),
    # ---- the same photograph twice, under two names, twice over
    (f"{INBOX}/DSC01193.JPG", "2025:03:02 17:02:00", A7C, 200, 4.0, 320, 70,
     {"pixels": "twin-a"}),
    (f"{INBOX}/DSC01193 (1).JPG", "2025:03:02 17:02:00", A7C, 200, 4.0, 320, 70,
     {"pixels": "twin-a"}),
    (f"{INBOX}/DSC01194.JPG", "2025:03:02 17:04:21", A7C, 200, 4.0, 400, 70,
     {"pixels": "twin-b"}),
    (f"{INBOX}/copy of DSC01194.JPG", "2025:03:02 17:04:21", A7C, 200, 4.0, 400, 70,
     {"pixels": "twin-b"}),
    # ---- the phone, two hours fast, and carrying a position that proves it
    (f"{INBOX}/20250302_194500.jpg", "2025:03:02 19:45:00", PHONE, 50, 1.8, 120, 26,
     {"gps": DESERT, "gpstime": (15, 45, 0.0), "gpsdate": "2025:03:02"}),
    (f"{INBOX}/20250302_195130.jpg", "2025:03:02 19:51:30", PHONE, 50, 1.8, 120, 26,
     {"gps": DESERT, "gpstime": (15, 51, 30.0), "gpsdate": "2025:03:02"}),
    # ---- and one that says nothing about itself at all
    (f"{INBOX}/scan-0014.jpg", "", GH4, 0, 0, 0, 0, {"no_exif": True}),
    # ---- an already-tidy corner, so the Library has something to chart
    (f"{LIBRARY}/2023/Spain/Alhambra-01.JPG", "2023:05:18 11:04:22", GH4, 200, 7.1, 500, 12,
     {"gps": SPAIN, "stars": 5, "raw": ".RW2"}),
    (f"{LIBRARY}/2023/Spain/Alhambra-02.JPG", "2023:05:18 11:19:40", GH4, 200, 7.1, 400, 25,
     {"gps": SPAIN, "stars": 3, "raw": ".RW2"}),
    (f"{LIBRARY}/2023/Spain/Alhambra-03.JPG", "2023:05:18 12:40:05", GH4, 400, 4.0, 250, 35,
     {"gps": SPAIN, "raw": ".RW2"}),
    (f"{LIBRARY}/2023/Spain/Granada-01.JPG", "2023:05:19 20:12:33", GH4, 1600, 2.8, 50, 12,
     {"gps": SPAIN, "stars": 4}),
    (f"{LIBRARY}/2023/Spain/Granada-02.JPG", "2023:05:19 20:30:18", GH4, 3200, 2.8, 30, 12, {}),
    (f"{LIBRARY}/2024/Doha Corniche/P1010388.JPG", "2024:11:09 16:50:11", GH4,
     200, 8.0, 500, 25, {"gps": DOHA, "stars": 4}),
    (f"{LIBRARY}/2024/Doha Corniche/P1010389.JPG", "2024:11:09 17:02:44", GH4,
     200, 8.0, 400, 25, {"gps": DOHA}),
    (f"{LIBRARY}/2024/Doha Corniche/P1010390.JPG", "2024:11:09 17:30:52", GH4,
     800, 4.0, 125, 35, {"gps": DOHA, "stars": 2}),
    # ---- a walk on two devices, one of them with the wrong date
    *_walk(),
]

# (name, latitude, longitude, country, people)
TOWNS: list[tuple] = [
    ("Lisbon", 38.7167, -9.1333, "PT", 517802),
    ("Doha", 25.2855, 51.5310, "QA", 344939),
    ("Umm Salal", 25.4152, 51.4065, "QA", 90835),
    ("Mesaieed", 24.9909, 51.5493, "QA", 37530),
    ("Granada", 37.1882, -3.6067, "ES", 234325),
    ("Istanbul", 41.0138, 28.9497, "TR", 14804116),
    ("Nevsehir", 38.6250, 34.7122, "TR", 94127),
    ("Edinburgh", 55.9521, -3.1965, "GB", 464990),
    ("London", 51.5085, -0.1257, "GB", 8961989),
    ("San Francisco", 37.7749, -122.4194, "US", 864816),
    ("Zanzibar", -6.1639, 39.1979, "TZ", 403658),
    ("Zermatt", 46.0213, 7.7472, "CH", 5644),
    ("Tromso", 69.6489, 18.9551, "NO", 52436),
    ("Cape Town", -33.9258, 18.4232, "ZA", 3433441),
    ("Kyoto", 35.0211, 135.7538, "JP", 1463723),
    ("Ponta Delgada", 37.7394, -25.6687, "PT", 20056),
    ("Muscat", 23.5841, 58.4078, "OM", 797000),
]


def towns_text() -> str:
    """GeoNames' own nineteen columns. The first line carries the signature and
    is too short to be a town, so the import steps over it."""
    lines = ["# " + SIGNATURE.decode("ascii")]
    for i, (name, lat, lon, country, people) in enumerate(TOWNS, 1):
        cells = [str(i), name, name, "", str(lat), str(lon), "P", "PPL", country,
                 "", "", "", "", "", str(people), "", "", "", ""]
        lines.append("\t".join(cells))
    return "\n".join(lines) + "\n"

# The clips. Separate video has nothing to do without them, and a clip is not a
# picture: it gets a real MP4 header with a real creation time in it.
CLIPS: list[tuple] = [
    (f"{INBOX}/P1010439.MP4", "2024:11:16 18:30:00"),
    (f"{INBOX}/DSC01195.MP4", "2025:03:02 17:20:00"),
]


# ---------------------------------------------------------------- the full size
#
# Shoots rather than shots: what somebody remembers is "the week in Istanbul",
# and that is one line here. The frames come out of it with a generator seeded
# on the folder's own name, so every build is the same library.
R6 = ("Canon", "Canon EOS R6", "RF24-70mm F2.8 L IS USM")
R6T = ("Canon", "Canon EOS R6", "RF100-500mm F4.5-7.1 L IS USM")
DRONE = ("DJI", "FC3582", "")

RAW_OF = {"DMC-GH4": ".RW2", "ILCE-7C": ".ARW", "Canon EOS R6": ".CR3",
          "FC3582": ".DNG"}

PLACES = {
    "doha": DOHA, "desert": DESERT, "granada": SPAIN,
    "istanbul": (41.0054, 28.9768), "edinburgh": (55.9486, -3.1999),
    "sanfrancisco": (37.8078, -122.4750), "cappadocia": (38.6431, 34.8289),
    "zanzibar": (-6.1630, 39.1890), "zermatt": (46.0207, 7.7491),
    "tromso": (69.6492, 18.9553), "london": (51.5033, -0.1196),
    "capetown": (-33.9036, 18.4207), "kyoto": (35.0116, 135.7681),
    "saomiguel": (37.7804, -25.4970), "muscat": (23.5880, 58.3829),
}

# (folder, first frame, camera, place or "", light, subjects, frames, extras)
#
# Extras: raw - every Nth frame has a negative; tags - on every frame; days -
# how many days it lasted; stars - whether anybody has rated it yet.
SHOOTS: list[tuple] = [
    ("2019/Istanbul", "2019:04:12 09:10:00", GH4, "istanbul", "day",
     "mosque skyline cat coffee dhow", 18, {"raw": 2, "days": 4, "tags": ["travel"]}),
    ("2019/Edinburgh", "2019:08:03 11:00:00", GH4, "edinburgh", "grey",
     "castle rainbow train dog", 14, {"raw": 2, "days": 3, "tags": ["travel"]}),
    ("2020/At home", "2020:04:20 10:30:00", PHONE, "doha", "day",
     "cat coffee cake bicycle", 14, {"days": 40, "tags": ["home"]}),
    ("2020/Sara's birthday", "2020:09:26 17:00:00", A7C, "doha", "dusk",
     "cake Sara Sara+Omar Sara+Lina cake", 12, {"tags": ["birthday"]}),
    ("2021/San Francisco", "2021:06:14 08:20:00", A7C, "sanfrancisco", "morning",
     "bridge skyline car bicycle lighthouse", 20,
     {"raw": 1, "days": 6, "tags": ["travel"]}),
    ("2021/Cappadocia", "2021:10:02 05:55:00", A7C, "cappadocia", "morning",
     "balloon balloon mountain balloon", 16, {"raw": 1, "days": 2, "tags": ["travel"]}),
    ("2022/Zanzibar", "2022:02:11 07:40:00", PHONE, "zanzibar", "day",
     "beach fish dhow Lina+Omar", 18, {"days": 6, "tags": ["travel", "family"]}),
    ("2022/Zermatt", "2022:12:27 10:15:00", R6, "zermatt", "day",
     "snowcabin mountain train forest", 18,
     {"raw": 1, "days": 5, "tags": ["travel", "winter"]}),
    ("2022/To sort", "2022:07:01 12:00:00", PHONE, "", "day",
     "car dog coffee football", 10, {"days": 60, "stars": False}),
    ("2023/Tromso", "2023:01:19 15:30:00", R6, "tromso", "night",
     "snowcabin moon lighthouse mountain", 14,
     {"raw": 1, "days": 3, "tags": ["travel", "winter"]}),
    ("2023/London", "2023:07:08 13:00:00", R6, "london", "grey",
     "ferriswheel bridge train skyline", 16, {"raw": 2, "days": 4, "tags": ["travel"]}),
    ("2023/Birds", "2023:11:04 06:30:00", R6T, "doha", "morning",
     "bird bird camel", 12, {"raw": 1, "days": 9, "tags": ["wildlife"]}),
    ("2024/Cape Town", "2024:01:15 09:00:00", R6, "capetown", "day",
     "lighthouse beach mountain bird", 18, {"raw": 1, "days": 7, "tags": ["travel"]}),
    ("2024/Kids' party & cake", "2024:03:09 16:00:00", PHONE, "doha", "day",
     "cake Lina Omar+Lina dog balloon", 12, {"tags": ["birthday", "family"]}),
    ("2024/عيد", "2024:04:10 07:00:00", PHONE, "doha", "morning",
     "mosque Sara+Omar+Lina cake", 10, {"days": 2, "tags": ["family"]}),
    ("2024/São Miguel", "2024:08:21 10:00:00", A7C, "saomiguel", "day",
     "rainbow forest sunflowers lighthouse", 14,
     {"raw": 2, "days": 5, "tags": ["travel"]}),
    ("2025/Kyoto", "2025:04:02 08:00:00", R6, "kyoto", "morning",
     "arches train bicycle cat", 16, {"raw": 1, "days": 5, "tags": ["travel"]}),
    ("2025/Muscat by drone", "2025:11:21 06:10:00", DRONE, "muscat", "morning",
     "beach dhow mosque mountain", 12, {"raw": 3, "days": 2, "tags": ["travel", "drone"]}),
    ("2025/Football", "2025:10:18 18:30:00", R6T, "", "dusk",
     "football Omar", 10, {"raw": 1, "tags": ["sport"]}),
    ("2026/Camping", "2026:02:13 17:20:00", A7C, "desert", "dusk",
     "tent camel moon Sara+Omar", 14, {"raw": 1, "days": 2, "tags": ["family"]}),
]

# The heap, for the full size: three more cards nobody has sorted.
HEAPS: list[tuple] = [
    (INBOX, "2026:03:20 09:00:00", R6, "granada", "day",
     "arches castle sunflowers coffee", 16, {"raw": 1, "days": 3, "stars": False}),
    (f"{INBOX}/100CANON", "2026:04:11 16:30:00", R6, "", "dusk",
     "skyline ferriswheel dhow car", 14, {"raw": 2, "days": 2, "stars": False}),
    (f"{INBOX}/Phone backup", "2026:04:11 12:00:00", PHONE, "doha", "day",
     "cat Lina bicycle beach cake", 20, {"days": 25, "stars": False}),
]

COLOURS = ("Red", "Yellow", "Green", "Blue", "Purple")


def _frames(shoot, number: int) -> list:
    """Every frame of one shoot, as rows shaped like the ones in SHOTS."""
    folder, first, cam, where, light, subjects, count, extras = shoot
    dice = random.Random(folder + first)
    when = dt.datetime.strptime(first, "%Y:%m:%d %H:%M:%S")
    subjects = subjects.split()
    days = extras.get("days", 1)
    phone = cam is PHONE
    out = []
    for i in range(count):
        day = i * days // count
        at = when + dt.timedelta(days=day, minutes=11 * i + dice.randint(0, 6),
                                 seconds=dice.randint(0, 59))
        subject = subjects[i % len(subjects)]
        if phone:
            name = at.strftime("%Y%m%d_%H%M%S.jpg")
        elif cam is DRONE:
            name = f"DJI_{number + i:04d}.JPG"
        elif cam[0] == "Canon":
            name = f"IMG_{number + i:04d}.JPG"
        elif cam[0] == "Sony":
            name = f"DSC{number + i:05d}.JPG"
        else:
            name = f"P{1000000 + number + i}.JPG"
        extra = {"subject": subject, "light": light,
                 "tags": list(extras.get("tags", []))}
        if subject not in demoart.SCENES:
            extra["tags"] += subject.split("+")
        # One frame in seven has lost its place: a camera indoors, a phone with
        # location off. A shoot where they all have one gives Geotag nothing.
        if where and i % 7 != 5:
            lat, lon = PLACES[where]
            extra["gps"] = (lat + dice.uniform(-.02, .02), lon + dice.uniform(-.02, .02))
        if extras.get("stars", True):
            stars = dice.choice((0, 0, 1, 2, 3, 3, 4, 4, 5))
            if stars:
                extra["stars"] = stars
            if dice.random() < 0.16:
                extra["label"] = dice.choice(COLOURS)
        if extras.get("raw") and i % extras["raw"] == 0:
            extra["raw"] = RAW_OF[cam[1]]
        dark = light in ("night", "dusk")
        out.append((f"{folder}/{name}", at.strftime("%Y:%m:%d %H:%M:%S"), cam,
                    dice.choice((1600, 3200, 6400) if dark else (100, 200, 400)),
                    dice.choice((1.8, 2.8, 4.0) if dark else (4.0, 5.6, 8.0, 11.0)),
                    dice.choice((30, 60, 125) if dark else (250, 500, 1000)),
                    26 if phone else dice.choice((400, 500) if cam is R6T
                                                 else (24, 35, 50, 70)), extra))
    return out


def _filed(shoot) -> tuple:
    return (f"{LIBRARY}/{shoot[0]}", *shoot[1:])


def _faults() -> list:
    """What the shoots above do too tidily: every tool gets something to find."""
    out = []
    # Two more bracketed sets, a three and a five, one stop apart
    for n, (subject, evs) in enumerate((("mosque", (-1, 0, 1)),
                                        ("skyline", (-2, -1, 0, 1, 2)))):
        for i, ev in enumerate(evs):
            # One in the heap, one already filed: Thin works in the library only.
            where = (f"{INBOX}/100CANON" if not n
                     else f"{LIBRARY}/2026/Skyline at dusk")
            out.append((f"{where}/IMG_{8000 + n * 10 + i}.JPG",
                        f"2026:04:12 19:{10 + n * 5}:0{i // 3}", R6, 100, 8.0,
                        int(250 / 2 ** ev), 24,
                        {"subject": subject, "light": "dusk", "ev": ev, "mode": 2,
                         "subsec": f"{(i % 3) * 30 + 10}", "stops": ev,
                         "pixels": f"set-{n}"}))
    # A burst: one second, eight frames, nothing bracketed about it
    for i in range(8):
        out.append((f"{LIBRARY}/2025/Football/IMG_{8100 + i}.JPG",
                    f"2025:10:18 19:02:{11 + i // 4}", R6T, 3200, 5.6, 1000, 400,
                    {"subject": "football", "light": "dusk",
                     "subsec": f"{(i % 4) * 24 + 5:02d}", "tags": ["sport"]}))
    # Out of focus, and wrongly exposed in both directions
    for i, (subject, how) in enumerate((
            ("bird", {"blur": 9.0}), ("dog", {"blur": 7.5}), ("train", {"blur": 11.0}),
            ("car", {"blur": 8.0}), ("beach", {"expose": 0.97}),
            ("snowcabin", {"expose": 0.96}), ("cat", {"expose": -0.98}),
            ("forest", {"expose": -0.97}))):
        out.append((f"{INBOX}/IMG_{8200 + i}.JPG", f"2026:03:22 1{i % 8}:40:00", R6,
                    400, 4.0, 125, 50, {"subject": subject, **how}))
    # The same photos imported again a year later, under other names
    for shot in (_frames(_filed(SHOOTS[4]), 2000 + 4 * 40)[:4]):
        extra = {k: v for k, v in shot[7].items() if k not in ("raw", "label")}
        # Drawn under the original's own name, which makes it the same picture
        extra["twin"] = shot[0]
        out.append((f"{LIBRARY}/2022/To sort/{os.path.basename(shot[0])[:-4]} (1).JPG",
                    *shot[1:7], extra))
    # Paper photos somebody scanned: no camera, no date, no place
    for i, subject in enumerate(("castle", "car", "Sara", "beach", "train")):
        out.append((f"{LIBRARY}/Scans/scan-{i + 1:03d}.jpg", "", GH4, 0, 0, 0, 0,
                    {"subject": subject, "light": "grey", "no_exif": True}))
    return out


@functools.lru_cache(maxsize=1)
def _full() -> tuple:
    out = list(SHOTS)
    for i, shoot in enumerate(SHOOTS):
        out += _frames(_filed(shoot), 2000 + i * 40)
    for i, shoot in enumerate(HEAPS):
        out += _frames(shoot, 5000 + i * 40)
    return tuple(out + _faults())


def shots(size: str = "full") -> list:
    """The rows of one size. Full holds everything in small."""
    return list(SHOTS) if size == "small" else list(_full())


def clips(size: str = "full") -> list:
    if size == "small":
        return list(CLIPS)
    return CLIPS + [
        (f"{LIBRARY}/2019/Istanbul/P1002990.MP4", "2019:04:13 12:00:00"),
        (f"{LIBRARY}/2022/Zanzibar/20220212_093000.mp4", "2022:02:12 09:30:00"),
        (f"{LIBRARY}/2025/Football/MVI_8150.MP4", "2025:10:18 19:05:00"),
        (f"{INBOX}/100CANON/MVI_8050.MP4", "2026:04:12 19:30:00"),
        (f"{INBOX}/Phone backup/20260420_181500.mp4", "2026:04:20 18:15:00")]


# --------------------------------------------------------------------- counting

def recipe(size: str = "full") -> dict:
    """What a sample library consists of, without building one.

    Separate from `build` so that a plan can say exactly what it would write -
    this app's whole promise - without writing anything.
    """
    rows, films = shots(size), clips(size)
    raws = [s for s in rows if s[7].get("raw")]
    sides = [s for s in rows if s[7].get("label")]
    folders: dict = {}
    for s in rows:
        folders.setdefault(os.path.dirname(s[0]), [0, 0, 0])[0] += 1
    for s in raws:
        folders.setdefault(_raw_home(s), [0, 0, 0])[1] += 1
    for c in films:
        folders.setdefault(os.path.dirname(c[0]), [0, 0, 0])[2] += 1
    heap = len([s for s in rows if s[0].startswith(INBOX)])
    if size == "small":
        faults = ("a bracketed set of three, two pairs of duplicates, two blurry "
                  "frames, one photo with no EXIF")
        where = f"{heap} photos in an unsorted heap, from four shoots and three years"
    else:
        faults = ("three bracketed sets, a burst, duplicates, blurry frames, "
                  "photos too bright and too dark, scans with no EXIF")
        where = (f"{len(rows) - heap} photos filed by year and trip, and {heap} "
                 f"in an unsorted heap")
    return {
        "pictures": len(rows),
        "negatives": len(raws),
        "clips": len(films),
        "sidecars": len(sides),
        "files": len(rows) + len(raws) + len(films) + len(sides) + 2,  # + marker, towns
        "folders": sorted(folders),
        "in": folders,
        "notes": [
            where,
            f"{len(raws)} RAW files, some beside their JPEG and some in a "
            f"mirrored RAW tree",
            faults,
            "a phone whose clock is two hours fast, with a position that "
            "proves it",
            "a camera whose clock is a day behind, on a walk the phone was "
            "on too",
            "a short list of towns, for sorting by place",
        ],
    }


def _raw_home(shot) -> str:
    """Where a negative goes: beside its JPEG in the heap, mirrored in the tree.

    Both cases are worth having. The heap is what a card looks like when it is
    copied off; the tree is what the library looks like afterwards, and
    Re-mirror is only interesting when there is one.
    """
    folder = os.path.dirname(shot[0])
    if folder.startswith(LIBRARY):
        return RAWTREE + folder[len(LIBRARY):]
    return folder


# ------------------------------------------------------------------- the picture

# What the hand-written rows are pictures of. Cycled by position in the table,
# so neighbours in the heap are never the same thing twice.
HEAP_OF = ("skyline", "dhow", "mosque", "ferriswheel", "car", "coffee", "cat", "moon")
TRIP_OF = ("camel", "tent", "dog", "Sara", "Omar", "bird")


def subject_of(shot) -> str:
    """What this one is a picture of."""
    extra, name = shot[7], os.path.basename(shot[0])
    if extra.get("subject"):
        return extra["subject"]
    if "ev" in extra:
        return "castle"
    if extra.get("pixels"):
        return "sunflowers" if extra["pixels"].endswith("a") else "train"
    if extra.get("no_exif"):
        return "bicycle"
    if "Spain" in shot[0]:
        return "arches" if name.startswith("Alhambra") else "castle"
    if "Corniche" in shot[0]:
        return ("skyline", "dhow", "beach")[int(name[-5]) % 3]
    digits = int("".join(c for c in os.path.splitext(name)[0] if c.isdigit()) or 0)
    of = HEAP_OF if name.startswith("P1") else TRIP_OF
    return of[digits % len(of)]


def _pixels(shot):
    """The picture itself, with what it is and which frame written under it.

    Two frames with the same `pixels` are the same picture, on purpose - and
    only those, because a duplicate check that finds forty copies in a library
    of forty different photos teaches the opposite of the truth.
    """
    extra = shot[7]
    subject = subject_of(shot)
    of = extra.get("twin") or shot[0]
    frame = os.path.splitext(os.path.basename(of))[0]
    same = extra.get("pixels")
    if same:
        # The caption is part of the picture, so copies share one too
        frame = same if not extra.get("stops") else frame
    light = extra.get("light")
    if not light:
        hour = int(shot[1][11:13]) if shot[1] else 12
        light = ("morning" if hour < 8 else "day" if hour < 17
                 else "dusk" if hour < 19 else "night")
    return demoart.draw(subject, same or of,
                        f"{demoart.name_of(subject)}   {frame}", light,
                        blur=extra.get("blur", 0.0), expose=extra.get("expose", 0.0),
                        stops=extra.get("stops", extra.get("ev", 0)))


def _exif(shot):
    """Real EXIF, written by Pillow - not by the code that will read it back."""
    from PIL import Image
    from PIL.TiffImagePlugin import IFDRational as Rat
    _path, when, cam, iso, fnum, shutter, focal, extra = shot
    make, model, lens = cam
    ex = Image.Exif()
    ex[0x010F], ex[0x0110] = make, model
    ex[0x0132] = when
    if extra.get("stars"):
        ex[0x4746] = int(extra["stars"])
    if extra.get("tags"):
        # Where Explorer and most phone galleries keep them: UTF-16, semicolons
        ex[0x9C9E] = (";".join(extra["tags"]) + "\0").encode("utf-16-le")
    sub = ex.get_ifd(0x8769)
    sub[0x9003] = when
    if lens:
        sub[0xA434] = lens
    if extra.get("subsec"):
        sub[0x9291] = extra["subsec"]
    if "ev" in extra:
        sub[0x9204] = Rat(int(round(extra["ev"] * 100)), 100)
    if "mode" in extra:
        sub[0xA402] = extra["mode"]
    sub[0x829D] = Rat(int(fnum * 10), 10)
    sub[0x8827] = int(iso)
    sub[0x829A] = Rat(1, int(shutter))
    sub[0x920A] = Rat(int(focal), 1)
    if extra.get("gps"):
        lat, lon = extra["gps"]
        g = ex.get_ifd(0x8825)
        g[0x0001] = "N" if lat >= 0 else "S"
        g[0x0003] = "E" if lon >= 0 else "W"

        def parts(v):
            v = abs(v)
            d = int(v)
            m = int((v - d) * 60)
            sec = round(((v - d) * 60 - m) * 60, 4)
            return (Rat(d, 1), Rat(m, 1), Rat(int(sec * 10000), 10000))

        g[0x0002], g[0x0004] = parts(lat), parts(lon)
        if extra.get("gpsdate"):
            g[0x001D] = extra["gpsdate"]
        if extra.get("gpstime"):
            g[0x0007] = tuple(Rat(int(x * 100), 100) for x in extra["gpstime"])
    return ex


# ---------------------------------------------------------------------- the clip

# A REAL two-second clip, 7 KB, as bytes.
#
# It used to be the smallest thing that could still be called an MP4: a `ftyp`
# and a `moov/mvhd` carrying a creation time, with no picture in it at all.
# That was right while the only features that touched clips were moving them
# about - and wrong the moment the viewer could PLAY one, because the sample
# library's whole job is to be a place to try things, and a clip that no player
# can decode teaches that the player is broken.
#
# So: a genuine H.264 clip, small enough to paste into a source file, with its
# recorded time rewritten per clip. Everything that read the time out of these
# still reads it out of these - the header is laid out exactly as it was.
_CLIP = (
    "AAAAIGZ0eXBpc29tAAACAGlzb21pc28yYXZjMW1wNDEAAAPxbW9vdgAAAGxtdmhkAAAAAAAA"
    "AAAAAAAAAAAD6AAAB9AAAQAAAQAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAA"
    "AAAAAAAAAABAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAgAAAxt0cmFrAAAAXHRr"
    "aGQAAAADAAAAAAAAAAAAAAABAAAAAAAAB9AAAAAAAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAA"
    "AAAAAAABAAAAAAAAAAAAAAAAAABAAAAAAKAAAAB4AAAAAAAkZWR0cwAAABxlbHN0AAAAAAAA"
    "AAEAAAfQAAAIAAABAAAAAAKTbWRpYQAAACBtZGhkAAAAAAAAAAAAAAAAAAAoAAAAUABVxAAA"
    "AAAALWhkbHIAAAAAAAAAAHZpZGUAAAAAAAAAAAAAAABWaWRlb0hhbmRsZXIAAAACPm1pbmYA"
    "AAAUdm1oZAAAAAEAAAAAAAAAAAAAACRkaW5mAAAAHGRyZWYAAAAAAAAAAQAAAAx1cmwgAAAA"
    "AQAAAf5zdGJsAAAAvnN0c2QAAAAAAAAAAQAAAK5hdmMxAAAAAAAAAAEAAAAAAAAAAAAAAAAA"
    "AAAAAKAAeABIAAAASAAAAAAAAAABFUxhdmM2MC4zMS4xMDIgbGlieDI2NAAAAAAAAAAAAAAA"
    "GP//AAAANGF2Y0MBZAAK/+EAGWdkAAqs2UKEflwEQAAAAwBAAAAFA8SJZYABAARo74/L/fj4"
    "AAAAABBwYXNwAAAAAQAAAAEAAAAUYnRydAAAAAAAAGM4AABjOAAAABhzdHRzAAAAAAAAAAEA"
    "AAAUAAAEAAAAABRzdHNzAAAAAAAAAAEAAAABAAAAeGN0dHMAAAAAAAAADQAAAAMAAAgAAAAA"
    "AQAADAAAAAABAAAEAAAAAAYAAAgAAAAAAQAAFAAAAAABAAAIAAAAAAEAAAAAAAAAAQAABAAA"
    "AAABAAAUAAAAAAEAAAgAAAAAAQAAAAAAAAABAAAEAAAAAAEAAAgAAAAAHHN0c2MAAAAAAAAA"
    "AQAAAAEAAAAUAAAAAQAAAGRzdHN6AAAAAAAAAAAAAAAUAAAKhAAAANsAAADsAAABTAAAABoA"
    "AADoAAAAzgAAANsAAADzAAAA5QAAAWUAAAHiAAAAUAAAABsAAAAcAAABpAAAAF4AAAAlAAAA"
    "KAAAAJcAAAAUc3RjbwAAAAAAAAABAAAEIQAAAGJ1ZHRhAAAAWm1ldGEAAAAAAAAAIWhkbHIA"
    "AAAAAAAAAG1kaXJhcHBsAAAAAAAAAAAAAAAALWlsc3QAAAAlqXRvbwAAAB1kYXRhAAAAAQAA"
    "AABMYXZmNjAuMTYuMTAwAAAACGZyZWUAABjWbWRhdAAAAq0GBf//qdxF6b3m2Ui3lizYINkj"
    "7u94MjY0IC0gY29yZSAxNjQgcjMxMDggMzFlMTlmOSAtIEguMjY0L01QRUctNCBBVkMgY29k"
    "ZWMgLSBDb3B5bGVmdCAyMDAzLTIwMjMgLSBodHRwOi8vd3d3LnZpZGVvbGFuLm9yZy94MjY0"
    "Lmh0bWwgLSBvcHRpb25zOiBjYWJhYz0xIHJlZj0xIGRlYmxvY2s9MTowOjAgYW5hbHlzZT0w"
    "eDM6MHgxMTMgbWU9aGV4IHN1Ym1lPTIgcHN5PTEgcHN5X3JkPTEuMDA6MC4wMCBtaXhlZF9y"
    "ZWY9MCBtZV9yYW5nZT0xNiBjaHJvbWFfbWU9MSB0cmVsbGlzPTAgOHg4ZGN0PTEgY3FtPTAg"
    "ZGVhZHpvbmU9MjEsMTEgZmFzdF9wc2tpcD0xIGNocm9tYV9xcF9vZmZzZXQ9MCB0aHJlYWRz"
    "PTMgbG9va2FoZWFkX3RocmVhZHM9MSBzbGljZWRfdGhyZWFkcz0wIG5yPTAgZGVjaW1hdGU9"
    "MSBpbnRlcmxhY2VkPTAgYmx1cmF5X2NvbXBhdD0wIGNvbnN0cmFpbmVkX2ludHJhPTAgYmZy"
    "YW1lcz0zIGJfcHlyYW1pZD0yIGJfYWRhcHQ9MSBiX2JpYXM9MCBkaXJlY3Q9MSB3ZWlnaHRi"
    "PTEgb3Blbl9nb3A9MCB3ZWlnaHRwPTEga2V5aW50PTI1MCBrZXlpbnRfbWluPTEwIHNjZW5l"
    "Y3V0PTQwIGludHJhX3JlZnJlc2g9MCByY19sb29rYWhlYWQ9MTAgcmM9Y3JmIG1idHJlZT0x"
    "IGNyZj0yMy4wIHFjb21wPTAuNjAgcXBtaW49MCBxcG1heD02OSBxcHN0ZXA9NCBpcF9yYXRp"
    "bz0xLjQwIGFxPTE6MS4wMACAAAAHz2WIhAA//9z+C7n8oxT7Ly4pu+bFkAHQ+sgSSsZkFtPj"
    "lukeYRLwf9YABUHg/A/GheseNtWU/D8YwhSvcJe3Xt7G2KdwNJgG4M9JZTLLqhkzLoSvsTnM"
    "RJuVljpf36xVbcJ6efB0awcmLc+3K1N1a0lEpmp9QDI0Sp+T6BemEITtGTbmJsE/ZnnEVhvu"
    "s6sXJ6OgGO2wO0PhAsy61QjuIvvv3cEGPLhl0RaGHMtWNVEhfMqezBzVSezvAne61jcepDsi"
    "HsUbjetB+133U2+G87c96DhtaLj2xWJty9b08ynfVGic/cCLAZPGKMbmhnl20bsX77lF1rmA"
    "eSNpGAfcj7fDMRAYO/XvW3GnPOdhO/em2TJ31+UYhlg+ztUy4Ei/iNwaO2qpSIw3y6Yhelvu"
    "2D1MFYTs1a2vPoiiw+NlWGlPwwAABmsvoqmO9Qj3JOXQ+fEz9rSiHIqIWcNvaMuI1PgMyRkj"
    "+0c2KE4yVgT/8nJi9YGSstZ+lY/RPCTE9jOGbAavfGQho4PnrwkvdRuxlwQuszb/HhS9h4DZ"
    "QgR6fk/8nXBof6O6TAdCsaoZp/tc+Gh2mVP8qV1cZhYAbzGZLsmNDpXPhfG9MF/3ENRMV8fh"
    "sZB0sVF10EhTs3wH6/OD2J6ZtADZCxRmbqxTq6WoZQe9LSyeZeG/+J58IfXBov/qjrPP7ISh"
    "8jjVCG+4HlHVLar5KxD/XHmGB47Mvbz6BRr3sTFkCRpvOshk4xAOOpC7SuQ+sAv+1haw+MvB"
    "3dk3+yVJNfVvpXkv4Cqr54ejzdR+WNgpLYoMveuvwHqs4nGeG+WEBcJUji8MUOP633k3+27w"
    "CgQy/+Puvw+9gpAQEN/qtL8Nixj5zuvG0s23fvEVLnFsDMj95C8GxgfahEnDS9lJtVu+szQn"
    "9MAHphuuGBQtR2ETxQb4uHR95fH+hzcZ/BMA6gf9q/MuexczfSCzpOsCM9kmE5OsgUtOPU42"
    "v/wgoeYNWJZcuBUzqNe2Hbg+F/n5b+wMwLACv1ylVV+QvkrxnQ7bgIaiMD+G2CCeTzdjphm9"
    "+PSgACEyHmlpbtmSECRdVqZfbv99V7sArU/anaDius3lakwp1siLYky0CqCchfpN3hre64ZG"
    "XwfvbkEBc3wMprXhzLKTrU0usb/QSP0rfdY4KIkjqR6zbrS44y8KQ1BlG7mazerg21wfFZhH"
    "Z/U1horyPQUZVD+rkrVX+ughIh+hHhK3Z/rOq0cp+DJeR4br1SZ5SEsxmLdhYMkktp9CrYca"
    "TR2p7IF9pX8MQmI/e7tiNEzpdk2RkprlH2QKEt15jYxtN5rgwacKILM5qt8HIukvmTUAxRNn"
    "yx3k0squpF0jnlpmpEddZI4Qt+hQePD9hKtAZIdNuxi9fPwy/uyYGs4NMVT2G7qX+Oce1HeY"
    "vOl9JoRyL5qHNz5Wk26iIR075nRwzM77CN9tWcvKccYQodyYKgIv55DmWKZaOCD1f2Lxgcq+"
    "qXEk6WxutXJ8ICjE8r/BLREqpmvVDiGs9wOTolVGFBFcB5AdqjZeIPyZM2ExTOYoUuV3T5BV"
    "Lrwqke6xt+4VW4y47fy9iWco+5HByDP9T4mt2phyhX74SU7lqpRgMNfFt8uBhVEf1+nTYj2t"
    "PINGfSpDshY7tt2t83hHAlT4zP/DT0XWZKk1qh/3Gxzjao9LjQbKAdl2IjJOSCC2hV5tx8N/"
    "5Zpwps6rMIdmLwEbUgwfaQZnd5w3Aqe++5v8chg5q+GEZatVBFm7x/kqHXXeUyLTzBkj4Yfn"
    "p0fyaf6qPyt1AsNtYiMcFc4NefztadVnEFal++IjSPN0GvUczW5sGeCZU1okHTXkn4MY/I68"
    "a5/TglyVYTBcUcbZGg0/oSzVFfTOahHxX+Np0Y5zCdkVzzCENEkg+r6cB1Njnfx/7gLJe1dB"
    "C5ZNCD8fu9UNNjbqriP59agP0FJelOUIU2ej4ta1sXg0R6AA+Eew9+6ZdZ0s65Ba904E4yj0"
    "pONA6HLVV9kai+mXt5zZl20iCmNDl87GAVGk0HU9SgatBDGbMkrY5aCFnie+LQJoAGLDiVB7"
    "lWD1Wu8g2xwH6BOOo6MIHebYsggwotf9u/Vj/e9iNcydQ85ql9nWDknohfCLoMRljqdF5VVA"
    "vm0KhPO7ivw9t/K5DSZdL1NrmjkdJtEEOR2IRXr3vf8YPjbLtFItcUaN/qr5R/25iwNn09/g"
    "KzN5c3ryTWKxzDbf/5T03SIzDbvUxstBZ+v1qff/IozobdyjcDfwTxUERIb4oxGukuq+2gXt"
    "ZsboUbCel+7U/7Xo4CTaRhhj4QSSdo/LIhkD2cQAIutWsp3u0vEQqX46HM8NFxH7hcu1ev+x"
    "QsaVneYFEa1KvNyndmQD4q7TQSXy/oasZqM48SiC2m5y8bhBAhF2HnHN042+1E4bmGd1Y9GP"
    "LaAOiuIedD/vAF65Jey1a1k8tHAdaVafaBs5BazgnvON7Hul2j7ue2JqlAVfWn/4gTE7XOCw"
    "JEQuMPnKRR76FxAxkInI8NeDR6+z87G16YA3pvPZeDsegcRKwZbmyZdJjHs4f3oBJ4Alcxhh"
    "l1LDgEFFwMJAFMHPIVbrrudVOND7Kiv9hl1vR2spguneslGwRVg6EXf7Z3Y7t85TNQ0MGB2+"
    "aFywGmEQ8sBbM5ufFVlgJGCYmxWdj/kAAADXQZohGIf/6qGTgBy24eS38dvGXGAbK0MWTFH8"
    "5pef9j4RvuX+OhtLBT7XDwsul/crR+4B9gcO3Nr4TYGkVRkGc7PLiDp19P9Lc9GiwsWGD9V1"
    "lVdlMfNdl0PdqF3hKqexGCMhUKadbPrHimtiXf+6b0mu8zok4VeYDV1jsJfeCx4H14ecqNEw"
    "oF2Yb/1uRf0UAeaZGXxxrBIF+xBU8y5E2z21mr4hZRoAzrx7Ra6cgMMgtF6r/Jt7Uo0oIf2C"
    "tDbPLkL+QyxJU/pfs/foH4nMIc/f+u5UucAAAADoQZpCGIIf/qpVAGtOwW5RACvVPuiLIp24"
    "WaV+KUvood5cuzhJyRNGOAmtPzh+neOiPWTxom/ukWDtYRsh5draf3+Sb1+zS/PPvu7U6uJB"
    "CpX5g9B5hv1uffoyEmnwFsr06iZtcQFcxOSLJk62oK2PK7FY63rogYYwnnUEzAyL+2Z8XPBA"
    "TeZTcmWgKEHKNr2pvIqWlVF7NHgbGXhRRqrf8P9qZaZy7CnvOneJv+1XuiY3T6pvrC+jPamJ"
    "AW1Eso538/MMITUyvrvED5Ee/dc+QVaIDzj7yXRK/2v8f7N6TMICDcF/NnfVwQAAAUhBmmQZ"
    "Tw///qmWAY12JRHsdACPs+83FxVNwg9EnqBQHUvoDRhKlwdx6g9FOvFEcGZYMdmMcMLlIw8D"
    "5KjczhwgoGB+Esxt+FelYS1hLmiKDXc3EsRHYo2ulfk7O+VDvlVuftQSWmbLmIXPP01wvkrF"
    "5YlBV99ZjLwWHGNpzfyLxIL1Y9a/0Yf7pKNsQGQW9vens3jrS4/LCyJBxA5FgY+XJYMVWZQ2"
    "ZoWbXU54W7AUgX0aIT0JY/JjmBt6g6ZvcfOLZMFoIyjH1ogAdow9reLWtkFabPibAIqEaXIC"
    "JHHIvmale7nsxZlDdjneoHub0vnyjCOj9MO2AFjmrwo8d0ly//PRkrToDhdEkwwK+oDuIlmV"
    "zN8BCNOJK6DiT7zSYxWW5Jeg2s6qADNOD79nQq9YmabvVj77VDlfLNGV3zuO/tq+95vu2qnA"
    "AAAAFgGeg0Q3/wCtHiKBAJF683ABCbgnoNkAAADkQZqFGIf//qmWAZAw5HcAALJMrLA4CE/H"
    "w3io6jytp+Ba5ZDGlOpu6NVpt5uoV9jxApcE2QVhFlzOOKGtC9E4PKJ8RbhU57nT7ecocu/d"
    "qH3aZZL+XeOD5AQd9D97DlRQcE8datJGKNhkO7/eex9AWbQu9GxexoDh/dHGbAFrp8DSSGLi"
    "V7NVpSuSIKjbfi8SXcnzo7kO2xSPfNC40yTDHDJTdweJGwPQvK2q3MFRCNsvUk7wGdWxlekj"
    "44PUCUWVA0t7kFOelnXkTQmhgx6htRUk4IXRO43WbYU4RZjy+YHoq9q5AAAAykGaphiH//6p"
    "lgGQMOR9NACzzjei53H0422gWrbWZQkct+halhijkBqQdy3Xxp/jhi+t3EajlZikGohzXYTT"
    "zoLBjhIpEcpa5or2jriOsQNbY5uiHq2DPTg5apPfTygrL3QSdcpGD5RDAhGoswdl8zf8uRqC"
    "TTxvZTNeVzgiDz4oKqnGKZVd2ZZXIi5OW4sjOJas/Rii0dSvGUEpzZJubnC+6M6yIAPmBW5i"
    "iiukh8QDyyBNYAbZDrSvSEByqVim977Nr/uhfe7apYEAAADXQZrHGIf//qmWAZAw5HAgArcr"
    "ljLEZR6bBtlTz7HGZnu1s1biZYfsYyO/w2iHMUdHbIfQu6f80kcmLeARgunxT3u1/FIquYeV"
    "w+897FLR+jlyt1T8GAZXRazwnYmWn4s0lSmalv4xYMvI6K33rjgiQpf2v7+NNEtyh9kQrvBy"
    "LpcxcmqBgIIGH/V0G07S78eL5K7nUOp1eTXdFhWxg0qB5oxrVjy3htFWbg39h/b+j2jIpL47"
    "m0JnUMg1mVnLT7WSoufxAPoo9gE4/R0QDwt3lTSSHPuxiuEAAADvQZroGIIf/qpVAJj0uUAU"
    "LFfLM5iqRqzIJqobl3NSt6jbKsTa4a6vgUF0ORP+f06mt/nLm8IWgcBUbeKoPqUkJRod1T73"
    "klc54aMbXFnsaFcyEKwKZCl9UO45DzuQ6jcHs5du98OJrJvM8cL9aZiiFYcPK2Mmqsb2xIIW"
    "b1SW0HYWXio2M3t+Wc3n2quTcWVeF+QWtkuRZBU/BfpTIjLU1QIIkAw6fFucgwdzNdYIK7X2"
    "A0yUM8a+laBoSafXCpkAUU1h2C4YLiX3CEfcTkEByuNN+rbjJ6rkt1OLemxZTtolbEJ38V7E"
    "W0jF0klJ9eAAAADhQZsJGIIf/qpVAM34mgAOn4Nlve0cRCkQ5lq+Hyeqxi9pU+73AOu3Ck75"
    "F3YNHcNwrUa8jvH4vWnfhwuqko3NakBaLCim6cFl1shDrlln4BYtHZtRw2NUN7Lea+3Iyf4v"
    "ZWBFCZZEmdwmupH4jbvPkJUiONoXwB+d5vV91zYip/NaAGaQDjMEC3GQaBrK3bB8A+yOwWMm"
    "43zO5lZzhTlNd26DdidLxwB4aT1boBYM1Zsi2bWJZc/5bzkUV+etNjSJ2jd8+upY/QpT5OIO"
    "d7df83McbqSo9XWnDFJ4noCs7aqmAAABYUGbKhiCP/61KoTyi04gBxkaY5Dzk64GeDxAt7Ey"
    "IFofCmEYw+QGHrJBUylzJlEsQ7Y3pFW13qA8o3WX/gSxTpMS3wom+5cuoxnAKxNxWUgp0u6U"
    "nqIcr1ZMcCVZUsJSOlwC3bfTlaeSHXRhJP0LtL4opncsxKUtE9CFCVOBE4QOPoQ4mUjKquP3"
    "6B2AYfUONTQljcSmilWEhpzTWdOuhJVph+XZUrMxaK0trjmhZSinTYYNnM0KOIUi9vso9VDk"
    "Ryu9BkqN0+Q68ppJXCRtNz+eFneq9DoCLdwaU9NbLZxdXjRyIm0GVfMbwgFmZDZxzOJhJLch"
    "iF8dibKujqzyIS3kSsJBrKw5Ebaa3AV88QXAYy9FmW1y2Ki4+j8Jr9h5xsI2H6LRGYpFMNGt"
    "3UyCv99ylkDV0WRTDFDZ0bBRbW+EiQgcsgsAwM+6qFatllFHov/BplmAeAQ0FYCbmXYEPrsx"
    "AAAB3kGbThiCH/6qVQBqk5Wj7YQAlDrvyWy+dLixji1ONZ80UObptWl06pBSFaLys3bemDiZ"
    "bHrmhf/+yebdyQjFhzseQ24KyQsEyrIYds2e1LPPzbuY0Rw2WjEk7djYxUZXyyatpcaqlGha"
    "7BUPwhxCnJu8TD9onTolooQeJgPlgjH88/W6wp2tqjuCdXqEMD21zUA6vglCyepVt3f3pRXu"
    "rsCMHq4UpZ+A9z277MIhf/CWO5XQaleJ17Kcanw+D4khnJ/aK+JbQDSU1KqUH5LcL+guld5y"
    "xcMPFg3ZuVlAQXBbtDlMLuGNppUsmFzbDwkdqLyhtFU0w+GWhH19DOQEq65PR5QCOZFXTPNz"
    "LSlyk5Jns35iKae2TN2Oqv11erkBdfyebd0Yw+cu3mY9UtNfFH0GfqRTA3Cn4D0iIoilHxTt"
    "Q9+tnC+M2sIxEZcv9qdCxZZPxi1smkmOn/iZWBqqSFDlACRTh86tN6WC+aNP0Gsz8+LMhB4m"
    "yGVTg2512uYsaPKo4todpoIhsIiMAcokfL4Txfx5iZrehimsid7eCWarUgf6i2hUqexynDop"
    "bAZFGeQ3mC2n3P2SOxAnDBttCsMscsw6dfKZUndXm5LrjD7+N0vp6w+RxV27u+921XAAAABM"
    "QZ9sRRE8O/8AgKNegAuOvfNn4deqNg2iooDGTo3hxmLCqB6uY4vtBQyTsvQ4di1cYz/awvoQ"
    "wtFG/AzvextKP9kNJbT8ZWcrRs9xgAAAABcBn4tEN/8Ah/9bAAhxrX+UKf0UFiQj5QAAABgB"
    "n41EN/8Ah/71QAJpIt1zM0kd+WLjSekAAAGgQZuSNExDv/6plgGNRjS/eIAQJU56hVmE41Ek"
    "BHygjTkCYgRzBAtEAOvXDyycsr8xP2E4hS1a3L1RX0Dk89u2dWT7Cf4BTu8axUJtzrP0xCT/"
    "S+FjKo9mfrdvcZP+r+c0mhx0ybn7I1r21MQtrUFEoC5A0Pe9tG654gnT8zjtHWeee0KQXi7H"
    "PL8pkminkckkc9ubokiqQuEhiPc7eXE7ILPWAjJTjYxtYlEslbVpFH+0xhzrUXXTc53sUOyX"
    "+1uopCPADBb5f7gA9qANR0IfEL+an4pGJMIDxQUnoFUoue+yHG0BuoHQmdY9W4Ep0qNMTpR6"
    "kmkIo9bMFTd39sbpikhTxfkzfOWO+GrYJ01xXlQ80oyhNuLLG0WnuvtEams0xwAWkaBzOJnh"
    "1fFry+UHd6EvwjAPMbp3T2bvjai92Qiz/ehRMOAD97kaq6BEmwI8xyOH13byMTS3ePY8WxBm"
    "TLPrclYHpZg+ob9iQPS+uPGAwId6TP97aXTMmAfNr1OqBCX9zBIvHMuR+AZO2htP5CrgiW6w"
    "S76Wn7FS/nvu1p0AAABaQZ+wRREsO/8AhPYfwACE4WkLjfhsVaCxbG9CIgMobVZxpVf2t3ey"
    "3VU0MnwTasA+ZCcdg8I/dZvsUJ7omwTVmlfpJjBz3vA7b/WFAijneHtAEf/IBr2i9Ln4AAAA"
    "IQGfz0Q3/wCs0JTjcyu5xRS3EABNJFuw2CYIUYk91FHIgAAAACQBn9FEN/8AraeJAFOcFX2C"
    "PHprZqags5+d5QfyG/DZzRlBCkcAAACTQZvTNExDf/6nhAMapZIRQAXl4SQuuFPOhwqduO2p"
    "J43FJfqSodrC+p9XCUs7b4dIP+qTQ3yapfKFJve84hJ9eUQyKeMqlKS+kmvPbcSDyE+AxTLi"
    "bYpyRARC5JEwO0ty7msiJUhYnjGBrhFO+b5USZ17MVboLJ2x9Wyeplw1KQk2Nl71V2uDrZam"
    "ChNEF73aUa19"
)


def clip_bytes(when: str) -> bytes:
    """A playable clip that honestly says when it was taken.

    The time goes into `moov/mvhd` and into the track's `mdhd` - seconds since
    1904, UTC, which is what the specification says and what this app reads.
    """
    import base64
    stamp = time.strptime(when, "%Y:%m:%d %H:%M:%S")
    # 1904 to 1970, in seconds - the offset the format is defined against
    secs = int(time.mktime(stamp)) - time.timezone + 2082844800
    body = bytearray(base64.b64decode("".join(_CLIP)))
    for tag in (b"mvhd", b"mdhd"):
        at = body.find(tag)
        if at < 0 or body[at + 4] != 0:        # version 0 is what this file has
            continue
        body[at + 8:at + 16] = struct.pack(">II", secs, secs)
    return bytes(body)


# ---------------------------------------------------------------------- building

def have_pillow() -> bool:
    try:
        import PIL                                     # noqa: F401
        return True
    except Exception:                                  # noqa: BLE001
        return False


def built(root: str) -> bool:
    """Was this folder made by us? The only thing removal is allowed to trust."""
    return os.path.isfile(os.path.join(root, MARK))


def untouched(root: str) -> bool:
    """Is the walk still as it was built? The tour starts with it, so a sample
    somebody has already practised on is offered a new build first."""
    from .photo import read_capture
    if not os.path.isfile(os.path.join(root, TOWNS_FILE)):
        return False
    for shot in _walk():
        path = os.path.join(root, *shot[0].split("/"))
        if not os.path.isfile(path):
            return False
        taken = read_capture(path).taken
        if not taken or taken.strftime("%Y:%m:%d %H:%M:%S") != shot[1]:
            return False
    return True


def present(root: str) -> dict:
    """What is in there now - so a plan can say "already built" rather than
    offering to build a second copy over the top of the first."""
    if not os.path.isdir(root):
        return {"there": False, "ours": False, "files": 0}
    n = sum(len(names) for _here, _dirs, names in os.walk(root))
    return {"there": True, "ours": built(root), "files": n}


def build(root: str, progress=None, size: str = "full") -> dict:
    """Write the sample library. Returns what it wrote, and what it could not.

    Never overwrites: a file already there is counted as left alone. Building
    twice therefore costs nothing and cannot damage a half-built library, which
    is the behaviour somebody who pressed the button twice deserves.
    """
    made, kept, failed = [], [], []
    why = buildable(root)
    if why:
        return {"made": [], "kept": [], "failed": [f"{root}: {why}"], "root": root}
    os.makedirs(root, exist_ok=True)
    # A Recycle Bin of its own, so deleting can be practised too. The app never
    # makes one on a real share, where nothing would empty it; this one goes
    # when the sample does.
    os.makedirs(os.path.join(root, "#recycle"), exist_ok=True)
    # Counted like everything else. It is one of the files the recipe promises,
    # and leaving it out made a clean build report "42 written, 1 unchanged" -
    # one unexplained file, which is exactly the kind of small wrongness that
    # makes somebody stop trusting the numbers.
    (kept if os.path.exists(os.path.join(root, MARK)) else made).append(MARK)
    with open(os.path.join(root, MARK), "w", encoding="utf-8") as fh:
        fh.write("Built by Gallery Manager as a sample library to practise on.\n"
                 "Removing this file stops the app from being willing to "
                 "delete the folder for you.\n")
    towns = os.path.join(root, TOWNS_FILE)
    if os.path.exists(towns):
        kept.append(TOWNS_FILE)
    else:
        with open(towns, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(towns_text())
        made.append(TOWNS_FILE)
    rows, films = shots(size), clips(size)
    total = len(rows) + len(films)
    for i, shot in enumerate(rows):
        if progress:
            progress(i, total, shot[0])
        path = os.path.join(root, *shot[0].split("/"))
        try:
            _write_shot(root, shot, path, made, kept)
        except Exception as exc:                       # noqa: BLE001
            failed.append(f"{shot[0]}: {exc}")
    for j, (rel, when) in enumerate(films):
        if progress:
            progress(len(rows) + j, total, rel)
        path = os.path.join(root, *rel.split("/"))
        try:
            if os.path.exists(path):
                kept.append(rel)
                continue
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, "wb") as fh:
                # A `free` box is MP4's own way of saying "skip this"
                fh.write(clip_bytes(when) + struct.pack(">I", len(SIGNATURE) + 8)
                         + b"free" + SIGNATURE)
            made.append(rel)
        except Exception as exc:                       # noqa: BLE001
            failed.append(f"{rel}: {exc}")
    return {"made": made, "kept": kept, "failed": failed, "root": root}


def _write_shot(root: str, shot, path: str, made: list, kept: list) -> None:
    extra = shot[7]
    rel = shot[0]
    os.makedirs(os.path.dirname(path), exist_ok=True)
    if not os.path.exists(path):
        im = _pixels(shot)
        if extra.get("no_exif"):
            im.save(path, quality=88, comment=SIGNATURE)
        else:
            im.save(path, quality=88, exif=_exif(shot), comment=SIGNATURE)
        made.append(rel)
    else:
        kept.append(rel)
    if extra.get("label"):
        _write_sidecar(rel, path, extra, made, kept)
    suffix = extra.get("raw")
    if not suffix:
        return
    stem = os.path.splitext(os.path.basename(rel))[0]
    raw_rel = f"{_raw_home(shot)}/{stem}{suffix}"
    raw_path = os.path.join(root, *raw_rel.split("/"))
    if os.path.exists(raw_path):
        kept.append(raw_rel)
        return
    os.makedirs(os.path.dirname(raw_path), exist_ok=True)
    # JPEG bytes under a RAW name, and deliberately NO EXIF - which is exactly
    # how this app sees a real RW2: matched by name and position, never by what
    # is inside it.
    # `format` named outright: Pillow picks it from the extension, and .RW2 is
    # not an extension it knows how to write.
    _pixels(shot).save(raw_path, format="JPEG", quality=80,
                       comment=SIGNATURE)
    made.append(raw_rel)


def _write_sidecar(rel: str, path: str, extra: dict, made: list, kept: list) -> None:
    """A colour label, in the .xmp Lightroom would have left beside the photo.

    Written out here rather than with `core/sidecar.py`, for the same reason the
    EXIF is Pillow's: the sample should not be made by the code it exercises.
    """
    side, side_rel = (os.path.splitext(p)[0] + ".xmp" for p in (path, rel))
    if os.path.exists(side):
        kept.append(side_rel)
        return
    stars = f' xmp:Rating="{extra["stars"]}"' if extra.get("stars") else ""
    with open(side, "w", encoding="utf-8") as fh:
        fh.write('<x:xmpmeta xmlns:x="adobe:ns:meta/">\n'
                 ' <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">\n'
                 '  <rdf:Description rdf:about=""\n'
                 '    xmlns:xmp="http://ns.adobe.com/xap/1.0/"\n'
                 f'    xmp:Label="{extra["label"]}"{stars}>\n'
                 '  </rdf:Description>\n </rdf:RDF>\n</x:xmpmeta>\n')
    made.append(side_rel)


def _signed(path: str) -> bool:
    """Does this file carry the mark every sample file is written with?

    Inside the file rather than a list of paths, because the whole point of a
    sample is to sort, rename and cull it: a day later nothing is where it was
    built, and the mark has gone along with each file.
    """
    try:
        if os.path.islink(path):
            return False
        with open(path, "rb") as fh:
            return SIGNATURE in fh.read(4_000_000)
    except OSError:
        return False


def sort_out(root: str) -> dict:
    """{"ours": [...], "theirs": [...]}: what removal may delete, and may not.

    Anything not recognised is somebody's. That is the wrong answer for the odd
    leftover and the right one for a wedding: a stray file costs a second, and
    a photo deleted under "nothing of yours is in it" cannot be put back.
    """
    ours, theirs, plain = [], [], []
    for here, _dirs, names in os.walk(root):
        for name in names:
            path = os.path.join(here, name)
            if name == MARK and here == root or name in LITTER or "@eaDir" in here:
                ours.append(path)
            elif _signed(path):
                ours.append(path)
            else:
                plain.append(path)
    # A sidecar has no room for the mark, so it goes with its photo: the same
    # name, in the same folder, and nobody else's photo there under that name.
    beside = {os.path.splitext(p)[0].lower() for p in ours}
    taken = {os.path.splitext(p)[0].lower() for p in plain
             if not p.lower().endswith(".xmp")}
    for path in plain:
        stem = os.path.splitext(path)[0].lower()
        mine = (path.lower().endswith(".xmp") and stem in beside
                and stem not in taken)
        (ours if mine else theirs).append(path)
    return {"ours": ours, "theirs": theirs}


def buildable(root: str) -> str:
    """"" when a sample can be built here, otherwise the reason it cannot.

    A folder that already holds something is refused. The sample used to be
    built in amongst whatever was there, and removing it then removed the lot.
    """
    if os.path.isfile(root):
        return "That is a file, not a folder."
    if os.path.isdir(root) and not built(root):
        try:
            if [n for n in os.listdir(root) if n not in LITTER and n != "@eaDir"]:
                return ("That folder already has something in it. Choose an empty "
                        "folder, or type the name of a new one after it.")
        except OSError as exc:
            return f"That folder cannot be read: {exc.strerror or exc}"
    return ""


def removable(root: str) -> str:
    """"" when it is safe to delete, otherwise the reason it is not."""
    if not os.path.isdir(root):
        return "There is nothing there."
    if not built(root):
        return ("That folder was not built by this app - the marker it writes is "
                "not in it. Nothing has been removed.")
    return ""


def remove(root: str) -> dict:
    """Delete the sample's own files, and the folders that leaves empty.

    Never the folder as a whole: anything in it the build did not write stays
    exactly where it is, and is named in `left`.
    """
    why = removable(root)
    if why:
        return {"gone": 0, "left": [], "failed": [], "why": why}
    what = sort_out(root)
    gone, failed = 0, []
    # The marker last, so a removal cut short can be asked for again
    for path in sorted(what["ours"], key=lambda p: p == os.path.join(root, MARK)):
        try:
            if failed and os.path.basename(path) == MARK:
                continue
            os.remove(path)
            gone += 1
        except OSError as exc:
            failed.append(f"{path}: {exc.strerror or exc}")
    for here, _dirs, _names_ in os.walk(root, topdown=False):
        try:
            os.rmdir(here)              # refuses a folder with anything in it
        except OSError:
            pass
    return {"gone": gone, "left": what["theirs"], "failed": failed, "why": ""}
