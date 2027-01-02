# Gallery Manager: Android app 3.14.0

Photo Manager on a phone: on the photos of a server (release 2.0.0 or later;
4.1.0 or later to send photos to it, 4.2.0 to remove sent ones, 4.4.0 to recognize what is on a card, 4.7.0 to go on with a long video) or on the phone's own.

    ./gradlew assembleDebug        → app/build/outputs/apk/debug/PhotoManager-3.14.0-debug.apk
    ./gradlew testDebugUnitTest    → 182 JVM tests (needs python3)
    ./gradlew lintDebug

## What it does

Four modes, one seat each on the bottom bar (down the side on a tablet). The
look is "the light table": `DESIGN.md`.

**Tools** — everything the library can do, as forms: set up, check the list,
apply, what happened. On **This phone** they run on the phone itself. The tools
that are an editor (flows, chart bands, camera names, renaming) have screens of
their own; the library's full page is one key away.
Flows on this phone also run with the app closed, when Android wakes it for one.

**Transfer** — *Camera*: the phone becomes an FTP server. Put the camera on the
phone's hotspot or the same Wi-Fi, or let the app start a hotspot of its own with the same
network, password and address every time. Enter the address, port, user and password
the page shows (plain FTP), and photos land in `DCIM/Inbox`, each shoot in a
folder of its own (`2026-12-23 14.05 Name`), whatever folder is set in the camera unless you keep those too. From there: rate
them, add locations (from where the phone was, or one place for all), find the
blurry ones, and send them to a server. Each step can also run by itself as
photos arrive. What was cut off on the way is listed until it arrives, and apart from it, as a guess, the numbers
left out between the photos that came. *Phone backup*: chosen folders to a server, now or every hour,
only on Wi-Fi, while charging or during certain hours if you like. What the server has in any folder is not sent again.
Every copy is checked after it lands. *Locations*: when the phone writes down where it
is (while receiving, all day, or all the time with a notification), and whether it tells the
server, so that photos a tablet sent there get the place of the phone you carried.

**Map** — *Timeline*: where this phone was, a day at a time, from the locations
in its own photos and the positions it wrote down. A slider, or Play, goes through a
day along its way. The date bar under it picks the day: drag along it, slide the
finger up to go from years to months to days, and let go to open the day. *Photo
map*: the photos of the library chosen at the top, where they were taken; a press
on a pin opens them. Streets are asked for once, and are a switch after that.

**View** — the photos of the library chosen at the top, a server or **This
phone**, on these tabs:

**Home, Photos, Albums, Folders** — the library as the server's index sees it
(`/api/dashboard`, `/api/timeline`, `/api/albums`, `/api/inside`), with a
filter sheet whose every choice comes from what the library holds
(`/api/choices`). **Search** and **Files** (the raw explorer: press and hold to
pick, then copy, move, rename or delete) are tabs beside
them, **Runs** is under Tools and **Servers** in the menu at the top.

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
- `FtpServerTest` — the camera's side of FTP, over real sockets.
- `EditorsTest` — what the native editors and Files ask, asked of the real server.
- `WholeRoadTest` — camera inbox → geotag → verified upload, between two real
  copies of the Python server.
- `CardTest` — a camera's card against a real server: formatted, pulled out,
  half of it sent over Wi-Fi before, the rest sorted and rated since.
- `MarkingTest` — the gesture arithmetic and the batch applier.
- `ScreensTest` — the screens on Robolectric, driven with synthetic touches
  against a real server. Opt-in: `PM_TEST_SERVER=http://host:port`.
