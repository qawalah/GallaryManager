# Audits

| | |
|---|---|
| [`../AUDIT.md`](../AUDIT.md) | The December 2026 audit in short: read this first |
| `2026-12-22/` | Its eight full reports |
| `2026-12-22-second/` | The second sweep, by six agents: ids such as L2B1 |
| `runs/*.json` | Results as data, one file a run, for comparing |
| `compare.html` | The comparison page, also a [private Claude artifact](https://claude.ai/artifact/UzMKRPf6FPrzepjWRRDEeG) |
| `BRIEF.md` | The rules every audit agent follows |
| `../../.claude/agents/audit-*.md` | The eight agent profiles |

## Compare two runs

    python tools/audit_results.py compare 2026-12-22-baseline 2026-12-22-after-sample-fix

## Audit again

1. Ask Claude Code to "run the audit agents", or one by name. Give each its own
   scratch folder and port.
2. Reproduce the critical and high findings a second time before believing them.
3. Put the reports in `docs/audit/<date>/`.
4. `python tools/audit_results.py extract docs/audit/<date>` lists the findings, and
   `measure` gives the sizes. Start `runs/<date>-<name>.json` from the last run and
   set each finding's `status`: `open`, `fixed` or `unchecked`. Unchecked is not
   fixed. Two findings that are one bug share a `same_as`. `rechecked` marks one that
   was reproduced twice.
5. Add the run's name to `runs/index.json`, oldest first. Publish `compare.html` (as
   `index.html`) and `runs/` to the artifact again. To see it here instead, run
   `python -m http.server` in `docs/audit` and open `compare.html`.
6. `python -m unittest tests.test_audit_results` checks the files.
