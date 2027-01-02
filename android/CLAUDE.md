# Gallery Manager Android client

The Photo Manager app for a phone, in four modes: **View** (browse, rate,
colour, tag, cull), **Map** (the Timeline of where this phone was, and the library's photos on a map), **Tools** (everything the server can do, drawn from
`/api/tasks`) and **Transfer** (receive from a camera over FTP, back up to a
server). View and Tools work on any saved server and on "This phone", which is
the same server from this repo's root running inside the app. Kotlin + Jetpack Compose (Material 3), one
module `:app`. Read `HANDOVER.md` before larger changes: it holds the server
contract and the decisions not to undo. Read `DESIGN.md` before changing how
anything looks.

## Build and test (from this folder)

```
./gradlew assembleDebug testDebugUnitTest lintDebug   # 280 tests, lint 0 errors
./gradlew assembleDebug -Pemulator                    # adds x86_64, for an emulator
PM_TEST_SERVER=http://host:port ./gradlew testDebugUnitTest   # adds ScreensTest and PicturesTest
```

Needs `local.properties` with `sdk.dir` (not committed), Python 3.13 on the
building machine (Chaquopy compiles the server with it; found on `PATH`, in a
GitHub runner's tool cache, or named in `PM_PYTHON`) and any `python3` for the
tests, which start real copies of the server (`RealServer`). `ScreensTest` drives
the screens against a live server holding the *sample* library (server:
Setup > Sample library), never real photos. CI (`.github/workflows/android.yml`)
leaves it off. `PicturesTest` draws every screen to `app/build/screens/`: look at
the pictures after changing one. Run both before a release: CI does not.

## Where things are

| | |
|---|---|
| `data/` | no Android screens: `Api`, `Link` (which address, and the password gate), `Tools` (forms and plans read off the server), `Glance` (what of a plan is said first and what waits under Details), `FtpServer`, `Backup` (scan, ledger, verified send), `Card` (what on a camera's card is new, and sending it), `Positions` (where the phone was, handing it over with photos or as it is written (`Sharing`), and what adding locations came to), `Loads` (a folder in the inbox for each shoot), `Missing` (what the camera did not get across, and what is only assumed missing), `Editors` (what the native editors ask), `Synced` (folders and marks kept the same as a server's) |
| `phone/` | `PhoneLibrary` (the server in the app), `Hotspot` (the camera's own network, Wi-Fi Direct), `PhoneService` (receiving, the location track, steps as photos arrive), `Cards` (readers, drives and cameras on a cable: three ways to the same `CardFile`), `BackupWorker` (WorkManager), `Hours` (when it may run by itself), `Whereabouts` (writing positions down), `TrackService` (all the time, with a notification), `ShareWorker` (telling the server; `PlaceWorker` asks it again about photos without a location), `SyncWorker` (when and which folders are synced), `Storage` (paths, permissions), `TransferStore` (settings) |
| `ToolsState`, `TransferState`, `FilesState`, `AppViewModel` | what the screens show and press |
| `ui/` | the screens; `Theme.kt` colours and type, `Marks.kt` the pencil, `Art.kt` film and objects, `Icons.kt` the icon set, `Bits.kt` keys and shared pieces, `Ask.kt` the permission steps, `Shelf.kt` the rows every chosen folder is, `WholeScreen.kt` a page over all the others, `FolderTools.kt` the tools for a folder, `CheckList.kt` a tool's list, the wait and the result |
| `src/main/python/pm_phone.py` | starts `app/` and `core/` on the phone; the Gradle task `stageServer` copies them in |

**Never name a tool's options in Kotlin** except in the camera inbox steps
(`blur`, `geotag`, `pin`), the tools under "Then, on ..." (`OnServer`) and the editors
(`Editors.here`). A tool added to the server must appear by itself; an editor added to it opens
as the full page until it has a screen here, and `EditorsTest` fails to say so.

Settings (`ui/SettingsScreen.kt`) holds what the app keeps on this phone
(`data/AppPrefs.kt`: look, opening page, photo size, what Home shows) and, under it,
the library's own settings in the sections the server sends (`settings_sections`).

What Back does (`AppViewModel.back`, `toolBack`), one screen each time:

| On | Goes to |
|---|---|
| the viewer, a selection, an album, a folder | closes or clears it, or up one folder |
| Photos, Albums, Folders, Search, Files, Tools, Transfer | Home |
| Settings | the page it was opened from |
| a tool's list | its form, still filled in |
| a tool's form or result | where it was opened from (All tools, Settings, Camera, Card, or the folder open in Files or Folders) |
| Runs, the full page | Tools (the page first walks its own history) |
| Camera, Card or USB camera, Phone backup, Synced folders | Transfer |
| Timeline, Photo map | the Transfer or Tools page that opened it, or Home |
| the photos of a pin | Photo map |
| Servers | the page it was opened from |
| Home | leaves the app |

## DevStore release rules (Android)

This app is released through DevStore. Pushing to `main` builds it, and a new
`versionCode` publishes a GitHub Release (`android-v<name>+<code>`, asset
`PhotoManager-<version>.apk`) that installs itself on the phone through
Obtainium.

- **Never change `applicationId`** (`com.photomanager.client`). The phone would
  treat it as a different app.
- **Bump `appVersionCode` (+1) and `appVersionName`** at the top of
  `app/build.gradle.kts` for every change the user should receive. No bump
  means no release (the build still runs as a check). The Windows and NAS
  parts release from `devstore.json`, separately.
- **Don't add a release `signingConfig`** and don't commit keystores. CI signs
  every release with the DevStore key.
- Keep `gradlew`, `gradlew.bat` and `gradle/wrapper/*` committed.
- Library versions are pinned in `gradle/libs.versions.toml` on purpose;
  upgrade them as a change of their own.
- **Don't change the server to suit the client** without the owner's say-so.
  Read answers loosely (`data/Reading.kt`), ask `can`, never parse `release`.
- If the Release workflow fails, read its log in the Actions tab and fix it.

## Lessons learned
- **Before changing screens, flow or links between devices**, read the shared lessons:
  `https://raw.githubusercontent.com/qawalah/devstore/main/docs/lessons/LESSONS.md`
  (or `docs/lessons/LESSONS.md` in a DevStore checkout). Follow them unless this file says otherwise.
- **Capture.** When a bug, an audit or the owner's feedback shows something a rule would have prevented, add it to
  this folder's `LESSONS.md` in the same change: the rule, then what went wrong, with the date.
- **Feed back.** Mark a lesson that would help other apps with `→ DevStore`. If this session can reach
  `qawalah/devstore` (`add_repo` with push access), add it to DevStore's `docs/lessons/LESSONS.md` under the right
  heading with this app's name and date, push, and change the mark to `→ DevStore (sent <date>)`. If it cannot,
  leave the mark; a DevStore session collects it later.
