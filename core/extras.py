"""What a photo or a sidecar says besides its stars, colour and tags.

Two copies of one picture, marked in two places, are joined by carrying the
marks across (`core/receive.py`). Everything else one of them says was dropped
without a word: a caption, a crop, a whole set of develop settings. So before
anything is joined, this answers the one question that matters: would something
be lost?

It compares meanings, not bytes. Every program lays a packet out its own way,
and a comparison of bytes would call each of them different.
"""

from __future__ import annotations

import hashlib
import re
from xml.etree import ElementTree

from . import exif as E
from . import jpegseg, sidecar

_RDF = "{http://www.w3.org/1999/02/22-rdf-syntax-ns#}"
_XMP = "{http://ns.adobe.com/xap/1.0/}"
_EXIF = "{http://ns.adobe.com/exif/1.0/}"

# The marks, which are joined, and what programs note about their own saving.
_MARKS = {
    _XMP + "Rating", _XMP + "Label", _XMP + "MetadataDate", _XMP + "ModifyDate",
    _XMP + "CreatorTool",
    "{http://ns.microsoft.com/photo/1.0/}Rating",
    "{http://ns.microsoft.com/photo/1.0/}LastKeywordXMP",
    "{http://purl.org/dc/elements/1.1/}subject",
    "{http://ns.adobe.com/lightroom/1.0/}hierarchicalSubject",
    "{http://www.digikam.org/ns/1.0/}TagsList",
}
# A sidecar's place and time are carried across one by one as well.
CARRIED = {_EXIF + "GPSLatitude", _EXIF + "GPSLongitude", _EXIF + "GPSVersionID",
           _EXIF + "DateTimeOriginal"}

# In EXIF: stars, their percentage, XPKeywords, pointers and padding.
_NOT_SAID = {E.T_RATING, 0x4749, 0x9C9E, E.T_EXIF_IFD, E.T_GPS_IFD, 0xEA1C}


def in_xmp(text: str) -> set | None:
    """Every property of this XMP but the marks. None when it cannot be read."""
    text = re.sub(r"^\s*<\?xml[^>]*\?>", "", (text or "").lstrip("\ufeff"))
    text = text.strip("\0 \r\n\t")
    if not text:
        return set()
    if "<!DOCTYPE" in text or "<!ENTITY" in text:
        return None
    try:
        top = ElementTree.fromstring(text)
    except (ElementTree.ParseError, ValueError):
        return None
    out = set()
    for one in top.iter(_RDF + "Description"):
        for name, value in one.attrib.items():
            if name not in _MARKS and not name.startswith(_RDF):
                out.add((name, value.strip()))
        for child in one:
            if child.tag not in _MARKS:
                out.add((child.tag, _whole(child)))
    return {(name, value) for name, value in out if value}


def _whole(one) -> str:
    """An element as one string, however it was spaced."""
    text = (one.text or "").strip()
    if not len(one) and not one.attrib:
        return text
    return repr((text, sorted(one.attrib.items()),
                 [(c.tag, _whole(c)) for c in one]))


def in_jpeg(buf: bytes) -> set | None:
    """What a JPEG's header says but the marks. None when it cannot be read."""
    found, complete = jpegseg.walked(buf)
    if not complete:
        return None
    out: set = set()
    for seg in found:
        if seg.marker == 0xE1 and seg.data.startswith(jpegseg.XMP_NS):
            said = in_xmp(seg.data[len(jpegseg.XMP_NS):].lstrip(b"\0")
                          .decode("utf-8", "replace"))
            if said is None:
                return None
            out |= said
        elif seg.marker == 0xE1 and seg.data.startswith(b"Exif\0\0"):
            out |= _in_exif(seg.data[6:])
        else:
            out.add((seg.marker, hashlib.sha256(seg.data).hexdigest()))
    return out


def _in_exif(block: bytes) -> set:
    try:
        t = E.Tiff(block, 0)
        head = t.directory(t.first_ifd())
        parts = [("ifd0", head)]
        for tag in (E.T_EXIF_IFD, E.T_GPS_IFD):
            if isinstance(head.get(tag), int):
                parts.append((str(tag), t.directory(t.base + head[tag])))
        return {(where, tag, repr(value)) for where, held in parts
                for tag, value in held.items() if tag not in _NOT_SAID}
    except Exception:                                      # noqa: BLE001
        # Not to be made sense of: then only the same bytes are the same.
        return {("exif", hashlib.sha256(block).hexdigest())}


def lost(mine: set | None, theirs: set | None, carried=()) -> bool:
    """Does `mine` say something `theirs` does not?"""
    if mine is None or theirs is None:
        return True
    return any(one not in theirs for one in mine if one[0] not in carried)
