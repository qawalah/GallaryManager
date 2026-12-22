# Organize and Develop: bug sweep (organize-develop, OD)

Tools: bydate, import-places, unpair, remirror, videos, remirror_video, files (explorer), rename, previews,
remirror_previews, develop, filed. Linux, run as root unless stated. All bugs below were reproduced.
Scripts: `t1.py` to `t17.py` in this folder (harness `h.py`; explorer and rename over HTTP on port 8105).
Paths are inside the sample: Photos = library, Photos Raw, Previews, Video, Develop, Inbox.
Line numbers are from the checkout on 2026-12-22.

**Incident.** One of my fence tests asked the explorer to move `/etc/hostname`. The server ran with no `ALLOWED_ROOTS`,
so it did it, and it also copied 5 test files to `/tmp`. I moved the file back (content, owner, mode and time checked) and
deleted the 5 copies after checking they were mine. Later tests ran with the server fenced to my sample.

## Bugs

### OD1. critical. Sort into folders, Explorer: when two photos share a name, one gets the other's rating
- Steps: `A/x.JPG` (no sidecar), `B/x.JPG` + `B/x.xmp` (5 stars), same month. Sort into folders on Photos, apply.
  Explorer: move `A/a.JPG` + `a.xmp` into a folder that already has `a.JPG`.
- Actual: `2024/05/x.JPG` is A's photo and now reads 5 stars. `x_1.JPG`, the real 5-star photo, has none. A RAW or preview
  also stays unnumbered, so B's `x.RW2` lands beside A's `x.JPG`. The plan shows two rows with one target and no warning.
- Expected: the shot is numbered as one unit (`x_1.JPG`, `x_1.xmp`, `x_1.RW2`), and the plan says so.
- Undo restores it, but a later Cull or Send to develop would act on the wrong photo first.
- Cause: `app/tasks/bydate.py:763-808` (each row has its own target), `core/moves.py:62` (numbers each file alone),
  `core/filesops.py:237-275` (`gather`, same).
- Fix: choose the free stem once per shot in the plan, over every file in it. Test: the steps above, for bydate and `/api/files`.

### OD2. critical. Send to develop: "take back" permanently deletes files that are not copies
- Steps: run Send to develop. In `Develop/A` add `a-Edit.jpg`, `a.dng`, `a.xmp`, `notes.txt`, `.stignore`, and edit a sent copy
  in place. Delete one original from the library. Run again.
- Actual: all are removed with `os.remove`: no Recycle Bin, no undo. That includes the last copy of the photo whose original is gone.
  The plan note says "every one of them is a copy the library still has". On by default, and it runs from automation.
- Expected: remove only files this tool sent, unchanged, whose original still exists; recycle rather than delete.
- Cause: `app/tasks/develop.py:325-347` (every file under the tree not in `wanted`), `:500-502`; text at `:418`, `:562`.
  TK1 (scope) is fixed; its "record removals" part is still open.
- Fix: keep a list of what was sent (path, size, time), check the original exists, use `cleanup.recycle_root` + `moves.shift`.
  Test: those files survive a rerun.

### OD3. critical. Make previews: remaking a preview wipes ratings made on it and not yet copied back
- Steps: make previews, rate one 5 stars (as a tablet does), change Preview size, run again. Same when the photo is newer than its preview.
- Actual: the preview is replaced and its rating is gone. The plan lists it as "made at a different size", with no mention of ratings.
- Expected: carry the rating over, or warn and skip. The code's own comment (`previews.py:166`) says a settings change
  "cannot wipe previews already rated".
- Cause: `app/tasks/previews.py:80`, `:162`, `:261-263`; replaced in apply. Not undoable.
- Fix: read the old preview's stars and label; write them to the new one, or skip with a reason. Test: rate, resize, assert stars.

### OD4. high. Separate RAWs and Re-mirror RAWs take the shared sidecar away from the JPEG
- Steps: `y.JPG`, `y.RW2`, `y.xmp` (4 stars, red, written by Lightroom). Run Separate RAWs, or Re-mirror with "gather" on.
- Actual: `y.xmp` goes to the RAW tree. The JPEG loses its stars and label, and Send to develop then finds 0 photos instead of 1.
  Marks made in this app are also inside the JPEG, so those survive.
- Expected: each file keeps a sidecar (copy it). docs/DESIGN.md:1107: "A sidecar travels with its file".
- Cause: `app/tasks/unpair.py:113`, `app/tasks/remirror.py:134`, `:170`. Undo restores it.
- Fix: copy the .xmp when a JPEG stays behind. Test: rating of the JPEG before and after.

### OD5. high. Separate video, Re-mirror video and Re-mirror previews leave the sidecar behind
- Steps: rate a video 5 stars in the viewer (the app writes `c.xmp`), then Separate video. Then rename the shoot and Re-mirror video.
  Also: `Previews/Old/a.jpg` + `a.xmp` (5 stars), Re-mirror previews.
- Actual: the .MP4 moves and `c.xmp` stays. The video reads as unrated. Same for the preview.
- Expected: it travels (docs/DESIGN.md:1107).
- Cause: `app/tasks/videos.py:80-96` (`companions_of` only knows proxy and thumbnail types), `app/tasks/remirror_video.py:122`,
  `app/tasks/remirror_previews.py:95-110` (no companions at all).
- Fix: add `paths.companions`, each file once (see OD13). Test: rate, move, read the rating.

### OD6. high. Sort into folders leaves the preview behind for every `.JPG` photo (Linux/NAS)
- Steps: `T/y.JPG`, `T/w.jpg`, both with previews `y.jpg`, `w.jpg`. Sort.
- Actual: only `w.jpg`'s preview moves. It looks for `Previews/T/y.JPG`; previews are always named `.jpg`.
- Cause: `app/tasks/bydate.py:461` uses `mirror()` instead of the preview name rule. Fix: use `preview_for`. Re-mirror previews repairs it.
- Test: upper-case extension with a preview.

### OD7. high. Sorting an Inbox outside the library puts RAWs in the wrong RAW folder
- Steps: Sort `Inbox` with destination Photos, when the RAW is already in Photos Raw.
- Actual: the JPEG goes to `Photos/2024/05`, the RAW to `Photos Raw/05/q.RW2`. Also: an Inbox duplicate of a library photo pulls
  that photo's RAW from `Photos Raw/Trip` to `Photos Raw/2024/05`.
- Cause: `app/tasks/bydate.py:259-263` (`anchor` is the scanned folder unless it is inside the library), used at `:454`, `:465`.
- Fix: anchor on the library when the destination is in it; do not take a RAW whose JPEG is elsewhere. Test: both cases.

### OD8. high. Re-mirror moves a RAW beside an unrelated photo on file name alone
- Steps: `Photos Raw/Trip1/P1.RW2` with no readable date, its JPEG culled; a different `Photos/Trip2/P1.JPG`. Run Re-mirror.
- Actual: the RAW moves to Trip2, reported as a confident match ("name"). File developed likewise files an export on "name" when camera
  and year differ, though it notes "Nothing is ever filed on a guess".
- Cause: `core/pairs.py:177-180`; `_within` returns True when a date is missing (`:146`).
- Fix: a name-only match is not confident unless both sit in matching folders; list it instead of moving. Test: as above.

### OD9. high. Explorer rename breaks the link to the RAW and the preview
- Steps: Explorer (or viewer) rename `A/a.JPG` to `z.JPG`; rename folder `Spain` to `Esp`; Power rename a picked file.
- Actual: `a.RW2`, `a.jpg` and the mirrored folders keep the old name. Every match is by name, so Re-mirror says "no photo of that name"
  and cannot repair a renamed photo. Power rename does carry mirrored folders, but for a file it carries only the sidecar.
- Expected: the tool's summary (`app/tasks/files.py:68`) says renames happen "with RAW files and previews following".
- Cause: `core/filesops.py:353-397`, `core/renames.py:248-300`.
- Fix: rename partners in `filesops.rename` (`partners()`, `renames.mirrored()`). Test: file and folder, three trees. CO3 itself is fixed.

### OD10. high. File developed treats library originals as exports when the inbox contains the library
- Steps: exports folder = the parent of Photos. Plan.
- Actual: not refused; `Photos/A/a.JPG` is planned into `Photos/A/Developed/a.JPG`. Applied, originals disappear from every tool,
  because Developed is a skipped folder.
- Cause: `app/tasks/filed.py:84` checks only inbox-inside-library. Fix: also check `under(library, inbox)`. Test: the parent case.

### OD11. high. A move that fails on permissions leaves a full copy behind, one more on each run
- Steps: make `Photos/A` read-only (process without root's bypass). Sort twice, or Separate RAWs twice.
- Actual: "Permission denied" is reported, but the target now holds `a.JPG` and then `a_1.JPG`, with the original still in place.
  These copies are not in History, so Undo cannot remove them.
- Cause: `core/moves.py:65` (`shutil.move` copies, then cannot delete) and `app/tasks/unpair.py` (copy, then `os.remove(src)` at `:173`).
  `_move_watched` already cleans up. Fix: use it always. Test: read-only source folder, nothing at the target.

### OD12. medium. "Shoot window (hours)" = 0 is treated as 12
- Steps: a video 6 hours after a shoot, window 0. Actual: still filed with it (not at 1). The help allows 0.
- Cause: `or shoots.NEAR_HOURS` at `bydate.py:525`, `videos.py:164`, `remirror_video.py:48`. Fix: test for None. Test: 0 and 1.

### OD13. medium. Sort into folders plans one sidecar several times and reports false failures
- Steps: JPEG + RAW + one .xmp (1 false failure), or a video with .LRV/.THM and .xmp (3). Actual: "it is no longer there".
- Cause: `bydate.py:801` does not use `claimed`. Fix: claim sidecars as exports are. Test: `failed == 0`.

### OD14. medium. Undo of a Power rename of nested folders only half works
- Steps: rename `2022`, `2022/Deep` and `2022/Deep/Er` in one go. History > Put it back.
- Actual: 3 of 9 go back, the rest "not where the run left it". Repeating Put it back three times finishes it. The page's own Undo works.
- Cause: `core/moves.py` `can_put_back`: its simulation does not know that moving a folder moves what is inside.
- Fix: translate paths through folder moves. Test: parent + child in one run.

### OD15. medium. Power rename cannot swap or chain names, though its check passes
- Steps: Spain to Italy and Italy to Spain; or Italy to Spain and Spain to Zed.
- Actual: check shows no problem; apply fails "Directory not empty" (swap: both; chain: one).
- Cause: `core/renames.py:271`. Fix: rename through a temporary name, or refuse in `check`. Test: both.

### OD16. medium. Explorer: move or copy into the same folder renames everything to `_1`
- CO6, still present in the explorer (`core/filesops.py:237-275`). Also in Sort: a RAW already in the right RAW folder becomes `x_1.RW2`
  while the JPEG is `x.JPG` (`bydate.py:447-456`). Fix: `shift` returns early when source equals target. Test: both.

### OD17. medium. Explorer: a move to another tree puts RAW and preview in odd places
- To Inbox: they go to the TOP of their trees (`Photos Raw/a.RW2`). Copy to a folder outside all trees: the small preview lands beside
  the photo with a second sidecar `a_1.xmp`. RAW beside the JPEG: the .xmp goes with whichever moves, the other loses it. A Developed export stays behind.
- Cause: `core/filesops.py:199-209`, `:262-275`. Fix: leave RAW and preview alone when leaving the library, and never send previews out. Test: each.

### OD18. medium. Explorer can rename or delete the library root; Setup then points nowhere
- Renaming with nothing picked renames the folder you stand in, so at the top that is the library. Power rename too.
- Cause: no check in `filesops.rename`, `filesops.delete`, `renames.check`. Fix: refuse Setup's trees, or update Setup. Test: rename the root.

### OD19. medium. Two RAWs of one name in the RAW tree: both left behind without a word
- Steps: `a.ARW` + `a.DNG` in the RAW tree, sort the JPEG. Actual: the plan does not mention them (Send to develop does).
- Cause: `bydate.py:447-449` ignores `m.candidates`. Fix: a skipped row. Test: that row.

### OD20. medium. Sidecars named `a.JPG.xmp` (darktable) are never read, moved or mentioned
- They stay in the old folder. `docs/ROADMAP.md:221` knows the naming, but no tool warns. Cause: `core/paths.py:293`. Fix: at least carry them. Test: a move.

### OD21. medium. Separate RAWs with "Copy instead of move" makes new copies on every run
- `z.RW2`, `z_1.RW2`, `z_2.RW2`... Cause: `app/tasks/unpair.py:114`. Fix: skip when the target has the same size. Test: rerun gives 0 rows.

### OD22. medium. File developed: "Keep exports" makes a numbered copy on every run
- Steps: a Developed version exists, a different version is in the inbox, Keep exports on. Four runs give `a_1` to `a_4`.
  The same happens with the option off when the tablet sends the second version back each time.
- And with no earlier version: run 2 removes from the inbox the export that Keep exports kept.
- Cause: `app/tasks/filed.py:139` compares only with the unnumbered name; `tidy_resync` ignores `keep_exports`.
- Fix: compare with every numbered version; no clearing when keeping. Test: two runs, no change.

### OD23. medium. File developed: "Subfolder name" is not checked, and a one-run name is not skipped later
- `../../Evil` writes outside the library. `Curated` typed for one run is not added to the ignored folders, so exports then count as photos and
  the next run makes `Curated/Curated`. The help says it is.
- Cause: `filed.py:74`; `core/settings.py:331` reads only the saved name. Fix: use the Power rename name check; save or refuse. Test: both.

### OD24. medium. File developed can remove an export that was never filed
- Same size, different content counts as "already filed". With the destination beside the original, an export as big as the original JPEG matches it.
  With no Recycle Bin it is deleted for good. The size-only test is deliberate (comment in `filed.py:48`), the permanent delete on it is the problem.
- Fix: compare content before removing. Test: same size, other bytes.

### OD25. medium. Undo of File developed leaves the photo recorded as developed
- Send to develop then skips it: "developed already, on a previous run". Cause: the ledger is written in `filed.py` apply and undo does not know it.
- Fix: undo removes that run's marks. Test: file, undo, plan develop.

### OD26. medium. `a.JPG` and `a.png` in one folder share one preview
- Each run overwrites one with the other and never settles. Cause: the preview is always `<name>.jpg`. Fix: skip or number the second, and say so. Test: rerun gives 0.

### OD27. medium. Result text claims full success after a stop or failures
- 6 of 6 failed, and it still says "Every photo is under the year and month it was taken". Same after Stop, for place sorting, and in
  Re-mirror, Send to develop and Separate RAWs. Cause: `bydate.py:840-844` and the same shape in each. Fix: only when nothing failed or stopped. Test: a stopped run.

### OD28. low. Re-mirror accepts a RAW tree inside the library
- It plans the file twice and reports one false failure. Re-mirror video refuses this. Fix: same refusal in `app/tasks/remirror.py`.

### OD29. low. Explorer accepts names the app then hides or cannot use
- Rename: `.hid` (vanishes), `c` (extension lost), `tail.`, `CON`. New folder: `a:b?*`, `.x`. Power rename refuses most of these, but not `CON`, nor
  150 accented letters (over 255 bytes, fails on apply). Fix: `renames.trouble()` everywhere (`filesops.py:353`, `:400`).

### OD30. low. Picking a folder and a file inside it gives false failures (5 in my run)
- Cause: `filesops.gather`. Fix: drop sources that are under another source.

### OD31. low. A pattern starting with a reserved folder is accepted
- `_Culled/{year}` sorts the library into the culls pile, which every tool skips. Fix: refuse ignored names in the pattern check.

### OD32. low. Pattern given without shape "custom" is ignored silently (CLI); an unknown shape falls back to year/month
- `--pattern '{year}/{day}'` gives `2024/12`. Fix: say so, or imply custom.

### OD33. low. Small ones
- A relative symlink breaks when sorted. An orphan .xmp is never listed. A photo dated year 1 goes to `1/01`. Undo leaves new empty folders
  (`Video`, `Photos Raw/B`). Import places accepts any text file as country names.

## Suspicions
- With no `ALLOWED_ROOTS` and no password on Linux, anyone on the network can move or delete any file the app can reach. Documented ("unset" = anywhere),
  near SV3, and shown by my incident. The default deserves a decision.
- CO9 (case-blind paths) and Windows behaviour (locks, `st_ino`, case-only renames): not tested here.

## Difficulties
- Separate RAWs finds nothing on the sample: the only RAWs beside JPEGs are in Inbox, which it refuses.
- The sample's Inbox is both the unsorted heap and the Lightroom export folder, so File developed lists about 90 "nothing matches".
- Sort into folders defaults to the whole library and flattens named trips (`Istanbul` becomes `2019/04`).
- Four "Re-mirror" and "Separate" pairs look alike; nothing says "run this after you rename or move folders".
- "Send", "take back", "developed" and "filed" describe one tablet workflow split over two tools with no shared picture.
- Import places needs a downloaded file already on the server, and its path typed in.
- Explorer and Power rename follow different rules for the same act (OD9, OD29).

## Checked and fine
- bydate: Inbox, whole library (531 moves), one year by day: plan wrote nothing, applied as planned, rerun 0, undo identical by hash. All shapes, week starts,
  Hijri shift, gap, place shapes, several folders, skip, mirror off, video off, clock shift, bad patterns (`..`, unclosed, unknown), Stop + undo.
- Odd names (apostrophe, %, &, accents, Arabic, dot, emoji, newline), corrupt, zero-byte, no EXIF, file deleted before apply: handled or reported.
- import-places: zip, txt, countries, regions; bad, empty and binary files refused and the old list kept.
- unpair: target taken, lone RAWs, HEIC and DNG, mirror off, same or nested tree refused, undo.
- remirror: 176 in place; unmatched choices, only, gather, tidy off, undo. remirror_previews: moved shoot, aside, collision, tidy off, undo.
- videos and remirror_video: by time, by date, shapes, clock shift, proxies, truncated file, tidy off, undo. TK4 fixed.
- previews: 313 made, rerun 0; sizes, quality, brackets, tags, rebuild, mirror off, rotation, RGBA, CMYK, corrupt reported.
- develop: 136 sent, rerun 0; thresholds, colour, tags (any, all, also), labels off, one folder. Narrowing no longer prunes others (TK1 fixed).
- filed: normal, keep, clear, ambiguous left, same folder refused, undo of files (TK2, TK3 fixed).
- files over HTTP: list, move, copy, delete to the Recycle Bin, undo, Stop mid-move, History put back (CO5 fixed), folder move carries mirrors (CO8 fixed), no-bin and
  into-itself refused. On the page, folder deletes go to Delete folder, by reading `script.js`.
- rename over HTTP: one, parent + child, duplicate, case-only, taken, odd names, patterns, RAW target taken, undo.
- Read-only library root, read-only RAW tree, unreadable folder: reported or blocked (a read-only source folder is OD11).
- Not covered: the browser UI of these tools (HTTP and Python only), HEIC previews, very large files across drives, Windows, unreadable single files.

## Leaner
- bydate: keep. Fold place, Hijri and video options.
- import-places: merge into Setup (a one-time step).
- unpair + videos: merge into one "Separate" tool with ticks for RAWs and videos.
- remirror + remirror_video + remirror_previews: merge into one "Re-mirror" with three ticks. Same question, same options.
- files + rename: keep both, on one rename function. Power rename as a button in the Explorer.
- previews: keep. Fold quality and bracket options.
- develop + filed: one "Develop" page with Send and File steps. Fold thresholds, which already come from Setup.
