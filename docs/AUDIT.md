# Baseline audit, December 2026

What the app is like today, before making it leaner: every bug found, what a
first-time user trips on, and a suggestion for each tool. Release 4.0.1, on
Linux, with the 400-photo sample library. Fixed since: the
sample library, everything in the table of section 1, and causes A, B and C of section 2,
and every other finding, high, medium and low: all 217 are closed. What is left is
section 3, items 4 to 10, and the merges of section 5.

Eight separate audits ran. Their full reports, with steps, causes, fixes and
tests to add, are in [`docs/audit/2026-12-22/`](audit/2026-12-22/). An id such as RM1 points into them.

| Report | Covers | Ids | Reported |
|---|---|---|---|
| [newuser-desktop](audit/2026-12-22/newuser-desktop.md) | First-time user, desktop | ND | 16 |
| [newuser-phone](audit/2026-12-22/newuser-phone.md) | First-time user, web page on a phone | NP | 13 |
| [links-browse](audit/2026-12-22/links-browse.md) | Links between screens, filters, viewer, Back | LB | 26 |
| [links-tools](audit/2026-12-22/links-tools.md) | Links between tools, index, Undo | LT | 15 |
| [organize-develop](audit/2026-12-22/organize-develop.md) | Organize and Develop tools | OD | 33 |
| [metadata](audit/2026-12-22/metadata.md) | Metadata tools and file writing | MD | 41 |
| [review-maintain](audit/2026-12-22/review-maintain.md) | Review and Maintain tools | RM | 42 |
| [platform](audit/2026-12-22/platform.md) | Server, automation, settings, command line | PL | 31 |

217 reports, 198 different bugs once repeats are joined. The same results as data,
for comparing with a later audit, are in [`docs/audit/runs/`](audit/runs/).

**How far to trust each one.** Every bug was reproduced by the audit that
reported it, unless its report says otherwise. Those marked **R** below were
then reproduced a second time, separately. The rest were not rechecked.

## 1. Can lose photos, edits or settings: fix first

| Id | Tool | What happens | |
|---|---|---|---|
| ND1, LT1, PL1 | Sample library | Remove deleted your own photos in the same folder | R, fixed |
| OD2 | Send to develop | A rerun permanently deletes any other file in the develop tree. On by default | R, fixed |
| RM1 | Clean up | The age limit reads the photo's own date, so a photo culled a minute ago passes "30 days" and can be deleted for good | R, fixed |
| RM2 | Clean up | Ignores Skip these folders | R, fixed |
| RM4, PL15 | Command line | `--recycle Y` deletes permanently; `--older_than 30d` means no limit. No warning | R, fixed |
| RM3 | Find duplicates | Keeps a symlink and puts the real photo aside | R, fixed |
| OD3 | Make previews | Remaking a preview wipes ratings not yet copied back | R, fixed |
| MD1 | Every new `.xmp` | Rating, colour, place and date are written outside the tag, so standard XMP readers cannot see them | R, fixed |
| OD1 | Sort into folders, File explorer | Two photos with one name: one gets the other's rating and RAW. Undo restores it | R, fixed |
| PL2, PL3 | Settings | Two saves at the same instant corrupt the file; the next save replaces Setup with defaults | R (PL2), fixed |

All fixed, each with a test in `tests/test_data_loss.py`. So are RM6, PL5 and PL10.

Close behind, all high, and **all fixed** (tests: `tests/test_high_files.py`,
`test_high_metadata.py` and `test_high_rest.py`):

- **RM5 (R)**: Cull and Thin put a good photo's RAW aside because another photo
  shares its file name. Followed by Clean up, it is gone.
- **MD6 (R, privacy)**: Strip location leaves the position in the photo's XMP.
- **MD9 (R)**: Apply label overwrites a RAW's colour with Replace off.
- **LT2 (R), OD4**: a JPEG and RAW side by side share one `.xmp`. Moving one
  strips the other's rating.
- **OD5**: Separate video and Re-mirror leave the `.xmp` behind.
- **MD3** (read in code): Fix the clock, stopped and run again, shifts photos twice.
- **MD4**: its Keep originals overwrites the originals on a second run.
- **MD5, MD14**: sidecar writes can vanish, or truncate the file.
- **RM6**: Clean up also deletes files that arrived after the list was made. Fixed.
- **ND2 (R for ratings)**: typing in Tags fires shortcuts. A digit rates the
  photo; Backspace deletes it. Fixed.
- **NP2 (R)**: on a phone, the viewer's "..." items sit under the stars, so a
  tap there rates the photo. Fixed.
- **LB4 (R)**: Home's Latest can open a different photo from the one pressed. Fixed.

## 2. Links between features

The complaint is right. Three causes explain most of it. **All three are fixed**
(tests: `tests/test_index_follows.py`, and "links between screens" in
`tests/test_page_behaviour.py`).

**A. The index is not told when a file changes.** LB3 (R), LT3, NP3, PL12,
ND7, LT4, LT5, PL9, ND10, RM7. A star, tag or delete made in the viewer takes
about 6 minutes to reach Photos, and a photo then moved keeps its old marks.
After Apply or Undo, Photos shows dead tiles for up to a minute, and an open page
does not catch up. Right after building the sample, the menu still says "No
library indexed yet" beside 316 photos. *Fix: one "files changed" call used by every writer, and the
page redraws when it sees one.*

**B. There are many ways into Photos and each resets something different.** LB1
(R), LB2 (R), LB6 to LB8, LB19, LB21, LB22, ND4, ND11. Standing in a folder and
pressing Sara shows 0 of her 13 photos. *Fix: one `openPhotos({filter, album,
folder})` used by every link.*

**C. A selection is not what the tool uses.** LB5, LT6. Photos picked in four
folders reach 7 of 10 tools as the first folder only, while the page says four.
*Fix: pass every folder, or say "1 of 4" and offer the rest.*

Also fixed: Back to a tool lost its form (LB12), and flows with Sort into folders
never ran (ND6, LT10). Filter changes are steps of Back too now (LB20).

No chain of moves and undos in the links audit lost a file. The disk is usually
right and the screen wrong. The full matrices are in both links reports.

## 3. What stops a first-time user

Ranked by how many people each would stop.

1. **The sample was built and then invisible.** Fixed here: the form now shows it
   in the app, and Get started builds it in one press.
2. **Search does not find what people type.** "Canon" and "Cape Town" find
   nothing, because only file names are searched (ND5, R). Fixed.
3. **Marks seem not to work**, from cause A. The Undo message is also hidden
   behind the photo (ND3, NP1). Fixed.
4. **Sort into folders opens on the tidy library**, not the Inbox, and would
   flatten named trips into months. Fixed: it opens on the Inbox when photos wait.
5. **Cull by rating moves no photos by default**, only RAWs, and hides the limit
   in a closed group. The two questions are in the open now; the default is the
   same.
6. **After Check the list, nothing seems to happen.** Apply is two to four
   screens down. Fixed: the page goes to the answer, with the button on top.
7. **Undo is hard to find.** Fixed: Put it back is on the result, and History
   lists itself.
8. **Flows ask for the app's own model**: tree, step, watches, fired by. Four
   ready-made flows now; the editor is the same.
9. **Unexplained words**: tree, mirror, sidecar, bracket, develop, index. The
   guide has a page of them; the labels are unchanged.
10. **Two or three doors to one thing**: Search and Filters, Library and Home,
    Automation and Flows and Runs, Storage and Clean-up status and Clean up.
    Open: see section 5, the owner decides.

The clicks below are from before these fixes and have not been counted again.

| Job | Clicks | Finished with the defaults? |
|---|---|---|
| See your own photos | 2 | Yes. The best journey in the app |
| Try the sample | about 9 | No. Yes since the fix here |
| Find lighthouses in Cape Town | 4 | By folder. By search too since the fix |
| Rate and tag one photo | 5 | Yes, but it looks unsaved |
| Sort the Inbox | about 16 | No, it sorts the wrong folder |
| Cull low-rated photos | 7 | No, it moves no photo |
| Undo that | 4 | Yes |
| Automate new photos | about 11 | No, it never runs |

## 4. The baseline to measure against

| | Today |
|---|---|
| Tools / options | 51 / 392 (Setup 40, Search 26, Colour meanings 25) |
| Cards under All tools | 38 |
| Python lines, `app` and `core` | 43,564 |
| Page source lines | 15,556 |
| Page size / gzipped | 757 / 221 KB |
| Words on Home / Tools | 771 / 638 |
| Tests | about 2,480, and 261 in a browser. All passed |
| 5,056 photos: first index / first grid / filter | 2.0 s / 0.20 s / 0.15 s (a NAS will be much slower) |
| Slowest screen request | camera list, 1.2 s the first time |

## 5. Leaner: suggestions, nothing removed

`CLAUDE.md` says no feature may disappear, so these join or fold. Each needs a yes.

| Now | Suggested | Tool pages saved |
|---|---|---|
| Separate RAWs, Separate video | One Separate tool, two ticks | 1 |
| Re-mirror RAWs, video, previews | One Re-mirror tool, three ticks | 2 |
| Find brackets, Thin brackets | One Brackets tool | 1 |
| Find blurry, Check exposure | One Check quality tool | 1 |
| Apply label, Tag photos | One Mark a folder tool | 1 |
| Geotag, Pin by hand | One Geotag tool with a source | 1 |
| Import timeline, Location timeline | One Where I was page | 1 |
| Send to develop, File developed | One Develop page, two steps | 1 |
| Clean-up status, Clean up | One page, report first | 1 |
| Automation, Flows, Runs | One Automation page | 2 |
| Library, Compare | Compare as a view in Library | 1 |
| Search, Photos filter | One filter; keep the CLI task | 1 |
| Undo, Clear the history | Actions inside History | 2 |
| Colour meanings, Camera names, Ranges | One Names and ranges page | 2 |

About 18 fewer tool pages, with every option still there. In the code, the gains
are one way into Photos, one "files changed" call, one rename routine and one "set
metadata on this shot" routine. These also fix many of the bugs above.

## 6. Suggested order

1. **Data loss** (section 1), each with its test. MD1 also needs a repair for
   `.xmp` files already written.
2. **Causes A, B and C** (section 2). Done.
3. **First-time defaults** (section 3, items 2 to 7).
4. **The other bugs**, by area. Done: `tests/test_medium_*.py` and
   `tests/test_page_journeys.py`.
5. **Leaner** (section 5), one merge per pull request, measured against section 4.

## 7. Decisions for the owner

- **How far may the app reach?** Decided and done: without `ALLOWED_ROOTS`, only
  the folders in Setup and Also allowed. It used to be the whole machine.
- **Should the command line obey it?** Decided and done: yes, and so does each
  step of a flow (PL5).
- **Which of the merges** in section 5 do you want?

## 8. Not covered

Real Windows, a real Synology NAS, the Android app, iOS Safari and Firefox, real
RAW files, Lightroom itself, real Google and iPhone timeline exports, HEIC
previews, very large files, screen readers. Each report lists its own gaps.

## 6. The second sweep

After every finding above was closed, six of the audits ran again over 4.0.6 with
the first-use changes and the phone client, looking hardest at what passes between
two features, and between the phone and the server. They found 145 more (142 once
repeats are joined): 7 critical, 32 high, 56 medium and 50 low. Reports:
[`docs/audit/2026-12-22-second/`](audit/2026-12-22-second/).

Most came from four causes, each fixed in one place:

- **A shot was several files, moved one at a time.** Photo, RAW, sidecar, preview
  and exports now go together, stop together and come back together
  (`core/moves.py`, `core/paths.number_together`).
- **Apply trusted a list made earlier.** A row whose file changed since is refused.
- **A phone's backup met a name already in use.** The server compares before it
  replaces, joins marks given on both sides, and gives a shot one number
  (`core/receive.py`). The phone sends a shot together and forgets what it cleared.
- **A setting that held a folder's path was left behind** by a rename, by a new
  library and by the sample.

Open: **O2D32**, a symbolic link to a photo that is moved in the same sort is
reported as failed. Nothing is lost, and Undo repairs it.

Not every fix has a test of its own. Nothing here was tried on a real phone, a
camera, a NAS or Windows.
