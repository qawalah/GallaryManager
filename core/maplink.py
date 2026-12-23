"""Reading a coordinate out of a link somebody pasted.

The last resort for placing photos, and the most direct: you know where you were,
you find it on a map, you copy the address bar. No embedded map, no tiles, no
map provider to keep working - just text you already have.

The formats below are not a wish list; they are what the share buttons and
address bars of the common map sites actually produce. The one thing worth
knowing is that a Google `place/` link carries TWO positions: the `@` part is
where the map was centred when you copied it, and the `!3d…!4d…` buried in the
data blob is the place itself. They can be a street apart, so the place wins.

Everything read here is checked for being somewhere on Earth before it is
believed, and a link that yields nothing says so rather than returning a
plausible pair of numbers.
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from urllib.parse import unquote_plus

from .photo import sane_coordinate

SHORT_HOSTS = ("maps.app.goo.gl", "goo.gl/maps", "maps.google.com/maps?cid")


@dataclass
class Pin:
    ok: bool = False
    lat: float | None = None
    lon: float | None = None
    how: str = ""
    why: str = ""

    @property
    def map_link(self) -> str:
        return (f"https://www.google.com/maps?q={self.lat:.6f},{self.lon:.6f}"
                if self.ok else "")


def _pair(lat, lon, how) -> Pin | None:
    try:
        lat, lon = float(lat), float(lon)
    except (TypeError, ValueError):
        return None
    if not sane_coordinate(lat, lon):
        return None
    return Pin(True, lat, lon, how)


_N = r"([+-]?\d{1,3}(?:\.\d+)?)"
_END = r"(?=$|[&#/?,\s])"

# Each rule is (what it means, the pattern). Order matters: the more specific
# reading of a link is tried before the more general one.
RULES = [
    ("the place the link points at",
     re.compile(r"!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)")),
    ("the end of the directions",
     re.compile(r"/dir/(?:[^/?]*/)*?" + _N + r"\s*,\s*" + _N
                + r"(?=/(?:@|data=)|/?$|/?\?)")),
    ("the point after ?q= or &query=",
     re.compile(r"[?&](?:q|query|daddr|saddr|destination)=(?:loc:)?" + _N
                + r"\s*,\s*" + _N + r"(?=$|[&#/?,(\s])")),
    ("the marker on the map",
     re.compile(r"[?&]mlat=" + _N + r"&mlon=" + _N + _END)),
    ("the point after ?ll= or &center=",
     re.compile(r"[?&](?:ll|coordinate|center|sll|cp)=" + _N + r"\s*[,~]\s*" + _N
                + _END)),
    ("the point searched for",
     re.compile(r"/search/" + _N + r"\s*,\s*" + _N + _END)),
    ("where the map was centred",
     re.compile(r"/@" + _N + "," + _N + _END)),
    ("the OpenStreetMap position",
     re.compile(r"#map=\d+(?:\.\d+)?/" + _N + "/" + _N + r"(?=$|[&/])")),
    ("a geo: link",
     re.compile(r"^geo:" + _N + "," + _N, re.I)),
    ("two numbers, read as latitude and longitude",
     re.compile(r"^\s*" + _N + r"\s*[,;]\s*" + _N + r"\s*$")),
    ("two numbers, read as latitude and longitude",
     re.compile(r"^\s*([+-]?\d{1,3}\.\d+)\s+([+-]?\d{1,3}\.\d+)\s*$")),
]

# "24\u00b028'04.2\"N 39\u00b036'39.6\"E", and "24.467\u00b0 N, 39.611\u00b0 E".
_HALF = (r"(\d{1,3}(?:\.\d+)?)\s*\u00b0\s*(?:(\d{1,2}(?:\.\d+)?)\s*['\u2032\u2019]\s*)?"
         r"(?:(\d{1,2}(?:\.\d+)?)\s*(?:[\"\u2033\u201d]|'')\s*)?")
_DEGREES = re.compile(rf"^\s*{_HALF}([NS])\s*[,;]?\s*{_HALF}([EW])\s*$", re.I)


_LETTERED = re.compile(r"^([NS])\s*(\d{1,2}(?:\.\d+)?)\s*[,;]?\s*"
                       r"([EW])\s*(\d{1,3}(?:\.\d+)?)$", re.I)
_COMMAS = re.compile(r"^([+-]?\d{1,2}),(\d{2,})\s*[;\s]\s*([+-]?\d{1,3}),(\d{2,})$")


def _in_degrees(text: str) -> Pin | None:
    m = _DEGREES.match(text)
    if not m:
        return None
    g = m.groups()
    lat, lon = (float(d) + float(mi or 0) / 60 + float(s or 0) / 3600
                for d, mi, s in (g[0:3], g[4:7]))
    return _pair(-lat if g[3] in "Ss" else lat, -lon if g[7] in "Ww" else lon,
                 "degrees, read as latitude and longitude")


def looks_shortened(text: str) -> bool:
    t = (text or "").strip().lower()
    return any(h in t for h in SHORT_HOSTS)


def read(text: str) -> Pin:
    """The coordinate in a pasted link, or a Pin saying why there is none."""
    text = (text or "").strip().strip("<>").strip()
    if not text:
        return Pin(why="Nothing was pasted.")

    # A copied link has its comma written as %2C as often as not.
    text = unquote_plus(text) if "%" in text or "/" in text else text
    plain = _in_degrees(text) or None
    if plain:
        return plain
    bare = text.replace("\u00b0", " ") if "/" not in text else text
    if "/" not in bare and ":" not in bare:
        # (24.467, 39.611), N24.467 E39.611, and a comma where a dot belongs.
        bare = bare.strip("()[] ")
        m = _LETTERED.match(bare)
        if m:
            south, lat, west, lon = m.groups()
            return _pair(("-" if south in "sS" else "") + lat,
                         ("-" if west in "wW" else "") + lon,
                         "latitude and longitude") or Pin(why="No such place.")
        m = _COMMAS.match(bare)
        if m:
            bare = f"{m[1]}.{m[2]}, {m[3]}.{m[4]}"
    if re.search(r"//[^/]*yandex\.", bare):
        # Yandex writes longitude first.
        m = re.search(r"[?&](?:ll|pt)=" + _N + r"\s*,\s*" + _N, bare)
        if m:
            return _pair(m.group(2), m.group(1), "the point on Yandex Maps") or \
                Pin(why="No such place.")
    for how, pattern in RULES:
        m = pattern.search(bare)
        if m:
            pin = _pair(m.group(1), m.group(2), how)
            if pin:
                return pin

    if looks_shortened(text):
        return Pin(why=("That is a shortened link, which carries no coordinate at "
                        "all - it is only a lookup key. Open it in a browser, then "
                        "copy the address bar once the map has loaded."))
    return Pin(why=("No coordinate could be read from that. Open the place in Google "
                    "Maps, right-click it, click the numbers at the top of the menu "
                    "to copy them, and paste those instead."))


def describe(pin: Pin) -> str:
    """A human-readable position, for a preview line."""
    if not pin.ok:
        return pin.why
    ns = "N" if pin.lat >= 0 else "S"
    ew = "E" if pin.lon >= 0 else "W"
    return f"{abs(pin.lat):.6f}{ns}, {abs(pin.lon):.6f}{ew}  ({pin.how})"
