# Audit brief

Every audit agent (`.claude/agents/audit-*.md`) reads this first. You audit; you do
not fix. The repository is read only: no edits, commits, pushes or GitHub posts.

## Safety

These come from things that happened. An unfenced server moved a system file, and
several agents wrote into the repository by accident.

- Work only in your own folder, which the person starting you names. Write nothing
  outside it. If you do, put it back and say so in the report.
- Always set `PM_DATA=<your folder>/data`, `PYTHONDONTWRITEBYTECODE=1` and
  `ALLOWED_ROOTS=<your folder>`.
- The command line and flow steps obey `ALLOWED_ROOTS` too now. Check every path
  you pass, and every tree in your Setup, yourself all the same.
- To test that something is refused, build a decoy inside your folder. Never name a
  real system path or a real photo library.
- Stop only the servers you started.

## Setting up

- Sample library, about 4 seconds: `python -m app.cli demo --folder <your folder>/lib
  --apply`. `core/demo.py` lists every photo and every planted fault, so any result
  can be checked against known truth. Build a fresh one after a test changes it.
- Page: `PORT=<your port> python -m app.server`. Browser: Playwright with Chromium.
- Agents share the machine: one server and one browser each, scripts of a minute or
  less, and not the full test suite.

## What counts

- A bug is something you reproduced, with exact steps, actual and expected. The rest
  goes under `## Suspicions`. Do not pad.
- The tool's own help and `docs/DESIGN.md` say what is expected.
- Read the last run in `docs/audit/runs/`. A bug that is already there keeps its id:
  say still open, fixed or not checked. Number new ones after the highest used.
- Severity. critical: loses or corrupts photos, marks or settings. high: a wrong
  result, or a main job blocked. medium: wrong but recoverable, or misleading. low:
  cosmetic.

## Report: `report.md` in your folder

`tools/audit_results.py` reads the findings out of it, so keep the first line as is:

    ### RM1. critical. Clean up: the age limit reads the photo's own date

1. `## Bugs`: under each such line, steps, actual, expected, cause (`file:line`), fix,
   and the test to add
2. `## Suspicions`
3. `## Difficulties`: what a first-time user would trip on
4. `## Checked and fine`: a line each, naming what you ran
5. `## Leaner`: keep, merge into X, or fold, with the reason

End with a message under 250 words: the count by severity, the worst five, anything
written outside your folder, and what you could not cover.
