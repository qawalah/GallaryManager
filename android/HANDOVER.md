# Handover — Gallery Manager Android client (→ `qawalah/GallaryManager`)

## What it is

An Android app for **Photo Manager**, Abu's photo-library server that runs in
Docker on his Synology NAS (and as a copy on his Windows PC). Since 2.0.0 it has
the three modes he asked for on 2026-12-22, one seat each on the bottom bar, and since 3.9.0 a
fourth, **Map** (Timeline and Photo map), because he could not find the Timeline under Transfer:

1. **View**: look, rate, colour, tag, cull, delete with undo.
2. **Tools**: every tool the library has, as native forms: set up, check the
   list, apply, what happened. Tools that are an editor (flows, chart bands,
   camera names, renaming) have screens of their own since 3.4.0 (`ui/Editors.kt`),
   and File explorer and Search are Files and Search. A flow's steps and a tool's
   charts are on the library's full page inside the app, signed in. The page is told
   where it is (`GalleryManagerApp` in the browser's name, `IN_APP` in
   `ui/PageScreen.kt`) and leaves out its bottom bar, Sign out and Quit; an
   older server's page has them hidden by the app (`NO_BAR`).
3. **Transfer**: an FTP server a camera sends to, with an inbox
   (`DCIM/Inbox`, a folder in it for each shoot) that can be geotagged, checked for blur, rated and sent to a
   server; and a backup of the phone's own folders, by hand or hourly.

View and Tools work on the library chosen at the top: a saved server, or **This
phone**, which is the same Python server running inside the app
(Chaquopy) on 127.0.0.1 with a new random password at every start.

View in detail:

- **Home / Photos / Albums / Folders / Files** as tabs, Search and Settings as keys
  beside the library's name (3.2.0), answered from the
  server's index: dashboard tiles, meters and bar charts (tap a bar → the grid
  asks that question), a paged timeline grid with month or folder headings,
  albums, and a folder wall. Files is the raw explorer. Runs (what the server is
  doing) is under Tools, and Servers is in the library menu at the top.
- **Filter sheet**: camera, lens, tag, colour, kind, year, country, town, stars,
  plus "Not rated yet" / "2 stars and below", each offered from what the library
  actually holds, as drop-downs.
- **Viewer**: pager, pinch / double-tap zoom (the original is fetched only when
  zoomed), **drag up to rate, drag down to clear**, colour drop-down, tag sheet
  with the library's vocabulary and counts, the server's five **quick tags**,
  details panel (two-finger tap or ⓘ), video playback through the platform
  player, delete with Undo.
- **Cull mode**: up rates, down clears, left rejects (tags `rejected`), right
  keeps, auto-advance, counter, Undo that restores exactly what was there.
- **Selection** from any grid (press and hold): stars, colour, tag/untag,
  delete — four requests at a time, progress, Stop, undo for deletes.
- **Several servers**, each with **several addresses** (LAN, Tailscale,
  hostname), found by UDP broadcast or typed. All addresses are probed at once;
  local wins.

## Platform and type

**Android app** only. Kotlin + Jetpack Compose (Material 3), single module
`:app`. The server it talks to is a separate project (Python, Docker on the
NAS) and is **not** in this repo.

## Identity

| | |
|---|---|
| Name on the phone | **Gallery Manager** since 1.3.1 (owner, 2026-12-22; was Photo Manager). The `applicationId`, code names and the APK's file name keep the old one: the first would make it a different app, and Obtainium may match the last |
| `applicationId` | `com.photomanager.client` (also the namespace) |
| `versionCode` | `460` |
| `versionName` | `3.16.0` |
| APK name | `PhotoManager-3.16.0-debug.apk` locally (`base.archivesName` in `app/build.gradle.kts`); releases are `PhotoManager-3.16.0.apk` |
| Signing | **Since onboarding (2026-12-22): release APKs are signed in CI with the DevStore key** (see `CLAUDE.md`); debug builds stay debug-signed. Before that: **no release key of its own.** Every build so far is debug-signed. The 1.0.1–1.3.0 builds Abu installed used one debug key; this rebuild used another, so it will **not install over** what is on his phone — uninstall first (nothing is lost: marks live on the server; only the saved server list and password go). A proper key from DevStore fixes this for good. |
| minSdk / targetSdk / compileSdk | 26 / 35 / 35 |

## How it is built and run

- AGP 8.7.3, Kotlin 2.0.21, Gradle wrapper 8.11.1, JDK 17 target (built here
  with JDK 21). Versions are pinned in `gradle/libs.versions.toml` on purpose;
  upgrade as its own step.
- `./gradlew assembleDebug testDebugUnitTest lintDebug` — all three pass:
  **280 unit tests, 0 failures; lint 0 errors**.
- Needs `local.properties` with `sdk.dir` (not committed).
- **Python 3.13** has to be on the building machine: Chaquopy 17.2 compiles
  `app/` and `core/` with it. The APK is about 43 MB, arm64 only (`-Pemulator`
  adds x86_64); a 32-bit phone keeps servers but has no "This phone".
- To install: sideload the APK.
- Optional screen tests: `PM_TEST_SERVER=http://host:port ./gradlew testDebugUnitTest`
  runs `ScreensTest` (Robolectric + Compose UI test against a live server with
  the sample library).
  24 tests, run and passing on 2026-12-25 against 4.7.1.
- `tools/fixtures.sh <server> <photo path> <library root>` regenerates the
  contract fixtures from a running server holding the **sample** library
  (server: Setup ▸ Sample library ▸ Point Setup at it). Needs a `#recycle`
  folder at the top of that library for the delete fixture.

## Where it stores data, servers, ports

- **On the phone**: one DataStore preferences file `photomanager`, key
  `servers.v1` — a JSON blob of saved servers (id, name, addresses, username,
  password, release, capabilities) plus the current one and the last folder.
  Backups are off (`allowBackup=false`, data-extraction rules exclude it).
- The same DataStore holds `transfer.v1` (backup and camera settings, the FTP
  password among them). `filesDir/sent.jsonl` is the record of what each server
  confirmed (a line with `gone` is a photo removed from the phone since), `filesDir/camera.jsonl` what came over FTP and what did not, by name, `filesDir/track.tsv` where the phone was (a year; copies of the days asked for leave it, and with Send them to the server on all that is written from that day),
  `filesDir/library/` the settings and index of "This phone".
- `SharedPreferences` `app` (`data/AppPrefs.kt`): look, opening page, photo size, what
  Home shows and in what order, which of its sections are open. Apart from the DataStore because it is read before the
  first frame.
- `filesDir/synced.json`: what each synced folder held, here and on the server, when the two last agreed, and the marks then.
- In shared storage: `Pictures/Gallery Manager/` (synced folders, each movable), `DCIM/Inbox` (from the camera) and `#recycle` (photos
  deleted on the phone; emptied from the Transfer page).
- Thumbnails are cached by Coil (memory + disk, app cache dir).
- **Network**: the Photo Manager server over HTTP(S), usually port **8842**
  (NAS) — whatever address is saved. Discovery: UDP broadcast of
  `photo-manager?` to port **8845**. Cleartext HTTP is allowed (LAN addresses);
  user CA certificates are trusted (Tailscale / DSM certificates).
- **The FTP server** listens on 2121 (changeable) only while receiving is on.
  Plain FTP, because that is what cameras speak; only addresses of the local
  network, one user and password, nothing can be downloaded through it.
- Permissions: All files access and media location (asked together, on first
  use of "This phone", backup or receiving), notifications and location (asked
  when receiving starts, both may be refused), location all the time (only for All day and All the time), foreground services. All files
  access is fine for an APK from DevStore; Google Play would want a reason.

## Secrets

- **The server password** (HTTP Basic, username `photos` by default). Typed by
  the user in the app, stored in the DataStore blob above. Nothing is baked
  into the build. No API keys, no tokens.
- Release signing key: none yet (see Identity).

## The server contract

Against server **4.10.0**, contract `api: 1` (3.7.0 and later still work, without sending photos to them; 4.1.0 takes
photos but cannot say what it still has, so nothing is removed from the phone). Endpoints used: `/api/client`
(open, the probe), `/api/dashboard`, `/api/timeline`, `/api/places`, `/api/albums`,
`/api/inside`, `/api/choices`, `/api/item`, `/api/photo` (GET and POST:
stars/colour/tag/untag/delete/undo), `/api/thumb`, `/api/file`, `/api/video`,
`/api/files`, `/api/folder-status`, `/api/values`, `/api/plan` (search),
`/api/jobs`, `/api/cancel`, `/api/tasks`, `/api/progress`, `/api/apply`,
`/api/save`, `/api/browse`, since 3.4.0 of the app `/api/files` (POST) with `/api/files/progress`,
`/api/bands`, `/api/cameras`, `/api/rename-list`, `/api/rename` and `/api/flows` (`EditorsTest`), `/api/login` (the page inside the app), and since
4.1.0 `/api/upload` and `/api/upload/have` (`upload` in `can`), since 4.2.0 `/api/upload/still` (`still` in `can`), since
4.4.0 `/api/upload/known` and `/api/positions` (`known` and `positions` in `can`). Answers are
read as loose JSON (`data/Reading.kt`) — never strict classes — so a server
that grows a field does not break the app. Since 4.6.0 an option in `/api/tasks` may carry `to`, `pair` and
`common` (a range and its usual values); without them its boxes are drawn one by one. Since 4.9.0 `/api/timeline` and
`/api/inside` take `raws=1`, which lists the RAWs of a separate RAW folder after their photos (`core/browse.with_raws`);
a server before it ignores the word. Ask `can`, never parse `release`.

Since 4.10.0 (`sync` in `can`; `data/Synced.kt`, `phone/SyncWorker.kt`): `/api/sync`. GET answers `folders`
(`key` of `arrivals`, `previews`, `develop`, `developed`, with `path`, `way`, `there`) and `devices` (`id`, `name`, `seen`,
`wants`, `has`, `state`, `room`, `said`). POST takes `do`: `hello` (`id`, `name`, `has`, `said`) answers this `device`;
`want` (`wants`, `room` in GB) and `forget` change the list; `list` (`tree`) answers `files` as `[rel, size, mtime, ctime]` in
milliseconds with a `digest` handed back in `has`, or 409 when the folder is not there; `marks` (`tree` and places, or no tree
and whole paths) and `match` (`shots` of `[name, second]`) read stars, colours and tags; `mark` writes them. `shots` is asked
only of the library on the phone. In `/api/client` the tree `inbox` stays the Inbox, and `developed` is the exports folder.

Since 4.8.0 (`sending` and `going` in `can`; `data/Going.kt`): every request carries the phone's name in
`X-PM-Device` (percent-encoded), and uploads a `batch`. `/api/sending` with `{batch, into, what, done, total, bytes,
all, now}` says how far a batch is, at most once a second, and with `over` how it ended (`sent`, `same`, `failed`,
`why`). It is a courtesy: one refusal and the phone says no more, and the photos go all the same. `/api/jobs` also
answers `doing` (`kind`: `sending`, `files`, `index`, `work`), `sent`, `disk` (bytes a second, null where not known),
`room` and `host`. They are apart from `running`, whose ids `/api/cancel` takes. `/api/download` is what Share fetches.

**Tools on the folder in front of you** (the Tools key in Files and Folders). Which option the folder goes into is
worked out, not named (`Tool.worksOn` in `data/Tools.kt`): the first one of kind `folder`, or of kind `folders` with a
`setting` behind it, that is not where a tool writes (`into`, `out`, `to`, `*_into`). A new tool should keep the
folder it reads first and use one of those names for the one it writes. For several folders only a tool whose
option takes several is offered. The sentences of an option's `help` that begin with "Blank" stand in its empty box.

`/api/tasks` also sends `settings_sections` since 4.5.0. An older server sends none, and
its settings are then one section, "This library".

Backing up (`data/Backup.kt`): `/api/upload/have` answers `have` (`{rel: sha}`) and
`named` (`{rel: {sha: rel it has there}}`, a copy that had to take a number).
`/api/upload` answers `status` (`saved`, `same`, `replaced`, `joined`: marks from
both sides), `sha256`, `rel`, and `left_out` when only the marks of a sidecar were taken.
`/api/upload/still` takes `files` of `{rel, size, sha, picture, text}` and answers `still`, one word each in
that order: `here`, `aside` (culled or in the bin) or empty. `picture` is the SHA-256 of a JPEG from its start of
scan (`Backup.picture`, `jpegseg.scan_start`), `text` a sidecar's own. **Send the next files of that shot under the stem
of `rel`**, photo first, or a RAW ends up beside another photo. The camera's inbox
goes to the `trees` entry with `key: "inbox"` when the server has one, so its own
Sort into folders finds it. `/api/waiting` counts what waits there. Undo answers
`left`, what it could not put back and why. A task option may carry `only_when` and
`tree` (`ToolOption.shown`).

**Phone backup and the inbox ask `/api/upload/known` as well, since 3.5.0** (`Backup.elsewhere`), a batch at a
time just before it goes: a photo the server has in any tree, under any name, is not sent. Only the same bytes
count. One rated or given a location on either side since is sent, for Find duplicates to pair up, because
calling it known would drop those marks. A shot with an `.xmp` is not split between folders, and two copies on
the phone stay two on the server. `upload/have`, which reads whole files there, is left for sidecars and for
servers before 4.4.0. **A copy found this way is not enough to delete by**: `Checked.elsewhere` stays on the phone.

When it may run by itself (`phone/Hours.kt`, `BackupWorker`): Wi-Fi and charging are WorkManager's constraints, the
hours are the worker's own, because WorkManager has none. Outside them it arranges one more run for the opening and
leaves; at the end it stops between two files. Send now waits for none of it. Cut off by the network after a press
of Send, the rest is arranged under the same conditions.

A file of 16 MB or more goes on where it was cut off, from server 4.7.0 (`held` in `can`; `Backup.deliver`, for
cards too). `/api/upload/held` with `{into, rel, size, sha256}` answers `held`, the bytes kept, and ends whatever
connection was still writing them. `/api/upload` with `from=N` then takes the file from that byte; `sha256` is
always the whole file's. A 409 to a `from` above 0 means the parts do not fit: send it once more with `from=0`.
Without `from` nothing of a lost upload is kept, as before.

A card (`data/Card.kt`, `phone/Cards.kt`): the phone's record is asked first
(`Ledger.like`, by name, size and time; what came over FTP is in it as it came, before
anything was written into it). Then `/api/upload/known` with `{into, fresh, files:
[{name, size}]}`: `prints` are fingerprints of same-sized files there, compared with
`CardFile.quick()`, which **must stay byte for byte what `core/whereis.quick` makes**;
`named` means ask again with `taken` and `camera`, and `shot` is then the answer.
`fresh` goes with the first question of a look. A record is by server, not by folder.
**In doubt a photo is new.** A photo sent before and deleted on the server since counts
as backed up, so culled photos do not come back. Nothing is ever written to a card.

**The app's folder wins over the camera's** (owner, 2026-12-24, since 3.8.0). `FtpServer` lets a camera make and enter any
folder and remembers what it sent by that path, and every photo goes into the load's folder. Two folders with one
file name give `DSC1` and `DSC1_1`. "Keep the camera's folders" (`cameraFolders`) makes them inside the load as before.

**What did not come over FTP is two lists, never one** (owner, 2027-01-02, since 3.13.0; `data/Missing.kt`, `Roll`).
*Did not all arrive* is known: a file began and was cut off, or the app was ended meanwhile. It stays until the file
comes, a look at the card finds it on the server, or a person clears it. *Possibly missing* is a guess from numbers
left out between two that came, in the last 30 days and at most 999 apart, and the page must always say so. Any file with
the number fills the gap, so a RAW missing beside its JPEG is listed only when its sending was seen to fail. FTP
cannot ask the camera what it has. Names are the camera's own, not the `DSC1_1` a photo may be kept as.

The camera's hotspot (`phone/Hotspot.kt`, since 3.7.0) is a Wi-Fi Direct group with this phone as its owner, **not the
phone's own hotspot**: no app may start that one, and Android gives it a random address after a restart. A group's
address begins at 192.168.49.1 in Android's own source (`PrivateAddressCoordinator`, read for 13 to 16) and moves
only when the phone's Wi-Fi uses the same numbers. The page shows the one that is really there. From Android 10 the
app sets the name and password; before that Android does. `keep` runs every three seconds and starts it again if it went.

Locations (`data/Positions.kt`, `phone/Whereabouts.kt`): one log on the phone. Photos
over FTP get theirs on the phone before they are sent. Photos from a card go straight to
the server, so the positions of their days follow (`/api/positions`, lines as in
`track.tsv`) and the server's own `geotag` runs on the folders just filled. On this
phone they are also put into its own library, all of them, with the locations of the
phone's photos (`pm_phone.places`, before every Geotag and after arrivals). **The inbox
is left out of that**: its photos got their locations from it. Never send
the whole log unasked: it is where somebody was all year. All day and All the time need Android's "Allow all the
time", asked for only when one of them is chosen.

**Since 3.11.0 a phone may tell the server as it goes** (owner, 2027-01-02: the phone was with the camera, the tablet
received the photos and sent them, and knew no location). *Send them to the server* is off until pressed, and then sends
from the start of that day, never what was written before. `ShareWorker` goes hourly to the backup's server, by
the newest moment in UTC that server took (`shared`). On the sending side `BackupWorker.filled` runs the server's `geotag` on the
folders of every inbox or card load, whether or not this device knew anything, and `PlaceWorker` asks again for three
days. **The first day it takes only a position within 15 minutes** (`Placing.SURE`): the phone's last word may be home,
an hour before the photo, and a location once written is kept. After a day it is Geotag's own 60. The server keeps one
Timeline for everybody, so only the phone that is carried should send.
All the time is a service of its own (`TrackService`): WorkManager lets hours go by on a phone whose app is seldom
opened. It starts again after a restart and an update, two moments Android allows that.

A server that is not set up yet (no library chosen) is not an empty library:
signed in, its `/api/client` answer has no entry with `key: "library"` in
`trees`. The server's Get started screen tells people to press **Find on this
network** by that name, so renaming that button means changing `startFind` in
`app/web/page/strings.json` as well.

## Known bugs, unfinished work, next ideas

- **No screen has been seen on a phone, and no gesture made with a finger.**
  This is a rebuild: the original 1.1.0–1.3.0 source was lost (only 1.0.0
  survived on the PC), so 1.1–1.3 were re-implemented from their release notes
  against the real 3.7.0 server. Compiles, lints and passes its tests; the
  feel of the rating drag (`Marking.DEADZONE` = 28 px, five stars at
  `Marking.REACH` = 0.45 of the height) is the most likely thing to need
  tuning — both one line.
- **3.0.0's look ("the light table", `DESIGN.md`) has not been on a real phone.**
  Every screen was drawn by `PicturesTest` (day, night, a tablet, large words)
  and looked at; how the pencil marks and the slides move was not seen.
- **2.0.0, 2.1.0 and 3.2.0 have not been on a real phone or met a real camera.** 2.0.0 was driven by
  hand on an Android 8 emulator: "This phone" starting, receiving over FTP with
  the screen off, a location written into the inbox, sending, sending again
  after a change, removing what was sent. Not seen anywhere yet: Android 11 and
  later (All files access, the newer background rules), the server's page inside
  the app (that emulator has no WebView; its sign-in is unit tested), the hourly
  backup, real cameras' FTP habits, a hotspot.
- **3.2.0 (cards and locations, then still 2.2.0 and in the old look) was driven by hand on the same Android 8 emulator**, with a
  virtual card that Android mounted itself: finding what is new, sending, a renamed copy on
  the server and a photo that came over FTP both recognized, the card taken out, a location
  written on the server and on the phone, positions every 15 seconds with a camera connected.
  **Not seen anywhere yet: a camera on its USB cable** (PTP/MTP is only compiled; cameras
  differ in what they answer), a real card reader, the folder chosen through Android's own
  screen, a card on Android 11 and later (its path comes another way there), a whole day of
  positions, and the "Allow all the time" question.
- **3.6.0's HEIC pictures and flows were tried on an Android 9 emulator, not a phone**: photos from
  real phones, upright and turned, and a flow that ran after the app had been ended. A photo of 48 or
  200 million pixels has not been seen decoded: that emulator's own decoder refuses them.
- **The date bar is CrossedPaths' `mobile/src/components/DateScrubber.js`** (owner, 2026-12-24: "the exact
  scrubber with the pull selector"), ported with its numbers: `data/DateBar.kt` moves, `ui/DateScrubber.kt`
  draws. Compare with the original before changing either, and fetch that repo first.
- **Photo map asks `/api/places`** and a pin opens Search's `near_lat`, `near_lon`, `within_km`. The server counts
  within 25 km of a pin, so closer in than that no number is shown (`data/Pins.kt`).
- **The Timeline's slider along a day is CrossedPaths' too** (`mobile/src/geo.js` and
  `MyTimelineScreen.js`), with its rules: half an hour without a position ends a stretch, and
  the dot never travels through a gap. `pm_phone.day_track` cuts the day, `data/DayWay.kt` goes
  along it. Streets are OpenStreetMap's pictures, fetched by an image loader of their own that
  carries no password, and only when *Street map* is on. Each map asks once. Do not switch it on by default: it
  tells somebody else's server where the phone was. "Have I been here?" was not brought over.
- **3.11.0's All the time has not been on a real phone**: what it costs the battery, and whether a maker's battery saver
  ends it, is not known. The sending and the placing were tested against the real server.
- **3.7.0's hotspot has not been on a real phone, and no camera has joined it.** Its logic is tested on a made-up
  radio (`HotspotTest`). Phone makers may change the address, and a camera may not list a network named DIRECT-.
- **3.4.0's folders for each shoot, Timeline and editors have not been on a real phone**, nor has 3.6.0's going
  through a day, nor 3.5.0's hours: those were tested against WorkManager's own test scheduler, not through a night.
- **On Android's shared storage a rewritten photo gets a new file date.** Older
  Androids refuse to set the old one (`pm_phone._forgive_stamps`). The date
  taken, inside the photo, is untouched.
- **HEIC on "This phone" is decoded by Android** (`phone/Heic.kt`, handed to Pillow by
  `pm_phone._heic` through `core/heif.offer`), one picture at a time for the memory, and
  halved above 16 million pixels. Android 8 has no decoder that turns the picture, so
  there a HEIC keeps its date and place and has no picture.
- **Flows with the app closed** are `phone/FlowsWorker.kt`: planned as the app leaves the
  screen, it starts the library only when a flow is due, and `pm_phone.run_flows` runs what
  is due through the server's own `run_due_flows`, so the open app and the worker cannot
  run one twice. Android gives it ten minutes; the rest is done while charging. Some makers'
  battery savers stop all such work, and nothing here can tell.
- Tools on "This phone" that need ffmpeg (video times) do without, as on a PC
  that lacks it.
- **Server bug, not fixed here** (client-only work): a delete through
  `/api/photo` does not tell the index (`quickedit.delete` vs `filesops._tell`),
  so deleted photographs keep being counted until a re-index. The client
  guards against the symptom (pages are de-duplicated, paging counts what was
  asked). Also `POST /api/index` in 3.7.0 throws (`body` used before assigned).
- Not built yet: a notification when a run on a server ends (left out for the
  battery), editing the steps of a flow (on the full page), iOS (no Mac).

## Important decisions — do not undo

0. **A copy counts as sent only when the server answers with the fingerprint of
   what it wrote**, and "Remove sent photos" removes only files that still match
   it. **The record is not enough to delete by**: the server is asked again at
   that moment (`Backup.check`), and a shot goes whole or stays whole
   (`Backup.removable`). Nothing else in the app deletes a photo it backed up. Receiving never
   starts by itself, and the FTP server never offers a file for download.

1. **A server is stored by its `id`, never by its address.** Same id at a new
   address = same server; new id at a known address = a different server, say
   so, never merge.
2. **The password goes only to a host that answered, in this session, with the
   saved id** (`Link.proven`). A saved address proves nothing; `again()` drops
   every proof before probing. The API client does not follow redirects; the
   image loader re-judges each hop with a network interceptor. Covered by
   `PasswordGateTest` — keep it green.
3. **Only GETs are retried.** A re-sent delete destroys its undo.
4. **Paging counts what was asked for, not what is held**, and every page is
   de-duplicated by path (duplicate keys crash a lazy grid).
5. **Marks are keyed by path**, and an edit's path is fixed before the request;
   a late answer must never land on the next photograph.
6. **Cull judges the page the finger was on**, and only the pager's target page
   during a scroll.
7. **Reject writes its own word, `rejected`** — never a quick tag. Undo only
   removes what the judgement added.
8. **No chips, pills or segmented controls** — drop-down menus for every
   choice (Abu's standing rule for all his UIs).
9. **Choices come from the library** (`/api/choices`, `/api/values`), never
   free text; the tag sheet matches case-insensitively and reuses the existing
   spelling.
10. Never print or hard-code Abu's NAS path anywhere — code, tests, docs.
11. Versioned releases; the version goes in the APK file name. Say plainly what
    was tested and what was not.
12. **Nothing a plan sends may be dropped** (`data/Glance.kt`). What is not on the page at once is under Details, under
    "left alone" or in its folder, and `GlanceTest.nothingSentIsLost` holds it. The server marks no note as urgent, so
    `Glance.isLoud` tells them by their words: a new warning in `app/tasks` worth seeing at once needs its words there.
