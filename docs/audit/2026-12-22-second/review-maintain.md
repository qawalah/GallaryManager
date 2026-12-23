# Review and Maintain: second bug sweep (R2M)

Code: 4.0.6 plus the first-use fixes, on Linux.

**Counts: 1 critical, 6 high, 11 medium, 13 low.**
- Everything below was reproduced twice, except items marked (code) or (once).
- The old RM bugs I re-ran are fixed, apart from remainders of RM13 and RM19. I did not re-run all 42.
- Scripts: `scratch/a_rm/e1.py` to `e14.py`, and `cli.sh`.
- My server is stopped and the repo is clean.

## Bugs

### Critical
**R2M1. Find duplicates: applying two lists puts both copies aside.**
- **Steps:** make one list that keeps folder a and another that keeps b (two tabs or devices), then apply both. Also confirmed through the API.
- **Actual:** the library has no copy left, and the result still says "one of each set was left exactly where it was". Clean up with the bin off then deletes both. The same happens with one list if the kept file goes before Apply.
- **Cause:** `app/tasks/duplicates.py:357` checks only the copy; the row does not carry the kept file.
- **Fix:** store the kept path plus size and mtime of both files, and recheck before each move.

### High
- **R2M2. Clean up deletes a pile holding other photos if the file count matches the list.** Steps: list, undo the cull, cull another photo, apply. Cause: `app/tasks/cleanup.py:360` compares only the count. Fix: compare names, bytes and date added.
- **R2M3. Clean up drops a mistyped folder silently and still empties every RAW and preview pile.** Choosing a single shoot also lists the piles of the whole RAW and preview trees. Cause: `cleanup.py:60`. Fix: block on a missing folder; leave the other trees out for a sub-folder, or say so at the top.
- **R2M4. Renaming a folder in Skip everywhere removes its protection.** This happens through File explorer and Power rename. Cull then lists its photos, and Clean up deletes its pile for good. Cause: `core/filesops.py:402` updates only the index. Fix: rewrite `exclude` on a rename, and warn about skip entries that no longer exist.
- **R2M5. Put a run back leaves behind a `.xmp` made after the run.** A RAW rated since goes back unrated. After a cull, Clean up then deletes that `.xmp`. JPEG marks survive. HEIC and video are the same (code). Cause: `core/moves.py:283`. Fix: carry new companion files back and record the move.
- **R2M6. Thin brackets moves the spares even if the frame to keep is gone or ratings changed.** The whole set can leave the library, or the 5-star frame goes aside. Cause: `app/tasks/thin.py:254`. Fix: use Cull's `_changed_since` check.
- **R2M7. Find duplicates moves a copy that was rated or tagged after the list was made.** Its new `.xmp` stays behind. Cause and fix are the same as R2M1.

### Medium
- **R2M8.** In a pile, a second photo of the same name becomes `X_1.JPG` while its `.xmp` attaches to the older `X.JPG`. The `_aside` helpers should use `number_together`.
- **R2M9.** Undoing a cull of a JPEG and RAW side by side leaves a `.xmp` copy in `_Culled`, and the next cull pairs that stale copy (`moves.py:130`).
- **R2M10.** Stop in the middle of a shot leaves its RAW and sidecar behind, and a rerun finds nothing. Seen in Cull; Thin, Blur and Duplicates share the loop (code).
- **R2M11.** Clean up's defaults delete an empty Inbox or RAW tree that sits inside the library.
- **R2M12.** Empty or thumbnail-only folders inside a listed pile are listed again and fail (rest of RM19). They are also removed from piles too young to touch.
- **R2M13.** Cull and Thin say nothing about a RAW beside its photo (rest of RM13). A default Cull then does nothing and gives no reason.
- **R2M14.** A folder with a comma in its name cannot be skipped, preferred or searched: "Qatar is outside the folders…" (`Folders.chosen` in `app/registry.py`).
- **R2M15.** Under a stress run, two processes gave about 90 runs the same number, and Clear the history lost 70 to 94 of 300 runs. `core/runlog.py` needs `store.locked`. This should be rare in daily use.
- **R2M16.** Find blurry by share of the shoot takes more photos on every rerun (4, 3, 1).
- **R2M17.** `Inbox/_Culled` never appears in Clean-up status, Clean up or Storage by default.
- **R2M18.** Delete folder takes a skipped folder inside the chosen one, and files that arrived since the list. Recoverable from the bin.

### Low
- **R2M19.** Undo of an old run offers a different photo now at the same place in the pile.
- **R2M20.** Undoing a cull does not bring a symlink back.
- **R2M21.** Cull run inside `_Culled` nests another `_Culled`.
- **R2M22.** Clean up deletes a `_NoLocation` inside `_Culled` even with its box off.
- **R2M23.** A tag containing a comma cannot be found by Search.
- **R2M24.** Find brackets tags the same sets again on a rerun.
- **R2M25.** "Rated 0 stars" in Cull can never match.
- **R2M26.** Clean up tells you to tick "Yes - actually remove these", but the box is called Confirm deletion.
- **R2M27.** Undo with an unknown run number does not say the run is missing.
- **R2M28.** "Moved aside, ever" still counts runs that were put back.
- **R2M29.** (once) Delete folder with everything refused exits 0 with `--apply`.
- **R2M30.** With the Inbox inside the library, Find duplicates keeps the Inbox copy and moves the filed one.
- **R2M31.** Library's "Moved aside" shows 0 after a RAW-only cull.

## Tool x option checked
| Tool | Options run | Result |
|---|---|---|
| search | every option except city | 28 queries equal `core/demo.py`; country only asks for the place table |
| library | folder, exclude, only (13), charts | totals equal truth; the `only` filters were run, not compared |
| compare | 8 grids | one checked against truth, the rest only opened |
| exposure, brackets, blur | all but some tree boxes | planted faults found |
| cull | photos and RAW limits, brackets, tidy, trees, skip | plan matches apply, rerun 0, undo exact by hash |
| thin | probable, trees | same |
| duplicates | all 7 keep rules, prefer, re-saved, tidy, skip | same |
| cleanup | pile boxes (except original piles alone), age, bin, confirm, RAW box, skip | fine apart from the bugs above |
| delfolder | all | tree roots and the bin refused; undo exact |
| undo, forget | all | forget touches no file |
| space, tidy, history | mostly defaults | piles agree with Clean up |
| mend_xmp | code read only | |
| command line | 12 bad values and names | all exit 2 |

## Links between tools
- All four movers' piles are left out by the other tools, and a photo culled through the API leaves Photos at once.
- The links that break are R2M1, R2M4, R2M5 and R2M17.

## Simpler, nothing merged or removed
- **Movers:** one shared "put this shot aside" helper. Most of the bugs above are gaps between four copies of it.
- **cull, thin, blur:** one line, "Uses your Setup folders", that opens, instead of three boxes.
- **duplicates:** show three keep rules, the rest under More; read the other trees from Setup.
- **exposure, brackets, blur:** one clear "report only" state.
- **cleanup:** Confirm beside the list, and one line naming the trees included.
- **tidy, space:** a button that opens Clean up with that pile chosen.
- **delfolder:** the three tree switches on one row.
- **search:** from/to pairs on one row; open only File and Date.
- **compare:** a few ready-made grids.
- **library:** put "Read every folder again" beside Refresh.
- **history:** shorten the notes.
- **undo:** hide Run time.
- **forget:** default to "older than 30 days", because Everything costs every undo.
- **mend_xmp:** say when it need not be run again.

## Not covered
Windows, a real NAS, the page in a browser, large libraries, the place table, Repair sidecars writing.
