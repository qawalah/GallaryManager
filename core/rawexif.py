"""EXIF out of the files that are not a JPEG or a HEIC: RAW, TIFF, PNG and WebP.

A RAW used to say nothing about itself here, so it was paired with its photo by
name alone. Names start again every ten thousand frames, and "it may belong to"
is not enough to move a file on, so RAWs were left behind by every tidy-up of a
few photos. Most RAW files ARE a TIFF, which `core/exif.py` already reads: what
is here is where each maker keeps it.

    ARW, NEF, CR2, DNG, PEF, SRW, ORF, TIFF   the file itself is the TIFF block
    RW2                 a TIFF with its own number, and a whole JPEG inside that
                        holds the EXIF of older bodies
    RAF                 a JPEG inside, at an address near the front
    CR3                 boxes like a HEIC's, with one small TIFF per directory
    PNG, WebP           a chunk of its own, sometimes after the picture

Only ever read. A RAW is the negative and nothing here opens one to write.
"""

from __future__ import annotations

import os
import struct

from . import heif, jpegseg
from .exif import T_EXIF_IFD, T_GPS_IFD, Tiff

# The number after the byte order: a TIFF, a Panasonic RW2, an Olympus ORF.
MAGIC = {0x2A, 0x55, 0x4F52, 0x5352}
JPEG_INSIDE = 0x002E          # RW2: a JPEG with the EXIF of the frame
CHUNKS = 5000                 # a PNG with more pieces than this is not read on


class _OnDisk(Tiff):
    """A TIFF block as large as the file: what is past the bytes already read
    comes from the disk, a few bytes at a time."""

    def __init__(self, path: str, head: bytes, size: int):
        super().__init__(head, 0)
        self.path, self.size = path, size

    def take(self, off: int, size: int) -> bytes:
        if off < 0 or off + size <= len(self.buf):
            return super().take(off, size)
        return heif._read_at(self.path, off, size)


class _Cr3(Tiff):
    """Canon's CR3 keeps each directory in a small TIFF block of its own."""

    def __init__(self, buf: bytes, base: int, parts: dict):
        super().__init__(buf, base)
        self.parts = parts                        # {tag of the pointer: Tiff}

    def directory(self, ifd, wanted=None):
        for tag, part in self.parts.items():
            if ifd == self.base + self._sign(tag):
                return part.directory(part.first_ifd(), wanted)
        out = super().directory(ifd, wanted)
        for tag in self.parts:
            if wanted is None or tag in wanted:
                out[tag] = self._sign(tag)
        return out

    def _sign(self, tag: int) -> int:
        """An address no real directory has, which stands for that part."""
        return self.size + tag


def block(path: str, buf: bytes) -> Tiff | None:
    """The TIFF block of this file, or None. `buf` is its front, already read."""
    try:
        if buf[:15] == b"FUJIFILMCCD-RAW":
            offset, length = struct.unpack_from(">II", buf, 84)
            return _in_jpeg(path, offset, length)
        if buf[4:12] == b"ftypcrx ":
            return _cr3(buf)
        if buf[:8] == b"\x89PNG\r\n\x1a\n":
            return _bare(_chunk(path, 8, b"eXIf", ">", True))
        if buf[:4] == b"RIFF" and buf[8:12] == b"WEBP":
            return _bare(_chunk(path, 12, b"EXIF", "<", False))
        if buf[:2] in (b"II", b"MM") and len(buf) >= 8:
            tiff = _OnDisk(path, buf, os.path.getsize(path))
            number = tiff.u16(2)
            if number not in MAGIC:
                return None
            return (number == 0x55 and _panasonic(path, tiff)) or tiff
    except (OSError, struct.error, ValueError, IndexError):
        return None
    return None


def _bare(data: bytes) -> Tiff | None:
    """A TIFF block on its own, with or without the "Exif" a JPEG puts first."""
    if data[:6] == b"Exif\0\0":
        data = data[6:]
    return Tiff(data, 0) if len(data) >= 8 else None


def _in_jpeg(path: str, offset: int, length: int) -> Tiff | None:
    """The EXIF of a whole JPEG kept inside another file."""
    if offset <= 0 or length <= 0:
        return None
    got = heif._read_at(path, offset, min(length, jpegseg.HEADER_BYTES))
    for seg in jpegseg.segments(got):
        if seg.marker == 0xE1 and seg.data[:4] == b"Exif" and len(seg.data) >= 14:
            return Tiff(seg.data, 6)
    return None


def _panasonic(path: str, tiff: Tiff) -> Tiff | None:
    ifd = tiff.first_ifd()
    for n in range(min(tiff.u16(ifd), 4096)):
        entry = ifd + 2 + n * 12
        if tiff.u16(entry) == JPEG_INSIDE:
            return _in_jpeg(path, tiff.u32(entry + 8), tiff.u32(entry + 4))
    return None


def _cr3(buf: bytes) -> Tiff | None:
    found = {}
    for name in (b"CMT1", b"CMT2", b"CMT4"):
        at = buf.find(name)
        if at >= 4 and buf[at + 4:at + 6] in (b"II", b"MM"):
            end = at - 4 + struct.unpack_from(">I", buf, at - 4)[0]
            found[name] = Tiff(buf[at + 4:end], 0)
    if b"CMT1" not in found:
        return None
    parts = {tag: found[name] for name, tag in
             ((b"CMT2", T_EXIF_IFD), (b"CMT4", T_GPS_IFD)) if name in found}
    return _Cr3(found[b"CMT1"].buf, 0, parts)


def _chunk(path: str, at: int, wanted: bytes, end: str, png: bool) -> bytes:
    """One named chunk of a PNG or a WebP, by walking from chunk to chunk."""
    with open(path, "rb") as fh:
        for _n in range(CHUNKS):
            fh.seek(at)
            head = fh.read(8)
            if len(head) < 8:
                break
            if png:
                size, name = struct.unpack(end + "I4s", head)
            else:
                name, size = struct.unpack(end + "4sI", head)
            if name == wanted:
                return fh.read(min(size, jpegseg.MAX_HEADER_BYTES))
            at += 8 + size + (4 if png else size % 2)
    return b""
