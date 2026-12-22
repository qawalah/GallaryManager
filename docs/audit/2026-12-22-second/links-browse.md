# links-browse, second run: hand-overs between screens (prefix L2B)

Driven in Chromium on the full sample (318 photos and 3 videos in the library). Expected sets were computed from
`core.demo.shots()` and `clips()`, not from the app. Scripts: `a_lb/t1.py` to `t15.py`. "x2" means reproduced twice.
Paths under `app/web/library/js/` are shortened to the file name. LB1 to LB26: every one retested is fixed,
except the leftovers noted in L2B4, L2B10, L2B13 and L2B15.

Count: 1 critical, 2 high, 10 medium, 5 low.

## Bugs

### L2B1. critical. Get started: choosing your own library after the sample leaves the other folders on the sample, and removing the sample then clears your library
- Steps: new install > Build a sample library > Get started > Choose another folder > your own folder. Then Home.
- Actual: only Library changes. Inbox, RAW, previews, video and develop stay in "Gallery Manager sample".
  Home says "89 photos wait in Inbox"; Sort into folders opens on the sample Inbox with your real library as destination
  and offers to move 116 files: the sample's photos into your library, RAWs into the sample's tree.
  Then Sample library > Remove: Setup's Library, which was your folder, is now blank (it goes back to what it was before the sample).
  Files are not deleted, but Setup is lost and the app is back to "No library yet". x2 (two fresh installs; the removal through the command line, same code).
- By reading, not run: building the sample again at that point stashes the sample's own folders as "yours", losing the real ones for good.
- Expected: choosing a library while the sample is on hands back every borrowed folder first, then sets the new library.
- Cause: `app/start.py` `save()` writes only `library`; `app/tasks/demo.py` `_hand_back()` restores the whole stash whatever Setup says now;
  `_point_at()` decides "borrowed" by the library alone.
- Fix: in `save()`, when the sample is shown, hand back first. In `_hand_back()`, restore a box only when it still points inside the sample. The same test, per box, in `_point_at()`.
- Test: build, save another library, check inbox/raw are blank; remove; library is still the new one.

### L2B2. high. Browser Back under "Delete 1 photo?" leaves the question up, and its button then deletes a different selection
- Steps: Photos > home tag > select 4. Follow a link to another filter (sport), select 1, Delete. "Delete 1 photo?" shows.
  Press Back (a phone's normal way to dismiss). The screen behind goes back, its 4 photos are selected again, the question stays. Press "Delete 1".
- Actual: 4 delete requests, for 4 other photos. "Deleted 4". They go to the Recycle Bin and Undo worked. x2.
  Same dialog on the sample question: Back leaves it over Home, and Build it then runs with no progress shown.
- Cause: `askSure` (`page/script.js:4230`) and `fmAsk` (`:5791`) never call `overOpen()`; `deletePicked` and `tagThem`
  (`04-selection.js`) read `PICK` after the answer, not before the question.
- Fix: both dialogs call `overOpen()` and popstate closes them with "no"; take the paths before asking and pass them to `eachPicked`.
- Test: as the steps; Back closes the dialog and sends nothing.

### L2B3. high. Rating through a filter in the viewer silently skips photos after the 240th
- Steps: filter Stars to 4 (293 photos). Open number 230, press 5 and Next ten times, then Next again.
- Actual: jumps from photo 239 to 250 of the original list; the ten between are never shown. Second run: rated 7, skipped 7.
  "Not rated" is the usual way to do this job, so in a library with more than 240 unrated photos, rating N of the first page hides N from this pass.
- Cause: `loadShots(false)` asks from `OFFSET` (240), but the server's answer has already shrunk by the photos that no longer match.
  Delete adjusts it (`gridDrop`), marks do not (`gridMark`, `10-going-back.js`; `viewerStep`, `06-viewer.js`).
- Fix: when `GRIDBEHIND` is set, fetch the next page from an earlier offset and drop paths already held; or page after the last path instead of by number.
- Test: as the steps; the photo after 239 is 240.

### L2B4. medium. "Show everything" on an album opens one old folder
- Steps: Home board > Birds > Show the photos. Albums > Favourites. "Showing 28 of 321 photos. Show everything".
- Actual: 12 photos in Birds. The album's own cross does the same. Expected 321. x3.
- Cause: `quickPick` (`03-photos.js`) clears album and filter, but `VIEWBY` is still folder and `WHERE` is the old one; `openAlbum` leaves them so.
- Fix: `openAlbum` passes `by: "date"` or clears `where`; Show everything goes through `goScreen("photos", {filter: {}, album: "", by: "date"})`.

### L2B5. medium. Get started > See your photos keeps the last filter or album, even of another library
- Steps: Albums > travel, Get started > choose another library > See your photos.
- Actual: "Nothing matches" under the heading travel, with 12 photos in the new library. With only a filter left on: 28 of 321.
- Cause: `24-get-started.js` calls `goScreen('photos')` bare; `followSettings` (`19-settings-followed.js`) clears `WHERE` but not `FILTER` and `ALBUM`.
- Fix: the button passes `{filter: {}, album: "", by: "date"}`; a change of library clears all three. Seen once for each of the two forms.

### L2B6. medium. Links written as `#flows` and `#setup` go somewhere else
- Steps: no flows, then Photos, Albums, Automation, press "Build one on the Flows tab."
- Actual: Home opens, or whichever screen came first. x3, at any depth of Back. "Setup > Permissions" (`script.js:509`) is the same kind of link
  (not pressed: it needs a NAS state), and names Permissions while pointing at Setup.
- Cause: following a hash link fires `popstate` with no state; the handler (`10-going-back.js`) reads that as "back to step 0" and `goScreen` then removes the hash.
- Fix: use buttons calling `openFeature('flows')` and `openFeature('permissions')`; ignore a popstate with no `pmback` when the address has a hash.

### L2B7. medium. Places counts photos twice
- Actual: Places says "277 photos in 17 places"; Home says 247 have a location, and the sample's table agrees with 247. `/api/places` returns `located: 277`. x3.
- Cause: a regression from the LB18 fix. `_within` (`core/browse.py:1135`) overwrites each pin's count with everything within 25 km,
  and `_clusters` (`:1101`) sums the counts after that. Fix: sum before `_within`.

### L2B8. medium. "See the photos" after Sort into folders shows the whole library
- Steps: sort 3 photos dated 2024 and 2025. See the photos.
- Actual: 324 photos, "9 folders and 324 photos in Photos, and everything below it". The 3 new ones are not marked. Sorting an Inbox that spans two years always does this.
- Cause: `photos_in` (`app/server.py:1116`) returns the common folder, which is then the library. Fix: with several folders, show the run's own files
  (`fmShowFound` already lists a set), or list the folders as links.

### L2B9. medium. Home's charts, Search and Photos disagree about videos
- Steps: Home > Library details > 2019 (33). Search opens and finds 32; Show in Photos gives 33. "no stars": 90, 87, 90. No location typed in Search: 71, Photos 74.
- Cause: the chart counts videos; Search with Which files blank means "Photos and RAW files" (`app/tasks/search.py:81`); the grid's blank means photos and videos.
- Fix: `searchFor` (`script.js`) and `searchInstead` should set the kinds they counted, or Search offers "Photos and videos".

### L2B10. medium. In a folder, Keep as an album and Search a folder instead drop the folder
- Steps: Folders > 2023/London, stars from 3: 9 photos (truth 9). Keep as an album: the album holds 168. Second run: Kyoto 10, album 173.
- Search a folder instead: the folder box holds the whole library, not London. x2.
- Cause: `keepAsAlbum` (`08-folder-albums.js`) and `searchInstead` (`17-search-and-photos.js`) read only `FILTER`.
- Fix: put `WHERE` in Search's folder box. For an album, say "in the whole library" with the new count before keeping it, until an album can hold a folder.

### L2B11. medium. A place, country or town is lost on the way to Search, in silence
- Steps: Places > Doha Corniche (57) > Filters > Search a folder instead. Actual: every box is empty, yet the toast says "Filled in. Press Check the list."
- Cause: `SEARCHKEYS` has no place fields, so `searchInstead` deletes them. The place was run once; country and town come from reading.
- Fix: name in the toast what could not be carried. `searchFill({})` should not say Filled in.

### L2B12. medium. A forgotten album shows the whole library
- Steps: open an album of your own (28), Albums > cross > Forget it, then Photos in the menu, or Back.
- Actual: heading "Album", 321 photos, no chip and nothing marking it as unfiltered. x2.
- Cause: `album_ask` (`core/browse.py:1347`) returns an empty search for an unknown key; `albumForget` leaves `ALBUM` alone.
- Fix: forgetting clears `ALBUM`; the server answers an unknown album with an error.

### L2B13. medium. A selection brought back by Back holds photos that are gone
- Steps: select 3, open a tool, one is renamed (or moved by the tool), Back. Actual: "3 selected", 2 ticked. x2.
  After a real run that moves them, the bar would count only dead paths and every action on them fails.
- Cause: `gridLand` (`10-going-back.js`) restores `at.picked` unchecked; the branch above it does check. Fix: keep those in `SHOTS` when the window covers them all.

### L2B14. low. After a reload an album is called "Album" and has no chip
- travel > browser reload: right 198 photos, heading "Album", no chip and no name. Search a folder instead from there carries nothing.
- Cause: `albumTitle` reads `ALBUMS`, filled only by the Albums screen. Fix: the timeline answer carries the album's title and search.

### L2B15. low. The app's own Reload page button loses the place
- A tag filter showing 18, header > Reload page: 321 photos and no Back. The browser's reload keeps both. x2.
- Cause: `location.replace("?t=...")` (`script.js`, `boot`) is a fresh navigation, so `trailRestore` declines. Fix: leave a flag in sessionStorage.

### L2B16. low. A search typed just before another press lands on the next answer
- Type DSC and at once press Videos: "Nothing matches", with the search box empty. x3 (Favourites 4 of 28, Videos none). Within 280 ms only.
- Cause: the timer in `drawPhotos` outlives its box. Fix: clear it in `quickPick` and `goScreen`, or check `box.isConnected`.

### L2B17. low. Everything below repeats a folder's heading with the full count
- Folders > 2022 > Everything below: Zermatt 18, To sort 14, Zanzibar 19, To sort 14. To sort holds 14 in total, shown as 10 and 4. x2.
- Cause: `inside` (`core/browse.py:798`) sorts deep answers by date, and the page starts a heading at each change. Fix: sort by folder, then date, as `_grouped` does.

### L2B18. low. Small leftovers
- Pressing Photos while on Photos adds a step of Back that changes nothing (`goScreen` never compares where it is going).
- After 40 moves the arrow disappears, while the browser's Back has further entries that do nothing (seen from the numbers: 40 kept, step 95).
- With text typed in the search box, the chip All stays lit.
- The menu on a folder leaves out whichever tool was opened last, even from Home (`workOn`, `script.js`: `t.name !== CURRENT.name`). After Sort into folders, it is missing.
- Board > a folder left out of Photos: "Nothing in this folder", with buttons that lead to the same. It should say it is left out.

## Suspicions
- A flow added from "Start from a ready-made flow" is dropped if you leave Flows without Save flows (1, 2, then 1 flow; x2). The toast does say to save, so this may be intended; a warning would help.
- "Show in File explorer, with these picked out" lists the photos with none picked (0 of 3). First noted as a suspicion in the last run.
- After Sara from a folder, pressing Folders returns to that old folder with nothing in it, instead of the top.

## Matrix
| From | To | Should carry | Result |
|---|---|---|---|
| Photos | six chips | exact set | pass |
| Folder, album, filter, album over a folder | person, No location, See all, album, board folder | exact set | pass (20 pairs) |
| Filter | Show everything | everything | pass |
| Album over a folder | Show everything, album cross | everything | FAIL L2B4 |
| Get started | See your photos | everything | FAIL L2B5 |
| Get started | sample, then Photos | 321 | pass, desktop and phone |
| Get started | own library after sample | all folders | FAIL L2B1 |
| Home See all, Latest | Photos, viewer | everything, that photo | pass |
| Home board | Photos | folder and below | pass; left-out folder L2B18 |
| Home charts (14 of 54 pressed) | Search | count | 12 pass, 2 FAIL L2B9 |
| Search | Photos | criteria, one folder | 12 pass, several folders say "whole library"; videos L2B9 |
| Photos | Search, Back | form, list | pass |
| Photos: folder | Search, album | folder | FAIL L2B10 |
| Photos: place | Search | place | FAIL L2B11 |
| Places cards (9 of 26), all 17 pins | Photos | card's count | pass |
| Places heading | Home | same number | FAIL L2B7 |
| People cards | Photos | exact set | pass |
| Albums, all 13 | Photos | card's count | pass |
| Album forgotten | Photos, Back | gone | FAIL L2B12 |
| Home Inbox card, Photos chip | explorer, Sort into folders | Inbox | pass |
| Sort | See the photos | those photos | FAIL L2B8 |
| Sort | Put it back | that run, files back | pass |
| Automation | Flows link | Flows | FAIL L2B6 |
| Grid | viewer, browser Back | same place | pass, desktop and phone |
| Viewer | next past the page, unchanged set | in order | not repeated on its own; in the test suite |
| Viewer | next past the page after rating | in order | FAIL L2B3 |
| Viewer rename | grid, search | leaves and joins | pass |
| Viewer | File explorer, Back | photo picked, filter | pass |
| Viewer | reload after a month jump | window | pass |
| Selection rated | filter shrinks | 90 to 88 | pass |
| Selection | filter change, Back | restored | pass |
| Selection | tool, Back, file gone | what is left | FAIL L2B13 |
| Selection | month past the page | 24 of 24 | pass |
| Selection | All on screen | loaded photos | 240 of 321, as labelled |
| Question open | Back | closes | FAIL L2B2 |
| Folder | Timeline, Folders after a person | sensible folder | see Suspicions |
| Folder | Everything below | one heading each | FAIL L2B17 |
| Kids' party & cake, São Miguel, عيد | explorer, Use this folder, Back | intact | pass |
| Renamed to "Zed & Ünï عيد.JPG" | search | found | pass |
| Folder, month window | browser reload | place, Back | pass |
| Album | browser reload | name | FAIL L2B14 |
| Any | Reload page button | place | FAIL L2B15 |
| Any, six moves in one instant | three Backs, Forward 2 | newest wins | pass |
| Typing, then a press | next answer | clean | FAIL L2B16 |

## Checked and fine
- No page error in any script. Undo after a delete of several put all four back.

## Simpler, with nothing merged or removed
- **All screens**: one function for "go to Photos". `goScreen('photos')` bare, `quickPick`, `bindResultActs` (sets `WHERE` itself) and `openAlbum` still each reset a different part. That is the cause of L2B4, L2B5 and L2B8's odd state.
- **Dialogs**: one opener for the viewer, picker, question and name box, so Back works the same on all of them.
- **Get started**: show the sample's state in one line with one button, "Use my own photos", instead of Choose another folder and Sample library side by side.
- **Home**: one line for the counts. Photos, rail, Places and charts give 318, 321, 277 and 247 for things that sound alike.
- **Photos**: show the folder, album, text and filters as one row of chips, each with a cross. Now an album is a chip, a folder is a path, text is a box and filters are a number.
- **Folders view**: with a filter on, say "13 photos in 3 folders" and offer Everything below at once.
- **Places**: one count only, and say what "place" means (within 25 km).
- **Albums**: put the name, count and "How many is that?" together, counted as you change a box.
- **Search**: a blank Which files should mean the same as in Photos.
- **Selection bar**: say "3 photos in 2 folders" before the tool opens, not after.
- **Results**: See the photos should show those photos; Put it back stays beside it.

## Not covered
- Town and country (no place table imported), pressing the map itself, 40 of the 54 chart marks by mouse, swipe gestures.
- The Setup > Permissions link by pressing it. A real run that moves a whole selection (L2B13 used a rename).
- Phone width beyond the sample, Inbox, viewer Back and delete question. Libraries of thousands; Firefox, Safari, Windows.
- Phone upload and the Android app: outside this part. No mark or file change was made outside `a_lb`; nothing in the repository changed.
- `ALLOWED_ROOTS` was my own folder throughout. My server on port 8911 is stopped.
