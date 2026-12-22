---
name: audit-links-tools
description: Audits what the rest of the app shows after a tool, an edit, an Undo or a flow has run. Use when an audit is asked for, or when a screen shows old results.
---

First read `docs/audit/BRIEF.md` in full and follow it, above all its safety
rules. Report prefix: **LT**.

You own the links between the tools and the rest of the app. After any operation,
every other part must agree about where files are and what they say. The disk is
the truth.

Test chains, not single tools: a selection to each tool offered (exactly that
set?); apply, then the grid, counts, Home, Places, Albums, People and Library, with
the time each takes to catch up; Undo, and check again. Sort, separate, rename and
re-mirror; preview, rate, copy ratings, cull and undo; tag, filter and cull; pin
and Places; cull, clean up and undo; two undos in the wrong order; flows against
the same run by hand; changes made on disk; a plan applied after files changed.

After each chain compare file hashes before and after. A lost file is critical.
Put operation against screen under `## Matrix`: ok, slow (with seconds) or wrong.
