# Gallery Manager — Android client 1.3.1

A phone client for the Photo Manager server (release 2.0.0 or later, client
contract `api: 1`; built and checked against 3.7.0). The server owns the files;
this shows them and marks them.

    ./gradlew assembleDebug        → app/build/outputs/apk/debug/PhotoManager-1.3.1-debug.apk
    ./gradlew testDebugUnitTest    → 50 JVM tests
    ./gradlew lintDebug

## What it does

**Home, Photos, Albums, Folders** — the library as the server's index sees it
(`/api/dashboard`, `/api/timeline`, `/api/albums`, `/api/inside`), with a
filter sheet whose every choice comes from what the library holds
(`/api/choices`). **More** holds Search, Files (the raw explorer), Runs and
Servers.

**Rating with a thumb.** In the viewer, drag up to rate (further = more stars,
shown as it climbs), down to clear; left and right turn the page. **Cull mode**:
up rates, down clears, left rejects (tag `rejected`), right keeps, and it moves
on by itself, with Undo. Press and hold a grid tile to start a **selection**,
then stars, colour, tag/untag or delete them all, with progress and Stop.
**Quick tags** are the server's own five (`quick_tags`). Two fingers tapped
together open the details.

**One server, many addresses.** A server is a machine with a list of
addresses (home wifi, Tailscale, a hostname). All are asked at once and the
one that answers is used — local first. **The password goes only to a host
that answered, this session, with the saved server id** (`data/Link.kt`).

Choices are drop-downs throughout — no chips, pills or segmented controls.

## Tests

- `WordsTest` — addresses, address kinds, tag suggestions, exposure text.
- `ReadingTest` — the client read against answers **dumped from a running
  server** (`app/src/test/resources/fixtures`, regenerated with
  `tools/fixtures.sh` against a server holding the *sample* library).
- `PasswordGateTest` — two loopback servers, one claiming to be somebody
  else; every header each one received is checked.
- `MarkingTest` — the gesture arithmetic and the batch applier.
- `ScreensTest` — the screens on Robolectric, driven with synthetic touches
  against a real server. Opt-in: `PM_TEST_SERVER=http://host:port`.
