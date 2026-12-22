# Metadata audit, second pass (M2D), 2026-12-22

Code: `combo` at f36e300 (4.0.6 + first-use fixes), read only. Independent readers: Pillow, Python ElementTree, pyexiv2 (Adobe XMP Toolkit). ffprobe was not needed: nothing here writes into a video. Scripts: `scratch/a_md/` (`h.py`, `g1.py` helpers; the script is named under each finding). Every finding below was run at least twice. "By API" means the real server on port 8913, "CLI" the command line, "code" the tool's own plan and apply called from Python.

Counts: critical 0, high 6, medium 9, low 11 (26).

## Bugs

### M2D1. high. Location timeline -> Geotag: the photo timeline is saved newest first, so Geotag finds nothing in it
- Steps (`t2.py`, code and CLI): library with located photos of 1 May and 1 June, indexed. Run Location timeline. Geotag a camera photo of 1 May 10:10 with `--order photos_only`.
- Actual: "Your photos: 2 positions built by Location timeline, 0 of them near these photos"; row skipped with "no reference". The same folder given as Photos with locations places it (10, 20).
- Expected: placed. This is the only purpose of Keep the photo timeline.
- Cause: the index lists newest first (`core/catalogue.py` `_reorder`); `geo.fixes_from_photos` (core/geo.py:171) keeps that order; `write_store` (core/timeline.py:235) does not sort; `read_store` stops at the first row past the range because "sorted" (core/timeline.py:330). Without an index the walk order is used, also unsorted. Earliest/latest in `store_info` are swapped for the same reason.
- Fix: sort by `local` inside `write_store`. Sort in `read_store` too, or drop the early `break` once, for stores already saved.
- Test: write_store with fixes out of order, read_store with a range ending before the first; and the two-tool chain with an indexed library.

### M2D2. high. Tool runs and viewer/phone edits on the same photo overwrite each other, and both say it worked
- Steps: (a) by API, `s1.py`: Tag photos over 80 photos of 5 MB; meanwhile post stars and a tag for the photo the tool is on. (b) code, `w.py`: Pin over 60 photos while starring each. (c) `c3.py`, `c5.py`: tool and viewer tag one photo at the same instant.
- Actual: (a) 6 of 30, then 11 of 34 marked photos have the stars or tag in the sidecar but not in the JPEG, `failed: []`. (b) Pin says 60 done, failed 0; 4, then 2 photos have no location at all. (c) one of the two tags lost in 61 and 59 of 80; 58 of 300 files got leftover bytes after the picture, because both write the same temp name (`x.jpg.tagtmp`). The picture itself stayed identical in all 300 on a local disk.
- Expected: both edits kept, as two viewer edits are (0 of 30 lost, re-checked).
- Cause: the MD10 lock lives in core/quickedit.py:179-184 only. Ratings, Apply label, Tag photos, Geotag, Pin, Strip and Fix the clock call the writers without it, and `_photo_edit` does not check trees a run holds (it does for delete and rename). Temp names are fixed: core/replace.py:61.
- Fix: put the per-shot lock in the low-level writers (or have `Result` loops take it), and make the temp name unique per write.
- Test: apply Tag photos with a progress callback that stars the same photo from a thread; EXIF, packet and sidecar all agree. The scheduled CLI is a separate process, so it also needs either a lock file or a re-read before replace.

### M2D3. high. Fix the clock: Stop in one folder, correct another, and the first folder's finished photos shift twice
- Steps (`r1.py` A, code): folders A and B, 4 photos each, +1 h. Stop A after 2. Run B to the end. Run A again, as the Stop message says.
- Actual: A is 12:00, 12:01, 11:02, 11:03. The list showed 4 rows with no warning.
- Expected: 11:00 to 11:03. MD3's fix holds only while no other folder is corrected in between.
- Cause: one note for the whole app (app/tasks/retime.py:48). The next run overwrites it (:344) and deletes it when done (:380).
- Fix: keep notes per folder; remove only the one just finished.
- Test: as the steps.

### M2D4. high. Strip location says "none of these photos has a location" about files that hold one (privacy)
- Steps (`r1.py` D, `v.py`, `w.py`; CLI and code): a PNG and a WebP with an EXIF position written by Pillow, and a TIFF-structured .DNG and .ARW holding one.
- Actual: "Photos with a location 0, Already without one N, RAWs with their own (left) 0. Nothing to do: none of these photos has a location." Pillow reads the position in each.
- Expected: listed as "its own location is inside the file, which stays", as a HEIC is.
- Cause: `exif_block` (core/exif.py:137) opens only JPEG and HEIC, so the branch at app/tasks/unlocate.py:95 can never fire for a real RAW. Real RAW reading is on the roadmap; the false statement is the bug. The sample's RAWs are renamed JPEGs, so tests hide it.
- Related, same cause: Fix the clock and Geotag say "no capture time in the file" about PNG, WebP, TIFF and RAW files that have one.
- Also: a HEIC left alone is counted under "Already without one" as well (unlocate.py:121). Videos are never mentioned, and a video's `.xmp` position stays, while the viewer does remove it (`p1.py`, twice).
- Fix now: count files that cannot be read as "Could not be checked" and name them; include video sidecars. Better: read TIFF/PNG/WebP EXIF with the existing `Tiff` reader.
- Test: a TIFF-skeleton RAW, a PNG and a WebP with GPS; none may be reported as clean.

### M2D5. high. Location timeline ignores a folder outside the library
- Steps (`t2.py`, code): library indexed; Folders to read = a phone dump elsewhere holding a located photo.
- Actual: "Nothing to combine: no photos with a position". Before the library was indexed the same call read it (1 position).
- Expected: read. The help names "a phone dump" first.
- Cause: app/tasks/timeline.py:87 sets `indexed = True` before the folder filter, so an index with any located photo hides every folder it does not cover.
- Fix: use the index only for folders it covers (`cat.covers`), walk the others.
- Test: as the steps, plus one folder inside and one outside in the same run.

### M2D6. high (rare). A legal `>` inside an XMP value: the next star, colour or tag breaks the whole XMP
- Steps (`x1.py` gt_attr, `v.py`): packet or sidecar with `crs:Name="Fuji > Velvia" crs:Exposure2012="+0.50"`; give 4 stars in the viewer.
- Actual: the new attribute is written in the middle of that value. ElementTree: "not well-formed"; exiv2 reads nothing, so develop settings, tags and stars are lost to every other program. The app still shows 4 stars and reports no error.
- Expected: valid XML, everything kept.
- Cause: `[^>]*?` ends the tag at the first `>`: core/sidecar.py:223 (`merge` :365), core/tagwrite.py:51. Adobe's and ExifTool's writers escape `>`, so files from them are safe; other writers need not.
- Fix: match quoted values, `<rdf:Description(?:[^>"']|"[^"]*"|'[^']*')*>`; parse with `xml.etree` before `_put` and refuse if it was valid before and is not after. That one check would also stop M2D7.
- Test: that packet and sidecar, parsed after every writer.

### M2D7. medium. Empty or unusual XMP elements get a second copy, and other programs then reject the file
- Steps (`x1.py`): `<xmp:Rating/>`, `<xmp:Label/>`, `<dc:subject/>`; `xmp:Label` with `rdf:value`; a keyword list under another prefix for the dc namespace. Edit in the viewer.
- Actual: the property is there twice; exiv2 reads nothing from the file. A value inside an XML comment is edited instead of a real one, so the stars exist only in the comment. A CDATA tag is read as no tag and dropped.
- Cause: core/sidecar.py `merge` and `values_in` know `<x>text</x>` only, `_BAG` needs `</dc:subject>` and the prefix `dc`.
- Fix: treat `<p/>` as an empty value and replace it; skip comments; the parse check above for the rest. Test: one file per form.

### M2D8. medium. Location timeline: exporting one month throws away the rest of the photo timeline
- Steps (`t2.py`, code): run for all dates (2 positions stored), then with From 2024-06-01 To 2024-06-30.
- Actual: the store holds June only. Keep the photo timeline is on by default, so Geotag loses every other year. The same with fewer folders. The row says how many it keeps, not that others go.
- Cause: app/tasks/timeline.py:257 writes the filtered list.
- Fix: write the store from all dates and use From/To for the export only. Test: as the steps.

### M2D9. medium. Fix the clock moves the originals and RAWs but not the previews, and does not say so
- Steps (`m1.py`, code): two folders each with IMG_1 in library, RAW and previews, stars on the previews. Correct one folder by 3 h. Run Rating & tags.
- Actual: before, both ratings matched. After: "2 JPEGs share this name and none of their times match, so which one is a guess", and that preview's stars go nowhere.
- Expected: previews follow, or the plan says to remake them. The notes warn about RAWs only.
- Cause: app/tasks/retime.py has no previews tree. Camera names repeat every 10,000 frames, so a large library meets this.
- Fix: a "Previews tree" option like Apply label's, or a note with the count. Test: as the steps.

### M2D10. medium. Fix the clock: a shared sidecar's other dates move twice
- Steps (`r1.py` B, `v.py`, code): x.jpg and x.ARW in one folder; x.xmp has `xmp:CreateDate` and `photoshop:DateCreated` at 10:00 and no `exif:DateTimeOriginal`. +1 h.
- Actual: both say 12:00, DateTimeOriginal 11:00.
- Cause: core/exifwrite.py:764 `set_datetime` moves the sidecar's dates for the JPEG and again for the RAW.
- Fix: write DateTimeOriginal with the first move, or remember the sidecars already moved in a run. Test: as the steps.
- Related, low: a date in darktable's form, `2024:05:01 10:00:00`, in a JPEG's sidecar is not moved (`r1.py` C), because `_XMP_DATE` wants dashes.

### M2D11. medium. Geotag and Pin: Sidecars only with Include already located does nothing, and says it did
- Steps (`g2.py`, `v.py`, code): JPEG located at 1, 2 in its EXIF; Pin 7.5, 8.5 with both options.
- Actual: "1 into a .xmp beside the file". EXIF still 1, 2, and that is what the app and Photos show; the sidecar says 7.5, 8.5. Every rerun lists it again.
- Expected: skipped with the sentence HEICs get ("would only look as if it had worked").
- Cause: app/tasks/geotag.py:262, pin.py:118; the check at plan time covers non-JPEG only.
- Fix: apply the same skip when `sidecar_only`, and in `apply` read back with `coordinates_of`. Test: as the steps.

### M2D12. medium. Apply label: Take the colour off with Write into the photo off leaves the colour
- Steps (`l1.py`, code): JPEG with `xmp:Label="Red"` in its packet.
- Actual: "Marked 1"; the app still reads Red; the rerun lists it again, for ever.
- Cause: core/labels.py:179 `if side:` treats an empty label in the sidecar as saying nothing. MD29 fixed the same for 0 stars.
- Fix: `if "xmp:Label" in sidecar`. Test: as the steps, second plan has 0 rows.

### M2D13. medium. Location timeline leaves out photos whose position is in the sidecar or XMP
- Steps (`t2.py`, `s2.py` by API): 4 located photos, two of them by sidecar or XMP packet. By API: Geotag placed 4 including a HEIC, Location timeline then kept 3.
- Actual: fewer positions, no word about the rest. Geotag, Pin and the index count them as located.
- Cause: core/geo.py:171 uses `read_gps` only; RAWs are excluded by `is_picture`.
- Fix: `places.coordinates_of`. Test: one photo per place of storage.

### M2D14. medium. Import timeline: a full disk destroys the previous import
- Steps (`v.py`, 200-byte file limit): write a larger store over a good one.
- Actual: the old store is gone, 200 bytes remain, `store_info` says ok with 9,999 positions.
- Cause: core/timeline.py:235 opens the file with "w". The same fault as MD14.
- Fix: `core.store.write_text` or temp and replace; same in `write_csv` and `write_geojson`. Test: a failing write keeps the old store.

### M2D15. medium. "Written in both places ... inside the JPEG" is shown when nothing went inside the JPEG
- Steps (`l1.py`, code): Tag photos and Apply label with Write into the photo off.
- Actual: "inside the photo 0" and, below, "Written in both places".
- Cause: app/tasks/tags.py:309, label.py:275; Rating & tags' sentence (:371) has the same fault for the colour.
- Fix: word it from the counts. Also after Stop, Strip location says "Every one was read back afterwards and has no location left" with photos still to do (unlocate.py:187); say how many are left.
- Test: the sentence with `in_file` off and after Stop.

### M2D16. low. Rating & tags and the Unrated rule treat Rejected as unrated
`v.py`, `l1.py`: a library photo Lightroom rejected (-1) is listed "was unrated" and overwritten with 3 stars. Tag photos > Unrated only tags rejected photos. A rejected preview gives "nothing on it to carry". ratings.py:223, :259. Fix: say "rejected" in Was and in the skip reason.

### M2D17. low. Location timeline: Drop repeats drops different places from one source
`t2.py`: a Timeline-only run of 5 fixes becomes 3; fixes 10 to 20 seconds and over 70 km apart, of different kinds, go. The note says they "were in both records, the same moment in the same place". core/timeline.py:415 compares kind, not source or distance. Fix: require under 100 m, and photo against timeline.

### M2D18. low. Fix the clock: a reference photo by name is refused
CLI, twice: `--reference IMG_2482.JPG` gives "IMG_2482.JPG is outside the folders this is allowed to touch". The full path works. The tool's own code and tests (tests/test_retime.py:106) accept a name; the fence now stops it first. Fix: resolve a bare name against the folder before the fence.

### M2D19. low. Apply label swallows a tag that could not be written
`l1.py`: JPEG whose EXIF is full; `set_label(..., ['Edit'])` returns no reason, while the tag writer reports "the EXIF block would not fit". core/labels.py:244 reads `got["why"]`; `tagwrite.add` returns `errors`.

### M2D20. low. Location timeline: a photo with a wrong clock gets an impossible time zone
`m1.py`: camera clock 2015, satellite 2024 gives an offset of -4,907,940 minutes marked as known. core/geo.py:171. Fix: outside -12 to +14 hours the offset is unknown. In the same way, a Timeline time with no zone is stored as a known UTC (core/timeline.py `parse_time`, `t1.py`).

### M2D21. low. Pin: common pasted forms are refused, one is read backwards
`p1.py`. Refused: `geo:0,0?q=24.467,39.611(My place)` (what Android shares), `(24.467, 39.611)`, `24,467; 39,611`, `N24.467 E39.611`. A Google directions link takes the middle of the map. Yandex `ll=` is longitude first, so it pins the wrong country without a word. core/maplink.py:54.

### M2D22. low. Location timeline: From after To says "no photos with a position ... which is what Geotag is for"
CLI, `y.py`. Fix: block with "From is after To". The same sentence appears when the dates simply hold no photos.

### M2D23. low. Tag photos: Shot on a lens with no lens typed
CLI: 0 rows, every photo skipped "the camera did not record a lens". Fix: block, "Type part of the lens name".

### M2D24. low. Viewer and Tag photos split tags differently
The viewer and phone split on `;` as well as commas, Tag photos on commas only: `a;b` is two tags in one and one in the other (`l1.py`, `s2.py`). core/tags.py `wanted_list` against app/tasks/tags.py `_words`.

### M2D25. low. Skip these folders is reported as a Setup choice
CLI, `--skip_here`: "they are excluded in Setup (Skip everywhere) or on this flow". The person excluded it for this run.

### M2D26. low. Import timeline: unit and wrong-file messages
The unit is "days" with a count of 1 (one file). A GPX file is told it "may have been cut short". A Timeline entry with neither time nor path is dropped without being counted.

## Suspicions
- M2D2 (c) on an SMB share, or if either program dies mid-write, could leave a cut-off picture. Not reproduced.
- Repeated hour at a clock change: fixes from both sides are interpolated (133 km in `m1.py`), though the export carries offsets and many photos have `OffsetTimeOriginal`. Local-time matching is a stated design choice; the known offset could at least break ties.
- darktable reads and writes `name.ext.xmp`; the app only knows `name.xmp`, though the help names darktable. Read in code.
- Fix the clock keeps `OffsetTimeOriginal`, so a time-zone correction leaves the old zone beside the new time.
- A stopped correction cannot be abandoned: the only list offered is the one that finishes it (`r1.py` A2). It can be reversed afterwards.

## Tool by option

All checked this pass. C = CLI, A = API, P = Python. "ok" means read back with Pillow or an XML parser, or for a rule or limit, that the rows were right.

| Tool | Option | Result |
|---|---|---|
| Geotag | folder; defaults with no source | ok, clear block (C) |
| | max_gap 1 / 60 / "abc" | ok, refused (P, C) |
| | order | timeline ok, photos with a folder ok, photo store **M2D1** |
| | phone | ok (P, C) |
| | sidecar_only | ok alone; with replace **M2D11** |
| | keep_originals | ok, pixels same (P) |
| | replace | ok; EXIF and sidecar agree (P) |
| | no_interpolate, drift | ok (P) |
| Import timeline | export: Android path/visit/activity/rawSignals, iPhone, BOM | ok (P, A) |
| | Records.json, Semantic History, settings only, cut off, GPX | refused, old store kept; wording **M2D26** |
| | blank | ok (C) |
| Location timeline | folders | **M2D5**, **M2D13** |
| | use_photos, use_timeline | ok |
| | out, name, as_geojson, as_csv | ok, files parse |
| | keep_store | **M2D1**, **M2D8** |
| | gap | ok |
| | dedupe, apart | **M2D17** |
| | since, until | ends ok; store **M2D8**; reversed **M2D22** |
| Fix the clock | folder, mode, days/hours/minutes/seconds, limits | ok; Stop **M2D3** |
| | reference | path ok; name **M2D18** |
| | correct_time | ok; blank gives "'' is not a date and time I can read" |
| | raw, mirror | ok; previews **M2D9**, shared sidecar **M2D10** |
| | keep_originals | ok, numbered on the second run (36 for 2 x 18) |
| Pin by hand | link | 34 forms: 19 right, 3 rightly refused, 12 in **M2D21** |
| | sidecar_only, keep_originals, replace | as Geotag, **M2D11** |
| Strip location | folder, with_raw, with_previews | JPEG, sidecar and packet ok; **M2D4** |
| Rating & tags | folder, library, raw, mirror | ok, rerun 0 |
| | brackets | ok, 3 frames and 3 RAWs |
| | stars, colours, replace | ok; Rejected **M2D16** |
| | in_file | on ok; sentence **M2D15** (read in code) |
| Apply label | folder (two), colour, replace, raw, previews | ok, rerun 0 |
| | clear | ok; with in_file off **M2D12** |
| | in_file | **M2D15** |
| Tag photos | folder, words (Arabic, emoji, `&`, `<`, quotes, 1 character, hierarchy) | ok in packet, sidecar and Explorer's tag |
| | which: all, stars, exact, unrated, colour, missing, lens, focal | ok; **M2D16**, **M2D23** |
| | from_colour, with_raw, with_previews | ok |
| | in_file | written right, **M2D15** |
| Repair sidecars | folder, raw | ok: LF, CRLF, BOM, `R&B`, `_Culled`; rerun 0 |
| Viewer | stars, colour, tag, untag, unlocate | ok; two at once ok; **M2D2** beside a run |
| All | skip_here | works, **M2D25** |

## How the outputs are read by the others

| Written by | Read by | Result |
|---|---|---|
| Every tool, run by API | Photos index and viewer, at once | ok (stars, colour, tags, time, position) |
| Rating & tags | RAW sidecar | ok |
| Fix the clock | Geotag | ok, also for a corrected HEIC (MD8 holds) |
| Fix the clock | Rating & tags, from previews | **M2D9** |
| Import timeline | Geotag, Location timeline | ok |
| Location timeline | Geotag | **M2D1**, **M2D8** |
| Geotag / Pin, sidecar | Geotag, Pin, index | ok, skipped as located |
| Geotag / Pin, sidecar | Location timeline | **M2D13** |
| Geotag / Pin | Strip location | ok |
| Colour from another program | Tag photos > Missing | ok |

## Checked and fine
- Pixels identical after every ordinary write. RAW, HEIC and MP4 bytes never touched.
- Strip location zeroes EXIF and drops every `exif:GPS*` from the packet, attribute and element; crop, rating and tags stay; second run 0.
- XMP that is element-style, single-quoted, `xap:`, CRLF, UTF-16, Latin-1, self-closing or in several Descriptions: edited correctly, other fields kept. Truncated and garbage sidecars refused with a clear reason.
- Rating with no EXIF or a nearly full EXIF block, rating 0, and -1 replaced by stars.
- 180th meridian, long stays, big-endian files, -03:30 offsets.
- MD1 to MD41 cases met on the way: fixed, except that MD3 and MD10 are only partly closed (M2D3, M2D2).
- Undo texts of Geotag, Pin, Strip and Fix the clock are true; History holds the shift. Rating & tags, Apply label and Tag photos still show no undo text.

## Simpler, without merging or removing anything
- **All**: end each run with one sentence built from its counts instead of fixed text (M2D15). Fold reassuring notes; the plan has up to four before the list. Rating & tags, Apply label and Tag photos should say "There is no undo; the old value is in this list".
- **Geotag**: show Location source in the open and tick what is ready ("Timeline: 7 positions, Your photos: none"). When no source exists, make the block a button to Import timeline. Say "your photos" in rows, not "the photo folder", when the store was used.
- **Import timeline**: give the path a file picker, as Reference photo has. Blank: show "Nothing imported yet" and the steps to export. Count positions, not days.
- **Location timeline**: open with Folders and Export folder only; fold From/To, gap and repeats under Advanced. Name the store "Photo timeline for Geotag".
- **Fix the clock**: open with Correction unfolded and Real capture time first, prefilled with what the reference says now. Show the fixed-amount boxes only for that method. Replace the zero-rows wording and the capitals in the notes.
- **Pin by hand**: show the place it understood as you type, before Check the list.
- **Strip location**: replace the two "left" counts with one "Left, inside a file this app does not rewrite", listing names.
- **Rating & tags**: hide the tree boxes while Trees from Setup is on, because they are ignored. Fold the 13 counts to four: to write, same, held, no match. The name promises tags; only a colour's own words are copied.
- **Apply label**: say how many videos were passed over. The viewer can mark them, this tool skips them in silence. Tag photos the same.
- **Tag photos**: show Stars, Colour, Lens or Focal only for the rule that uses it. Five of the options are ignored at any time.
- **Repair sidecars**: say "Nothing to repair" when so, and that new files never need it.
- **Code**: one locked `write_marks(path, ...)` used by the viewer and all seven tools, ending in one XML parse and one read-back, closes M2D2, 6, 7, 11, 12 and 19 at the cause.

## Not covered
Real camera RAWs, real phone exports, Lightroom, darktable, Explorer, Windows, SMB, NAS owners and ACLs. No browser: forms were judged from their options. Flows were not run with these tools as steps.

## Housekeeping
Nothing was written outside `a_md` and this report. pyexiv2 was installed into `a_md/px` only. My servers on 8913 are stopped. `combo` has no changes in git.
