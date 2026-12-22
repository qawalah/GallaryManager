# First-time user, desktop 1280x900 (ND)

Screenshots: `shots/`. Every bug below was reproduced in Chromium on this code. None is in the three earlier audits (searched by function name and symptom).
Fence: the very first server (about 2 minutes, before the safety message) ran without ALLOWED_ROOTS and was only browsed. One CLI sample build was also unfenced, into my own folder. All later servers were fenced inside my folder. A scan of the disk found nothing written outside it by my runs.

## Bugs

### ND1 critical - Sample library: Remove permanently deletes the user's own photos
- Steps: put 18 photos in `My Pictures/Wedding`. Get started > Build a sample library > Browse to `My Pictures` > Check the list > Build. Reload, Build or remove = Remove, Check the list, Remove 677 files, confirm.
- Actual: `My Pictures` is gone, the 18 photos included, with no Recycle Bin. The plan, the dialog and the result all say "Nothing of yours is in it". `30-remove-plan`, `31-removed`, `32-removed`.
- Expected: only files the build wrote are removed; or Build refuses a folder that holds other files.
- Why likely: Browse can only choose folders that exist, so a new user picks one that does. Build shows only a grey note (`24-demo-plan`).
- Cause: `core/demo.py:724` `build` writes the marker into any folder; `:834` `remove` does `shutil.rmtree(root)`; `built` (`:710`) trusts the marker alone. False text in `app/tasks/demo.py` (`impact["undo"]` and the result detail).
- Fix: when the folder is not empty and not already ours, build in a new `Photo Manager sample` subfolder. Keep a list of files written in the marker, remove only those, then empty folders, and say what was left.
- Test: build in a folder with a foreign file, remove, foreign file survives and is named as left.

### ND2 high - Viewer: typing a tag after opening Tags runs shortcuts; Backspace deletes the photo
- Steps: open a photo, press Tags, type without clicking the box first: "sea", Backspace.
- Actual: the photo and its RAW go to the Recycle Bin, with no question (run #4, IMG_2492). Typing "Table Mountain 2" rated the photo 2 stars and wrote it to the file. "lighthouse" toggled overlays. `62-typed-tag`, `65-typed-digit`, `66-backspace`.
- Cause: `viewerMenu("vtagpop")` leaves focus on the button (`app/web/page/script.js:1977`); the key handler (`:2996`) only skips INPUT targets, and maps Backspace to `viewerDelete` (`:3027`).
- Fix: focus `#vtagin` on open; ignore letter, digit and delete keys while a `.vpop` is open; drop Backspace as a delete key.
- Test: browser test, open Tags, type "a2", Backspace: nothing written, the box holds "a".

### ND3 high - Viewer: "Deleted - Undo" and "Not saved" messages are hidden behind the photo
- Steps: open a photo, press Delete.
- Actual: the next photo appears and nothing else. The message exists for 8 s but `elementFromPoint` at its centre is `#vstage`. `69-del-toast`.
- Cause: `style.css:1252` `.pagetoast{z-index:95}` is overridden by the later `.vtoast{z-index:6}` (`:1254`); `.viewer` is 80 (`:1086`).
- Fix: `.vtoast.pagetoast{z-index:95}`. Test: elementFromPoint on the message is the message while the viewer is open.

### ND4 high - Pressing a place or a person while standing in a folder says "Nothing in this folder"
- Steps: Photos > Folders > 2024 > Cape Town. Then Places > 35.018, 135.768 (10 photos). Or People > Sara (13 photos).
- Actual: "nothing here in Cape Town / No photos sit directly in here". `54-place-from-folder`. From a tag album it works. This is the filter-then-photos break the owner described.
- Cause: `openPlace` (`05-places-albums-tools.js`) and `openPerson` (`08-folder-albums.js:130`) call `goScreen` with a filter while `WHERE` (`15-walk-folders.js:15`) and `VIEWBY` keep the old folder.
- Fix: a jump that brings its own filter clears `WHERE` and shows a flat grid.
- Also: any filter in a folder gives the same false message when the folder does hold photos (`71-sel-rate`). It should say "18 photos here, none match" with Clear filters. `03-photos.js:335`.
- Test: browser test, folder, then place, then person: counts equal the card's.

### ND5 high - Search box says "Search name, camera, lens..." but only matches file names
- Steps: Photos, type `Canon` (112 photos), `Sony` (80), `24-70`, `Cape Town`, `travel`, `sara`.
- Actual: "Nothing matches" for all. `IMG_2496` works. `41-search-lighthouse`, `42-search-cape`.
- Cause: `03-photos.js` sends the text as `FILTER.name`; `core/find.py:339` and `:381` compare the base name only. Placeholder at `03-photos.js:29`.
- Fix: a `text` criterion over file name, folder names, camera, lens, tags and place name, all words required.
- Test: "Canon" returns the Canon count; "cape town" returns 18.

### ND6 high - A flow with Sort into folders switches on, says "Flows On", and never does anything
- Steps: Automation > Flows > Add a flow > Sort into folders > Settings, type Inbox and Photos paths > Run it > Run this flow by itself > Yes > Save flows.
- Actual: the step reads "watches - - not set up in Setup". `python -m app.cli automation --which new-flow --apply` gives "nothing it could work out is not there (not set)", done 0; the Inbox is unchanged. `116-saved`, `119-flow-saved`.
- Cause: `core/flows.py:280` `watched_key` skips `many` folder options, so `bydate` has no tree. Its docstring says "the editor asks", but the page has no control that sets `watch`. Also without a tree: import-timeline, timeline, import-places, unlocate, tags, delfolder.
- Fix: watch the step's own first folder when none is worked out; add a "Watches" choice to the step; refuse to switch on a step that watches nothing.
- Test: flow with bydate and `opts.folder` runs when that folder changes.

### ND7 medium - A rating or tag set in the viewer does not reach the side panel or the grid
- Steps: open an unrated photo, press 4 (or press the panel's own stars), then close.
- Actual: big stars 4, panel stars 0, panel Tags unchanged, grid tile unrated after closing. Files were written correctly. One rated tile was still unrated after a page reload and right only after Re-read library. `60-rated4`, `64-tagged`, `67-grid-after`.
- Cause: `followShot` returns early for the same path (`06-viewer.js:101`); `tileRefresh` (`script.js:2790`) updates only the file manager.
- Fix: after `viewerSend`, update `INFO.data` and the matching `SHOTS` item and redraw. Test: rate in viewer, close, tile shows stars.

### ND8 medium - Put a run back: From and To columns show the wrong folders
- Steps: History > Put it back on a Sort run.
- Actual: "From Inbox, To 2026/04", which is the original move, not the undo. `91-undo`. The run itself is right (file list identical before and after, twice).
- Cause: `app/tasks/undo.py:121` gives two cells for one middle heading ("Back to"), so every later column shifts right by one.
- Fix: one cell only, or name both headings. Test: cells per row equal headings for every plan.

### ND9 medium - History records removing the sample as "Built 1 file"
- Actual: run #2 deleted 677 files and is listed as "Built 1 file". `90-history-list`. The result also says "Done 1, Unchanged 676".
- Cause: `app/tasks/history.py` takes the verb from `task.verb`; the demo run records no action. `app/tasks/demo.py` sets `result.done = 1`.
- Fix: record action "remove" and `done = gone`. Test: History line after a remove says Removed 677 files.

### ND10 medium - The Photos count beside the menu stays old after a run
- Actual: 64 photos culled; Home says 249 photos and 3 videos, the menu still says 316 more than 20 s later. `97-cull-done`.
- Cause: the rail count is drawn from `IDX.photos` in `drawRail` (`01-router.js:204`); redrawing a library screen does not redraw the rail.
- Fix: update the count in `refreshIndex`. Test: count follows `IDX.photos`.

### ND11 medium - Filters button keeps its number after pressing All or a quick chip
- Steps: open a place (Filters 3), press All. Or press Favourites.
- Actual: "Filters 3" with no filter on; "Filters" with one on. Corrects itself on leaving the screen. `53-all-after-place`.
- Also: one place counts as 3 filters, and the open panel shows none of them. `51-filters-with-place`.
- Fix: redraw `#filtbtn` whenever `FILTER` changes; count near/within as one and show it as a removable chip.

### ND12 medium - Folder picker: "Use this folder" at the top closes without doing anything
- Steps: Get started > Browse > Use this folder (path bar says "This machine").
- Actual: the picker closes, nothing is chosen, no message. `usePick`, `script.js:3256`. `03-use-at-machine`.
- Fix: disable the button until a folder is open.

### ND13 medium - Folder picker is not usable from the keyboard
- Actual: no dialog role, focus stays on Browse behind it, Tab walks the page behind, Escape does nothing. `07-nas-browse`. `openPick`, `script.js:3167`. The Tags box also swallows Escape (`script.js:1983`).

### ND14 medium - After building, the Sample library form forgets the folder until a reload
- Steps: Build without Point Setup at it, leave, come back, choose Remove, Check the list.
- Actual: empty folder box, and the refusal says "Choose a folder to build it in first" although Remove was chosen. `30-remove-plan` first take.
- Fix: refresh the tool list after a run that saves settings; word the refusal by action.

### ND15 low - A step just added to a flow shows false defaults
- "Move videos too" and "Trees from Setup" are drawn unticked "(the default)"; after saving they are ticked. `effective: {}` at `script.js:7640`. `115-stepset`.

### ND16 low - Small wording faults
- "Out of" labels the place the sample is built into (`24-demo-plan`). "1 videos", "12 photo(s)", "4 copy(s)", "2 star", "0 bracket set(s)". Button says "photographs" (`app/tasks/cull.py:288`), a word the glossary replaced; tiles are read out as "clip".
- Filters say "run Import places"; the tool is called Place names (`03-photos.js:137`).
- Two buttons on one duplicate row are both "instead": "Keep San Francisco instead" is already the choice (`101-dup-plan`).
- Get started lists the phone address as step 3 of 3 when it is an alternative to step 2 (`01-first`).
- Home with no library: "Counted never", "Every folder in the library is finished" (`29-home-after-build`).

## Suspicions (not proven)
- Any other tool whose rows carry more cells than headings would shift like ND8. I only saw undo.
- Undated scans sit under "December 2026" and lead Home's Latest as "the newest thing". It is the file date; I did not check whether that is intended.
- Places says "17 places" above 26 place cards. Two different groupings, probably; not traced.

## Difficulties
Ranked by how many first-time users each would stop.

| Journey | Clicks | Screens | Decisions | Blocked? |
|---|---|---|---|---|
| 1a Own folder, suggested | 2 | 2 | 1 | No. Best journey in the app |
| 1a Own folder, browsed | 4 + one per folder level | 2 | 1 | ND12 for some |
| 1b Sample, form as it opens | about 9 | 3 | 5 | Yes: ends at "No library yet" |
| 1b Sample, with Point Setup at it | 6 + a typed path | 3 | 5 | No |
| 2 Lighthouses in Cape Town | 4 by folder; search never | 1 | 2 | Search fails (ND5) |
| 3 Rate and tag one photo | 5 | 2 | 2 | Seems not saved (ND7); ND2 |
| 4 Sort the Inbox into the library | about 16 | 2 + 4 pickers | 4 | Default sorts the wrong folder |
| 5 Cull low-rated photos | 7 | 2 | 3 | Default moves no photo |
| 6 Undo it | 4 | 3 | 1 | No, if they guess History |
| 7 Find duplicates | 4 | 2 | 1 | No |
| 8 A flow for new photos | about 11 + 2 typed paths | 1, very long | 8 or more | Yes (ND6) |
| 9 Remove the sample | 6 | 2 | 1 | No. Own folder came back |

Clicks are the shortest route I found, not what a new user would take.

**Measures.** 38 tools under All tools, 51 registered, 392 options. Words: Get started 253, Home 771, Tools 638 (whole page). Guide: 21 steps. Setup opens with 26 fields showing and is 3,369 px long; Colour meanings 25; a flow with one Sort step shows 16 boxes with no help. The Apply button was at 2,194 px for the Inbox sort and 3,335 px for the cull, on a 900 px screen.

1. **The sample is built and then invisible.** After "Done 659" Photos still says "No library yet... build a sample library" (`26-built`, `28-photos-after-build`). "Point Setup at it" is off and says nothing to a new user. Simpler: from Get started, one button "Try it with sample photos" that picks its own new folder, points the app at it and opens Photos. Keep the full form under Settings, with the box on by default when no library is set and renamed "Show the sample in the app".
2. **Search does not find what people type** (ND5). It is the first thing tried for "lighthouse, Cape Town". Simpler: search folders, tags, cameras and places. When nothing matches, offer what is near: "Cape Town is a folder".
3. **Sort into folders opens on the tidy library, not the Inbox** (`81-sort`, `82-sort-plan-default`). Two presses from the menu, the plan is to move 535 files out of named trips into 2024/01. A new user would lose "Cape Town" as a folder name (History can put it back). Simpler: when Setup has an Inbox, start with it, with the library as destination.
4. **Blank Destination sorts inside the Inbox.** The result said "Done" and nothing appeared in Photos; the files were in Inbox/2024/11 (`86-inbox-plan`). Simpler: fill the box with the library and state "Into Photos/2024/11" in the plan summary.
5. **Cull by rating moves no photos by default.** The tool says "Moves low-rated photos"; the default is JPEG -1, RAW 2, both inside a closed "Thresholds" group (`93-cull`). With RAWs it says "Move aside 40 photographs" and moves 40 RAW files and one sidecar. With no RAW tree it finds 0 although 63 photos have 1 or 2 stars. Simpler: first question, always visible: "Move aside: RAW files only / photos and their RAW files", and "rated ... stars or fewer".
6. **Check the list looks as if nothing happened.** The page does not move; three lines show at the bottom edge and Apply is two to four screens down (`83-after-check-vp`). Simpler: scroll to the result, and put the "Move 121 files" summary and button above the list, or keep it fixed at the bottom.
7. **Undo is hard to find.** The word is not on the result screen or the History button. "Afterwards" for Sort never says it can be undone (`88-sort-done`, `89-history`). History opens empty until Check the list is pressed, and its tool chips are a run behind. Simpler: "Undo this" on every result that moved files; History lists itself on opening; call the button Undo.
8. **Flows ask for the app's own model.** Tree, step, watches, "Fired by", "Notice edits inside files", an empty flow that lists Password, Clear the history and Sample library as steps, a badge "only ever reports" on the page that switches automation on, and paths to type with no Browse (`112-flows`, `115-stepset`). No "Saved" after saving. Simpler: start from ready recipes ("Sort new photos from the Inbox", "Find duplicates weekly"), one switch each, with today's editor behind Edit.
9. **The ready-made flow is one person's workflow.** "Developing loop: Rating & tags, Send to develop, File developed" is the only example (`110-flowsbar`). It means nothing without a tablet and Lightroom. Offer it as one recipe among several.
10. **Home is a report, not a start.** Below the pictures come eight charts and an 11-column table of small marks (`11-home-full`). Simpler: keep the pictures, the four numbers and the next job ("94 photos wait in the Inbox"); fold the rest under Library details.
11. **Unexplained words.** RAW tree, previews tree, mirror, Re-mirror, bracket, cull, sidecar, companion files, pile, index, "Thresholds", "Which file is KEPT". Put one plain line beside each on first use, as Get started already does under Later.
12. **Two or three doors to one thing.** Search and Filters; Library and Home; Explorer and Folders; Automation, Flows and Runs; Storage, Clean-up status and Clean up. The tool list is also shown twice on every tool page, in the menu and at the right (`81-sort`).
13. **Inbox photos are nowhere in Photos.** The plan says 403 photos, Photos says 316 files. Nobody says the other 90 wait in the Inbox. Show an Inbox row with its count when Setup has one.
14. **Places without names.** Cards read "25.308, 51.533" (`44-places`). Offer "Show town names" there, opening Place names.
15. **The tag list starts with Edit, Sharpen, ai-sharpen, Timelapse, Print** (`61-tags`), not the library's own tags. Show the most used first.
16. **Menu Photos keeps the last filter and folder.** Pressing it after a place still shows 16 of 316, with only "Filters 3" as a hint. Show a line "Showing 16 of 316 - Show everything".

**Where a new user looks first and is wrong:** the search box for a place; Photos after building the sample; "Cull" for bad photos; the result screen for Undo; "Automation" (rather than Flows) to make a flow.

## Checked and fine
- First run with a suggested folder: `Use .../Photos`, See your photos, 316 files read within 3 s.
- Password, phone and Later sections drawn; not saved or set.
- Folders walk to Cape Town: 18 photos, 5 lighthouses, as planted in the sample.
- Stars and tags written to the file and sidecar (read back with Pillow and from the XMP).
- Sort Inbox: 121 moved, 1 undated left alone with a reason. Put back: file list identical.
- Cull at JPEG 2 / RAW 2: 117 files moved, then put back: file list identical.
- Find duplicates: 4 planted copies found, right ones kept. Plan only, not applied.
- Sample with Setup pointed at it, then removed: own library restored, `sample3` gone.
- Skip link moves focus to the tool form; help bubbles open from the keyboard; focus ring visible.

## Leaner (suggestions; nothing removed)
- Sample library: keep; a one-press version on Get started, the form stays in Settings.
- Search: merge into Photos (Filters gains "any folder"); keep the CLI task.
- Library: becomes the details half of Home.
- Explorer: reached from Photos > Folders > File explorer; drop from the first-level list only.
- Automation, Flows, Runs: one page with three parts.
- Storage, Clean-up status, Clean up: one page, report first, then Empty.
- Re-mirror RAWs, video, previews: one tool with three ticks.
- Separate RAWs and Separate video: one tool with two ticks.
- Find brackets and Thin brackets: one tool. Rating & tags, Apply label, Tag photos: keep, but offer from a selection first.
- Cull by rating: bring the two thresholds out of the fold, fold the rest. Sort into folders: keep, better defaults.
- Tool pages: show the group list once, not in the menu and at the right.
