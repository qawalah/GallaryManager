# Organize and Develop: second bug sweep (O2D)

Code: `combo` at f36e300 (4.0.6 plus first-use fixes). Linux, as root. Every bug below was reproduced at least twice unless it says otherwise.
Scripts: `scratch/a_od/a1.py` to `a16.py`, `b1.py` (Explorer over HTTP, port 8914); shared helper `h.py`.
Trees in the steps: Photos (library), Raw, Prev, Video, Dev (develop), Inbox. RAW files hold no readable date, as in the app today.

Counts: critical 2, high 9, medium 12, low 13. The sample library run clean (1,049-row sort, undo, rename, re-mirrors, develop, file)
is right. What breaks is two different shots meeting on one name, an interrupted run, and RAW files moved a few at a time.

## Bugs

### O2D1. critical. Power rename: swapping or renumbering names gives photos each other's RAW and preview, and no Undo works
- Steps: `Photos/A/IMG_1..3.JPG`, each with `Raw/A/IMG_n.RW2`. Power rename IMG_1 to IMG_2, IMG_2 to IMG_3, IMG_3 to IMG_4. Check says 0 problems. Rename.
- Actual: `IMG_2.JPG` is photo 1, but `Raw/A/IMG_2.RW2` is still photo 2's RAW. Swapping folders Spain and Italy crosses the whole
  shoot: both RAW and preview folders keep their names. The result lists "IMG_2.RW2 is taken", but the photos are already renamed.
- Undo: for the folder swap, both the page's Undo and History put back 0. For the renumbering, History puts back 2 of 4 and leaves another wrong pairing.
- Expected: RAW and previews go through a waiting name as the photos do, and it can be put back. A later Cull or Send to develop acts on the wrong RAW.
- Cause: `core/renames.py:312` `give` waits only for names in `table`, which holds the rows, not their followers. `core/moves.py` `can_put_back` and
  `core/filesops.py` `undo` refuse when the old name is taken, although its holder is moving too.
- Also: with an `.xmp` or RAW beside the photos, the same swap is refused by `check` ("b.xmp is already in that folder"), because
  `movers` (`renames.py:263`, `:272`) leaves out followers. That is safe, but the renumbering then cannot be done at all.
- Fix: work out all followers first and add their paths to `table` and `movers`; let undo go through waiting names. Tests: swap and shift with RAW and preview, for files and folders, then undo.

### O2D2. critical. Two different shots with one name and different endings share a rating (Sort, Explorer, renames)
- Steps, sort: `A/x.JPG` + `A/x.xmp` (5 stars), `B/x.HEIC` unrated, same month. Sort into folders.
- Actual: `2022/07/x.JPG`, `x.HEIC`, `x.xmp`. The HEIC now reads 5 stars. No warning.
- Steps, RAW: `A/x.JPG` with no sidecar, `B/x.RW2` + `B/x.xmp` (another shot, 1 star). After the sort the JPEG reads 1 star and is paired with that RAW. Cull would take it.
- Steps, Explorer: move `B/x.png` into `A`, or rename `a.JPG` to `b.JPG` beside `b.HEIC` + `b.xmp` (Explorer or Power rename). It takes b's stars, and `Raw/A/b.RW2` as its RAW.
- Expected: numbered as one shot, as OD1's fix does for equal full names. Undo puts the sort back.
- Cause: `core/paths.py:419` `number_together` tests whole file names. The app matches on the name without its ending. `renames.check` and `filesops.rename` have the same gap.
- Fix: a shot's name is free only if no other shot's photo, RAW, video or `.xmp` in that folder has it. Test: JPG against HEIC, PNG and RAW.

### O2D3. high. Separate RAWs: "Copy instead of move", then the real run, orphans every RAW
- Steps: `A/y.JPG` + `y.RW2` + `y.xmp`. Run with Copy on (its help calls it "a way to try the tool out"), then with it off.
- Actual: the second run moves to `Raw/A/y_1.RW2` and `y_1.xmp`, beside an identical `y.RW2`. Double the space, and Re-mirror then
  reports `y_1.RW2` as "no photo of that name anywhere".
- Expected: the copy is already there, so only the original is removed.
- Cause: `app/tasks/unpair.py` checks `already_at` only when `copy_only`. Fix: check it always; on a real run, take the original away. Test: copy, move, one RAW.

### O2D4. high. Separate RAWs and Re-mirror RAWs number a RAW and its sidecar separately
- Steps: `Raw/A/y.RW2` exists (another shot, no `.xmp`). Library has `A/y.JPG`, `y.RW2`, `y.xmp` (1 star). Run either tool.
- Actual: the RAW lands as `y_1.RW2` and its sidecar as `y.xmp`. The other shot's RAW now has 1 star, and the new one has none.
- Cause: `safe_target` per file in `unpair.py` plan and `:172`, and in `remirror.py` plan. Fix: `number_together` per shot, as in Sort. Test: as above, both tools.

### O2D5. high. Stop, then run again, leaves the rating behind for good
- Steps: `k.JPG` + `k.xmp` (5 stars). Sort, Stop after the first file, run again. Same with Re-mirror RAWs, Separate video and an Explorer move.
- Actual: the photo has moved, the `.xmp` stays in the old folder, the photo is unrated. The second run has 0 rows; Sort calls the sidecar an orphan. Stopping
  one row later leaves the RAW or preview behind in the same way.
- Expected: Stop waits for the end of the shot, or the next run picks up the rest.
- Cause: every `apply` checks `cancelled()` per file, not per shot (`bydate.py:963`, and the loops in `remirror.py`, `videos.py`, `remirror_previews.py`, `filesops.run`). Test: stop at 1, 2, 3; rerun; rating kept.

### O2D6. high. When a photo cannot be moved, its sidecar and RAW go without it
- Steps: make the move of `k.JPG` fail (simulated "Permission denied"; on Windows a file open in Lightroom does this). Sort, or move in the Explorer.
- Actual: `A/k.JPG` stays and `k.xmp` (and the RAW, in Sort) go to `2024/05`. The photo reads unrated.
- Same when the photo is deleted between the list and Apply: its sidecar is moved alone.
- Cause: `app/registry.py:1230` and `filesops.run` tell `moves.leaving` that everything planned is going, so `stays_needed` never sees the photo that stayed.
- Fix: if a shot's first file fails, skip the rest of that shot with one line. Test: one failing file, rating kept.

### O2D7. high. `x.JPG` takes the finished edit of `x_1.JPG`
- Steps: `A/x.JPG` and `A/x_1.JPG`, both 5 stars, different shots (Sort makes such names itself). Send to develop, file only the export `x_1.jpg`, send again.
- Actual: `x.JPG` is recorded as developed ("DONE - x_1.jpg is already in Developed") and its copy is taken off the tablet, never edited.
  A later sort moves the edit into `x.JPG`'s new month, away from `x_1.JPG`.
- Cause: `core/paths.py:362`: any `name_<digits>` counts as a second export. Fix: not when that name is a photo in the folder. Test: both cases.

### O2D8. high. Re-mirror RAWs no longer follows single photos or small shoots (side effect of OD8's fix)
- Steps: a shoot of 6 with RAWs; move 2 photos to another folder; Re-mirror. Or rename a folder that has 2 photos.
- Actual: 0 moved, "left alone - it may belong to ..., but that is name only - no capture time". The name exists once in each tree. A sort after
  that also leaves the RAWs, and lists the photo as both moved and skipped. File developed refuses exports of RAW-only shots the same way.
- Expected: the tool's help: "a photo moved to another shoot is still found".
- Cause: `core/pairs.py:240` needs a date, and `core/exif.py` `exif_block` reads only JPEG and HEIC, so a RAW has no date without an `.xmp`. The way out,
  `together` (`remirror.py:136`), needs 3 or more RAWs and 80% of the folder.
- Fix: read the date and camera from TIFF-based RAWs (ARW, NEF, CR2, DNG, RW2 and others), as already done for HEIC. That makes pairing sure everywhere. Until
  then, tick-to-accept for a name that is unique in both trees. Test: 2 of 6 moved.

### O2D9. high. Re-mirror puts aside the RAWs and previews of shoots you told it to skip
- Steps: `Photos/A` in "Skip these folders" or in Setup's Skip everywhere. Re-mirror RAWs, or Re-mirror previews, with unmatched files set to "Move to _Culled".
- Actual: `Raw/A/x.RW2` goes to `Raw/_Culled/A`, with the reason "its photo is in A ... Not a lost file". Clean up can then delete it for good.
- Cause: `remirror.py:193` moves aside even when it has just found the photo; `remirror_previews.py` never looks. Fix: put aside only when no photo of
  that name exists anywhere, or it is in `_Culled`. Test: skipped shoot, 0 rows.

### O2D10. high. Send to develop sends another photo's RAW
- Steps: `A/P1.JPG` (2024, 5 stars, no RAW), `B/P1.JPG` (2019) with `Raw/B/P1.RW2`. Send.
- Actual: the 2019 RAW goes to `Dev/A/P1.RW2` as "5 stars - the RAW file". Sort and Cull refuse this match.
- Cause: `app/tasks/develop.py:266` does not check `m.confident`. Fix: check it, with a line in the skipped list. Test: as above.

### O2D11. high. A copy that fails half way (disk full, share dropped) leaves a cut-off file that is then trusted
- Steps: simulated "No space left on device" half way through the copy, then a good run.
- Actual: Separate RAWs: the cut-off file keeps the name `x.RW2`, the whole one becomes `x_1.RW2` and pairs with nothing. Send to develop: the half JPEG stays and is
  treated as sent. File developed with Keep the export: cut-off `x.jpg` plus `x_1.jpg`. An Explorer copy leaves half a file too.
- Cause: bare `shutil.copy2` to the final name: `unpair.py:175`, `develop.py:507`, `filed.py:292`, `filesops.py:381`, `:452`, `moves.py:133`.
- Fix: one `copy_whole()` in `core`: write `.part`, check the size, `os.replace`, remove on failure. Test: failing copy, nothing at the target.

### O2D12. medium. Undo of Separate RAWs or Re-mirror leaves copied sidecars, and the next run uses the old rating
- Steps: `y.JPG`, `y.RW2`, `y.xmp` (5 stars). Separate, Put it back, rate 1 star, separate again. Actual: `Raw/A/y.xmp` still says 5 and is the one read;
  the new one is `y_1.xmp`. On the sample, 28 such files stay after one undo.
- Cause: `core/moves.py:130`: a shared sidecar is copied and not written down. Fix: record copies separately; undo removes one that is unchanged. Test: tree equal after undo.

### O2D13. medium. Renaming a photo leaves its finished export behind and forgets it was developed
- Steps: `x.JPG` developed, `A/Developed/x.jpg`. Rename to `z.JPG` in the Explorer or Power rename; Send to develop.
- Actual: the export keeps the name x, and z is sent to the tablet again as undeveloped. An Explorer move does take the export along.
- Cause: `core/renames.py:386` `followers` has no `developed_beside`; the ledger key holds the file name. Fix: add both. Test: rename, then 0 to send.

### O2D14. medium. Renaming a RAW (or a preview) breaks its link to the photo
- Steps: Explorer, `Raw/A/a.RW2` to `n.RW2`. Actual: the preview becomes `n.jpg`, the library's `a.JPG` keeps its name, so it has lost both.
- Cause: `renames.py:406`: `partners()` returns only RAWs and previews, never the library file. Fix: include it, or refuse. Test: rename from each tree.

### O2D15. medium. Deleting a RAW in the Explorer also deletes the photo's preview
- Steps: delete `Raw/A/x.RW2` with Previews follow on (the default). Actual: `Prev/A/x.jpg` goes to the Recycle Bin; the photo is still in the library. Undo works.
- Cause: `core/filesops.py` `delete` calls `partners` from any tree. Fix: previews follow the library's photo only. Test: that.

### O2D16. medium. An export folder name typed for one run is forgotten by the other tools
- Steps: File developed with Subfolder name Curated (Setup says Developed), then sort. Actual: the photo moves, `A/Curated/x.jpg` stays, and nothing lists it: Curated is now a skipped folder.
- Cause: `core/paths.py` `developed_name` knows only Setup's name. Changing the name in Setup leaves older `Developed` folders behind in the same way.
- Fix: keep a list of names ever used, and look in all of them. Test: file as Curated, sort, together.

### O2D17. medium. A folder can be renamed to, or sorted into, a name the app never looks in
- Steps: Explorer or Power rename `Spain` to `Developed`, `_Culled` or `immich`; or Sort with Destination folder `Photos/_Culled`. Actual: accepted, and every photo disappears
  from the app. Under `_Culled`, Clean up treats it as its pile.
- Cause: `renames.trouble` (`:176`) and the `into` checks in `bydate.py` do not call `skip_folder`. `naming.problem` does. Fix: same check. Test: each name.

### O2D18. medium. Re-mirror, "Move them to _Culled", takes RAW-only photos out of the library
- Steps: a RAW-only shot `Photos/2022/Spain/lone.RW2`, that choice on. Actual: goes to `Raw/_Culled/Spain/lone.RW2` (the year is lost), while the plan says "The library is never changed".
- Cause: strays join the unmatched list; `relative_under` against the wrong root (`remirror.py:193`). Fix: leave library RAWs with no photo, as Separate RAWs does. Test: that.

### O2D19. medium. Send to develop takes back copies of folders it was told to skip
- Steps: send A and B; run again with Skip these folders = A. Actual: A's copies are removed as "developed, or no longer above its rating".
- Cause: `develop.py`, the prune part: `places` ignores the skipped folders. Fix: leave copies whose original is in one. Test: 0 taken back.

### O2D20. medium. Explorer leaves a video's proxy and thumbnail behind
- Steps: move or rename `c.MP4` with `c.LRV` and `c.THM`. Actual: only `c.xmp` follows. Separate video and Sort do take them.
- Cause: `core/paths.py` `companions` covers `.xmp` only. Fix: one shared companions rule. Test: move and rename.

### O2D21. medium. Explorer: a RAW beside its JPEG follows a rename but not a move
- Steps: `A/x.JPG` + `A/x.RW2`. Move the JPEG with RAW files follow on. Actual: the RAW stays. Rename takes both.
- Cause: `filesops.gather` uses `partners` only. Fix: the same list as `followers`. Test: a move of one takes both.

### O2D22. medium. Send to develop never sends a RAW that is not in the RAW tree, and never mentions RAW-only shots
- Steps: `A/y.JPG` (5 stars) + `A/y.RW2`: "no RAW in the RAW tree matches it". A 5-star RAW-only file: 0 examined, 0 sent, nothing said.
- Expected: the RAW beside the photo is used; RAW-only shots are sent, or counted with a reason. Cause: `develop.py`, the index is built from the RAW tree only and the loop takes only pictures.

### O2D23. medium. Send to develop copies the whole tablet folder again after a sort or a folder rename
- Steps: sample, Send, sort by month, Send. Actual: 113 files copied out and the same 113 removed. A copy edited in place stays under the old folder and the photo is also sent a second time.
- Fix: when `develop_sent.json` knows the original by identity, move the copy to its new place. Test: rename a shoot, 0 copied.

### Low
- **O2D24.** Re-mirror previews turns `p.jpg.xmp` into `p.xmp`, or `p_1.xmp` when both exist (`remirror_previews.py:72` `also`).
- **O2D25.** Power rename, Start at level: with nothing picked, 0 and 1 list the same folders, and level 2 with 1 level to list is empty. Help says 1 skips them (`renames.py` `listing`: top rows are depth 1, not 0).
- **O2D26.** Power rename plan reads Levels to list 0 as 1 (`rename.py`, `or 1`) and ignores Start at level, so its figures differ from the table.
- **O2D27.** Skip these folders on File explorer and Power rename does nothing: 2 folders with it and without.
- **O2D28.** Send JPEG from 0 stars still never sends an unrated photo; help says "this many stars or more".
- **O2D29.** Re-mirror video ends with "The library is photos now...", the text of Separate video (shared `apply`).
- **O2D30.** Copying a photo into its own folder fails with four "are the same file" lines showing full paths. Make a numbered copy, or say it plainly.
- **O2D31.** Undo leaves folders the run made or emptied: `Photos/B/Developed`, `Prev/B`, `Raw/B` (Explorer).
- **O2D32.** A symlink to a photo moved in the same sort is reported as failed and is left broken. Undo repairs it.
- **O2D33.** A name of 250 letters that needs a number, or a preview, fails with "File name too long". Reported, nothing lost.
- **O2D34.** File developed: two exports of one name in different sub-folders are planned to one target; the second lands as `x_1.jpg` unsaid. An `.xmp` beside an export stays in the Inbox.
- **O2D35.** Separate RAWs says "Files to move" when Copy is on, and for sidecars that are copied for the photo that stays.
- **O2D36.** With no library in Setup, Separate RAWs and Separate video say "Nothing says which tree  belongs to..." and refer to a box, "The library (the anchor)", that is not on the form. The others say "No folder is chosen".

## Suspicions (not proved)
- Deleting a photo leaves its Developed export, which nothing lists after that. It may be meant: `bydate.py` says you may still want it.
- A photo changed in the library after it was sent is never refreshed on the tablet (the target exists).
- A RAW is sent without its `.xmp`, so its stars and corrected time do not reach Lightroom.

## How each output is picked up by the others

| After | Sort | Separate / Re-mirror RAWs | Previews | Develop / File | Undo |
|---|---|---|---|---|---|
| Sort | rerun 0 | in step, 85 of 85 | in step, 402 of 402 | copies made again (O2D23) | same by hash |
| Separate RAWs | RAW follows | rerun 0; O2D3, O2D4 | fine | RAW found; not before (O2D22) | leaves sidecars (O2D12) |
| Rename photo | fine | follows; swaps cross (O2D1) | follows; same | export left, sent again (O2D13) | swaps fail (O2D1) |
| Rename folder in the app | fine | follows | follows | fine | fine |
| Folder renamed outside the app | RAW may stay (O2D8) | 3 or more RAWs yes, fewer no (O2D8) | follows | fine | not recorded |
| File developed | export travels; not Curated (O2D16), not `_1` (O2D7) | untouched | untouched | taken off the tablet | not recorded as developed any more: right |
| Stop | O2D5 | O2D5 | whole files | whole files | puts back what moved |

## Tool x option checked
Each option ran through plan (nothing written), apply, disk against plan, rerun, undo by hash where files move. "ok" means all of that held.

| Tool | Options | Result |
|---|---|---|
| Sort into folders | folder (1, several, blank, missing), into (library, new, too deep, RAW tree) | ok; O2D17 |
| | shape (date, week, range, Hijri, place, unknown), pattern, hijri_shift, range_gap_hours, week_starts | ok |
| | city_within_km, country_within_km, town_at_least, place_names | ok, folders changed as expected |
| | move_video, near_hours 0 and 240, shift_minutes, mirror off, raw, previews, skip_here | ok |
| Import place names | dump (zip; bad, empty, missing), countries, regions | ok |
| Separate RAWs | folder, mirror, raw, unpaired, tidy, skip_here; copy | ok except undo (O2D12); copy O2D3 |
| Re-mirror RAWs | library, mirror, raw, only, gather_library, tidy; orphans (3), skip_here | ok; O2D9, O2D18 |
| Separate video | folder, mirror, video, by_time, near_hours, shape (5), shift_minutes, skip_here | ok |
| Re-mirror video | near_hours, shape, shift_minutes; library and video from Setup only | ok, O2D29; tidy ran with nothing to tidy; skip_here not checked |
| File explorer (HTTP) | list, deep, status, marks, size, move, copy, delete, mkdir, rename, undo, fence; with_raw, with_previews on and off | O2D2, 5, 6, 14, 15, 20, 21; skip_here O2D27 |
| Power rename | table, check, apply, undo, find and replace, case, tidy, number, pattern; start, depth | O2D1, 2, 13, 25, 26; with_raw and with_previews off not checked |
| Make previews | folder, mirror, previews, profile, long_edge, quality, brackets, bracket_tag, carry_tags, rebuild, skip_here | ok |
| Re-mirror previews | orphans (2), tidy, skip_here; library and previews from Setup only | O2D9, O2D24 |
| Send to develop | folder, raw_at_or_above, jpeg_at_or_above, colour, labels, tags, tags_rule, tags_all, brackets, prune, spot_done, mirror, develop, skip_here; raw from Setup only | ok except O2D7, 10, 19, 28 |
| File developed | inbox, folder, where (2), subfolder, tidy_resync, keep_exports, skip_here | ok except O2D16, O2D34 |

## Checked and fine
- Command line: all 12 tools plan, show help, and refuse an unknown option with code 2.
- Missing and empty folders, library equal to the Inbox, no library: refused in words, no traceback.
- Zero-byte, corrupt, no EXIF, read-only file, Arabic, emoji, newline, %, quote, leading dash and space, several dots: handled or listed.
- `a.xmp` and `a.JPG.xmp` both travel with a sort. Explorer refuses taken names, reserved names, lost endings, paths outside the fence.
- Re-synced exports: cleared to the Recycle Bin, put back by Undo, record kept. Previews: rerun 0, a size change is noticed.
- Not covered: the web forms in a browser, real RAW files, Windows, moves between drives, permissions as a normal user (failures simulated).

## Difficulties
- The two pairing tools give long "may belong to" lists with no button to accept one.
- "Trees from Setup" says "does not stop RAW files or previews moving" on tools where neither moves, such as Make previews.
- After Separate RAWs, nothing says the RAW tree has its own copy of the rating.

## Leaner: simpler without merging or removing anything
- **All moving tools**: one shared "move a shot" step: photo, sidecars, RAW, preview, exports; one number, one stop point, one failure. It would fix O2D2, 4, 5, 6, 13, 14, 20 and 21, now spread over 8 modules.
- **All copying tools**: one `copy_whole()` (O2D11).
- **Trees from Setup** and the tree boxes: fold into a closed "Trees" group everywhere, one line: "Using the trees from Setup". The boxes appear when it is off.
- **Sort into folders** (18 options): show folder, destination and pattern. Fold places unless the pattern uses one, and Hijri and range likewise.
- **Import place names**: offer it on the Sort result when a place pattern is chosen and there is no table. Fold the two extra files.
- **Separate RAWs**: keep folder on show; the rest is already folded. Say "copied" or "moved" per row.
- **Re-mirror RAWs**: "Leave them" and "Only list them" do the same thing; keep both values, show them as one choice. Group skipped rows by reason.
- **Separate and Re-mirror video**: near_hours and shift_minutes must match in both, says the help. Read them from one place.
- **File explorer**: list "what goes along" before a move, with counts. Hide Skip these folders, which does nothing.
- **Power rename**: use one list for check, apply and undo. Hide Start at level until a folder with levels is listed.
- **Make previews**: show long side and quality only when the size is Custom.
- **Re-mirror previews**: offer it from the Make previews result when previews are out of place.
- **Send to develop** (15 options): the thresholds come from Setup; show them as one sentence with Change. Fold tags. Two short lists: to send, to take back.
- **File developed**: show export folder and destination; fold the rest. Say at the top how many match, how many do not, and how many are back again.
