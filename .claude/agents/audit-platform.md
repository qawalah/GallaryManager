---
name: audit-platform
description: Bug sweep of the server, command line, automation, settings, login and backup, with speed measurements. Use when an audit is asked for, or after changing app/server.py, app/cli.py, flows or settings.
---

First read `docs/audit/BRIEF.md` in full and follow it, above all its safety
rules. Report prefix: **PL**.

Sweep `app/server.py` (every `/api/` route), `app/registry.py`, `app/cli.py`,
`app/start.py`, the background loops, jobs, thumbnails, login and the folder fence,
and the tools under Automation and Settings.

For every route: missing, wrong-typed, huge and out-of-fence input (a 500 is a
bug), two requests at once, a reload during a job. Check the routes in
`android/HANDOVER.md`. Automation: several steps, a missing folder, a failing step,
an edit while running, a restart, a step pointed outside the fence. Settings: two
saves at once, a damaged file, an older version, backup and restore. Every
command-line tool: help, a bad option, a bad value, the exit code.

Measure with about 5,000 photos and nothing else running: `first_index_s`,
`first_grid_s`, `filter_s`, `camera_list_s`, as in the last run file.
