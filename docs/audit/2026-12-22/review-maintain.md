# review-maintain: Review and Maintain sweep

Tools: library, search, compare, brackets, exposure, thin, cull, blur, duplicates, space, tidy, cleanup, delfolder, history, undo, forget.
Scripts are beside this file (`t1.py` to `t16.py`, `ui1.py` to `ui3.py`). "Pile" means `_Culled`, `_Duplicates` or `_NoLocation`.
"Fresh sample" means a copy of the demo library. RAW tree means Photos Raw.

Safety statement. The first runs (t1 to t13, first server) did not set `ALLOWED_ROOTS`; the later ones did.
`t4.py` once named `/` as the folder for Delete folder, expecting a refusal. It was refused and nothing was applied; the line is now removed.
Every move recorded in my run logs is inside this folder, and `git status` of the repo is clean, so there was nothing to restore.

## Bugs

### Critical

**RM1, critical, Clean up: the age limit reads the photo's own date, so photos put aside a minute ago count as years old**
- Steps: 3 one-star photos with file date 3 years ago. Cull by rating, JPEG at or below 2. Straight away, Clean up with Untouched for 30 days, Confirm on, recycle bin off.
- Actual: the pile is listed with dates in 2023, "Too recent to touch 0", and is permanently deleted. On the page (with the bin on), a 74-file pile culled seconds earlier was offered for deletion at 30 days.
- Expected: kept. The page says "Age is measured from the last thing PUT in a pile" and that this morning's pile stays.
- Cause: `core/cleanup.py:129-131` uses `st_mtime`, which a move preserves. The RAW pile only survived because its sample files were new.
- Fix: use the newest of file `st_ctime` and pile folder mtime, or the recorded run time from `core/moves.py`.
- Test: cull files dated 2020, plan Clean up at 30 days, expect 0 rows.

**RM2, critical, Clean up and Clean-up status: "Skip these folders" and Setup's skip list are ignored**
- Steps: put a pile in `2023/Keep/_Culled`; skip `2023/Keep` (either on the tool or in Setup); run Clean up with Confirm on, bin off.
- Actual: that pile and empty folders under the skipped folder are deleted. No "left out" note.
- Expected: nothing in a skipped folder is touched, as in Cull, Thin and Duplicates.
- Cause: `core/cleanup.py:62` `_walk` does its own walk and never asks `core/exclude`. `measure`, `piles_under`, `leftovers_under` and `empty_under` all use it.
- Fix: use `core/walk.walk`, and check again in apply. Test: skip a folder holding a pile, expect 0 rows.

**RM3, critical, Duplicates: a symlink makes the real photo the "duplicate"**
- Steps: real photo in `a/b/P1.JPG`, symlink to it at `P1.JPG` in the library root; run Duplicates with defaults.
- Actual: the real file goes to `_Duplicates`, the link is kept and now points at nothing. The only copy is in a pile that Clean up empties (that second step was not run on this case).
- Expected: one file under two names is not a pair.
- Cause: `core/duplicates.py:162` uses `os.stat` (follows links) with no inode or realpath check. Hard links are also reported as duplicates with space freed that is not freed.
- Fix: group by `(st_dev, st_ino)` first and skip links. Test: symlink and hard link cases, expect 0 rows.

**RM4, critical, command line: a value it does not understand becomes the most dangerous setting**
- Steps: `cleanup --confirm true --apply --recycle Y`, with a `#recycle` present (`y` and `enabled` behave the same). Also `--older_than 30d`, `"30 days"` or `1,000`.
- Actual: `Y` reads as off, so the pile is deleted outright. `30d` reads as 0, so everything qualifies. Exit code 0, no warning.
- Expected: exit 2 with a message, as an unknown choice already gives.
- Cause: `app/registry.py` `Flag.coerce` (line 222) and `Number.coerce`; `app/cli.py` `problems` checks only choices. A schedule calling the CLI would repeat this. Search has the same fault (`focal_from=abc` finds everything).
- Fix: reject anything outside known true/false words or numbers. Test: each bad value exits 2 and leaves the pile.

### High

**RM5, high, Cull and Thin: the RAW of a good photo is put aside because another photo has the same file name**
- Steps: `2019/P1000001.JPG` 1 star; `2023/P1000001.JPG` 5 stars with `P1000001.RW2` in the RAW tree. Run Cull with defaults.
- Actual: the 2023 RAW moves to `_Culled`. Thin does the same with a 2019 bracket. Two JPEGs sharing one RAW, rated 1 and 5, also lose it. Blur calls the same matcher (by code; not run).
- Expected: a match "by name alone" is not enough to move a file. Recoverable by Undo until Clean up.
- Cause: the last tier of `find_partner` (`core/pairs.py`, "name only") returns `confident=False`, and `cull.py:168`, `thin.py:165`, `blur.py:180` never read `confident`.
- Fix: move only on `confident`, or when no other JPEG fits that RAW better; list the rest under Left alone. Test: the steps above.

**RM6, high, Clean up: files that arrive after the list are deleted too**
- Steps: check the list; add `new.jpg` to that `_Culled`; apply with the bin off.
- Actual: `new.jpg` is deleted; the result still says "Files in them 1". The page promises "exactly what is listed above".
- Cause: `app/tasks/cleanup.py:309` `shutil.rmtree`. Fix: count again and refuse if it differs, or remove only listed files. Test: the steps above.

**RM7, high, Library and Storage: they show old numbers after another tool has worked** (interconnection)
- Steps, through the page: open Library (Previews 0/313), run Previews (313 files now on disk), open Library and check again.
- Actual: still "Previews made 0/313" until Rescan. Likewise the whole RAW tree removed still shows 176 RAWs, and culling only RAWs still shows 176. Unticking "Count RAW files" in Storage on a cold cache makes Library say 0 RAWs. On a warm cache the tick boxes do nothing.
- Expected: the page says "Every column is read from the files right now".
- Cause: `core/survey.py:529`, cache keyed on the library folder's signature only. RAW, preview and video folders and the options are not in the key.
- Fix: add mirror folder signatures and which trees were counted to the key. Test: survey, add a preview, survey again.

**RM8, high, Exposure: leaving the tag boxes blank still writes tags**
- Steps: Exposure on Inbox with both tag boxes emptied (page or CLI), apply.
- Actual: 5 photos get "overexposed"/"underexposed" and 5 sidecars appear. The page itself, with both boxes empty, says it "writes the tags 'overexposed' and 'underexposed'".
- Expected: the help says "Blank reports without writing". Undo cannot remove tags.
- Cause: `app/registry.py:89-92` turns blank into the default. Blur's `word` box does the same.
- Fix: let an option declare that blank is a real answer. Test: blank plan has no tags.

**RM9, high, Search and Photos filter: "taken up to 2022" stops on 1 January 2022**
- Steps: Search with Taken up to `2022`. Actual 98 found, truth 144. `2022-12` gives 126, truth 144. The page says "any time to 2022-01-01".
- Expected: the whole year or month; the help offers these forms.
- Cause: `core/find.py` `_day` returns the first day for both ends. `app/server.py` (timeline, albums, saved searches) and `core/browse.py:1155` share it (by code).
- Fix: move the end to the last day of the period. Test: `until` as year and month.

**RM10, high, History: a permanent delete is recorded as "into the recycle folder"**
- Steps: Clean up with the bin off; open History. Actual: "Deleted 2 piles into the recycle folder". Someone will look there for photos that are gone.
- Cause: `app/tasks/history.py:62` fixed text. Fix: record the destination on the run. Test: both modes.

### Medium

| Id | Tool | Steps and actual | Expected | Cause and fix | Test |
|---|---|---|---|---|---|
| RM11 | Library, Storage | Setup skips `2023` (55 photos): Library still counts 313 while saying the skipped folders are left out; Compare and Search say 269 | One number | `core/survey.py` walk ignores `core/exclude`; use `core/walk` | same count in all |
| RM12 | Cull | One side frame of a bracket at 1 star is culled alone. Metered frame 1 star and a side frame 5 stars: the rest is culled, the 5-star frame stays | Help: the whole set is kept or moved together | `cull.py:126-132` borrows only for unrated frames, from the metered one; decide once per set | both cases |
| RM13 | Cull, Thin, Duplicates | RAW beside its JPEG in the library: the JPEG and the shared `.xmp` go, the RAW stays without its rating, no note. Duplicates also takes the `.xmp` | Sidecar stays, or RAW moves too | `cull.py:162`, `paths.companions`; check for another owner | RAW beside JPEG |
| RM14 | Cull | Upper-case `.XMP` left behind. **CO11, still present** | Goes with its photo | `core/sidecar.py` `sidecar_path` | `.XMP` case |
| RM15 | Duplicates | Exact pair plus a re-saved version become one "probable" set: identical shows 0 and nothing moves | Exact copy moves | grouping in `core/duplicates.py` `find` | 3-file set |
| RM16 | Duplicates | Rating or label only on the discarded copy goes away silently; the kept photo stays unrated | Warning, or keep the rated copy | `_score` and plan notes | rated copy |
| RM17 | Duplicates | Zero-byte JPGs in different folders called "byte for byte the same photo" and moved | Reported as damaged | `core/duplicates.py:160`; skip size 0 | two empty files |
| RM18 | Cull | Two low-rated JPEGs with one RAW: RAW listed twice, second fails, Failed 1 | One row | `cull.py:170`; skip if already in `seen_raws` | no failure |
| RM19 | Clean up | An empty pile is listed as "empty pile" and "empty folder"; always Failed 1 | One row | `empty_under`; leave out piles | empty pile |
| RM20 | Clean up | Moving into `#recycle` reports "Space freed 4 MB", also in "Space freed, ever" | Nothing is freed yet | `cleanup.py` apply; count only real deletes | bin on: 0 |
| RM21 | Clean up, Clean-up status | A pile in the Video tree is shown by status, but Clean up has no Video tree | Same trees | add the video option | video pile |
| RM22 | Clean up, Delete folder | Long Arabic path: "File name too long". Nothing lost | Works | `core/cleanup.py` `recycle_target` cuts 150 characters, not bytes | Arabic path |
| RM23 | Delete folder | Library folder mistyped or gone: still lists the same-named RAW folder for deletion beside "it is not there" | Nothing for that name | skip mirrors when the main folder is missing | missing folder |
| RM24 | Storage | `_Culled` in the RAW tree (1,096 KB) is in no total | Counted in "Moved aside" and "Could be freed" | `space.py:154` looks in the library only | RAW pile |
| RM25 | Storage | Loose photos in a folder that has subfolders vanish from the rows, no note | A row or a note | `space.py:111`; add an "in the folder itself" row | loose file |
| RM26 | Search | "Photos and RAW files" (default) also returns 7 videos | Photos and RAW only | kinds filter in `search.py` | default kinds |
| RM27 | Search | "Faster than 1/250" includes 1/250 (310 against 200); "slower than 1/60" includes 1/60 (56 against 19) | Strict, or labels "or faster" | `core/find.py:435-437` | boundary |
| RM28 | Put a run back | Page, after a cull: From says `Photos/2026/Camping`, To says `Photos/_Culled/...`, the wrong way round. The move itself is right | From the pile, to the library | `app/tasks/undo.py:71` names one middle column but the row (line 123) has two cells, so every value sits one column to the right and the real "To" is dropped. Remove the first cell | cells per row equal columns |
| RM29 | Put a run back | Stopped part way: `cancelled` is False and History does not say so. Running it again finishes correctly | "Stopped part way" | `undo.py` apply sets no flag | cancel undo |
| RM30 | Put a run back | Move log capped (tested with a cap of 5; 306 moved): undo says "Files it moved 5", no warning. **CO16, still present** | Says it is partial | `undo.py:109` | capped run |
| RM31 | Exposure | Every tag write failing gives 5 done, 0 failed. **TK11, still present here** | 5 failed | `exposure.py:134` ignores what `tagwrite.add` returns | mocked failure |
| RM32 | History | Find blurry that only tagged says "Moved aside 6 photographs into the set-aside folder"; Cull says 113 photographs for 63 photos and their files | Tagged 6; 113 files | `history.py` AFTER and unit | both runs |
| RM33 | Cull, Thin | Inbox refused ("not inside the library"); Blur, Exposure, Brackets and Duplicates accept it. The sample's brackets are only in Inbox, so Thin finds 0 | Same rule, or say why | root checks in `cull.py`, `thin.py`; put brackets in the sample library | sample gives Thin rows |

### Low

- **RM34, Compare**: counts 3 videos as photos (316 against Library's 313). Photos with no full-frame equivalent are counted by real focal length though the help says they are left out.
- **RM35, Compare**: the month grid drops the "not said" row; the 5 photos are only in a note.
- **RM36, Delete folder**: a folder that contains `#recycle` fails with "Cannot move a directory into itself". Nothing lost.
- **RM37, Clean up**: a symlinked `_Culled` fails with "[Errno None] None".
- **RM38, Brackets**: a photo with no EXIF is "Unreadable 1", not "No capture time".
- **RM39, Exposure**: a second run tags the same photos again; Blur skips them.
- **RM40, Put a run back**: after a partial permission failure, empty `_Culled` folders remain. History still offers "Put it back" on a run already put back.
- **RM41, Search**: Stars from 7 is accepted ("7-5 stars").
- **RM42, all**: "Delete 1 piles". "There is no folder at ''" when Setup is empty.

Tests for the low ones: one assertion each, on the counts or text above.

## Suspicions

- RM5 in Blur, and RM9 in the Photos filter and albums: read in code, not run.
- Rows whose file has moved leave broken thumbnails: 7 image requests failed (404) after a run was put back; seen in the browser log only.
- Large libraries, SMB inode reuse and Windows file locks may change RM3 and RM7. Not tested.

## Difficulties (first-time user)

- **Two dry runs in Clean up.** The first list has no button. The reason names a box, "Yes - actually remove these", that the form calls "Confirm deletion", folded under Safety.
- **Every delete is refused without a `#recycle` folder.** Fine on a NAS; the sample has none, so Clean up and Delete folder cannot be learned there.
- **Three tools for one question.** Storage, Clean-up status and Clean up each show piles, with different totals (RM21, RM24).
- **The delete confirmation does not say which case applies.** It says "On a share with a Recycle Bin they can be restored... Without one..." when the app already knows.
- **Cull hides its main number.** The star limit is in a folded group and set to -1 (off); the result lists 250 photos left alone above the outcome.
- **"Check the list" on pages that only report** (Library, History, Compare). History opens empty until it is pressed.
- **Words**: "metered", "sidecar", "mirror tree", "at or below -1".
- **Tags cannot be undone.** Exposure, Blur and Brackets write into photos; the tool page should say so before Apply.
- **The sample** has blurry, badly exposed and bracketed photos only in Inbox, so tools aimed at the library find nothing.

## Checked and fine

- **library**: all 32 folders and totals (313 photos, 231 rated, 247 located, 176 RAWs) equal `shots()`; 12 filters; own skip option; corrupt files; unreadable folder reported.
- **search**: 38 of 42 single criteria (the others are RM9, RM27) and 60 of 60 random combinations equal `shots()`; bad dates refused. Page run gives the same answer form.
- **compare**: 7 grids equal truth apart from videos; same axis twice refused.
- **brackets**: 3 sets, 11 frames; blank tag writes nothing; tag writes 11 photos and 11 sidecars, found by Search; failures counted.
- **exposure**: the 4 planted photos found (plus one real +2EV frame); limits work.
- **thin**: on Inbox as a library, 3 sets, 8 spares; keeper rules; undo exact by hash.
- **cull**: 6 option sets; plan writes nothing, apply equals plan, rerun 0, undo exact by hash; also done through the page (113 out, 113 back). Unreadable folder blocks it. A read-only folder gives 38 done, 15 failed, reported.
- **blur**: exactly the 6 planted; tag and put aside; undo exact.
- **duplicates**: all 7 keep rules, preferred folders, re-saved on and off; undo exact; unreadable folder blocks it.
- **space**: sizes equal disk apart from RM7, RM24, RM25.
- **tidy**: counts equal disk; changes nothing.
- **cleanup**: nothing without Confirm; into the bin and back exact; nested piles not counted twice; `_Culled extra` untouched; a row edited to name a normal folder is refused at apply; cancel works.
- **delfolder**: refuses the library, its parent, RAW tree, Inbox, `#recycle`, `..` paths, a link to the library, and any folder holding a Setup tree; refuses without a bin; a year with RAWs deleted and restored exactly; a row edited to name the library is refused at apply.
- **history**: limits, filter, wording apart from RM10 and RM32.
- **undo**: twice does nothing; undo of undo; target exists again is refused and the new file kept; files removed by Clean up are reported as gone.
- **forget**: one tool, all, old; touches no photo; undo afterwards is blocked and explained; run numbers not reused.
- **Edge cases**: missing folder, file given as folder, empty Setup, zero-byte and truncated files, newlines and non-Latin names: no crash, nothing lost apart from the bugs above.

## Leaner (suggestions only)

| Tool | Suggestion | Reason |
|---|---|---|
| library | Keep; fold filters | The overall picture |
| compare | Merge into Library as a "Compare" view | Same data, report only |
| search | Merge with the Photos filter, keep the CLI | Same questions asked twice; results belong in the grid |
| brackets | Merge with Thin: "Tag sets" or "Keep one" | Same sets, same options |
| thin | See brackets | |
| exposure, blur | One "Check quality" tool | Same shape: find, then tag or put aside |
| cull | Keep; show the star limit first, fold tree boxes | Main task |
| duplicates | Keep; three keep rules up front, the rest folded | Seven rules is a lot |
| space | Keep | Sizes |
| tidy | Merge into Clean up | It is Clean up's list without the button |
| cleanup | Keep; one list with one confirmation naming bin or permanent | Removes the second dry run |
| delfolder | Keep in Folders as an action; tool page folded | You choose a folder where you see it |
| history | Keep; list on opening | |
| undo, forget | Keep as actions inside History only | Already opened from there |
| all | Fold per-run RAW, Previews, Develop boxes | They come from Setup |
