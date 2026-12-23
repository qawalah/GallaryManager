---
name: audit-links-browse
description: Audits the hand-overs between screens: filters, albums, places, people, viewer, Search and Back. Use when an audit is asked for, or when a link between screens seems to break.
---

First read `docs/audit/BRIEF.md` in full and follow it, above all its safety
rules. Report prefix: **LB**.

You own the links between screens. Every hand-over must keep the photos, filter,
sort, position and selection the person had, and the numbers must agree on both
sides. Work out the right answer from `core/demo.py` `shots()`; never only compare
the app with itself.

List every hand-over in `app/web/library/js/*` and `app/web/page/script.js` as a
matrix, from, to, and what should carry over. Then test every cell:

- each filter alone and combined, then open a photo, next and previous, close,
  Back, Forward, reload
- Places, Albums, People, Home cards, charts and folder board to Photos; Search to
  Photos and back; Folders view and Timeline, each with a filter on
- the same links pressed while standing in a folder, an album and a filter: state
  left over from the last screen was the main cause of trouble
- a selection kept across a change of filter; Select all past the loaded page
- a photo rated, tagged, renamed or deleted so it no longer matches
- names with an apostrophe, &, accents and Arabic; fast navigation

Put the matrix under `## Matrix`. Failing cells are bugs.
