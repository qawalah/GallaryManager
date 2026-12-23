"""The .xmp beside a photo: how anything is recorded about a file we will not open.

A RAW is a negative. This app never opens one for writing, so everything it has
to say about a RAW - a rating, a location, a corrected capture time - goes in a
small XML file beside it. Every tool that matters (Lightroom, darktable, Synology
Photos) already reads these.

The one thing worth being careful about is that a sidecar holds SEVERAL things at
once. Writing a location must not wipe a rating written last week, so every write
here reads whatever is already on file and rewrites the union.

Kept in its own module because both the reader and the writer need it, and having
the reader import the writer would tie a knot in the imports for no reason.
"""

from __future__ import annotations

from . import meter
from .replace import one_at_a_time, write_over

import codecs
import datetime as dt
import os
import re
from xml.etree import ElementTree

ATTRS = ("exif:GPSLatitude", "exif:GPSLongitude", "exif:GPSVersionID",
         "exif:DateTimeOriginal", "xmp:Rating", "xmp:Label")


def sidecar_path(image_path: str) -> str:
    return os.path.splitext(image_path)[0] + ".xmp"


# ------------------------------------------------- "is there one?" asked once
#
# THIS QUESTION WAS ASKED TWELVE TIMES PER PHOTOGRAPH.
#
# Not by one caller - by seven, none of which knew about the others: the
# signature asks, the capture time asks, the rating asks, the label asks, the
# tags ask, the coordinates ask. Each ask is two `isfile` calls (`.xmp` and
# `.XMP`), so reading one photograph cost twenty-four stats on a file that in
# most libraries does not exist. Across eighty thousand photographs on a NAS
# that is minutes of asking the filesystem the same thing.
#
# The folder already knows. One listing answers it for every photograph in that
# folder, for every one of the seven callers, with no further syscalls at all -
# and the listing is thrown away the moment the folder's own date moves, which
# is exactly when a sidecar could have been created or deleted. A sidecar that
# is merely EDITED does not move the folder's date, and does not need to: this
# answers what the file is called, and `facts.signature` stats the sidecar
# itself to see what it says.
#
# `forget()` is the belt to that braces, called by the writer below, for the
# filesystem whose directory clock is too coarse to notice two changes in the
# same tick.
_FOLDERS: dict = {}
_KEEP_FOLDERS = 64


def forget(folder: str = "") -> None:
    """Drop what a folder was listed as. All of them when nothing is named."""
    if folder:
        _FOLDERS.pop(os.path.normcase(os.path.abspath(folder)), None)
    else:
        _FOLDERS.clear()


def _names_in(folder: str) -> dict | None:
    """{lower-cased name: the name as the disk spells it}, or None if unreadable."""
    from . import steady
    key = os.path.normcase(os.path.abspath(folder))
    hit = _FOLDERS.get(key)
    # The caller holding this file still has just stat'd it and is asking its
    # dozen questions. The folder is not listed again inside that.
    if hit is not None and steady.folder_held(folder):
        return hit[1]
    try:
        stamp = os.stat(folder).st_mtime_ns
    except OSError:
        _FOLDERS.pop(key, None)
        return None
    if hit is not None and hit[0] == stamp:
        return hit[1]
    try:
        names = {n.lower(): n for n in os.listdir(folder)}
    except OSError:
        return None
    if len(_FOLDERS) >= _KEEP_FOLDERS:
        # A pass walks a tree folder by folder, so the one it has just left is
        # the one it is least likely to want again.
        _FOLDERS.pop(next(iter(_FOLDERS)), None)
    _FOLDERS[key] = (stamp, names)
    return names


def beside(image_path: str) -> str | None:
    """The sidecar for this photo, if one exists. Case as the disk has it."""
    folder, name = os.path.split(image_path)
    stem = os.path.splitext(name)[0]
    names = _names_in(folder or ".")
    if names is None:
        # The folder could not be listed. Ask the file directly, as before -
        # being unable to list a folder is not a reason to say there is no
        # sidecar in it.
        base = os.path.splitext(image_path)[0]
        for ext in (".xmp", ".XMP"):
            p = base + ext
            if p != image_path and os.path.isfile(p):
                return p
        return None
    want = (stem + ".xmp").lower()
    there = names.get(want)
    if there is None or there == name:
        return None
    return os.path.join(folder, there)


def dms_text(value: float, positive: str, negative: str) -> str:
    """XMP writes a coordinate as "25,17.12300N", not as a decimal."""
    # Rounded as one number, so 59.999999 minutes is the next degree, not "60".
    degrees, rest = divmod(round(abs(value) * 60 * 100_000), 60 * 100_000)
    return f"{degrees},{rest / 100_000:.5f}{negative if value < 0 else positive}"


def _spelt(name: str, text: str) -> str:
    """A pattern for this property under every prefix the document gives it.

    XMP is matched by namespace, not by prefix: an older program writes the same
    rating as `xap:Rating`, and adding a second `xmp:Rating` beside it is one
    attribute twice, which no reader can parse.
    """
    prefix, _, local = name.partition(":")
    uri = NAMESPACES.get(prefix, "")
    known = {prefix}
    if uri:
        known.update(re.findall(
            rf"""xmlns:([\w.-]+)\s*=\s*["']{re.escape(uri)}["']""", text or ""))
    return (r"(?<![\w.:-])(?:" + "|".join(re.escape(k) for k in sorted(known))
            + "):" + local)


def values_in(text: str, names=ATTRS) -> dict:
    """What a piece of XMP says, whether it is a sidecar or a JPEG's own packet.

    Separate from `read` because the two callers hold the same XML for different
    reasons: a .xmp is a file, and the packet inside a JPEG is a string spliced
    out of the picture. One parser, so a label written into a photograph is read
    back by exactly the code that reads it out of a sidecar.
    """
    out = {}
    text = _bare(text or "")
    for name in names:
        spelt = _spelt(name, text)
        m = re.search(rf"""{spelt}\s*=\s*(["'])(.*?)\1""", text or "", re.S)
        if m:
            out[name] = _plain(m.group(2).strip())
            continue                    # some writers use elements, not attributes
        m = re.search(rf"<{spelt}(?:\s[^>]*)?>([^<]*)</", text or "")
        if m:
            out[name] = _plain(m.group(1).strip())
        elif re.search(rf"<{spelt}\s*/>", text or ""):
            out[name] = ""
    return out


_COMMENT = re.compile(r"<!--.*?-->", re.S)
_CDATA = re.compile(r"<!\[CDATA\[(.*?)\]\]>", re.S)


def _bare(text: str) -> str:
    """This XML as it reads: no comments, and CDATA as the text it stands for."""
    if "<!" not in text:
        return text
    return _CDATA.sub(lambda m: _escape(m.group(1)), _COMMENT.sub("", text))


def _hidden(text: str) -> tuple:
    """The same with its comments put aside, so no value is written into one."""
    kept: list = []

    def away(m):
        kept.append(m.group(0))
        return f"\ue000{len(kept) - 1}\ue001"
    return (_COMMENT.sub(away, text) if "<!--" in text else text), kept


def _shown(text: str, kept: list) -> str:
    for n, one in enumerate(kept):
        text = text.replace(f"\ue000{n}\ue001", one)
    return text


def _reads(text: str) -> bool:
    """Can a strict reader make sense of this?"""
    if "<!DOCTYPE" in text or "<!ENTITY" in text:
        return False
    try:
        ElementTree.fromstring(re.sub(r"^\s*<\?xml[^>]*\?>", "",
                                      text.lstrip("\ufeff")).strip("\0 \r\n\t"))
        return True
    except (ElementTree.ParseError, ValueError):
        return False


def sound(was: str, now: str) -> str:
    """`now`, unless it broke a document that could be read before. Other
    programs refuse the whole of a file with one mistake in it: its crop, its
    tags and its stars at once."""
    if now != was and _reads(was) and not _reads(now):
        raise ValueError("its XMP is written in a way this app cannot add to, so "
                         "nothing was changed")
    return now


_SAYS = re.compile(rb"""<\?xml[^>]*?encoding\s*=\s*["']([\w.-]+)["']""")


def _encoding(raw: bytes) -> str:
    """How this sidecar is written, or "" when nothing says and it is not UTF-8."""
    if raw.startswith(codecs.BOM_UTF16_LE) or raw[:4].endswith(b"\0") and raw[:1] == b"<":
        return "utf-16-le"
    if raw.startswith(codecs.BOM_UTF16_BE) or raw[:2] == b"\0<":
        return "utf-16-be"
    said = _SAYS.search(raw[:200])
    for name in ("utf-8", said.group(1).decode("ascii") if said else ""):
        try:
            raw.decode(name)
            return name
        except (LookupError, UnicodeDecodeError):
            continue
    return ""


def text_of(path: str) -> str:
    """What a sidecar holds, for reading only. Raises OSError."""
    with open(path, "rb") as fh:
        raw = fh.read()
    return raw.decode(_encoding(raw) or "utf-8", "replace")


def read(image_path: str) -> dict:
    """Whatever a sidecar beside this photo already says. Empty when there is none."""
    path = beside(image_path)
    if not path:
        return {}
    try:
        text = text_of(path)
    except OSError:
        return {}
    meter.read(len(text))
    return values_in(text)


NAMESPACES = {
    "exif": "http://ns.adobe.com/exif/1.0/",
    "xmp": "http://ns.adobe.com/xap/1.0/",
    "dc": "http://purl.org/dc/elements/1.1/",
    "lr": "http://ns.adobe.com/lightroom/1.0/",
    "photoshop": "http://ns.adobe.com/photoshop/1.0/",
}

TEMPLATE = """<?xpacket begin="\ufeff" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/">
 <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
  <rdf:Description rdf:about=""
    xmlns:exif="http://ns.adobe.com/exif/1.0/"
    xmlns:xmp="http://ns.adobe.com/xap/1.0/"
    xmlns:dc="http://purl.org/dc/elements/1.1/"{body}>
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>
<?xpacket end="w"?>
"""

# A ">" may stand inside a value, so the tag ends at the first one outside quotes.
_DESCRIPTION = re.compile(
    r"""<rdf:Description\b(?:[^>"']|"[^"]*"|'[^']*')*?(/?)>""", re.S)

# WHAT THIS APP USED TO WRITE. The template closed its tag before the values, so
# a new sidecar held them as loose text after it. This app read them back happily,
# because it looks for `name="value"` anywhere; every program that reads XML saw
# an unrated photograph. `mend` moves them into the tag.
_LOOSE = re.compile(
    r'(<rdf:Description\b[^>]*?)>((?:[ \t]*[\r\n]+[ \t]*(?:exif|xmp):\w+="[^"\n]*"'
    r'[ \t]*)+)(?=\s*<)', re.S)


def mend(text: str) -> str:
    """This sidecar with any values left outside the tag put inside it.

    Only the one shape this app wrote is touched; any other text comes back as
    it was. A value already inside the tag wins: it can only be the later one.
    """
    def inside(m):
        head = m.group(1)
        added = ""
        for name, value in re.findall(r'((?:exif|xmp):\w+)="([^"\n]*)"', m.group(2)):
            if not re.search(rf"\s{re.escape(name)}\s*=", head):
                # It was written unescaped, so R&B is on file as it was typed.
                value = re.sub(r"&(?!(?:amp|lt|gt|quot|apos|#\w+);)", "&amp;", value)
                added += f'\n    {name}="{value.replace("<", "&lt;")}"'
        return head + added + ">"
    return _LOOSE.sub(inside, text or "")


def _on_file(path: str) -> tuple:
    """(the sidecar's text, to be edited, and how it is encoded). One that cannot
    be read raises: a fresh one written over it would lose whatever it holds. An
    empty one holds nothing, so it starts again from the template."""
    with open(path, "rb") as fh:
        raw = fh.read()
    if not raw.strip(b"\xef\xbb\xbf\xff\xfe \t\r\n\0"):
        return TEMPLATE.format(body=""), "utf-8"
    how = _encoding(raw)
    if not how:
        raise _cannot(path)
    return raw.decode(how), how


def _cannot(path: str) -> ValueError:
    return ValueError(f"{os.path.basename(path)} is not a sidecar this app can "
                      f"edit, so nothing was written. Rename or remove it, then "
                      f"try again")


def _put(path: str, text: str, image_path: str, how: str = "utf-8") -> None:
    """The whole sidecar in one step: written beside, then swapped in.

    Opened for writing in place, a full disk cut it short, and what was lost was
    whatever Lightroom had put in it."""
    from . import perms
    was = perms.stat_of(path) if os.path.exists(path) else None
    acl = perms.xattrs_of(path) if was else None
    # In the encoding it came in, with the line ends it had. A letter that
    # encoding has no room for is written the way XML writes any letter.
    write_over(path, text.encode(how, "xmlcharrefreplace"), ".sidetmp")
    # The folder listing above is keyed on the folder's own date, and a sidecar
    # created here moves it - but a filesystem whose directory clock is coarse
    # can land two changes in one tick, so the writer says so directly rather
    # than trusting the clock.
    forget(os.path.dirname(path))
    # A new sidecar takes after its photograph. A root-owned .xmp beside your RAW
    # is a rating that quietly does not exist to Lightroom, to Drive, to anything
    # that reads the library as you rather than as this app.
    if was is None:
        perms.like(path, image_path)
    else:
        perms.restore(path, was, acl)


@one_at_a_time
def write(image_path: str, **attrs) -> str:
    """Merge these attributes into the sidecar, keeping everything else it holds.

    That sentence used to be false, and the way it was false is the worst kind:
    the file was REBUILT from the six attributes this app happens to know about,
    so writing a rating onto a photo whose sidecar came from Lightroom threw away
    its keywords, its label, its crop and its develop settings. Nothing said a
    word, and the loss only shows up the next time that photo is opened in the
    program that wrote them.

    So an existing sidecar is now EDITED: each value is replaced where it already
    sits, anything new is inserted into the rdf:Description, and every other byte
    of the document is left exactly as it was. Only a sidecar that does not exist
    yet is written from the template.
    """
    wanted = {k: v for k, v in attrs.items() if v is not None}
    path = beside(image_path)
    if not path:
        body = "".join(f'\n    {k}="{_escape(v)}"' for k, v in sorted(wanted.items()))
        text = TEMPLATE.format(body=body)
        path, how = sidecar_path(image_path), "utf-8"
    else:
        text, how = _on_file(path)
        text = sound(text, merge(mend(text), wanted))
    # `merge` leaves a document it cannot place a value in as it was. Saying
    # "saved" after that is how a rating vanished without a word.
    said = values_in(text, tuple(wanted))
    if any(said.get(k) != _plain(_escape(v)).strip() for k, v in wanted.items()):
        raise _cannot(path)
    _put(path, text, image_path, how)
    return path


@one_at_a_time
def drop(image_path: str, prefix: str) -> int:
    """Take every attribute starting with `prefix` out of the sidecar.

    The removal counterpart of `write`, and edited the same way: only the named
    attributes go, and every other byte - keywords, label, crop, develop
    settings - is left exactly where it was. A sidecar that does not exist is
    not created just to have nothing removed from it.

    Returns how many were removed, so "it had no location" and "the location is
    gone" are different answers.
    """
    path = beside(image_path)
    if not path or not prefix:
        return 0
    if not without(text_of(path), prefix)[1]:
        return 0
    text, how = _on_file(path)
    new, total = without(mend(text), prefix)
    if total:
        _put(path, sound(text, new), image_path, how)
    return total


def without(text: str, prefix: str) -> tuple:
    """(this XMP with every property starting `prefix` gone, how many went)."""
    name = _spelt(prefix, text) + r"[\w.-]*"
    attr = re.compile(r"\s+" + name + r"""\s*=\s*(?:"[^"]*"|'[^']*')""")
    elem = re.compile(r"\s*<(" + name + r")\b[^>]*>.*?</\1>", re.S)
    lone = re.compile(r"\s*<" + name + r"\b[^>]*/>")
    new, kept = _hidden(text)
    new, n1 = attr.subn("", new)
    new, n3 = lone.subn("", new)
    new, n2 = elem.subn("", new)
    return _shown(new, kept), n1 + n2 + n3


def merge(text: str, values: dict) -> str:
    """Put these attributes into a piece of XMP, leaving everything else alone."""
    text, kept = _hidden(text)
    return _shown(_merged(text, values), kept)


def _merged(text: str, values: dict) -> str:
    missing = {}
    for name, value in values.items():
        value = _escape(value)
        spelt = _spelt(name, text)
        attr = re.compile(rf"""({spelt}\s*=\s*(["']))(.*?)(\2)""", re.S)
        if attr.search(text):
            quoted = value.replace("'", "&apos;")
            text = attr.sub(lambda m: m.group(1) + (
                quoted if m.group(2) == "'" else value) + m.group(4), text, count=1)
            continue
        element = re.compile(rf"(<{spelt}(?:\s[^>]*)?>)([^<]*)(</)")
        if element.search(text):
            text = element.sub(lambda m: m.group(1) + value + m.group(3), text, count=1)
            continue
        empty = re.compile(rf"<({spelt})\s*/>")
        if empty.search(text):
            text = empty.sub(lambda m: f"<{m.group(1)}>{value}</{m.group(1)}>",
                             text, count=1)
            continue
        missing[name] = value
    if not missing:
        return text

    m = _DESCRIPTION.search(text)
    if not m:
        # Not a shape this understands. Appending would produce something no
        # reader can parse, so the safe answer is to leave the file alone and
        # let the caller's value be the one that is lost, not the file.
        return text
    added = "".join(f'\n    {k}="{v}"' for k, v in sorted(missing.items()))
    head = m.group(0)
    for prefix in sorted({k.split(":")[0] for k in missing}):
        if prefix in NAMESPACES and f"xmlns:{prefix}=" not in head:
            added = f'\n    xmlns:{prefix}="{NAMESPACES[prefix]}"' + added
    closing = "/>" if m.group(1) else ">"
    return text[:m.start()] + head[:-len(closing)] + added + closing + text[m.end():]


def _plain(text: str) -> str:
    """The value as it was typed: XML's escapes undone, once, and nothing else."""
    return _ESCAPES.sub(_one_escape, text)


_NAMED = {"quot": '"', "apos": "'", "lt": "<", "gt": ">", "amp": "&"}
_ESCAPES = re.compile(r"&(?:(quot|apos|lt|gt|amp)|#(\d{1,7})|#[xX]([0-9a-fA-F]{1,6}));")


def _one_escape(m) -> str:
    if m.group(1):
        return _NAMED[m.group(1)]
    try:
        return chr(int(m.group(2)) if m.group(2) else int(m.group(3), 16))
    except (ValueError, OverflowError):
        return m.group(0)


# Characters XML cannot hold at all. One of them in a tag and no other program
# could read anything in the packet, the crop included.
_CONTROL = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f]")


def _escape(value) -> str:
    text = _CONTROL.sub("", str(value)).replace("&", "&amp;").replace("<", "&lt;")
    return text.replace(">", "&gt;").replace('"', "&quot;")


def _bag_in(text: str):
    """The plain keyword list in this XMP, whatever its prefix, or None."""
    return re.search(rf"<({_spelt('dc:subject', text)})\b[^>]*?(?:/>|>(.*?)</\1>)",
                     text, re.S)


def subject_block(keywords) -> str:
    """A dc:subject bag, as every program that reads keywords expects it."""
    items = "".join(f"\n     <rdf:li>{_escape(k)}</rdf:li>" for k in keywords)
    return f"<dc:subject>\n    <rdf:Bag>{items}\n    </rdf:Bag>\n   </dc:subject>"


_LEVELS = re.compile(
    r"\s*<((?:\w+:)?hierarchicalSubject)\b[^>]*?(?:/>|>(.*?)</\1>)", re.S | re.I)
_LI = re.compile(r"<(?:\w+:)?li\b[^>]*>(.*?)</(?:\w+:)?li>", re.S | re.I)


def keyword_lists(text: str) -> tuple:
    """(the plain keywords, the ones kept as a hierarchy), as two lists.

    Lightroom writes both, and they are not one list: "Travel|Italy|Rome" belongs
    in the second only. As one, it could not be removed, and any tag edit copied
    it into the plain list as if it were a word.
    """
    def items(found):
        return [w for w in (_plain(re.sub(r"<[^>]+>", "", i)).strip()
                            for i in _LI.findall(found or "")) if w]
    text = _bare(text or "")
    flat, levels = _bag_in(text), _LEVELS.search(text)
    return (items(flat.group(2)) if flat else [],
            items(levels.group(2)) if levels else [])


def sorted_words(text: str, keywords, added=()) -> tuple:
    """These keywords as the two lists above, for writing into this document."""
    was_flat, was_levels = ({w.lower() for w in part} for part in keyword_lists(text))
    new = {str(k).lower() for k in added}
    flat, levels = [], []
    for word in keywords:
        low = word.lower()
        nested = low in was_levels or ("|" in word and low not in was_flat | new)
        if nested:
            levels.append(word)
        if not nested or low in was_flat | new:
            flat.append(word)
    return flat, levels


def with_levels(text: str, levels) -> str:
    """The hierarchical list replaced by this one. Left as it is when it says
    the same already."""
    if [w.lower() for w in keyword_lists(text)[1]] == [w.lower() for w in levels]:
        return text
    block = ""
    if levels:
        items = "".join(f"<rdf:li>{_escape(w)}</rdf:li>" for w in levels)
        block = (f'<lr:hierarchicalSubject xmlns:lr="{NAMESPACES["lr"]}">'
                 f"<rdf:Bag>{items}</rdf:Bag></lr:hierarchicalSubject>")
    if _LEVELS.search(text):
        return _LEVELS.sub(lambda _m: block, text, count=1)
    at = _bag_in(text)                    # there is one: the plain list goes first
    return text[:at.end()] + block + text[at.end():] if at else text


def with_keywords(text: str, keywords, added=()) -> str:
    """This XMP carrying these keywords. ValueError when it has no place for them."""
    text, kept = _hidden(text)
    flat, levels = sorted_words(text, keywords, added)
    block = subject_block(flat)
    at = _bag_in(text)
    if at:
        # Under whatever prefix it had: the block says what its own means.
        if at.group(1) != "dc:subject":
            block = block.replace("<dc:subject>",
                                  f'<dc:subject xmlns:dc="{NAMESPACES["dc"]}">')
        text = text[:at.start()] + block + text[at.end():]
    else:
        m = _DESCRIPTION.search(text)
        if not m:
            raise ValueError("this XMP has no place for tags")
        head = m.group(0)
        if "xmlns:dc=" not in head:
            head = head[:-len("/>" if m.group(1) else ">")] \
                + f'\n    xmlns:dc="{NAMESPACES["dc"]}"' \
                + ("/>" if m.group(1) else ">")
        if m.group(1):
            # A self-closing description holds attributes only, so it has to be
            # opened up before an element can go inside it.
            head = head[:-2].rstrip() + ">"
            text = (text[:m.start()] + head + f"\n   {block}\n  </rdf:Description>"
                    + text[m.end():])
        else:
            text = text[:m.start()] + head + f"\n   {block}" + text[m.end():]
    return _shown(with_levels(text, levels), kept)


@one_at_a_time
def set_keywords(image_path: str, keywords, added=()) -> str:
    """Write this keyword list into the sidecar, touching nothing else.

    Same rule as `write`: an existing document is edited, never rebuilt. A
    keyword list is the one thing here most likely to be sitting in a file
    somebody's cataloguing program also cares about.
    """
    keywords = [str(k).strip() for k in keywords if str(k).strip()]
    path = beside(image_path)
    if not path:
        text, how = TEMPLATE.format(body=""), "utf-8"
        path = sidecar_path(image_path)
    else:
        text, how = _on_file(path)

    try:
        new = with_keywords(mend(text), keywords, added)
    except ValueError:
        raise _cannot(path) from None
    _put(path, sound(text, new), image_path, how)
    return path


def read_datetime(image_path: str):
    """A corrected capture time from a sidecar, or None.

    This is how a RAW gets its clock fixed. Correcting the JPEGs of a shoot and
    leaving the RAWs on the old clock would break every pair in it at once - a RAW
    is tied to its JPEG by capture time - and the breakage would surface much
    later, as RAWs that look orphaned, in a task with nothing to do with clocks.
    """
    raw = read(image_path).get("exif:DateTimeOriginal")
    if not raw:
        return None
    text = str(raw).strip().replace("T", " ")[:19]
    for form in ("%Y-%m-%d %H:%M:%S", "%Y:%m:%d %H:%M:%S"):
        try:
            return dt.datetime.strptime(text, form)
        except ValueError:
            continue
    return None
