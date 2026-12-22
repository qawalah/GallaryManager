# Platform audit (server, CLI, flows, settings, setup tools)

Scripts to repeat everything are beside this file (`t*.py`, `b*.py`, `perf.py`, `cli2.sh`; `sv.py`/`h.py` are helpers; `fresh.sh` rebuilds the sample). From 12:47 on, every server ran with `ALLOWED_ROOTS` = this folder or narrower.

Counts: 2 critical, 9 high, 11 medium, 9 low.

## Bugs

### PL1 - critical - Sample library - Remove deletes the person's own photos for good
Steps: library = a folder with 3 own photos. Sample library, Sample folder = that same folder, Build, then Remove (server API and CLI both reproduced).
Actual: Build is accepted inside (or as) the configured library, with one note ("There is already something in that folder... Nothing in it is overwritten"). Remove then `shutil.rmtree`s the whole folder: own photos gone, no Recycle Bin, and it says "Nothing of yours was in it." Same with any folder that already held a file (`a.txt` lost), and by the same code for photos added to the sample later.
Expected: help says "outside the library" and "Remove deletes only a sample this app built".
Cause: `app/tasks/demo.py` plan (no library/non-empty check); `core/demo.py:841`.
Fix: refuse to build in a non-empty folder without the marker, or in/above/below any Setup tree; write a manifest of built files and remove only those, then empty folders; keep the rest and say so.
Test: own file in the folder before and after building survives Remove; build into the library is blocked.

### PL2 - critical - Settings - two saves at the same moment destroy settings.json
Steps: send `/api/pinned` and `/api/albums` together, 150 rounds (`t18.py`).
Actual: 45 of 150 rounds left settings.json as invalid JSON ("Extra data"); the app then reads defaults, the library is '' and nothing is said. 58 of 300 requests answered 500 (FileNotFoundError on `settings.json.part`); 70 answered 200 but their change was lost. The next save writes defaults over the broken file (PL3), so all of Setup is gone for good. Needs requests that overlap by milliseconds, so rare in daily use, but total. No photo is touched; rated critical because the damage is silent, whole and not undoable without a backup.
Cause: `core/settings.py:442-450`: load-modify-write with no lock and one shared `.part` name.
Fix: a process lock round load+write, a unique temp name, plus a file lock for the CLI.
Test: 2 threads x 200 saves of different keys: file always parses and both keys are kept.

### PL3 - high - Settings - a damaged settings or flows file is silently replaced by defaults
Steps: cut settings.json in half, start, pin a tool.
Actual: library '' and `health.trouble` ''; after the pin the file on disk holds only defaults, no copy of the old. flows.json truncated or with a newer `v` shows "Developing loop" with no message (by the code, the next Save flows then overwrites it). Unknown keys from a newer version are dropped on the first save.
Cause: `core/settings.py:399`, `core/flows.py:139-153`.
Fix: rename the bad file to `settings.broken-<date>.json`, say so in `health().trouble`, keep unknown keys.
Test: damaged file, save, the old bytes still exist under another name and trouble is non-empty.

### PL4 - high - Automation - background runs live in a second copy of the server
Steps: flow with a Make previews step switched on, 5,000 photos, `python -m app.server`; 32 s later look at `/api/jobs` and apply Cull on the same library (`t17.py`).
Actual: `/api/jobs` running = [] while previews are being written; Cull is accepted (200) and runs alongside. Control: the same previews run started from the page refuses Cull with 409. Background results also do not reach the "auto results" mark until a restart. So the automation cannot be seen or stopped, and "one writer a tree" does not hold between automation and buttons.
Cause: the server runs as `__main__`, and `app/tasks/automation.py:206` does `from app import server`, which imports a second module with its own JOBS, WRITING and AUTO_RESULTS. `nas/run.py:288` uses `runpy(... "__main__")`, so by reading the NAS is affected too. `windows/PhotoManager.pyw` imports app.server and by reading is not.
Fix: move JOBS/locks/Job to a module of its own, or at the top of server.py `sys.modules["app.server"] = sys.modules[__name__]` when run as main.
Test: start `python -m app.server` as a subprocess and see a background step in /api/jobs.

### PL5 - high - Flows - a flow step ignores the folder fence and writes outside it
Steps: `ALLOWED_ROOTS=lib`; Find duplicates on `decoy` is refused; save a flow whose step has `opts.folder = decoy`, run it (`t11.py`).
Actual: saved with 200, ran, moved a file inside `decoy`. On a PC without a password any device on the Wi-Fi could do this.
Cause: `/api/flows` (`app/server.py:2805`) and `automation._steps` never call `check_paths`.
Fix: check at save and again before each step's job.
Test: both refuse an out-of-fence step folder.

### PL6 - high - Setup (PC) - "Also allowed" is never saved
Steps: `PM_DESKTOP=1`, save Also allowed = a folder.
Actual: "Saved", file still has `"also_allowed": ""`, `/api/files` on it stays 403. A PC user cannot reach a GeoNames download or export folder outside the trees.
Cause: `app/tasks/setup.py:41` FIELDS lacks `also_allowed`; tests only write the setting directly.
Fix: add it. Test: every Setup option with `setting=` is in FIELDS, and save through `/api/save` round-trips.

### PL7 - high - Setup, Colour meanings - an emptied box says "Saved." and comes back
Steps (browser): Quick tags and Exposure details key filled, saved, emptied, saved.
Actual: page says "Saved.", settings keep the old values. Same for Skip everywhere, Rename places, Only photos tagged, Server name, Folder names never scanned, and a colour's name. The help says "Blank turns it off". A folder can never be taken off Skip everywhere by emptying the list.
Cause: `Option.coerce` (`app/registry.py:89`) turns "" into the saved value; only Folder overrides it.
Fix: for `settings` tasks, a key present with "" means empty; only a missing key means keep.
Test: for every text/list setting, save a value then "" and read "".

### PL8 - high - Automation - Apply can run a different flow from the one shown
Steps: plan flow "Second" (Find duplicates, just tell me); delete it in another tab; Apply.
Actual: flow "First" ran and Cull moved 39 files nobody was shown. Likewise editing a planned step from "just tell me" to "run" makes the old plan's Apply move files (4 done).
Cause: `app/tasks/automation.py:85` falls back to the first flow; apply re-reads flows instead of using the plan. The page half of WN1 (the CLI half is fixed).
Fix: `chosen` returns nothing for a named flow that is gone; keep the flow (or its hash) in the plan and refuse if it changed.
Test: both cases refuse and move nothing.

### PL9 - high - Photos/Home - the screen never redraws after another run changes the library
Steps (browser, `b1.py`): open Photos (316). Run Cull from another client (195 files set aside). Watch for 113 s.
Actual: the server itself answered 316 for about 60 s; from then on it said 181, but the open Photos page still showed "316 photos" with 239 tiles until I left the screen and came back. This is the interconnection break the user described.
Cause: two parts. (a) `look_at_index` waits for the minute (`app/server.py:2964`). (b) `tickIndex` (`library/js/01-router.js:101-119`) polls every 45 s when idle and redraws only if it saw `building` true on the previous poll; a quick pass starts and ends between polls.
Fix: redraw whenever `changes` moved and not building; nudge the index (`INDEX_NUDGE`) at the end of each run; refresh when /api/jobs shows a run ended.
Test: page test with a run started by API: tiles and total follow within a few seconds.

### PL10 - high - CLI - words that are not options are ignored, so the whole library is used
Steps: `cull <lib>/2023`, or `cull -folder <lib>/2023`.
Actual: plans all 39 files of the library, not the 13 in 2023, exit 0; `--apply` would move them. `cull --apply=no` and `--apply false` DO apply (13 and 5 files moved).
Cause: `app/cli.py:61` skips anything without `--`; `:200` `bool("no")` is True.
Fix: exit 2 on stray words; read --apply as yes/no.
Test: both forms exit 2 / write nothing.

### PL11 - high - Login - password lock can fail open
(a) `PM_PASSWORD` set and the data folder read-only: tickets are signed with an empty key; a cookie I made myself got 200 on `/api/files` (401 without it). (b) access.json damaged: after a restart the app is open, `gate.on` false, no warning.
Cause: `core/access.py:189` returns "" when `_write` failed; `_read` (`:63-78`) treats unreadable as "no password".
Fix: keep an in-memory random secret when it cannot be saved; an existing but unreadable access file means locked, with a sentence on how to reset.
Test: both cases answer 401.

### PL12 - medium - Viewer/phone delete - the index is neither updated nor marked stale
Steps: `POST /api/photo {do:delete}`. Actual: 316 stays 316, `stale` false, `/api/inside` still lists the photo; by the code it is re-walked only after up to 5 minutes (INDEX_REWALK 300). Known in android/HANDOVER.md, still present. Fix: call `filesops._tell` from `quickedit.delete`/`undo`. Test: gone from /api/inside at once. (The other half of that note, `POST /api/index` throwing, is fixed.)

### PL13 - medium - Flows - natural pairs are refused as a loop that does not exist
Actual: "Find duplicates" + "Cull by rating" cannot be saved: "Every pass would send the same photos round again". 19 pairs refused, among them Cull or Thin + Make previews, Thin or Cull + Find duplicates, Unpair RAWs + Cull (`pairs.py`). The set-aside piles are inside the tree but are not read again; running those tools twice by hand finds nothing the second time.
Cause: `core/flows.py:419`: moving aside within a tree is declared like moving into it (`moves_to`).
Fix: treat a tool whose reads include its moves_to as "aside", not as a source for others. Test: these pairs save; develop+filed on one folder still refuses.

### PL14 - medium - CLI - Setup and Colour meanings cannot be saved
`setup --bracket_gap 5 --apply` prints "This tool only reports, so there is nothing to apply.", exit 0, value unchanged; same for `labels`. README says every feature runs from the command line. Cause: `app/cli.py:216` (settings tasks are `writes=False`). Fix: apply when `task.settings`. Also `setup` always lists a phantom change `public_port '' -> 0`.

### PL15 - medium - CLI - a bad number is silently replaced
`cull --jpeg_at_or_below lots` plans with the default, exit 0; `99` is clamped to 5 and lists 62 files instead of 13; `--brackets maybe` is off; `--folder` with no value looks for a folder called 'True'. Same silent default in flow steps. Fix: check Number, Flag and missing values in `cli.problems()`, exit 2.

### PL16 - medium - Backup - leaves out things only you can remake
Not in the zip: `wording.json` (edits on Setup > Wording) and `hijri-starts.tsv` (month starts typed by hand). Restoring into an empty folder loses both ("My cull" went back to "Cull by rating"). Everything else matched: settings, flows, pinned, people, albums, searches, tool groups, history. Restoring a zip whose settings.json is broken is accepted and blanks the library. Cause: `app/tasks/backup.py:44`. Fix: add both; parse JSON before replacing. Test: every file in PM_DATA is in KEPT or in a named "rebuilt" list.

### PL17 - medium - Flows - "Saved" when nothing was saved
Read-only data folder: `/api/flows` answers `saved: true`; the flow is gone. `/api/health` trouble is empty, so the page never says settings cannot be kept (only the console does). Cause: `app/server.py:2845` ignores `write()`'s False. Fix: report it; add `store.writable()` to health.

### PL18 - medium - Flows - two tabs overwrite each other
Tab 1 adds a flow and saves, tab 2 (opened earlier) adds one and saves: tab 1's is gone (2 flows, not 3). Cause: `/api/flows` replaces the whole list. Fix: send the `at` stamp and refuse if it moved.

### PL19 - medium - Automation - interval is forgotten at every restart
A flow set to 10,080 minutes ran a pass 30 s after each start. `next_in` is empty until then. Cause: `seen` is only in memory (`automation_loop`). Damped by the change marks, but a weekly job runs early after an update. Fix: keep last-fired in automation.json.

### PL20 - medium - Explorer moves do not join the one-writer rule
While Make previews was writing (125 of 313), `POST /api/files` move of a library folder was accepted. FileJob, rename and viewer edits never call `claim_trees`. Fix: claim in `start_file_job`. Test: 409 with the same sentence.

### PL21 - medium - Sign out everywhere needs no sign-in
`POST /api/logout {"everywhere": true}` without a cookie signs every device out. Cause: routed before the gate in `_post`. Fix: honour `everywhere` only when signed in.

### PL22 - medium - Setup accepts folders its help forbids
RAW tree inside the library, RAW tree equal to the library, Develop equal to the export folder, export folder inside the library, and Subfolder name `../../x` are all "Saved." without a word. Fix: block or warn in `setup.plan`.

### Low
- PL23 Bad input gives 500: `offset`/`limit` on /api/timeline and /api/inside, `zoom` on /api/places (SV14, still present); a null byte in /api/item `path`; numbers or true where a list or object is expected on /api/plan and /api/save `options`, /api/files and /api/files-of `paths`, /api/rename `rows`, /api/boards, /api/albums, /api/pinned, /api/toolgroups, /api/hidden, /api/searches `ask`; /api/photo stars `x`; very deep JSON. /api/flows (`every: "1.5"`), /api/plan and /api/save return a whole traceback.
- PL24 Apply on a job still planning: 500 with a traceback (SV11, still present), `server.py:_apply`.
- PL25 One wrong value stops the app starting: `every: "x"` in flows.json, or `auto_every: "x"` in settings.json, ends in a traceback (`core/flows.py:131`, `:261`) although `read()` says it never raises. A text `bracket_gap` breaks Cull, Previews, Thin and Brackets.
- PL26 A non-UTF-8 byte in runs.jsonl or developed.jsonl breaks History, Undo, Forget, Runs and Send to develop with a traceback (`core/runlog.py:163` catches only OSError).
- PL27 A password changed by the CLI is not seen by a running server: the old one still works, the new one does not (SV16, still present; now reproduced).
- PL28 `/api/rename-list` with no path lists the app's own code folder, past the fence (`server.py:1918`).
- PL29 HEAD is 501 everywhere (SV15, still present); signed-out `/sw.js` and `/icon-192.png` still get the login page with 200 (SV18).
- PL30 The last flow cannot be removed: saving none brings "Developing loop" back.
- PL31 A run cut off by a crash or restart leaves no line in History (previews killed at 147 of 313); the files were whole and a rerun finished the rest.

## Suspicions
- The CLI does not honour ALLOWED_ROOTS. Checked: `ALLOWED_ROOTS=lib library --folder decoy` ran, exit 0. Not documented as intended in so many words: CLAUDE.md says it fences "the page", which implies it, but no README, `--help` or docs/DESIGN.md warns that the CLI is unfenced. `app/server.py:10` calls it "a hard boundary when it is set". DSM schedules use the CLI. Decide and write it down, or share `check_paths`.
- Flow ids from the client go unchecked into the DSM command shown for pasting (`--which a b/../c;rm`).
- `usable()` still offers Sample library, Password, Backup and Delete folder as flow steps (TK16); I saved a Sample library step. With PL1 that matters.
- The server id travels in a backup, so a NAS and a PC restored from one backup would look like one server to the phone.
- Same `updated in place` risk in automation.json: written without a temp file, and two passes each write their whole copy.

## Difficulties
- Get started is clear: one required thing. But "Your phone" lists "press Find on this network" and "type the address" as steps 2 and 3 when they are either/or, and at localhost it never says which address.
- "Build a sample library" is a quiet link beside Browse, and leads to the full tool form with a folder box to fill, nothing suggested, and "Point Setup at it" off by default. So a first-time user can build it and still see an empty app.
- Automation has two pages, Automation and Flows, both with cards, Run and Edit. Flows wears "only ever reports" beside a Save button, and has a "Check the list" button that has nothing to check.
- A new flow says "Every step is switched off" when it has no steps. "Look for changes every 15" has no unit.
- The default flow shows "tree not set up" in red on a new install, for a tablet workflow most people do not have.
- After a reload during a run the bar at the top is right, but the tool's page is back at step 1 with an active "Check the list".
- Setup has 39 boxes, 27 visible at once.

## Checked and fine
Routes (method, caller P = page, A = Android, result):

| Route | By | Checked |
|---|---|---|
| GET / , /sw.js, icons, /font | P | 200, gzip offered; signed-out see PL29 |
| GET gate, client, health, jobs, start, tasks, index | P, A | shapes, locked and unlocked; client hides trees until signed in |
| GET timeline, inside, places, choices, folders, dashboard, albums, people, hidden, pinned, toolgroups, searches | P, A | good and bad input; fuzz fine except PL23 |
| GET item, photo, photo-about, thumb, file, video, download | P, A | fence 403 incl. symlink and `..`; missing 404; not a picture 415 |
| GET files, folder-status, photo-marks, values, folder-size, exists, browse, rename-list, pattern, files/progress, progress, flows, wording | P, A | fenced (browse lists folder names only, as documented); see PL28 |
| POST plan, apply, cancel, save, start, login, logout, quit | P, A | wrong types, double apply, two overlapping tools (409), expired id |
| POST index, flows, photo, files, rename, boards, bands, cameras, albums, pinned, toolgroups, hidden, searches, files-of, patterns, people, wording | P, A | wrong types; see PL23 |

- Android contract: every route it names exists and answers; stars, colour, tag, untag, delete, undo work; delete without a Recycle Bin is refused. `api` is 1.
- Video Range: open, closed, suffix, past the end (416), multi-range (first part), nonsense (whole file): right.
- Login: 8 misses lock for 5 minutes on form and Basic alike, a valid ticket keeps working; bad tickets refused; a password with a slash is not in the log; setting it in Get started keeps this browser signed in and locks others.
- Foreign Origin and unknown Host refused on POST; bodies over 8 MB refused.
- Flows: order, disabled step, missing tree, failing middle step (the others still run), unknown tool refused, real loop (develop = export folder) refused, unchanged second pass does nothing.
- Jobs: cancel stopped in 0.08 s; killed run leaves no broken preview; page reload mid-run shows the bar.
- CLI: `--help` on all tools, unknown option, choice and tool: exit 2, 2, 1. Page and CLI plans identical for cull, duplicates, bydate, develop (rows compared); thin, blur, videos, tidy, geotag, retime, unpair, exposure, brackets matched but with 0 rows.
- Password, permissions, reindex, forget, checklist, cameras, bands, autoruns, history, wording: plan (and apply where it writes) without errors.

### Baseline (5,056 photos, 4 cores, load under 1, local disk, small drawn JPEGs of about 40 KB: a NAS will be much slower)
| What | Time |
|---|---|
| Server up | 0.2 s |
| First index / unchanged pass / full re-read | 2.0 s / 0.09 s / 0.5 s |
| Home loaded in browser | 0.14 to 0.24 s (756 KB before gzip) |
| First grid with 20 thumbnails / filter by stars | 0.20 s / 0.15 s |
| /api/timeline 240 | 3 ms; first camera filter 175 ms |
| Slowest: /api/values camera | 1,214 ms first, 371 ms after |
| /api/dashboard | 98 ms first, 2 ms after |
| /api/photo-marks deep, files deep, tasks | 83, 57, 42 ms |
| Biggest answers | files deep 895 KB, page 756 KB, folders 662 KB, tasks 369 KB |
| Plans: duplicates, library, search, cull | 1.6, 0.9, 0.6, 0.2 s |
| Plan: Find blurry | 34 s first, 0.1 s after |

The "first grid" time follows a warm-up of thumbnails, so it is a best case.

## Leaner (suggestions)
- automation + flows + autoruns: merge into one page (cards, editor in place, runs below).
- flows: keep a "Developing loop" template to add, rather than a default that returns.
- cameras, bands, labels: one "Names and ranges" page.
- checklist: fold into Home or Get started; it repeats both.
- password, backup: keep.
- permissions, reindex: keep, already together under NAS.
- demo: keep; one button with a suggested folder, always pointed at.
- wording: keep behind the developer switch.
- setup: keep Trees open; fold What to send, Tablet workflow, Brackets, Previews, Viewer keys.

## Writes outside the audit folder
- 12:38: my shell was in the repo and wrote `h.py` and `t1.py` there; moved out within minutes, `git status` is clean.
- Before the safety rule my servers ran unfenced: fuzz requests named /etc and /etc/passwd as GET only, one plan-only fence test named /etc on a fenced server (all refused), and Setup's library was set to /proc for a moment (index read only). No POST that writes named a system path. A search of files changed since 12:36 found only other agents' or pip's files, and /etc's own timestamp (the other agent's hostname move).
- An empty, git-ignored `config/` folder appeared in the repo at 12:47. I always set PM_DATA and do not think it is mine; left alone.
