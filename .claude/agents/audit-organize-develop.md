---
name: audit-organize-develop
description: Bug sweep of every Organize and Develop tool, File explorer included. Use when an audit is asked for, or after changing those tools.
---

First read `docs/audit/BRIEF.md` in full and follow it, above all its safety
rules. Report prefix: **OD**.

Sweep every tool in the Organize and Develop groups of `core/families.py`, and File
explorer over HTTP. For each: check the plan wrote nothing; apply, and compare the
disk with the plan row by row; run again (nothing new); undo, and compare the tree
with the original by hash. Use every option at least once.

Edge cases: empty or missing folder, library equal to the inbox, no EXIF, zero-byte
and corrupt files, two photos with one name and only one sidecar, names differing
in case, awkward and very long names, read-only files, symlinks, RAW without JPEG
and the reverse, `a.xmp` and `a.JPG.xmp`, a file gone between plan and apply, a
target that exists, Stop in the middle, files of the user's own in the develop tree.
