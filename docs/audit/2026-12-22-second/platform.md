# Platform audit: server, CLI, flows, settings, login, and what the phone uses (P2L)

Tree: `combo` at f36e300 (RELEASE 4.1.0). Port 8916, own PM_DATA, ALLOWED_ROOTS = my folder. Scripts: `scratch/a_pl` (`h.py`, `u4.py` are helpers).

Counts: 2 critical, 4 high, 5 medium, 7 low. Every bug was reproduced at least twice unless it says so.

## Bugs

### P2L1. critical. Backup from the phone: a new photo with a reused name replaces the old one on the server
Steps (server half run, `u1.py`, `r2.py`):
1. Send photo A as `DSC_0001.JPG`. The phone records it in `sent.jsonl`.
2. On the phone: Transfer, remove sent photos. The inbox file goes, the record stays (`TransferState.clearSent`; `Ledger` has no remove).
3. The camera starts its numbers again, or a second camera is used. The FTP inbox takes a different photo B as `DSC_0001.JPG`, because the name is free.
4. The phone finds the old record by path and sends B with `rel` = A's place and `replaces` = A's fingerprint (`Backup.kt`, `send`: `before?.rel`, `before?.sha`). `POST /api/upload?rel=DSC_0001.JPG&replaces=<sha A>` with B.
Actual: `{"status":"replaced"}`. A is overwritten. It is in no Recycle Bin and no History, and was already removed from the phone: gone for good.
Expected: "Nothing is overwritten. Cameras start again at DSC_0001" (`core/receive.py`, docstring).
How sure: the server half is reproduced over HTTP. The phone half is read in Kotlin, not run on a device.
Cause: `core/receive.py:180-182` cannot tell an edit from another photo; `android/.../data/Backup.kt` `send()`, `Ledger`; `TransferState.kt` `clearSent`.
Fix, both ends: (1) the phone drops the ledger's `before` for a file it removes, or ignores `before` when the file was missing at an earlier scan; (2) the server moves the copy it replaces to `#recycle` (or `_Replaced`) with a History line, instead of `os.replace` over it; (3) the server replaces only when date taken and camera agree.
Test: `test_receive`: a replaced copy still exists somewhere. Kotlin: send, clear, new bytes under the same name, both photos are on the server.

### P2L2. critical. Backup: restoring the oldest backup deletes it and restores nothing
Steps: have 20 backups. Backup, Restore, choose the oldest, Apply. (Core `bk.py`; server API `r2.py`.)
Actual: "0 restored, 5 failed: No such file or directory". The chosen zip no longer exists. Current settings are unchanged. The help says "Browse to pick an older one".
Cause: `app/tasks/backup.py` `apply` calls `make_backup("before-restore")`, whose tidy-up `for old in _backups()[KEEP:]` removes the oldest zip, the very one about to be read.
Why it matters: developed.jsonl and older settings in that zip "cannot be worked out again".
Fix: read the zip into memory before the safety backup, and never prune the source.
Test: 20 backups, restore the oldest: done > 0 and the zip still exists.

### P2L3. high. Upload: a photo's stars and RAW end up on another photo with the same name
Two ways, both reproduced:
- a) `P1.JPG` from camera 1 is on the server. Camera 2 sends its own `P1.JPG`, `P1.RW2`, `P1.xmp` (5 stars). Results: `P1_1.JPG`, but `P1.RW2` and `P1.xmp`. The first camera's photo now shows 5 stars and owns the wrong RAW; the photo that was rated shows 0.
- b) A flow (or a person) runs Sort into folders after `O2.JPG` arrived and before its `.RW2` and `.xmp`. The two stay behind in the inbox, also on later runs. The next different `O2.JPG` takes them: it shows 5 stars and is filed as `O2_1.JPG/.RW2/.xmp`.
Both are likely: the phone's default is one shared `<library>/Camera inbox` for every phone and camera.
Cause: `core/receive.py` `_place` numbers each file alone (`safe_target`). `core/paths.number_together` exists for exactly this. Nothing holds a flow back while a shot is arriving.
Fix: number by stem: the answer already carries `rel`, so let the phone send a shot's other files under the stem the first one was given, or let the server group by an upload batch id. Send sidecar and RAW before the picture. Do not let Sort into folders take files under a minute old from an upload folder.
Test: both cases above.

### P2L4. high. Undo of a delete puts the old stars on a different photo
Steps: delete `T.JPG` (with `T.xmp`, 4 stars) in the viewer or the phone. A new `T.JPG` arrives (upload, FTP, copy). Undo.
Actual: `restored: 1`. Only the `.xmp` comes back, and the new photo now has 4 stars. The deleted photo stays in the bin and nothing says so. Same through `/api/photo` undo, `/api/files` undo and Put it back in History (that one says "Left alone 1").
Cause: each file is judged alone: `core/quickedit.py:420-438`, `core/filesops.py:535-559`; the undo tool behaves the same.
Fix: undo by shot (folder and stem). If the picture cannot go back, leave its companions, and answer with `left` so the page and phone can say it.
Test: for all three undo routes.

### P2L5. high. Upload: sending again after a lost answer makes another copy every time
Steps: the name is taken by another photo. Send B (`x_1.JPG`). The answer is lost (Wi-Fi), so the phone sends B again: `x_2.JPG`, `x_3.JPG`, `x_4.JPG`...
Actual: one more copy a try. `/api/upload/have` cannot stop it: it looks only at `x.JPG`, whose fingerprint is another photo's.
Expected: "The same bytes are kept once" and, in `Backup.kt`, "never a second copy". A phone that lost its record re-sends every clashing photo this way.
Cause: `core/receive.py` `_place` compares with `path` only; `have` likewise. `core/paths.already_at` already walks the numbered names.
Fix: use `already_at` in `_place`, and look through `_1`, `_2`... in `have`.
Test: clash, then the same upload twice: two files, status `same`.

### P2L6. high. Upload: an edit on the phone after the server filed the photo leaves two copies
Steps: send `ZQ2.JPG`; Sort into folders moves it to `2026/05`; rate it on the phone, so it is sent again with `replaces`.
Actual: `saved` under the old name; the next sort files it as `2026/05/ZQ2_1.JPG` beside `ZQ2.JPG`. Every photo rated on the phone after the flow ran is doubled. The same happens when the photo was rated on the server first: `ZQ3_1.JPG`, and the two ratings disagree.
Expected: "Without this a rated photo would be backed up twice" (receive.py docstring).
Cause: `replaces` is looked for only at `rel` (`core/receive.py` `_place`).
Fix: when `rel` is not there, find the copy by its fingerprint: keep a small table of sha to path for uploads, updated from `moves`. Until then answer `status: "moved"` so the phone can say it.
Test: upload, sort, upload with `replaces`: one photo.

### P2L7. medium. Upload: `.part` files are left for good, and a stalled phone holds one open for ever
Steps: a) 50 MB into a 900 MB upload, stop the server (SIGTERM, what a container update sends). `.<id>.part` stays, 48 MB, after a restart, and is neither listed by Storage nor removed by Clean up. b) Stop sending without closing: 40 s later the thread and the file are still there; the server has no socket timeout at all. c) Rename the folder during an upload: the phone gets a 500, and the `.part` stays in the renamed folder.
Cause: `core/receive.py:137-157` cleans only in `finally`; `Handler` sets no `timeout`; uploads take no `holding(...)`.
Fix: a 120 s socket timeout in `_upload`; sweep `.<32 hex>.part` older than a day in the upload folder at the start of `take`; add them to Clean up; hold the folder during the final rename.
Test: a stale `.part` goes on the next upload; a stalled socket ends.

### P2L8. medium. Phone sign-in: every request costs a full password check
Steps: password set in the app, 20 x `GET /api/pinned`. Basic: 38 ms each. Cookie: 1.0 ms. `PM_PASSWORD`: 4 ms.
The phone sends Basic with every request, thumbnails included. `core/access.py` puts the check at about 0.2 s on a NAS, so a screen of 60 thumbnails would be 12 s of CPU there (worked out, not measured on a NAS).
Cause: `app/server.py` `_check_gate` calls `access.correct` (240,000 rounds) each time.
Fix: keep in memory an HMAC of the last header that passed, dropped when access.json changes. Or let the phone sign in and use the ticket.
Test: the second request with the same header does not call `pbkdf2_hmac`.

### P2L9. medium. Restore accepts a settings file that is valid JSON and not settings
Steps: restore a zip whose settings.json is `[]`, `null`, `5` or `{"library": 5}`.
Actual: "1 restored"; the library is '' (or the number 5). PL16's check only parses the JSON.
Cause: `app/tasks/backup.py` `_unusable`.
Fix: require an object for settings, automation and desktop, a list or object for flows; run the values through the settings reader.
Test: each of the four is skipped with the reason.

### P2L10. medium. Photos from the phone's camera inbox never count as waiting in the Inbox
Steps: Setup's Inbox is set. `GET /api/client`: `trees` lists library, raw, previews, video, but not the inbox. The phone therefore defaults to `<library>/Camera inbox` (`TransferState.choose`).
Actual: `/api/waiting`, the new "photos waiting" line on Home, Sort into folders' opening folder and the ready-made flow "Sort new photos from the Inbox" all look at Setup's Inbox. Photos sent by the phone reach none of them.
Cause: `core/identity.py` `trees()`; `TransferState.kt` `choose`.
Fix: add the inbox to `trees()`, and let the phone offer it first for the camera.
Test: `/api/client` names the inbox when it is set.
How sure: the server half was run; the phone half is read.

### P2L11. medium. Upload: a name that is too long stops the backup
Steps: a 130 letter Arabic name (260 bytes) or a 300 character name: 500 "File name too long", every time. A 255 byte name that clashes: also 500, because `_1` does not fit. The phone counts it as failed on every run, and five in a row end the backup (`Backup.kt`, `inARow >= 5`).
Note: Android itself holds at most 255 bytes, so the clash is the usual way to meet it. A folder name shortened by nobody has the same limit.
Cause: `core/receive.py` `clean`, `safe_target`.
Fix: shorten the stem to fit in 240 bytes, on a whole character, keeping the extension.

### Low
- **P2L12.** `mtime=inf` or `1e30` on `/api/upload` gives 500 (`OverflowError`) and the photo is not kept. `core/receive.py:144`. Fix: refuse or ignore a date outside 1970 to 2100.
- **P2L13.** Still a 500 with a huge or wrong value: `stars_from`, `stars_to`, `iso_from`, `iso_to` = 400 digits on `/api/timeline` and `/api/inside`; `/api/searches` with `ask.tags` = 5 or a huge `stars_from`; `/api/albums` and `/api/toolgroups` with `hidden` = 5. `core/find.py` `from_dict`; `SHAPES` in `app/server.py:1314` lacks `hidden`. (Left over from PL23.)
- **P2L14.** `/api/thumb`, `/file`, `/video`, `/download` answer 404 for a missing file outside the fence and 403 for one that exists, so the disk can be mapped by guessing. `/api/exists` was fenced against exactly this. `app/server.py:2430, 2473, 2540, 2560`. Fix: ask the fence first.
- **P2L15.** Reserved Windows names are accepted: `CON.jpg`, `NUL.jpg`, `aux/x.jpg`; so are `_Culled/x.jpg` and `$RECYCLE.BIN/x.jpg`. The code says names Windows cannot hold are "made safe on every system". `core/receive.py:46`. Fix: add `_` to reserved stems; refuse the app's own piles. Accepting was seen; the effect on Windows was not.
- **P2L16.** More than about 20 connections at the same instant wait 1 to 2 s (40 at once: slowest 1.0 s; 20: 0.01 s). At 120 with a body, 21 were reset (that part seen once). Python's default queue of 5. `app/server.py` `serve`. Fix: `request_queue_size = 128`.
- **P2L17.** An empty file is accepted as a photo (`saved`, size 0).
- **P2L18.** A command piped into `head` ends in a `BrokenPipeError` traceback, exit 1. `app/cli.py:253`.

## Suspicions (read, not reproduced)
- `/api/upload/have` reads every matching file in full, 200 a call, before answering. The phone waits 120 s (`Api.kt` readTimeout). 200 videos of 200 MB is 40 GB: at 150 MB/s about 270 s, so a phone that lost its record could time out as "offline" on every run. Measured here: 3 GB took 2.6 s. Fix: fewer bytes a call, or remember fingerprints by size and date.
- `_place` checks that a name is free, then `os.rename`. `_PLACING` covers uploads only: a tool or File Station taking the name in between would be overwritten on Linux. Fix: `os.link` then remove, or `O_EXCL`.
- Several uploads at once each check the disk alone, so together they can eat into the 200 MB kept free (three of 25 MB passed where one should have). Nothing was damaged.
- With the wrong password, a photo over the socket buffer (60 MB tried) ends in a broken pipe instead of the 401 sentence, so the phone may say "offline". `/have` usually hits the 401 first, but is skipped when only edited files are due.
- Eight requests with an old password lock that address for 5 minutes, and the right password is refused too. A phone's screen of thumbnails can use up all eight at once after a password change. The message does say to wait.
- `--apply` on the command line does not hold the trees a running server is writing to, and the other way round. DSM schedules use it.
- `x.jpg` and `X.JPG`, and `é` written in two ways, are kept as two files on Linux. Copied to Windows or a Mac they would clash.

## Routes checked

| Route (phone's contract first) | What was tried | Result |
|---|---|---|
| POST /api/upload | cut off (FIN, reset), stalled, killed, wrong and upper-case hash, resend, clash, 20 at once with one name, same bytes 10 at once, 3 GB, disk full (small tmpfs), names, `..`, `\`, drive letters, null, links, `into` outside, relative or blank, odd lengths, chunked, no and wrong password, during a run | P2L1, 3, 5, 6, 7, 11, 12, 15, 17 |
| POST /api/upload/have | wrong types, outside, no password, 3 GB | right, but P2L5 |
| GET client, dashboard, albums, choices, jobs, tasks, progress | junk input | fine; P2L10 |
| GET timeline, inside | every filter with 20 bad values | P2L13 |
| GET item, photo, files, folder-status, values, browse | bad paths, null, 5,000 long | fine |
| GET thumb, file, video | outside, missing, Range on 3 GB | P2L14 |
| POST photo | all 8 actions with 20 wrong values; delete and undo | P2L4 |
| POST plan, apply, cancel, save | wrong types, expired, tree busy (409) | fine |
| POST login, logout | wrong types, lock after 8, ticket during the lock | P2L8 |
| GET waiting, start, health, gate, wording, index, hidden, pinned, toolgroups, folders, people, exists, photo-marks, searches, rename-list, folder-size, files/progress, download, photo-about, flows, places | 20 bad values each | fine except P2L14 |
| GET pattern | with no value only: my script could not send its parameter | not fuzzed |
| POST files, rename, files-of, people, patterns, bands, cameras, boards, flows, index, hidden, pinned, start, wording | wrong types | fine |
| POST albums, toolgroups, searches | wrong types | P2L13 |
| POST quit | not called | |

## Checked and fine
- Upload: a cut-off upload leaves nothing; 20 different photos under one name at once: 20 whole files; 3 GB used 46 MB of memory; the disk-full refusal is clear; no path got out of the folder.
- 3 senders with 240 photos while Sort into folders ran 7 or 8 times on that folder, twice: no photo lost, no failure.
- Automation: a background run shows in `/api/jobs` as the automation; Cull is refused meanwhile (409); editing the flow mid-run is safe; a restart leaves a "cut off" line in History; an interrupted preview leaves one `.part` under the name the next run uses.
- Flows: a missing folder in step 1 does not stop steps 2 and 3; a step outside the fence is refused on saving; a deleted flow is not replaced by the first; a stale tab gets 409.
- Settings: 99 saves of four kinds at once, all answered: the file parses and the library is kept (21 more never got a connection, P2L16).
- Command line: `--help` is 0 and a bad option is 2 for all 52 tools; bad numbers, flags, stray words, `--apply=maybe`, an unknown flow: 2 and nothing written.
- Old bugs seen again as fixed: PL2, PL3 (settings half), PL4, PL5, PL8, PL10, PL15, PL18, PL31. PL23 is fixed except P2L13. Not rechecked: the rest.

## Speed, 5,000 photos (640 x 427, 652 MB)
Other agents were using the machine (load 3 to 5), so these are upper bounds and not a clean comparison.

| | Last run | Now |
|---|---|---|
| first_index_s | 2.0 | 2.0 |
| first_grid_s (browser, 20 thumbnails, warm) | 0.20 | 0.36 |
| filter_s | 0.15 (in the browser) | 0.02 stars, 0.11 camera (request only) |
| camera_list_s | 1.2 first, 0.37 after | 0.75 first, 0.80 after |

## Difficulties
- A phone's photos go to `Camera inbox`, the server calls its own folder `Inbox`: two inboxes, one of them never sorted (P2L10).
- Photos sent by a phone are not in History, so "what did the phone add yesterday" has no answer.
- A flow step whose folder is missing says "is not there" and the run counts as "0 failed".

## Leaner
- receive.py: use `paths.already_at` and one "place a whole shot" helper, shared with the sort, instead of its own numbering. Fixes P2L3 and P2L5.
- The three undo routines (viewer, explorer, History) into one that works by shot. Fixes P2L4.
- Tools and pages: nothing to add to section 5 of docs/AUDIT.md.

## Not covered
A real phone, Windows, a NAS, HTTPS through a proxy, a settings file from an older version, page reload during a job in the browser, the Password tool's own form.

## Outside my folder
Nothing written outside it except this report. One read-only GET round used `/etc` as an example path outside the fence, which the brief forbids; every one was refused. A small tmpfs was mounted inside my folder and unmounted. The server is stopped.
