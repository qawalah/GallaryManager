---
name: audit-review-maintain
description: Bug sweep of every Cull, Overview and Maintain tool, the only ones that really delete. Use when an audit is asked for, or after changing cull, duplicates, clean up, delete, history or undo.
---

First read `docs/audit/BRIEF.md` in full and follow it, above all its safety
rules. Report prefix: **RM**.

Sweep every tool in the Cull, Overview and Maintain groups, with Undo and Clear the history.
These are the only tools that really delete, so safety comes first: try hard to
make one delete something it should not, using throwaway copies.

For each writer: plan writes nothing; apply matches the plan; rerun; undo restores
the tree by hash. For each report: work out the right answer from `core/demo.py`
and compare.

Edge cases: photos dated years ago but culled just now, skipped folders, with and
without `#recycle`, a pile inside a pile, two photos with one file name in different
years, half of a bracket or of a RAW and JPEG pair, rating only in the sidecar, hard
links and symlinks, zero-byte files, a file arriving after the list was made, undo
twice, wrong option values on the command line.
