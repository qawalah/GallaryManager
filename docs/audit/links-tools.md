# links-tools: connections between tools and the rest of the app

Commit a0bd79e, full sample (659 files, 316 in the grid). Disk was compared by file hash before and after each chain.
Scripts are in this folder (`t*.py`, `s*.py`, `c*.py`, `ui*.py`; `h.py` is the harness).

**No chain of moves lost a file.** Every sort / cull / unpair / remirror / duplicates / clean up / delete / rename + undo chain kept the same hashes.
Two things do destroy or strip data: LT1 (Remove sample) and LT2 (shared sidecar).
The larger problem is that the disk is right and the screens are wrong: LT3, LT4, LT5.

**Safety note.** Until the coordinator's message my server and CLI ran without `ALLOWED_ROOTS`. I checked the surviving run logs, the repo, and looked for `#recycle` folders outside the audit area: nothing was moved or written outside this folder. The logs of the earliest runs (t1-t3, ui1-ui3) had been replaced by later sample rebuilds; those scripts were only given paths inside this folder. Everything after ran fenced, plus a path guard in `h.py`, because **the CLI does not read `ALLOWED_ROOTS` at all** (only `app/server.py` does).

## Bugs

### LT1. critical. Remove the sample library permanently deletes the user's own files in it, saying "Nothing of yours is in it"
- Steps: build the sample; put `my own.txt` in `Photos/` and `mine.md` at the top; Sample library > Remove > Apply (`s7.py`).
- Actual: plan says "1,106 files ... Nothing of yours is in it"; the whole folder is removed outright, no bin; result says "Nothing of yours was in it."
- Expected: files the app did not make are listed and kept, or the promise is not made. A first-time user is told to practise here and may copy in photos.
- Cause: `core/demo.py:841` `shutil.rmtree(root)`; wording `app/tasks/demo.py:87,175`.
- Fix: keep a list of built files (or compare with the recipe) and move or keep the rest; at least count and name foreign files in the plan.
- Test: sample + one foreign file -> plan names it, and it survives Remove.

### LT2. high (metadata). A JPEG and RAW side by side share one .xmp; acting on one takes the other's stars and tags
- Steps: `Inbox/DSC01184.JPG` + `.ARW`; give the RAW 4 stars (writes `DSC01184.xmp`); then delete, rename or move only the JPEG (`s3.py`), or Cull the JPEG with RAW at -1 (`s4.py`), or Separate RAWs.
- Actual: the .xmp goes with the first file. Delete/rename/move: RAW reads 0 stars. Cull: RAW loses its tag and stars. Separate RAWs: the JPEG loses the tag it showed. Nothing says so. The Delete dialog also promises "with their RAWs", but the RAW beside it stays. Undo brings the .xmp back.
- Expected: the sidecar stays with (or is copied to) whichever file remains.
- Cause: `companions()` `core/paths.py:293`, used by `quickedit.delete` (:334), `filesops.gather`/`rename` (:237/:353); `sidecar_path` in `app/tasks/cull.py:162`. `quickedit.copies` (:70) only looks in OTHER trees.
- Fix: one shared rule: if another photo with the same stem stays, copy the sidecar rather than move it. Treat a same-folder RAW as a copy of the shot.
- Test: pair + shared xmp, one test per operation: both files keep their rating.

### LT3. high. Stars, colours, tags, stripped locations and deletes made in the viewer or selection bar never reach the index
- Steps (`ui1.py`, `t2.py`): Photos, select 2, Rate 5 stars. Or select 2, Delete.
- Actual: toast says done, disk is right, but the grid redraws with the OLD stars; a tag filter finds 0 while Search finds 1; Places count unchanged; deleted photos stay as tiles whose picture is 404. Index says `stale: false`, rail says "up to date". It waits for the 5-minute re-walk: measured 361 s (`s8.py`).
- Expected: the grid shows what was just written.
- Cause: `core/quickedit.py:96 _forget` / `:385 _gone` / `:391 undo` clear the facts cache only; none calls the catalogue. `filesops` does (`_tell`).
- Fix: after each quick edit re-read those entries in the catalogue; tell it `gone`/`moves` for delete and undo.
- Test: POST stars/tag/unlocate/delete/undo, then `/api/timeline` is right at once.

### LT4. high. A photo marked and then moved or renamed keeps the OLD stars and tags in Photos for good
- Steps (`t3.py`): set 5 stars + tag "giraffe" on a photo; move its folder in File explorer (also: rename the photo in the viewer).
- Actual: disk 5, grid 2, tag filter 0. An ordinary index pass does not mend it (`stale: false`). Only "Re-read library" does.
- Cause: `core/catalogue.py:387` `followed()` carries the old entry but stamps it with the file's NEW signature, so later passes think it is current. Follows from LT3.
- Fix: carry the entry only when its old signature was still current; otherwise leave the signature blank so the next pass reads it.
- Test: rate, `followed(move)`, refresh -> new rating.

### LT5. high. After any Apply or Undo, Photos shows files where they used to be, and an open page never corrects itself
- Steps (`ui3.py`, `ui4.py`): sort `2022/To sort` by month, go to Photos.
- Actual: grey tiles and 404s; the viewer says "No preview can be made of this file". The server corrects itself after 48-60 s. **The open page still showed 10 dead tiles after 200 s** while the rail said "up to date"; it needs a reload or leaving the screen.
- Expected: the grid is right when you return to it, or at least by the next pass.
- Cause, two parts: (a) `app/server.py` `Job.run` only calls `catalogue.touch()`, picked up by the 60 s loop, although `result.moves` holds every move; (b) `app/web/library/js/01-router.js:101 tickIndex` redraws only if it saw `building` on the previous poll, and idle polls are 45 s apart, so a short pass is missed.
- Fix: (a) give `result.moves` to `catalogue.followed` when a run ends (fix LT4 first); (b) redraw whenever `changes` moved, without the `was` condition.
- Test: server: bydate then `/api/timeline` has no missing path. Page: `changes` goes up between two idle polls -> grid reloaded.

### LT6. high. A selection over several folders: 7 of the 10 tools take only the first folder, and say they took them all
- Steps (`ui2.py`): select 3 photos in 3 folders, open each tool.
- Actual: Geotag, Send to develop, Separate RAWs, Make previews, Cull, Find duplicates and Fix the clock get `Photos/Scans` only. The note reads "3 photos in 3 folders". Sort, Tag and Apply label get all three.
- Expected: all folders, or a note naming what was left out.
- Cause: `04-selection.js:263 fillFolders` uses `folders[0]` when the option is not `many`.
- Fix: make those folder options `many`, or say "only the first of 3 folders: X".
- Test: page test per offered tool, selection across two folders.

### LT7. high. Copy ratings fails on a photo that already has a rating in its sidecar (audit MD10, still present; raised from low-medium)
- Steps (`c2.py G`): make previews of `2021/Cappadocia`, give preview DSC02200 1 star, Copy ratings.
- Actual: "1 x read back # instead of #"; library still reads 3 stars while the RAW now says 1, so the next cull keeps the JPEG. 36 sample library sidecars hold a rating, so a new user will hit it.
- Cause: `core/exifwrite.set_rating` writes the JPEG but not the sidecar that wins; check at `app/tasks/ratings.py:351`.
- Fix: move the viewer's rule (`quickedit.set_stars`) into `set_rating`; word the message without `#`.
- Test: JPEG + sidecar rating 3, copy 1 -> reads 1.

### LT8. high. Renaming one photo, or a folder, in the viewer or File explorer leaves its RAW and preview behind
- Steps (`s1.py`): rename `DSC02210.JPG` to `Tower.JPG`.
- Actual: RAW stays `DSC02210.ARW`; the photo no longer lists it; Re-mirror RAWs calls it "no photo of that name anywhere", so later sort/cull leave it. Renaming a FOLDER in the explorer leaves the RAW folder under the old name (Re-mirror can mend that). Power rename does carry the folder.
- Expected: the explorer's own summary: "Copies, moves, renames ... with RAW files and previews following".
- Cause: `core/filesops.py:353 rename` handles sidecars only.
- Fix: rename partners (and mirrored folders) as Power rename does. Also log it as an explorer rename: History calls it "Power rename".
- Test: rename a photo with RAW and preview -> all three renamed, undo restores all.

### LT9. medium. Undoing File developed leaves the photo recorded as developed
- Steps (`s6.py`): develop, file an export, Put it back, plan develop again.
- Actual: the export is back and no Developed copy exists, but develop still says "Developed already 1" and plans to take the copy off the develop tree. The photo is never sent again.
- Cause: undo moves files only; the record written in `app/tasks/filed.py` (~:290) stays. Undo does not mention it.
- Fix: undo of a `filed` run removes its records, or its plan says they stay.
- Test: filed -> undo -> develop plan does not take it back.

### LT10. medium. Sort into folders and Tag photos never run in a flow unless "watches" is set by hand
- Steps (`s6.py`): save a flow with either tool and an explicit folder; run it.
- Actual: saves without a warning; the run says "nothing it could work out is not there (not set) - Setup is where that is set" and does nothing.
- Cause: `core/flows.py:302 watched_key` skips `many` folder options; message at `app/tasks/automation.py:70,183`.
- Fix: accept `many` folders or the step's own folder; refuse at save; rewrite the message.
- Test: flow with bydate + folder runs.

### LT11. medium. A changed photo is still culled from an old plan
- Steps (`s2.py`): plan a cull; clear one photo's stars, rename another; Apply.
- Actual: the now-unrated photo is culled although "An unrated photo is never culled". The renamed photo stays but its RAW is culled alone. Missing files are correctly counted as failed.
- Cause: `app/tasks/cull.py` apply re-checks only that the file exists.
- Fix: re-read the rating before moving; treat JPEG + RAW + sidecar as one unit.
- Test: as the steps.

### LT12. medium. Tag photos on a file that has gone reports success and leaves a stray .xmp
- Steps (`s3.py`): plan tags on Scans, rename `scan-001.jpg`, Apply.
- Actual: "5 done, 0 failed"; `scan-001.xmp` made for a photo that is not there. A later file of that name would take on its tags.
- Cause: `app/tasks/tags.py:281` does not check the photo exists. Fix: check, count as failed. Test: as the steps.

### LT13. medium. File explorer ignores the "one writer per tree" lock
- Steps (`s4.py`): start Tag photos on the library; while it runs, rename a folder in it from the explorer. A second tool is refused correctly.
- Actual: rename allowed; 16 photos fail in the tag run.
- Cause: `claim_trees` covers `Job` only; `FileJob`, `_files`, `_rename_many`, `_photo_edit` do not ask.
- Fix: refuse explorer moves/renames on a held tree with the same message. Test: hold a tree -> 409.

### LT14. low. Moving a photo onto its own folder renames it `_1` (audit CO6, still present), with its RAW and .xmp
- `s3.py`: move `DSC02200.JPG` into its own folder -> `DSC02200_1.JPG/.xmp/.ARW`. Cause `core/filesops.py gather`. Fix: skip when source and target are the same.

### LT15. low. History is not complete
- Stars, colours, tags, New folder and the toast's Undo add no row; only strip location, delete, rename and moves do. A delete undone from the toast still shows as a delete, and Put it back on it offers 0 files. Yet the viewer's History tab says History "records every run".
- Fix: record the toast undo and quick edits (grouped), or change the sentence.

## Matrix
ok = right at once; slow = right on the server after up to 60 s (the open page may not follow, LT5); ~6 min = waits for the re-walk (361 s measured); wrong = stays wrong.
Photos, counts, Home, Albums, People, Places and Library folder board all answer from one index, so they go wrong together. I sampled Photos on every row and Places/filters where named; the others follow from the shared index and were not each opened after each operation.

| Operation | Photos grid + index screens | Viewer / thumbnails | RAW, preview, .xmp | History + undo | Other tools (read disk) |
|---|---|---|---|---|---|
| Sort into folders | slow | wrong until redraw (404) | ok | ok | ok |
| Cull | slow | same | ok; wrong for a side-by-side pair (LT2) | ok | ok |
| Separate RAWs | not checked | not checked | ok; JPEG loses shared .xmp (LT2) | ok | ok |
| Re-mirror RAWs | not checked | not checked | ok | ok | ok |
| Find duplicates | not checked | not checked | n/a | ok, same result on repeat | Clean up misses the Inbox pile |
| Clean up (to bin) | not checked | not checked | ok | ok; undoing the older cull refuses cleanly | ok |
| Delete folder | slow (16 dead tiles) | 404 | ok | ok | ok |
| Undo (any run) | slow | 404 meanwhile | ok | ok | wrong after File developed (LT9) |
| Tag / label tool | not checked | not checked | ok | n/a (no moves) | ok |
| Pin / strip location | slow (Places 247 -> 252 -> 247) | - | - | cannot be undone, says so | ok |
| Copy ratings | - | - | wrong with sidecar (LT7) | n/a | cull misjudges |
| Viewer / bar: stars, colour, tag, strip | ~6 min (LT3) | viewer ok, grid old | ok | no row (LT15) | ok |
| Viewer / bar: delete, toast undo | ~6 min | 404 | ok; LT2 | undo has no row | ok |
| Mark, then move or rename | **wrong for good** (LT4) | wrong | ok | ok | ok |
| Explorer move | ok | ok | ok (folder and RAW folder) | ok | ok |
| Explorer / viewer rename | ok | ok | **RAW left** (LT8) | ok, wrong name | wrong |
| Power rename (folder) | ok | ok | ok | ok | ok |
| File developed | left out by design | - | ok | record stays (LT9) | wrong |
| Flow (cull step) | slow | - | ok | ok, "automation" | ok |
| Change on disk outside the app | ~6 min | 404 | - | - | ok |
| Setup: library folder | ok (4 s) | - | - | - | ok |
| Remove sample | ok (2 s), trees cleared | - | - | - | LT1 |

## Suspicions
- Find duplicates on the Inbox leaves `Inbox/_Duplicates`, but Clean up on its defaults reports 0 piles. It may be meant to need the Inbox typed in.
- The CLI ignores `ALLOWED_ROOTS`. CLAUDE.md says it fences "the page", so perhaps by design, but a scheduled task on the NAS is unfenced.

## Difficulties
- A selection is widened to whole folders: 1 photo picked -> a tool that acts on every photo in its folder. The note says so, but "Send to develop - Copies these out" says the opposite.
- "Something changed, refreshing soon" is the only hint after an Apply, in small print at the bottom of the rail.
- "No preview can be made of this file" for a photo that has simply moved.
- Cull by default moves only RAWs (JPEG threshold -1), so the photos stay in the grid and it looks as if nothing happened.
- Undo of a tag, pin or label run is offered nowhere; the message explains it only after trying.

## Checked and fine
- Sort Inbox -> Separate RAWs -> undo both (`c1a.py`): pairs stay mirrored, 0 files lost.
- Folder renamed on disk -> Re-mirror RAWs -> undo (`c2.py A`).
- Previews -> rate -> copy -> cull -> undo (`c2.py B`): JPEG, RAW, preview and both .xmp move together.
- Duplicates -> undo -> again (`c2.py C`): same result.
- Cull -> Clean up -> undo cull: refused file by file; undo Clean up, then cull: everything back.
- Undo of an older run after a rename, and two undos in the wrong order (`s1.py`): each refuses what moved, and the right order recovers everything.
- Stale sort plan with the target name now taken: other file kept, no overwrite.
- Develop -> file -> develop: sent copy taken back; Developed folder follows a sort and its undo.
- Two tools at once, and a flow with a manual run (`s4.py`, `s9.py`): second refused with a clear message.
- Setup library change, back again, and people names: followed within 4 s.

## Leaner
- Explorer rename + viewer rename + Power rename: keep the screens, use ONE rename routine (fixes LT8).
- `quickedit.undo`, `filesops.undo` and the undo tool: merge into one that logs itself and tells the index.
- One "files changed" call (moves, gone, re-read) used by jobs, explorer and viewer in place of `touch`, `_tell`, `_forget`. This alone fixes LT3-LT5.
- Selection bar: Sort, Develop and Geotag appear as buttons and Sort again under Tools; one list would do.
- Separate RAWs / Re-mirror RAWs, Separate video / Re-mirror video, Make previews / Re-mirror previews: keep, but group as three "mirror" tools with two actions each.

## Not covered
- Albums, People, Home and the Library survey were not opened after every operation (see the note above the Matrix); "not checked" cells are untested.
- Label names, camera names, RAW tree changes: not tested as open screens following Setup.
- Geotag from a timeline, sort by place, Fix the clock, Re-mirror video/previews, Power rename of single files, HEIC, the phone layout, Windows.
- The app's own timer firing a flow (flows were run with Apply). `ALLOWED_ROOTS` with real NAS mounts.
- In the browser tests, tools were opened and hand-overs made by calling the page's own functions, and Apply was sent through the API, not by mouse clicks.
