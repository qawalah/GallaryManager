# links-tools: chains between tools, uploads, flows and undo (second run)

Code: `combo`, commit f36e300 (4.0.6, first-use fixes, phone upload). Full sample library (659 files, 321 in the index), port 8912, fenced to `a_lt`.
Everything went through the HTTP API, not a browser. After each step the screens' answers were compared with a fresh index built in another process, and the files by hash.
Scripts: `scratch/a_lt/` (`h.py` harness, `t2.py`/`t3.py` matrix, `u1.py` to `u13.py` chains). Each bug was reproduced at least twice, except where it says otherwise.

16 findings: 1 critical, 5 high, 9 medium, 1 low. The December cause "the index is not told" is fixed: nearly every tool, edit and undo is right on screen at once.
What is wrong now is mostly in three places: uploads with a name already in use, sidecars when a run is undone, and settings that hold a folder's path.
The findings L2T1, L2T2 and L2T14 overlap with P2L1, P2L3 and P2L5 in `platform.md`; count them once.

## Bugs

### L2T1. critical. Phone backup: a new photo under a reused name replaces the only copy of the old one
- Steps (`u2.py`): upload photo A as `DSC_0001.JPG`. Upload a different photo B to the same place with `replaces=<sha of A>`.
- Actual: status `replaced`. A's bytes are nowhere on the server: not in `#recycle`, not in History, no Undo.
- When the phone does this (read in code, not run on a phone): the camera sends DSC_0001 to the phone's inbox, it is backed up, and "remove what the server has" deletes it from the phone (`TransferState.kt`, `clearSent`). The sent list keeps the entry. The camera's numbers start again, the next DSC_0001 lands on the same path, and `Backup.kt:136,142` sends the old photo's fingerprint as `replaces`. The person has just been told "The server has them", so both copies are gone.
- Expected: `replaces` is for an edit of the same photo only, and nothing is ever lost.
- Cause: `core/receive.py:176 _place` overwrites on the fingerprint alone; `Backup.kt:142`; `clearSent` leaves the entry.
- Fix: on the server, before replacing, compare capture time and camera; if they differ or cannot be read, save under a new name. Move the replaced copy to the Recycle Bin and record it, rather than overwriting. On the phone, drop or mark the entry when the file is removed. The server half protects phones already installed.
- Test: two photos with different capture times, `replaces` set: both exist afterwards. Same photo re-rated: one file, the old one in the bin.

### L2T2. high. Upload: a photo's RAW and stars end up on another photo of the same name
- Steps (`u1.py` B): `IMG_1.jpg` (photo A) is on the server. Send photo B's three files: `IMG_1.jpg`, `IMG_1.dng`, `IMG_1.xmp` (5 stars).
- Actual: B lands as `IMG_1_1.jpg` with 0 stars. Its `IMG_1.dng` and `IMG_1.xmp` keep their names, so A now shows B's 5 stars and owns B's RAW.
- Expected: the files of one shot get one number, as every other mover does (`core/paths.number_together`).
- Cause: `core/receive.py:176 _place` numbers each file alone.
- Fix: the phone sends the files of a shot as a group, or repeats the `rel` the photo was given; the server returns a stem for the RAW and sidecar to use. A sidecar whose photo was numbered must follow it.
- Test: the steps; B has 5 stars and the RAW, A has neither.

### L2T3. high. Put it back leaves behind the marks made after the run; RAW files and videos lose them
- Steps (`u4.py` 1): sort a folder with `Q1.jpg`, `Q1.ARW` and `CLIP9.MP4`. In the viewer give each 5 stars, a colour and a tag. History > Put it back.
- Actual: the files go back, the new `.xmp` files stay in `Photos/2025/07` and `Photos/2024/11`. `Q1.ARW` and `CLIP9.MP4` read 0 stars, no colour, no tags. The JPEG keeps its marks, because they are also inside it. The plan does not mention it.
- Expected: a sidecar goes with its photo, as in every forward move.
- Second effect: the `.xmp` left behind is taken on by the next photo of that name in that folder. The same happens to the copy made for a shared sidecar: move or delete the JPEG of a side-by-side pair and undo, and a stray `W1.xmp` stays in the other folder or in `#recycle` (`u6.py` 4, 5).
- Cause: `core/moves.py:283 put_back` replays only the recorded moves; a sidecar made since is not in them, and `_shift` (:129) does not record the shared copy. `filesops.undo` (:535) and `quickedit.undo` (:420) are the same.
- Fix: when a photo goes back, take what `companions()` finds beside it now. Record a shared sidecar's copy, and on undo remove it if it is still identical.
- Test: sort, rate the RAW, undo: 5 stars, no `.xmp` left. The same for Cull and for an explorer move.

### L2T4. high. Undo of swapped folder names splits the RAW files from their photos
- Steps (`u7.py`): power rename `2022/Zermatt` to `Zanzibar` and `Zanzibar` to `Zermatt` in one table, then undo from the message or from History.
- Actual: "1 put back". The library folders stay swapped, but `Photos Raw/2022/Zanzibar` goes back to `Zermatt`. The RAWs now sit under the folder holding other photos. With A to B and B to C, the message's Undo restores 2 of 3.
- Expected: all of it, or none of it and a reason.
- Cause: the rename uses a temporary name (`core/renames.py:312 give`), the undo does not. `core/filesops.py:535 undo` also runs first to last. `core/moves.py:226 can_put_back` refuses each half of a swap because the old name is taken.
- Fix: undo in reverse order, and send a ring of names through a temporary one. Refuse the whole rename if one part cannot go back.
- Test: swap with a RAW folder, undo both ways, compare all paths.

### L2T5. high. Separate RAWs, undo, separate again: the RAW reads the old stars and colour
- Steps (`u4.py` 2): `W1.jpg` and `W1.ARW` side by side, 2 stars. Separate RAWs, Put it back. Give both 5 stars and red. Separate RAWs again.
- Actual: the RAW tree holds `W1.ARW`, the old `W1.xmp` (2 stars) and the new one as `W1_1.xmp`. The RAW reads 2 stars and no colour; the JPEG reads 5 and red.
- Cause: the shared copy left by the undo (L2T3), then `app/tasks/unpair.py:120,172` numbers the sidecar on its own.
- Fix: L2T3, and `number_together` here. Re-mirror RAWs numbers sidecars the same way (`app/tasks/remirror.py`; read, not run).
- Test: the steps; the RAW reads 5 and red.

### L2T6. medium. A photo edited on the phone after it was sorted on the server comes back as a second photo
- Steps (`u1.py` C): upload `IMG_3.jpg`, Sort into folders, rate it on the phone, upload with `replaces`; sort again.
- Actual: `2025/07/IMG_3.jpg` (old) and `IMG_3_1.jpg` (new stars). Find duplicates on its defaults did not list them. The same if the server's copy was rated: `IMG_4.jpg` 3 stars, `IMG_4_1.jpg` 5 (that one is by design in `receive.py`, but nobody is told).
- Expected: `receive.py` says a rated photo is not backed up twice.
- Cause: `replaces` is looked for only at the old path (`core/receive.py:176`).
- Fix: remember fingerprint to path for uploads, updated by the same "files moved" call the index uses. Otherwise answer "kept as a second photo" and let the phone say it.

### L2T7. medium. A flow undoes your undo
- Steps (`u13.py`, the app's own timer, every 1 minute; `u3.py` by hand): "Sort new photos from the Inbox" runs. In History, Put it back.
- Actual: the photo returns to the Inbox and is sorted again 60 s later. With the ready-made 15 minutes it looks like Undo did nothing.
- Cause: `core/automation.changed` sees the undo as new files.
- Fix: say it in the undo plan with an offer to switch the flow off, or have undo of an automation run store the watched tree's new state as seen.

### L2T8. medium. A flow that runs mid-backup leaves the RAW and sidecar in the Inbox for good
- Steps (`u8.py` 1): `K1.jpg` arrives; the flow sorts it; `K1.ARW` and `K1.xmp` (4 stars) arrive.
- Actual: later runs plan nothing: "no capture time in the file". The RAW and its stars never reach the photo.
- Cause: `app/tasks/bydate.py:444`; a RAW only follows a JPEG in the same folder, and the library is not searched for its photo.
- Fix: do not run a flow on a tree that received an upload in the last few minutes; and match a lone RAW in the Inbox against the library by name.

### L2T9. high. Rename a skipped folder in the app and every tool starts working on it
- Steps (`u6.py` 1): Setup > Skip everywhere = `2023/Birds`. File explorer: rename it `Birds 2023`.
- Actual: the rename succeeds without a word, Setup still names the old folder, and Cull (4 stars and under) plans 17 files from it.
- Expected: the setting follows the folder, or the rename is refused as it is for Setup's trees.
- Cause: `core/renames.py:209 tree_at` / `:221 in_setup` look at trees only. Moving the folder should do the same (not run).
- Fix: one "folder moved" step that updates `exclude`, flow folders and anything else holding a path. A flow step on a renamed folder does say "Spain is not there", so that half fails safely.
- Test: exclude, rename, plan Cull: 0 files.

### L2T10. medium. Phone RAWs beside their JPEG are invisible to Cull and Send to develop
- Steps (`u9.py` 5): upload `V1.jpg` and `V1.dng`, rate 1 star, Cull on its defaults.
- Actual: 0 files and no reason given, although the default is "move the RAW files of 1 and 2 star photos". With both limits at 5, the JPEG goes and the DNG stays alone. Send to develop says "no RAW in the RAW tree matches it" with the RAW beside the photo. Delete in the viewer takes the JPEG only.
- Cause: `app/tasks/cull.py:111`, `app/tasks/develop.py:123` index the RAW tree only. Until now RAWs were separated first; phone backup makes side by side the normal case.
- Fix: also look beside the photo; at least list it as left and point to Separate RAWs.

### L2T11. medium. The ready-made Inbox flow files Lightroom's exports as new photos
- Steps (`u5.py` 2): put an edited export of a 5 star photo in the Inbox, then run "Sort new photos from the Inbox".
- Actual: the export goes to `Photos/2026/02/` as a second photo. File developed, which would have put it in `2026/Camping/Developed`, now finds nothing, and Send to develop still offers the original. No warning on saving, although the Developing loop uses the same folder.
- Cause: one Setup folder is both "Inbox" and "Lightroom's export folder" (`core/flows.py:303,365`).
- Fix: have Sort leave alone an Inbox file that matches a library photo by time, camera and name; and refuse or warn when both flows are on.

### L2T12. medium. Ready-made flows keep the old folders after Setup changes
- Steps (`u5.py` 3): add the Inbox flow; change Library and Inbox in Setup; put a photo in the new Inbox.
- Actual: Home says 1 photo waiting; every run of the flow fails: "Photos is not inside the library". The new Inbox is never sorted. Nothing moves wrongly.
- Cause: `app/tasks/flows.py:215 recipes` writes the paths into the step; the watched tree follows Setup, the folder it works on does not.
- Fix: store "from Setup: inbox" and work it out when it runs.

### L2T13. medium. A folder added to Skip everywhere stays in Photos for minutes
- Steps (`u9.py` 4): save Skip everywhere = `2023/Birds`, watch the grid.
- Actual: still there after 65 s, when I stopped, and the index says it is up to date. From the code it waits for the 5 minute walk.
- Cause: `app/server.py:3156 follow_setup` / `:3172 look_at_index` react to changed trees only. Fix: `touch()` when `exclude` or `ignore` changed.

### L2T14. medium. A phone that lost its sent list adds another copy of numbered photos
- Steps (`u2.py`): two photos `IMG_1.jpg` give `IMG_1.jpg` and `IMG_1_1.jpg`. Send the second one again.
- Actual: `IMG_1_2.jpg`, and one more each time. After sorting, `/api/upload/have` answers nothing, so the whole roll is sent again (`u1.py` C). `Backup.kt` says losing the list never makes a second copy.
- Cause: `core/receive.py:176` compares with the exact name only. Fix: also compare with `_1`, `_2` and so on; better, the fingerprint list of L2T6.

### L2T15. medium. Stars given on the phone to a RAW already rated on the server are lost
- Steps (`u5.py` 1): upload `IMG_9.dng`, give it 3 stars in the app (makes `IMG_9.xmp`), upload the phone's `IMG_9.xmp` with 5.
- Actual: saved as `IMG_9_1.xmp`, belonging to nothing; the RAW stays 3. If an `IMG_9_1` photo exists, that one gets the stars (follows from L2T2, not run).
- Fix: never number a sidecar. Merge it, or keep the server's and tell the phone.

### L2T16. low. An upload into the library takes up to a minute to show
- Measured 58 to 60 s for grid, Home and counts (`u1.py` A). The waiting count can be 15 s old after an upload or a sort.
- Cause: `receive._tell` only marks the index stale, though it knows the path; `core/browse.py:948`. Fix: `catalogue.changed(paths=[path])`, and clear the waiting count.

## Matrix

Screens compared: Photos (missing, dead, stars, colour, date, location), Home count, count of photos with a location (not the Places pins themselves), People, Favourites. They share one index. "ok" is right in the first answer after the run.

| Operation | Screens | Files by hash | Put it back | Tools that read the result |
|---|---|---|---|---|
| Sort into folders (Inbox, library) | ok | ok | ok; **wrong** if marked since (L2T3) | ok |
| Separate RAWs | ok | ok | **wrong**: stray sidecar (L2T5) | **wrong** the second time (L2T5) |
| Separate video | ok | ok | ok | ok |
| Re-mirror RAWs | ok (nothing to move) | ok | not run | ok |
| Find duplicates (library, Inbox) | ok | ok | ok | ok |
| Cull | ok | ok | ok | Clean up ok; phone RAWs **wrong** (L2T10) |
| Clean up (to the bin) | ok | ok | ok; older cull refused until then | ok |
| Thin brackets | ok | ok | ok | not run |
| Delete folder | ok | ok | ok | not run |
| Make previews, then flow again | ok | ok | nothing moved | ok |
| Apply label, Tag photos, Check exposure | ok | pixels not compared | cannot, by design | ok |
| Pin, Strip location, Geotag, Fix the clock | ok | pixels not compared | cannot, by design | ratings still match after a clock fix |
| Copy ratings from a preview | listed right | not applied by hand; ran in the flow | - | ok |
| Send to develop | ok | ok | nothing moved | ok |
| File developed | not applied | - | not run | **wrong** if the Inbox flow ran first (L2T11) |
| Viewer: stars, colour, tag, untag, location | ok | ok | - | ok; stale cull plan refuses |
| Viewer: rename, delete | ok | ok | stray `.xmp` for a side-by-side pair | ok |
| Explorer: move, copy, delete | ok; slow (58 s) once, during an index pass | ok | ok; stray `.xmp` as above | ok |
| Explorer: rename a folder | ok | ok | partial undo is right | **wrong**: skip list, flows (L2T9) |
| Power rename, swap | ok | ok | **wrong** (L2T4) | RAWs unpaired after the undo |
| Upload into the library | slow (60 s) | **lost** with `replaces` (L2T1) | no History row | **wrong** for repeated names (L2T2) |
| Upload into the Inbox | waiting count up to 15 s late | ok | - | flow sorts it (30 s after, every 1 minute); L2T8 |
| Flow: Inbox | ok | ok | ok, then moved again (L2T7) | L2T11, L2T12 |
| Flow: previews, duplicates, Developing loop | not compared | not compared | - | right steps ran, quiet the second time |
| Setup: library, Inbox | waiting count ok | - | - | flow **wrong** (L2T12) |
| Setup: Skip everywhere | slow (over 65 s) | - | - | tools ok at once |
| Remove the sample after all this | ok | both files that were not the sample's kept | - | ok |

## Suspicions
- An explorer move during an index pass showed 13 photos missing for 58 s. I had started the pass myself; seen once, and it mended itself.
- An upload does not wait for a run on the same tree. An ordinary upload during Tag photos was fine; `replaces` during a run was not tried.

## Difficulties
- Undo in the message after a rename, Put it back in History and the explorer's Undo are three routines with different rules. That is where L2T3 and L2T4 come from.
- Uploads leave no row in History, so "where did this photo come from" has no answer.

## Checked and fine
- No forward chain of moves lost a file; Cull, Clean up and both undos gave back every path and byte, in the right order, and refused in the wrong one.
- Sort, rename the new folder, undo: 8 of 14 back, the 6 that had moved left alone.
- A photo replaced or re-rated after Cull's list was made is not culled.
- Tags written while a photo was uploaded to the same library: both right.
- Fix the clock by 2 hours, then rate an old preview: Copy ratings still finds the original.
- Regressions of LT1, LT3, LT4, LT5, LT8 and LT11: none seen.

## Leaner
- One undo routine for History, explorer and viewer. Fixes L2T3 and L2T4 in one place.
- One "a file or folder moved" call that also updates the skip list, flow folders and the uploads' fingerprint list (L2T6, L2T9, L2T14).
- Uploads should name files through `number_together`, like everything else.

## Not covered
- A real phone or the Android app: its side of L2T1, L2T2 and L2T14 was read, not run.
- The page itself in a browser: which tool each selection opens with, open pages redrawing (LT5, LT6), phone layout.
- Album lists other than Favourites, search and saved searches, the Library board after each run.
- Applied and compared: Find blurry (nothing found in the sample), Re-mirror video and previews, File developed and its undo, Check XMP, sort by place, Import timeline, Permissions, Settings backup.
- HEIC, real RAW files, two drives, Windows, a real NAS.

Nothing was written outside my folder and this report. One slip: I once stopped my own test with `pkill -f "python t3.py"`, a pattern that could also have matched another agent's script of that name. My server is stopped.
