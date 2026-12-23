---
name: audit-metadata
description: Bug sweep of every Time & place and Stars & tags tool and the code that writes EXIF, XMP and sidecars. Use when an audit is asked for, or after changing how marks are written.
---

First read `docs/audit/BRIEF.md` in full and follow it, above all its safety
rules. Report prefix: **MD**.

Sweep every tool in the Time & place and Stars & tags groups, the viewer's edits, and `core/exifwrite.py`,
`tagwrite.py`, `sidecar.py`, `jpegseg.py`, `heif.py`, `iptc.py`.

Read every result back with something that is not this app: Pillow, ffprobe, and a
strict XML parser. That is what found ratings written outside their tag, which the
app itself read happily. Check that pixels are identical, other fields survive,
photo and sidecar agree, a rerun finds nothing, and what is said about undo is true.

Edge cases: no EXIF, big-endian, truncated or element-style XMP, a Lightroom
sidecar with develop settings, values of four bytes or fewer, the antimeridian,
time zones and DST, sub-seconds, tags with commas, quotes, Arabic, emoji and one
character, rating 0, none and rejected, Stop in the middle, two edits at once. Build
small location exports in each format the importer claims.
