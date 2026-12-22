# Metadata audit

Prefix MD. "Earlier audit MDn" means AUDIT-2026-10-17.md, which used the same prefix; the numbers do not correspond.
Independent readers used: Pillow, Python ElementTree, pyexiv2 (exiv2, which embeds Adobe's XMP Toolkit), hand-parsed segments.
Repro scripts are beside this file (`lib_h.py` helpers, `e1.py` ... `e16.py`; e5, e12, e15, e16 need `venv/bin/python`). Run them with `ALLOWED_ROOTS` set to this folder.

## Bugs

### Critical

**MD1. critical - every tool that writes a NEW sidecar - the values are outside the tag, so no other program can read them**
- Steps: `set_rating("r.ARW", 4)`; or Pin/Geotag on a HEIC, Fix the clock on a RAW, Apply label on a RAW, stars or colour on a video in the viewer. Read the .xmp with exiv2 or an XML parser (`e5.py`, `e12.py` part 44).
- Actual: `<rdf:Description ... xmlns:dc="...">` closes first and `    xmp:Rating="4"` follows as loose text. exiv2 reports "XMP Toolkit error 202" and no properties. In the sample run 58 of 211 sidecars claimed values the XMP does not hold (`e8.py`). The app looks right only because it reads with a regex.
- Expected: rating, label, position and corrected time readable by Lightroom, darktable, Bridge and Synology, as the help promises. For RAWs this is the whole output of "Rating & tags".
- The damage stays: a later write edits the loose text or adds real attributes beside it. In my test colour, then tag, then stars still read as nothing in exiv2. If the first write is a tag, the sidecar is good.
- Cause: core/sidecar.py:163-174 (`TEMPLATE` has `>` before `{body}`), filled in `write` (:179).
- Fix: put `{body}` before the `>`; escape values (earlier audit MD11); recognise this exact shape and rewrite it properly, with a repair pass for sidecars already written.
- Test: parse every writer's new sidecar with ElementTree and assert the attribute is on rdf:Description. I found no test that parses one; test_exifwrite checks the text only.

### High

**MD2. high - tags - removing the last tag, or adding a one-character tag, writes a garbage tag**
- Steps (`e16.py`): little-endian JPEG, add `zoo`, remove `zoo`, add `later`.
- Actual: XPKeywords (Explorer's Tags column) becomes `ȸ`, and the next tag write copies it into dc:subject: `['ȸ','later']`. Tag `5` gives `Ǯ`. On a big-endian file a one-character tag puts a NUL in the XMP packet, so the whole packet, crop included, becomes invalid XML and exiv2 reads nothing.
- Expected: no tag left; `5` stored as `5`.
- Cause: core/tagwrite.py:117 (`write_xp_keywords`) always writes an offset; TIFF values of 4 bytes or fewer must sit in the entry.
- Fix: inline values <= 4 bytes; drop the entry when the list is empty; strip control characters before writing XMP.
- Test: add/remove one tag, and a one-character tag, in II and MM; read back with Pillow.

**MD3. high - Fix the clock - after Stop, "Run the same correction again to finish it" shifts the finished files twice**
- Steps (`e14.py` E): 4 photos, fixed amount +1 h, cancel after 2, run again as told.
- Actual: 12:00, 12:01, 11:02, 11:03. In "from one photo" mode the rerun plans a new 58-minute shift.
- Expected: 11:00 to 11:03. The message says the done ones "can be left out", but no option does that.
- Cause: app/tasks/retime.py:268-272.
- Fix: keep the unfinished rows and offer "Finish"; at least stop giving this advice.
- Test: cancel midway, follow the advice, assert one shift each.

**MD4. high - Fix the clock, Keep originals - the second run overwrites the originals and retimes the backups**
- Steps (`e2.py` 9): +1 h with Keep originals, twice.
- Actual: `_BeforeRetime/a.jpg` says 11:00 (it was 10:00), so the untouched original is gone. The second plan has 2 rows because `_BeforeRetime` is walked, and `_BeforeRetime/_BeforeRetime` appears.
- Cause: app/tasks/retime.py:250 (`copy2`, no name check; Geotag numbers its copies); core/paths.py:17 `OURS` lacks `_BeforeRetime`. Earlier audit TK15 covers only the Clean up half.
- Fix: add it to `OURS` and `cleanup.PILES`; never overwrite a kept copy.
- Test: two runs; the backup still has the first time and the plan has one row.

**MD5. high - all sidecar writes - an empty or unusual sidecar makes every write vanish while the app says saved**
- Steps (`e1.py` 4): RAW with a 0-byte `.xmp`, or one with no rdf:Description. Set stars, colour, tag as the viewer does.
- Actual: no error, `failed: []`, "sidecar: True"; reads back as none.
- Cause: core/sidecar.py `merge` (:259) returns the text unchanged; `set_keywords` (:305) returns without writing.
- Fix: treat an empty file as absent; raise when nothing could be placed; read back after a sidecar write.
- Test: empty .xmp; set_stars gives 4 or an error.

**MD6. high (privacy) - Strip location, viewer "Remove the location" - the position stays in the photo's own XMP**
- Steps (`e1.py` 1 and 1b, `e10.py` 33): JPEG with GPS in EXIF and `exif:GPSLatitude/Longitude` in its packet. Strip.
- Actual: "Every one was read back afterwards and has no location left"; the packet still holds 25,17.123N 51,31E. A photo located only in the packet gets no row and no warning.
- Cause: core/exifwrite.py:316 `strip_gps` handles EXIF only; app/tasks/unlocate.py and core/quickedit.py:247 check EXIF and sidecar only.
- Fix: drop `exif:GPS*` from the packet and check it afterwards. Test: EXIF + packet GPS; neither has it after.

**MD7. high - Geotag, Pin - overrule a location already held in a sidecar or in the photo's XMP**
- Steps (`e3.py` 16, 16b, 17): JPEG with a sidecar position in Doha; Geotag without "Include already located".
- Actual: the timeline position is written into the EXIF, which the app reads first; the sidecar still says Doha. After "Sidecars only", or for a PNG/HEIC, every rerun writes the same files again.
- Expected: "Photos that already have a location are skipped". The app's own `places.coordinates_of` sees the sidecar.
- Cause: geotag.py:134 and pin.py:53 use `read_gps` (EXIF only).
- Fix: use `places.coordinates_of`, taught to read the packet. Test: sidecar-located JPEG skipped; second sidecar-only run plans 0 rows.

**MD8. high - Fix the clock then Geotag - a HEIC is placed by the old, wrong time**
- Steps (`e10.py` 34): HEIC 18:03, retime +5 h (sidecar 23:03), Geotag with fixes at 18:03 (10,20) and 23:03 (40,50).
- Actual: 10,20. Expected: 40,50. This is the order Strip location's own note recommends.
- Cause: core/photo.py `read_gps` takes `taken` from EXIF; only `read_capture` applies the sidecar correction.
- Fix: share one "taken" rule. Test: as the steps.

**MD9. high - Apply label - overwrites the RAW's or preview's existing colour, unlisted and without "Replace existing colour"**
- Steps (`e10.py` 31): two uncoloured JPEGs; one RAW labelled Green, the other "Winner". Apply Red, Replace off.
- Actual: both RAWs become Red. The plan says "no colour -> Red (the RAW)".
- Expected: listed and left (help: "The old colour cannot be recovered").
- Cause: app/tasks/label.py:154-170, partner rows get no check of their own.
- Fix: same checks for each partner, showing its own "was". Test: as the steps.

**MD10. high - viewer and phone - edits to one photo that overlap: one is silently lost**
- Steps (`e11.py`, real server): POST stars, colour and tag for one photo at the same moment, 18 photos.
- Actual: 4 of 18 lost the tag; every answer had `failed: []`. Called directly, 10 of 40 lost something. No picture was damaged. The page sends each click without waiting for the last (`viewerSend`), so a slow save on a NAS makes overlap more likely (I did not time a NAS).
- Cause: core/quickedit.py:166 `_each` reads, edits and replaces with no lock.
- Fix: one lock per shot around `_each` and `unlocate`; queue in the page. Test: three threads, all three edits survive.

**MD11. high - Geotag - crossing the 180th meridian puts photos on the other side of the world**
- Steps (`e2.py` 6): fixes at -17,179.8 and -17,-179.8 (43 km apart, near Fiji), photo between.
- Actual: -17.0, 0.0. Expected: about -17, 180.
- Cause: core/geo.py:110-116, linear interpolation of longitude.
- Fix: go the short way round and wrap. Test: as the steps.

**MD12. high - Geotag - photos in the middle of a long stay are not placed**
- Steps (`e4.py` long): a visit 08:00 to 17:00, photo at 12:30, default 60 minutes.
- Actual: "nothing within 60 minute(s)". A photo at 08:30 is placed.
- Expected: core/timeline.py's own comment, "every photo taken during it then resolves to the place".
- Cause: a visit becomes two unlinked fixes (timeline.py, `read_export`); `geo.place` applies the gap to both.
- Fix: mark visit start/end and accept any time between. Test: as the steps.

**MD13. high - Import timeline - the iPhone export is refused**
- Steps (`e4.py` ios): the iOS form, a top-level list with `geo:lat,lon` strings and `durationMinutesOffsetFromStartTime`. I built this from the known format, not from a real phone.
- Actual: "that file is not a Timeline export". The help says "exported from your phone", with no Android limit.
- Cause: core/timeline.py:107 (dict required), :63 (`geo:` not parsed).
- Fix: accept it, or say "iPhone exports are not supported yet". Old Takeout `Records.json` and Semantic Location History get "probably the settings-only export" although full of positions; say what they are.
- Test: one small file per form.

**MD14. high (rare) - all sidecar writes - a full disk or a crash truncates the existing sidecar**
- Steps (`e6.py` 21): cap file size to imitate a full disk; set stars on a RAW with a 4,957-byte sidecar.
- Actual: cut to 4,096 bytes, the rest lost. JPEGs survive the same test.
- Cause: core/sidecar.py `write`, `drop`, `set_keywords` open the file with "w". CLAUDE.md mentions that sidecars are written in place, but not this consequence.
- Fix: temp file, then `replace_file`. Test: a failing write leaves the old bytes.

### Medium

**MD15. medium (rare, but destroys the file) - sidecars - a UTF-16 sidecar is ruined; Latin-1 loses accents; CRLF becomes LF**
- `e1.py` 5: after stars, a UTF-16 .xmp holds U+FFFD and no longer parses, with no error. Cause: `errors="replace"` then write back (core/sidecar.py). Fix: detect the encoding, refuse if it does not decode, keep newlines. Test: one sidecar per encoding.

**MD16. medium (rare) - XMP with single quotes - a duplicate attribute makes the XML invalid**
- `e2.py` 14 and 14b: `xmp:Rating='2'` is legal XML. The app reads no rating, then adds a second `xmp:Rating="5"`; sidecar and JPEG packet both stop parsing. The old `xap:` prefix fails the same way. Cause: sidecar.py:123 and :259 match double quotes only. Fix: accept both; resolve by namespace. Test: both forms.

**MD17. medium - tags - a tag held in `lr:hierarchicalSubject` cannot be removed, and is copied flat**
- `e1.py` 2: remove `Travel|Italy|Rome`: still there, no message. Adding any tag writes that text into dc:subject as an ordinary keyword. Cause: tags.py:78 reads both lists as one; the writers touch only dc:subject. Fix: remove from both; do not copy across. Test: Lightroom-style file.

**MD18. medium - tags - `Caf&#233;` becomes that literal text after any tag edit**
- `e1.py` 3. Cause: tags.py:72 knows five entities and replaces `&amp;` first, so some text is decoded twice. `sidecar.values_in` decodes none (earlier audit MD11). Fix: `html.unescape` or an XML parser. Test: numeric entities.

**MD19. medium - Fix the clock - sub-second times can swap the order of frames**
- `e2.py` 7: frames at 10:00:00.90 and 10:00:01.10, first set to 12:00:00, become 12:00:00.90 and 12:00:00.10. The note promises unchanged gaps. Cause: the shift comes from a time with fractions, then the fraction is cut on write while SubSecTime stays. Fix: drop microseconds from the reference first. Test: as the steps.

**MD20. medium - Fix the clock - all EXIF dates become one value, and the photo's XMP dates stay old**
- `e2.py` 8: a scan (taken 1987, digitised 2015, edited 2016) shifted 1 h has 1987 in all three. XMP DateTimeOriginal and DateCreated in the packet, and the date in a JPEG's sidecar (`e2.py` 11), keep the old time. Cause: exifwrite.py:494. Fix: shift each field by the difference; update XMP dates that exist. Test: distinct dates keep their distances.

**MD21. medium - Fix the clock - "History records what it was" is not true**
- After a run, `runs.jsonl` holds counts and folders: no old times and no shift. The confirmation makes that promise. Cause: retime.py:287. Fix: log the mode, amount and reference, or offer the opposite shift. Test: the record holds the shift.

**MD22. medium - Rating & tags - fails on an original with a sidecar rating or with no EXIF** (first half is earlier audit MD10, still present)
- `e7.py` 27: "read back 3 instead of 5" for the first; the second fails too. Both come back on every run. In the first the EXIF was changed although the row failed. The viewer handles both. Cause: exifwrite.py:633. Fix: move quickedit's rules into `set_rating`. Test: both files.

**MD23. medium - Apply label - a JPEG already that colour hides a RAW that is not**
- `e10.py` 31, photo c: nothing is planned for the uncoloured RAW, so a half-finished run cannot be completed. Cause: label.py:143-145 `continue` before partners. Fix: check partners first.

**MD24. medium - Geotag, Pin - RAW files are never considered, though the help says they get a sidecar**
- Help: "A RAW file always gets a sidecar". `e3.py` 19: a RAW-only folder gives "Photos examined 0"; a RAW beside its JPEG gets nothing. Cause: the `is_picture` filter. Fix: carry the JPEG's position to its RAW as Fix the clock does, or correct the help.

**MD25. medium - Fix the clock - videos and RAWs without a JPEG are left on the wrong clock without a word**
- `e2.py` 10: neither appears in the rows or in "left alone". The module's rule is "the whole folder, or none of it". Fix: list them with the reason; correct lone RAWs by sidecar.

**MD26. medium - Location timeline - "To date" leaves out that day, and an unreadable date is ignored**
- `e10.py` 32: a photo at 15:00 on 2024-12-31 is dropped by `until=2024-12-31`; `until=2024` drops all of 2024; `since=junk` runs on everything. Help: "The latest date to include". Cause: app/tasks/timeline.py:47, :108. Fix: end of the day/month/year; block on an unreadable date.

**MD27. medium - Import timeline - one odd entry stops the whole import with a Python error**
- `e4.py`: "'NoneType' object has no attribute 'get'" for a null path entry, a similar one for a string `placeLocation`, raw decoder text for a BOM or a cut-off file. Fix: skip and count odd entries; `utf-8-sig`; plain messages.

**MD28. medium - Geotag, Pin, Rating & tags - "Every ... was written and read back" is shown when some failed, and for sidecars nobody read back**
- `e10.py` 37, `e7.py` 27: Failed 1 or 2 with that sentence below. Failures live in `faults`, so `if not result.details` (geotag.py:284, pin.py:138, ratings.py:371) is true; retime.py:273 has the same test. Fix: also require `not result.failed`.

**MD29. medium - ratings - a sidecar that says 0 stars does not win over the photo's own rating**
- `e2.py` 13: sidecar 0, EXIF 3, the app shows 3. The stated rule is that a sidecar wins. Cause: exifwrite.py:605 maps 0 to None. Fix: tell "says 0" from "says nothing".

**MD30. medium - viewer - "There was no location on it" for a HEIC that has one**
- `e12.py` 47: the position stays (by design), but the reply is `located: False, taken: 0`, for which the page's code shows that sentence. Cause: quickedit.py:247. Fix: say it is inside the file and stays.

**MD31. medium on a NAS - tags - a new sidecar belongs to the app's user, not the photo's owner** (earlier audit MD8, still present)
- `e6.py` 23: photo uid 1234 mode 640; sidecar from a tag is root 644, from a rating 1234/640. Cause: `set_keywords` lacks `perms.like` and `forget`.

### Low
- **MD32** Apply label, Take the colour off: lists every uncoloured photo, writes an empty label beside each, and does so again next run (`e7.py` 28). label.py:143.
- **MD33** `a;b` becomes `a;b` plus `a` and `b` in the JPEG; removing `a;b` leaves the other two (`e6.py` 24). The viewer keeps `one, two` as one tag; Tag photos makes two.
- **MD34** Geotag on a photo with GPS time or direction but no position drops those fields (`e3.py` 18). exifwrite.py:139.
- **MD35** A failed write leaves `.rattmp`, `.gpstmp`, `.dttmp` or `.tagtmp` beside the photo (`e6.py` 21).
- **MD36** Pin does not read `?q=lat%2Clon`, `/maps/search/lat,+lon`, Apple `coordinate=`, `24.467 39.611`, degree signs, or whole-number links. An OpenStreetMap marker link uses the map centre, not the marker (`e9.py`).
- **MD37** Coordinates can be written as 53 minutes 60.0000 seconds, or `25,60.00000N`. The app reads them back; not normal form. exifwrite.py:56, sidecar.py:116.
- **MD38** A Rating stored as a LONG in a big-endian file is overwritten wrongly (5 becomes 327683); `RatingPercent` is left at its old value (`e2.py` 12).
- **MD39** The EXIF block grows with every tag edit: 60 add/remove rounds, 13 KB to 22 KB (earlier audit MD9, still present).
- **MD40** Location timeline, Drop repeats off: identical records are still dropped, though the help says they are kept. core/timeline.py:333.
- **MD41** Lightroom's "rejected" (-1) is shown as unrated, with no hint.

## Suspicions
- A photo with `OffsetTimeOriginal` is still matched on local time. In a made-up flight, fixes 5 to 10 minutes away and 5,178 km apart gave a position in the Aegean, marked approximate (`e4.py`). Local time is a stated design choice; a speed limit on interpolation would still help. The repeated hour of a clock change mixes in the same way.
- `sidecar.write` starts a fresh template if the sidecar exists but cannot be read (`OSError`), which would replace it. Read in the code, not reproduced.
- Editing a photo through a symlink replaces the link with a real file (reproduced; may not matter here).
- A JPEG and RAW with the same name in one folder share one .xmp, so stars given to the RAW appear on the JPEG. Probably unavoidable; nothing says so.
- Location timeline reads EXIF only, so photos located by a sidecar are likely missing from it.

## Difficulties
- On the sample, with defaults, Geotag ("Nothing to match against") and Rating & tags ("There is no folder at .../Previews") cannot start, and there is no Timeline to import. The sample should ship a small Timeline.json covering some unlocated photos, and a Previews folder with a few changed stars.
- Geotag needs Import timeline or Location timeline first, but it is first in the list.
- Three names for near things: Import timeline, Location timeline, "the photo timeline".
- Import timeline asks for a typed path with no Browse button; Fix the clock's Reference photo has a picker.
- Fix the clock opens with "Correction" folded, and the box that must be filled is inside. Leaving it empty gives "'' is not a date and time I can read".
- "Rating & tags" copies ratings and colours, not your own tags.
- Apply label's "Photos to mark: 417" counts RAWs too. Import's unit is "days" with a count of 1.
- Nothing warns that running Fix the clock twice shifts twice.
- Apply label, Tag photos and Rating & tags declare no undo text; there is no undo, and ratings are overwritten.

## Checked and fine
- Pixels: identical after the sample run, on the jpg fixtures that decode, and after a mixed sequence of writes on one JPEG.
- Plans wrote nothing to the library in the sample run (whole-tree hash before and after).
- JPEG writes: date (ns), mode and owner kept; maker note, exposure, crop/develop XMP and split (extended) XMP kept. Fix the clock moves the file date on purpose.
- Geotag: 8 positions in both byte orders (south, west, equator, Greenwich, poles, near 180) right to 1e-6; clock offset, give-up gap, order, nearest only, replace and numbered Keep originals right; EXIF rerun 0.
- Import timeline: Android form (path, visit, activity, rawSignals) 7 of 7 positions; a failed import keeps the old store.
- Location timeline: GeoJSON, CSV and store written.
- Pin: Google place and @, Apple ll, OSM #map, geo:, Bing, plain numbers; short links refused with a clear reason.
- Strip location: EXIF and sidecar GPS removed, rerun 0.
- Rating & tags: foreign labels left; colour held back unless Replace is on; unrated never clears.
- Tag photos: rating, colour, missing and focal rules, `&`, quotes, Arabic, emoji, case duplicates; rerun 0. The lens rule ran but matched nothing on the sample.
- Fix the clock: midnight, year end, 29 February, reference by name, stem and path; RAWs follow.
- Viewer: stars outside 0-5 refused; corrupt, truncated, empty and non-JPEG files left byte-identical with marks in a sidecar; read-only sidecar refused clearly; full EXIF falls back to the sidecar for stars.
- Existing double-quoted sidecars in attribute form or with several Descriptions: edited correctly.
- Camera names, Colour meanings: plans run on the sample; not applied.

## Leaner
- **Geotag**: keep as the one location tool; merge **Pin by hand** in as a source ("One place for all"). Same options, same writer.
- **Import timeline + Location timeline**: merge into one "Where I was" page. Fold export, journeys and dates.
- **Strip location**: keep separate, since it removes.
- **Fix the clock**: keep. Show Real capture time first; replace the four Shift numbers with one box ("+2h", "-1d 3h").
- **Rating & tags**: keep, rename; fold Brackets and Write into the photo.
- **Apply label + Tag photos**: merge into one "Mark a folder" page. Both walk, match and write the same way.
- **In the code**: one "set metadata on this shot" function (EXIF, packet, sidecar, partners, lock, read back) for viewer and tools would address the shared cause of MD5, 7, 9, 10, 22, 28 and 30.

## Not covered
- Real camera RAWs, real phone exports, real Lightroom/darktable/Explorer (exiv2 stood in). HEIC pixels were not decoded; bytes were compared.
- ffprobe: these tools never write into a video, so only its sidecar was checked.
- Windows, NAS ACLs, the phone app, bracket spreading, libraries over about 400 photos.
- Browser: five forms opened, no plan or apply clicked through; those ran from Python and the CLI, viewer edits over HTTP.

## Written outside my folder
- `/home/user/GallaryManager/pyexiv2-...whl`: `pip download` saved into the repo. Moved into my folder at once.
- `/home/user/GallaryManager/config/`: an empty folder from about one second of a server started without PM_DATA. Removed. That process used the default port; stopped.
- pip's own cache may hold the two packages (pyexiv2, pillow-heif) installed into my venv.
- My two servers on 8106 ran before the ALLOWED_ROOTS rule, so they were unfenced; every path sent to them was inside my folder. `git status` is clean.
