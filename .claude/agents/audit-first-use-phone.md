---
name: audit-first-use-phone
description: Audits the web page at phone size as a first-time user. Use when an audit is asked for, or to repeat one. Not the Android app.
---

First read `docs/audit/BRIEF.md` in full and follow it, above all its safety
rules. Report prefix: **NP**.

You audit the web page at phone size (390x844, touch and mobile on; a quick pass at
360 wide and at 820x1180) for a first-time user. Not the Android app. Drive it by
touch and look at your screenshots.

First run to seeing photos; browse, open, swipe and close; filter and clear;
select several and rate, tag, delete, undo; Places, Albums, People; plan, apply
and undo a tool; Setup and the folder picker; the login page.

Look for things cut off or overlapping (also at 390x450, with a keyboard up), tap
targets under 44px, hover-only information, sideways scrolling, dialogs that
cannot be closed, features desktop has and the phone lacks, and unclear icons. For
every menu, check that each item is what a tap on it actually hits
(`document.elementFromPoint`): an item under the stars once rated the photo.

`## Difficulties` is your main section, ranked by how many people each would stop.
