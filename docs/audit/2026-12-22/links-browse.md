# links-browse: hand-overs between screens (prefix LB)

Driven in Chromium against the full sample (316 photos and videos in `lib/Photos`). Expected sets were computed from
`core.demo.shots()/clips()` in `truth.py`, not from the app. Scripts: `api.py`, `t1.py` to `t11.py`; screenshots: `shots/`.
None of the bugs below was found in the earlier audits by keyword search (AUDIT-2026-10-17.md, AUDIT.md, audit_review.md).

**Safety note.** The server ran WITHOUT `ALLOWED_ROOTS` until 12:45, when the coordinator's rule arrived; t1 to t5 ran unfenced,
everything after was fenced. One `python -m app.cli demo --help` ran before `PM_DATA` and the no-bytecode flag were set.
Checked afterwards: no `config/` in the repo, all repo bytecode predates this folder, all Setup trees are inside this folder.
I found nothing written outside my folder, so nothing needed restoring. Deletes used `#recycle` folders I made inside `lib/`.

The root of the owner's complaint: Photos has several independent remembered states (`FILTER`, `ALBUM`, `VIEWBY`, `WHERE`,
`DEEPER`, the search box, `SHOTS`), and each way in resets only some of them.

## Bugs

### LB1. High. Any filter arriving while Photos is in Folders view is trapped in the last folder
- Steps: Photos > Folders > 2024 > "Kids' party & cake". Then People > Sara (13 photos).
- Actual: "nothing here in Kids' party & cake", 0 photos. Same for a Places card (16 becomes 0) and "No location" (69 becomes 1).
  Even at the top folder Sara shows 0 photos and 3 folder cards. Folders view is remembered in localStorage, so this persists.
- Expected: the 13 photos the card promised.
- Cause: `15-walk-folders.js:21` (`folderBrowsing`) and `loadInside`; `openPerson`, `openPlace`, `drawPlaces` set only filter and album.
  `showInPhotos` alone switches to the timeline, so the problem was met once and fixed in one place.
- Fix: one `openPhotos({filter, album, folder})` used by every entry; it resets view, WHERE and DEEPER.
- Test: stand in a folder, press a person, place and Home link; TOTAL equals the card's number.

### LB2. High. Home folder board, "Show the photos", opens the wrong folder or none
- Steps: Home > board > press "Istanbul" > Show the photos. Actual: top of Folders view, 9 folder cards, 0 photos.
  If you had stood in 2023/Birds, it shows Birds. 5 of 5 folders failed, plus the real menu press.
- Expected: Istanbul's 19 files. Cause: `09-folders-board.js:75` `showFolder` waits for `GROUPS`, which `loadInside` always empties, and never sets `WHERE`.
- Fix: set `WHERE = path` (and `DEEPER` for a parent) before `goScreen`. Test: showFolder(x) leaves WHERE === x with the right count.

### LB3. High. Stars, tags, renames and deletes do not reach the grid, filters, albums or counts for minutes
- Steps a: Favourites > open one > press 2 > close. The tile still says five stars, grid 28, album 28, and still 28 on re-entry.
- Steps b: Not rated > select 2 > Rate 3. The toast succeeds, the grid redraws unchanged at 85. Looks as if it failed.
- Steps c: delete in the viewer, close: the photo is still in the grid and still counted (19). Steps d: rename in the viewer, the grid opens the old name.
- Measured: one rating reached the index after 91 s, and the open grid had not followed by then. One delete was still listed after 80 s.
- Cause: `/api/photo` never tells the index (`_cat.touch()` is called only when a job finishes, `app/server.py:1050`), so it waits for
  the `INDEX_REWALK = 300` walk. On the page, `tileRefresh`/`tileRemove` (`script.js`) update only File explorer, never `SHOTS`.
- Fix: update that one index row inside `/api/photo`; patch `SHOTS`, `TOTAL` and the tile on viewer writes.
- Test: rate by /api/photo, then /api/timeline?stars_to=0 at once is one fewer; viewer delete removes the tile.

### LB4. High. Home "Latest" opens a different photo from the one pressed
- Steps: Photos > Videos, Home, press the third Latest photo (scan-003.jpg). Actual: MVI_8150.MP4, "1 of 3".
- Cause: `06-viewer.js` `openShot` always pages `SHOTS` (the old grid); `peek` turns "not in the list" into position 0.
  Rating or deleting from there acts on the wrong photo. On a fresh page the right photo opens, but with no next/previous.
- Fix: pass the strip's own list; in `peek`, a path missing from the list means a list of one. Test: as the steps.

### LB5. High. A selection from several folders reaches 7 of 10 tools as its first folder only, while the banner says all
- Steps: filter tag Lina, All on screen (14 photos, 4 folders), Tools > Cull by rating.
- Actual: one folder in the box, "From your selection: 14 photos in 4 folders". Also unpair, previews, duplicates, retime, geotag, develop.
  bydate, tags and label receive all four.
- Cause: `04-selection.js` `fillFolders` writes `folders[0]` for a single-folder tool; `pickInto` words the banner from the full list.
- Fix: say "1 of 4 folders" and offer the rest, or let those tools take several. Test: banner count equals folders in the box.

### LB6. High. Search in one folder, then Show in Photos, widens to the whole library
- Steps: Search in 2024/São Miguel, stars from 3: 10 found (truth 10). Show in Photos: 168.
- Cause: `17-search-and-photos.js` `showInPhotos` deletes `ask.folders`. The code comment calls this deliberate, but the button does not say so.
- Fix: carry the folder (Folders view, Everything below, when it is one), or say "in the whole library" on the button. Test: equal totals.

### LB7. Medium. Typing in the search box inside an album does nothing
- Albums > travel > type IMG_22: still 198 (truth 18). Cause: `shotQuery` ignores FILTER when ALBUM is set (`03-photos.js`).

### LB8. Medium. The Filters panel throws away what is already narrowing the grid
- In album travel, add 5 stars: 28 from the whole library (truth 19). In a place, add 5 stars: 28 (truth 5).
- After a Search with "all tags" Sara + Omar: 8 photos; open Filters, change nothing, Show these: 24.
- Cause: `applyFilters` rebuilds FILTER from the panel's fields and clears ALBUM; near_*, all_tags, faster_than and the like have no field.
- Fix: keep keys the panel does not show, start from the album's own search, and show them as removable chips. Test: apply unchanged is a no-op.

### LB9. Medium. Editing an album made from a place loses the place
- Keep a place as an album (16, correct), then the gear: "Nothing set yet". Add a star and save: the stored search is only `{stars_from: 1}`.
- Cause: `albumAsk` in `05-places-albums-tools.js`, the same missing-field loss as LB8, but saved over the original.

### LB10. Medium. Enter in "Call this album what?" keeps the album, then reopens the dialog empty
- `fmAsk` (`script.js:5722`) closes on keydown and returns focus to the button, which the same Enter then presses. Fix: `preventDefault()`.
  Confirmed on Keep as an album (reopened once, empty box). Other dialogs using `fmAsk` from a button are likely, not tested.

### LB11. Medium. Keep as an album silently drops part of what is on screen
- Search text DSC plus 5 stars shows 4; the album kept has 28 (`keepAsAlbum` skips `name`).
- Panel changed to 4 stars but Show these not pressed: kept without the stars, although Search a folder instead does read the panel.

### LB12. Medium. Back to a tool loses its form and its list
- Cull, choose 2024/عيد, Check the list, go to Photos, Back: folder is the library again and the plan is gone. Same for Search.
  Going tool to tool keeps the folder. Cause: `keepWhereYouWere()` runs only in `show()`, never when a library screen replaces the tool.

### LB13. Medium. Browser Forward goes further back
- Photos, Albums, Places, Back (Albums), Forward: Photos. Cause: every `popstate` is treated as Back (`10-going-back.js`). Fix: compare `state.pmback`.

### LB14. Medium. Browser Back out of a photo
- Grid scrolled to 3590, open a photo, browser Back: photo closes but the grid is at 0. The close button keeps the place.
- When the app opened straight on Photos (nothing behind it), browser Back with a photo open leaves the app altogether (about:blank).
- Cause: opening the viewer adds no history entry; the browser restores an older entry's scroll. Fix: push an entry on open.

### LB15. Medium. Jumping to a month, then scrolling, repeats photos and cannot go up
- Press the 4th month in the side list and scroll to the end: 316 tiles, 285 different. Newer photos cannot be scrolled back to.
  The heading says "showing the newest 59" while showing September 2020 onward.
- Cause: `loadShots` sets `OFFSET = SHOTS.length`, ignoring where the window starts. Fix: keep the start offset; add a load-newer edge.

### LB16. Medium. "Select all" on a month takes only the loaded part
- June 2021 says 24; Select all picks 7, because the month crosses the 240-photo page. Cause: `pickGroup` reads SHOTS only.
  "All on screen" picks 240 of 316, which its label does say.

### LB17. Medium. An index re-read empties the selection
- 3 picked, a re-read lands that found changes: 0 picked. Cause: `redrawLibraryScreen` > `loadShots(true)` > `pickClear`.

### LB18. Medium. Counts on a card differ from what it opens
- Places cards: 45 opens 57, 12 opens 57, 8 opens 14. Cards use a fine grid, the press uses 25 km (`PLACE_KM`). Map pins: Kyoto 13 and 1 both open 14; Zermatt 9 and 7 both open 16.
- With a folder left out of Photos: Sara 13 opens 6; Places still says 247 located (224 visible); filter menu offers home (14), which would show 0.
  Albums subtract hidden folders; `tag_counts`, `_clusters` and `choices` in `core/browse.py` do not.

### LB19. Medium. Home "See all photos" keeps the last filter or album
- After opening Favourites: "See all photos" shows 28 under the heading Favourites. Cause: `goScreen('photos')` without a filter (`02-home.js`).

### LB20. Medium. Scroll position, folder steps and filter changes are not part of Back
- Photos at 900, Albums, Back: at 0. Three folders deep, Back: Home. Two filter changes, Back: Home. Cause: `hereNow()` records none of them.

### LB21. Medium. Photos to Search loses the search text and album
- DSC + travel + 4 stars + since 2021 is 16; Search a folder instead finds 50, because `searchInstead` reads only panel fields. From album Favourites nothing is carried.
- The folder box also holds the last folder searched, not the library.

### LB22. Low. Quick chips and "Show everything" leave stale furniture
- The search box keeps "DSC" or "zzzz", Filters keeps "1", and closing an album keeps its title over 316 photos. `quickPick` does not redraw the header.

### LB23. Low. Reload loses the filter, and Back stops working after it
- Filter ILCE-7C, reload: all 316. After a reload the Back arrow is gone and old browser entries do nothing (`TRAIL` is memory only).

### LB24. Low. The viewer only knows the loaded page
- "1 of 240" with 316 matching; Previous from the first lands on number 240, and Next from 240 returns to 1 even after the rest has loaded.

### LB25. Low. Viewer "Open Geotag" does not take the photo's folder
- From a Football photo with no location, Geotag opens on the whole library.

### LB26. Low. The selection is gone after Back from the tool it was sent to
- `pickInto` clears it; 14 picked, Back, 0.

## Suspicions
- LB3's worst case is about 5 to 6 minutes by reading `INDEX_REWALK`; I measured only 91 s and over 80 s.
- "Show in File explorer, with these picked out" lists the photos with none picked (0 of 14). Observed once; it may be intended as a set.
- LB10 probably affects New folder and Rename in File explorer.

## Matrix
| From | To | Should carry | Result |
|---|---|---|---|
| Photos | each of 8 single filters and camera + tag + stars | exact set, count | pass |
| API | 21 filters and orders | exact set, newest first | pass |
| Search box | filter panel | text and filter | pass |
| Album | search box / filter panel | album + new | FAIL LB7 / LB8 |
| Place | filter panel | place + new | FAIL LB8 |
| Filter | chip, Show everything | clean header | FAIL LB22 |
| Grid | viewer, next, close button | order, set, scroll, filter | pass |
| Grid | viewer past loaded page | whole set | FAIL LB24 |
| Viewer | browser Back, desktop | scroll / stay in app | FAIL LB14 |
| Viewer | browser Back, phone width | closes, filter kept | pass (scroll not checked) |
| Viewer rate, delete, rename | grid | new state | FAIL LB3 |
| Viewer delete | next photo, undo | next in order, file back | pass |
| Selection rate, delete | grid count | set shrinks | FAIL LB3 |
| Selection | new filter, view or screen | no hidden selection | pass (always cleared) |
| Selection | re-read lands | kept | FAIL LB17 |
| Select all | month / screen | full month / loaded | FAIL LB16 / pass as labelled |
| Selection | bydate, tags, label | all folders | pass |
| Selection | 7 other tools | all folders | FAIL LB5 |
| Selection | tool, Back | filter / selection | pass / FAIL LB26 |
| Timeline | Folders and back | filter | pass |
| Folders | walk, viewer, close (filter on) | folder, filter | pass |
| Folders | Everything below | set, one heading each | pass |
| Folders | File explorer, Use this folder, Back | folder | pass |
| Folders deep | Back | one step | FAIL LB20 |
| Places, People, No location | Photos (Timeline) | set | pass, card counts FAIL LB18 |
| Places, People, No location | Photos (Folders) | set | FAIL LB1 |
| Albums | Photos (either view), Back | album | pass |
| Filter / place / special name | kept album, reopened | set | pass |
| Text + filter / unapplied panel | kept album | set | FAIL LB11 |
| Place album | edit and save | place | FAIL LB9 |
| Home board | Photos | folder | FAIL LB2 |
| Home Latest | viewer | that photo | FAIL LB4 |
| Home See all | Photos | everything | FAIL LB19 |
| Home chart (camera) | Search, Photos, Back twice | set | set pass, Search form FAIL LB12 |
| Search (folder) | Photos | folder | FAIL LB6 |
| Search (all tags) | Photos | criteria | pass, then LB8 |
| Photos | Search | text, album | FAIL LB21; panel fields pass |
| Tool | Photos, Back | form, plan | FAIL LB12 |
| Tool | tool, back | folder | pass |
| Photos | Albums, Back | filter / scroll | pass / FAIL LB20 |
| Any | Forward / reload | place, filter | FAIL LB13 / LB23 |
| Viewer | File explorer, Back | photo picked, filter | pass |
| Viewer | Open Geotag | folder | FAIL LB25 |
| Fast changes in flight | newest wins | newest ask | pass (5 cases) |
| Folder left out | grid / People, Places, menus | same count | pass / FAIL LB18 |
| Nothing matches | Show everything | everything | pass, header LB22 |
| Names with ', &, accents, Arabic | walk, explorer, cull, tags, album | intact | pass |

## Difficulties
- Folders view with a filter shows folder cards and "0 photos" wording, not the matching photos.
- Photos in the rail returns to the last filter or album with only a small chip to say so.
- Scans with no date come first, as "December 2026", under "the newest thing in the library" (they use the file's date, by design).
- Places are coordinates until Import places is run, so cards read "25.308, 51.533".
- A selection of photos becomes whole folders in every tool; the banner says so, but only after the move.

## Checked and fine
- Server filtering, album counts and the camera chart: exact. Late answers never overwrite newer ones. Undo after delete restores the file.
- "Kids' party & cake", "São Miguel", "عيد" and an album named with quotes and `<b>` survive every hand-over tried.

## Leaner
- Keep one way into Photos (`openPhotos`) and one state object; it removes LB1, LB2, LB6, LB7, LB8, LB19, LB21 and LB22 together.
- Merge the Filters panel, the album maker and Search's criteria into one form drawn from one field list; fixes LB9 and LB11.
- Merge Places' cards and pins onto one grouping whose press opens exactly that group.
- Fold Timeline/Folders into a sort choice, with walking folders left to File explorer. This is a decision for the owner.

## Not covered
- Town and country filters (no place table imported). Clicking a pin on the map itself: pins were checked by API and by cards.
- Year, month and other charts by mouse; only the camera chart. Videos and RAW inside the viewer. Swipe gestures.
- Libraries large enough to need several pages beyond the first. Firefox and Safari.
