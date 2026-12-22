# newuser-phone: the web page on a phone, first-time user

Playwright Chromium, touch + mobile, 390x844 (also 360x740, 820x1180, 844x390, 390x450). Screenshots in `shots/`.
Scripts (`*.py`) sit beside this file; `h.py` is the harness. From the coordinator's safety message on, the server ran
with ALLOWED_ROOTS = this folder. Nothing was written outside this folder before or after it.
All folders the scripts used were removed at the end; rebuild with `demo` to rerun.

## Bugs

**NP1 - high - Viewer, whole page - The "Deleted / Undo" message is hidden under the viewer, and off screen on any scrolled page.**
- Steps: open a photo, tap the bin. Or: Photos, Select, scroll down, pick, Rate.
- Actual: viewer: the photo goes at once (no question is asked) and nothing says so. The message exists with z-index 6; the viewer has 80, so Undo cannot be seen or pressed. Hit test at 1280x800 lands on the viewer too, so **desktop has it as well**. Scrolled page: message measured at top = -2211 px with the page at 2283.
- Expected: message and Undo visible for 8 s; the Keys card says "To the Recycle Bin, with Undo".
- Evidence: shots/59f-vdel-toast.png (4 of 239, no message), shots/66-rate-scrolled.png, d5.py, d6.py, f1.py.
- Cause: app/web/page/style.css:1252 `.pagetoast{position:fixed;z-index:95}` is overridden by the later, equally specific `.vtoast{position:absolute;...z-index:6}` at 1254-1255.
- Fix: put `.pagetoast` after `.vtoast`, or write `.vtoast.pagetoast`.
- Test: browser: open viewer, call toast, `elementFromPoint` on Undo is the button; repeat with scrollY 2000.

**NP2 - high - Viewer "..." menu - Its lower items sit under the stars, so tapping them rates the photo.**
- Steps: 390x844, open a photo, tap "...", tap "Show it in File explorer" where the fifth star shows through (299,752).
- Actual: `POST api/photo {"do":"stars","value":5}`: the photo is rated 5 stars and written to disk. Hit test: "Copy folder path", "Show it in File explorer", "Use the folder in..." are covered at 390, 360 and 820 wide; "Remove location" too at 360 and 820. At 360 the centre of "Use the folder in..." is a tag chip whose cross removes the tag (hit test only, not pressed).
- Evidence: shots/34e-more.png, shots/35-menu-tap.png, shots/j360-vmore.png, shots/j820-vmore.png; c1.py, j1.py.
- Cause: `.vtop` and `.vbottom` share z-index 2 (style.css:1102). On a phone the menu becomes a bottom sheet (style.css:1273) but stays inside `.vtop`, so `.vbottom`, later in the page, paints over it.
- Fix: raise `.vtop` while its menu is open, or hide `.vbottom`. Test: every visible menu item is its own hit target at 390 and 820.

**NP3 - high - Photos / viewer - Stars, and deletes made in Photos or the viewer, never reach the index.**
- Steps: filter Not rated (85), open one, give 4 stars, go back, filter again. Or delete one, close, reload.
- Actual: still 85 photos, same photo listed with no stars; same after 45 s and a reload. In another run a 5-star rating was still 0 in `api/timeline` about 4 minutes later, with `stale: false`. A deleted photo stays in the grid, the count stays 316, and it opens as a ghost after a reload (`api/photo` 404). Only a re-read of the library fixes it.
- Expected: filters, counts and albums follow the change (Albums says "never out of date").
- Evidence: shots/120-nr.png, shots/59d-grid.png, 59e-ghost.png; t1.py, d4.py, l1.py.
- Cause: app/server.py:2660 `_photo_edit` and core/quickedit.py never call the catalogue (`touch`/`followed`), and app/server.py `index_loop` only rereads when stale. core/filesops.py:330 `_tell` does this for the explorer. Related to MD4 in AUDIT-2026-10-17 (changes outside the app); this is the app's own writes. Colour and tags use the same route, not tested.
- Fix: after a write, update that entry; delete/undo call `filesops._tell(gone=... / moves=...)`.
- Test: POST stars, then `api/timeline?...` shows them; POST delete, total drops by one.

**NP4 - medium - Every screen - A new screen opens at the old screen's scroll position.**
- Steps: scroll Tools to 2500, tap Photos; or pick photos lower down, tap Sort into folders; or tap Show these in Filters.
- Actual: Photos opens at 2500 (October 2025); the Sort form opens at 585, showing only its button and the list of other tools; a filter lands at 1254, past the newest matches. Title, filter badge and place name are all off screen.
- Evidence: shots/21-photos-from-tools.png, 71-sort-from-sel.png, 43-shown.png, 65-place-open.png; b1.py, c3.py, g1.py.
- Cause: app/web/library/js/01-router.js:121 `goScreen` (and `show`) never scroll; only 03-photos.js:564 does.
- Fix: scroll to 0 on a new screen, tool or filter; keep the old position only for Back. Test: scrollY is 0 after each.

**NP5 - medium - Home, "The library" - The folder table is 91 px wide on a phone, so no folder name can be read.**
- Actual: a 358 px card holds a 91 px scroll box over an 898 px table; years show as "20", folders as icons only.
- Evidence: shots/94-home-tree.png; h1.py. Cause: the `.scroll` box shares a row with the Columns buttons; exact rule not traced.
- Fix: put the buttons on their own row under 860 px. Test: box width > 300 at 390.

**NP6 - medium - Places - The map cannot be dragged up or down, nor pinched, by touch.**
- Actual: a 150 px vertical drag scrolls the page 135 px and moves the map 19; a sideways drag of 120 px moves it 30. A pinch zooms the whole page (visualViewport.scale 5), after which + and - could not be tapped.
- Expected: the text under it says "Drag to move, scroll or use + and - to zoom".
- Evidence: shots/61-map-drag.png; e1.py. Cause: script.js:8415 `mapGrips` uses pointer events, but no `touch-action` is set on `.pmmap`, so the browser cancels the drag; no two-finger handling.
- Fix: `touch-action:none` on the map plus pinch, leaving a margin to scroll past. Test: touch drag moves a pin by the same distance.

**NP7 - medium - Folder picker - Back leaves the picker open and changes the page behind it.**
- Steps: Setup, Browse, phone Back. Actual: picker still covers the screen, page behind is now Home; "Use this folder" then closes it with nothing said. In the viewer Back closes correctly.
- Evidence: shots/95-back-picker.png; i1.py. Cause: script.js:3171 `openPick` adds no history entry. Fix: treat it like the viewer. Test: Back closes the picker and keeps the screen.

**NP8 - low - People - "Select photos and press Tag", but the selection bar has no Tag button.**
- The bar holds All on screen, Rate, Geotag, Sort into folders, Send to develop, Tools, More, Done. "Tag photos" under Tools works on a whole folder. Evidence: shots/68-people.png, 52-sel.png. Fix: add Tag to the bar (`api/photo` already has `do:"tag"`).

**NP9 - low - History - The tool chips miss a run just made.** After applying Sort, History showed "Everything (1), Sample library (1)"; after a reload "(2)" with Sort. Evidence: shots/85-history.png against 86-hist-list.png. Fix: refetch tasks when a run ends.

**NP10 - low - Filters - Tells you to "run Import places"; the tool is called Place names.** app/web/library/js/03-photos.js:137.

**NP11 - low - Guide, page 5 - The word Apply in the picture cannot be read in dark** (white on cream). shots/96-guide5.png.

**NP12 - low - Folder picker - "Use this folder" is live before a folder is chosen** and just closes. script.js:3256 `usePick`. a4.py. Fix: disable it at "This machine".

**NP13 - low - Tool results - A grouped row shows its count under the wrong heading** ("TAKEN 12 photo(s)"), and the table's headings float alone above the cards. shots/82-plan-full.png.

## Suspicions
- Straight after building the sample with "Point Setup at it", Home showed "No library yet" above its own count of 313 (shots/14-home-full.png). Seen once, about 2.5 s after; not repeated.
- Long press on a photo in Photos opens it. The explorer has long press to select; Photos has no such handler in the code, but real phones may add their own menu.

## Difficulties
Ranked by how many first-time users each would stop. No suggestion removes a feature.

1. **The sample library, the safe way in, ends in an empty app.** (Get started > Build a sample library) The form asks for a folder path with no suggestion, and "Point Setup at it" is off. I built 659 files with it off: every screen still said "No library indexed yet". shots/04-sample.png, 10-after-nopoint.png. *Instead:* from Get started, one button that builds in a suggested folder, points Setup at it and opens Photos. Keep the full form under Settings.
2. **Marks seem not to work.** (Photos) After rating, the selection vanishes, no message is seen and no stars appear (NP1 + NP3). People will rate again or give up. shots/66-rate-scrolled.png. *Instead:* fix both, and keep the selection after rating so a colour or tag can follow.
3. **Delete is easy to hit and hard to trust.** The viewer's bin is 6 px from "...", asks nothing, and hides Undo. On the sample, delete always fails: "this share has no Recycle Bin - turn it on in DSM", shown for 6 s after you confirm. d2.py. *Instead:* build the sample with its own `#recycle`; say there is no bin before asking; move the bin away from "...".
4. **After "Check the list" little seems to happen.** On short forms the answer or error lands under the bottom bar; the Apply button is several screens down (2,900 px of a 3,600 px page for Sort). shots/12-nofolder.png, 07-plan.png, 82-plan-full.png. *Instead:* scroll to the result, lead with the total and the Apply button, fold the zero counts and the list.
5. **Undoing a run takes about six steps.** The Done card offers only "Check again". Undo is: clock icon, Check the list, scroll past seven figures, Put it back, scroll, Put back. shots/84-done.png, 86-hist-list.png. *Instead:* "Put it back" and "See the photos" on the Done card; let History load its list on opening.
6. **Choosing photos does not mean the tool uses those photos.** With 2 picked, Sort into folders takes the whole folder. The warning is under the button, in small type. shots/71-sort-full.png. *Instead:* put it above the button, as "Sort all N photos in Camping".
7. **The viewer is seven unlabelled icons, with no name or date.** Two chevrons mean Full size; names appear only on hover. shots/30-viewer.png. *Instead:* keep Close, Details and Delete; put Exposure, Histogram and Full size in "..." with words. Show the date under the count. At 360 the count is also cut ("7 of 2").
8. **Places are numbers.** 26 cards read "25.308, 51.533" and pins overlap at the first zoom. shots/60-places.png, 64-places-list.png. *Instead:* fall back to the folder name ("Doha Corniche"), offer "Get place names" on the screen, and fit the first zoom to the pins.
9. **The selection bar fills a quarter of the screen** (205 px, 4 rows) and follows you, while Delete hides under More. shots/52-sel.png. *Instead:* one row on a phone: count, Rate, Tag, Delete, More.
10. **The top bar's biggest item is "Flows Off"**, which nothing explains, and tapping it opens a Developing loop. shots/99-auto.png. *Instead:* show it only once a flow is on; it stays in More > Automation.
11. **Too much before the photos.** Photos starts its grid at 405 px. Home is 4,550 px long, with aperture, focal length and ISO charts by default. shots/14-home-full.png. *Instead:* fold search and chips into one row; start Home with Latest and four figures, charts one tap away.
12. **Words nobody explains:** tree, mirror, index, sidecar, bracket, develop, "Counted now, from the index - nothing was opened", "only ever reports". The guide explains some, over 21 pages. *Instead:* "RAW folder", "Preview folder"; a three-page guide first, the rest as reference.
13. **Setup is one long form** of about 35 boxes; paths are cut at the end that matters. shots/91-setup-full.png. *Instead:* fold all groups but Trees on a phone; show the end of the path.
14. **Small targets:** help "i" and pin 20x20, Select all 74x27, view switch 41x29, map + and - 34x34, details stars 25x24, date filters 21 high, accent dots 28x28, header Back 37x36. *Instead:* keep the look, pad the hit area to 44.
15. **Undated scans lead the library as "December 2026"**, the day they were copied. shots/25-photos-top.png. *Instead:* a "No date" group at the end.
16. **"Keys" (keyboard shortcuts) is offered on a phone**, and the guide opens over the open menu. shots/97-keys.png, 96-guide1.png. *Instead:* move Keys into the guide on touch; close the menu first.

## Checked and fine
- Get started > Browse > choose > See your photos: 316 photos at once (k1.py). Password errors clear, typed text kept.
- Login: focus, keyboard-sized window, wrong and right password, sign-out icon (k2.py).
- Viewer: swipe left, right and down, Back closes it, details and tags sheets, 390x450 (b3.py).
- Filters stay after opening a photo, moving to Places and back, and rotating. A reload clears them (c2.py, c3.py). Endless scroll reaches 316.
- Bulk delete and Undo with a `#recycle` present: 4 files back (d2.py).
- Sort Inbox: plan 121, apply 121, put back 121; file list identical by checksum (g3.py, g5.py).
- No sideways page scrolling on any of 10 screens at 360 and 820 (j1.py). Selection and form text survive rotation.
- Help bubbles open by tap and close. Appearance and Folders view opened and looked at. Albums and People drawn, not opened further.

## Leaner
- Get started + Sample library: merge the entry point (one button), keep the tool.
- History + Put a run back: merge; History opens with its list, undo stays the second step.
- Viewer top bar: fold Exposure, Histogram and Full size into "...".
- Selection bar: fold Geotag, Sort and Send to develop into Tools, where Sort already is.
- Home: fold charts and the folder table; both are also in the Library tool.
- Tool pages on a phone: fold the list of sister tools under the form; it repeats More.
- Header Reload: keep only where the browser has none (installed app).
