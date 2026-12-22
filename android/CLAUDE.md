# Gallery Manager Android client

A phone client for the Photo Manager server in this repo's root. The server
owns the photographs; this app shows them and marks them (stars, colour
labels, tags, delete with undo). Kotlin + Jetpack Compose (Material 3), one
module `:app`. Read `HANDOVER.md` before larger changes: it holds the server
contract and the decisions not to undo.

## Build and test (from this folder)

```
./gradlew assembleDebug testDebugUnitTest lintDebug   # 50 tests, lint 0 errors
PM_TEST_SERVER=http://host:port ./gradlew testDebugUnitTest   # adds ScreensTest
```

Needs `local.properties` with `sdk.dir` (not committed). `ScreensTest` drives
the screens against a live server holding the *sample* library (server:
Setup > Sample library), never real photos. CI (`.github/workflows/android.yml`)
leaves it off.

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
