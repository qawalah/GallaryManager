# Lessons learned in this app

What this app taught us, so it is not repeated here or in the next app. The shared list for every app is in
DevStore: https://raw.githubusercontent.com/qawalah/devstore/main/docs/lessons/LESSONS.md

Add a lesson in the same change that fixes the mistake: the rule first, then what went wrong, with the date.
Mark a lesson that would help other apps with `→ DevStore`; once it has been added to DevStore's list, change the
mark to `→ DevStore (sent <date>)`. See DevStore `docs/lessons/README.md`.

- **Source goes into a repo before the first APK goes onto a phone.** The 1.1.0 to 1.3.0 source lived only in a
  chat and was lost; 1.3.0 had to be rebuilt from release notes and has never been tried with a finger. (2026-12-22)
  → DevStore
- **Sign every build that reaches a phone with the release key, never a debug key.** Two machines' debug keys made
  1.3.0 refuse to install over 1.2.0, and the switch to the DevStore key needs one more uninstall. (2026-12-22)
  → DevStore
- **The password goes only to a host that proved, this session, that it is the saved server** (`Link.proven`,
  `PasswordGateTest`). A saved address proves nothing. (2026-12-22)
- **Only GET requests are retried.** A re-sent delete destroys its undo. (2026-12-22) → DevStore
- **Check that the test setup can pass before believing a failure in it, and run the old version against it too.**
  `ScreensTest` failed on every screen, old and new alike, because its wait never ran the main thread's queue; the
  screens were fine. (2026-12-22) → DevStore
- **Declare a view model's fields above its `init`.** A collector started there can run before the constructor ends
  and finds the later ones null: the app would have crashed at every start. (2026-12-22) → DevStore
- **Tell OkHttp to close when the server speaks HTTP/1.0.** It kept the dead connection and the next request failed as
  "could not reach". (2026-12-22)
- **Ask for `ACCESS_MEDIA_LOCATION` before reading any photo.** Without it Android hands out files with the location
  blanked and says nothing; a backup or a rewrite would lose it for good. (2026-12-22) → DevStore
- **An answer that starts a job is not the answer.** Search read `/api/plan`'s job id as its result and always found
  nothing. (2026-12-22)
- **Try it on Android itself before calling it done, even an emulator of the oldest version.** An hour with one found
  two bugs no JVM test could: shared storage refuses old timestamps, so every tool reported failure after writing the
  photo; and "Send now" waited in silence on a network without internet. (2026-12-22) → DevStore
- **`NetworkType.CONNECTED` means "reaches the internet"**, not "on a network". Never put it on something a person
  pressed, or on a LAN-only job. (2026-12-22) → DevStore
- **A name is free again once its file is cleared from the phone.** The backup's record kept it, so the camera's next
  DSC_0001 was sent as an edit of the old one. Clearing writes that down too. (2026-12-22)
- **Ask again before deleting the other copy.** "The server confirmed it" was true on the day it was sent. "Remove sent
  photos" went by that record, and would have removed the last copy of a photo deleted at home since. (2026-12-23) → DevStore
- **"Nothing to do" is not "all done".** With its memory card taken out, the backup found no files and said everything
  was on the server. Say what was not looked at. (2026-12-23) → DevStore
- **Send a shot's files together and under the name the first one was given.** The server numbers a taken name, and a
  RAW sent on its own took the number of nobody. (2026-12-22)
- **"Is it backed up?" is asked of the photo, never of its path or name**, and in doubt the answer is no. Cards are
  formatted, numbers start again, and the copy at home was sorted and rated since. (2026-12-23) → DevStore
- **Look at the repository's default branch before building on a branch of your own.** Another session had already
  released this one's work, improved. (2026-12-23) → DevStore
- **Count again after the thing that was too new to count.** The inbox left out files written in the last seconds, and
  nothing asked again, so it said it was empty with a photo in it. (2026-12-23)
- **Look at a drawn graphic by night as well as by day.** Black lens blades and film were clear on the light table and
  gone on the dark one; no test could say so, only the picture did. (2026-12-23) → DevStore
- **A screen test on the JVM has to draw twice before photos are there**, and wait in real time: its own clock runs
  ahead of the network, so the first pictures showed empty slides that were not a bug. (2026-12-23) → DevStore
- **A change to what the app does as it starts needs the screen tests run, though CI leaves them off.** 2.1.0 began
  scheduling at start; every screen test after the first failed on `main` and nobody saw. (2026-12-23) → DevStore
- **Write it down, then answer.** The FTP server told the camera "Got it" before the app had noted the photo. It was
  hardly ever seen, until noting took longer and a test on a slow machine lost the race. (2026-12-23) → DevStore
- **A tab past the edge of the screen is a hidden page.** Six large names scrolled sideways, and Search and Files were
  the ones nobody saw. Count what fits on a small phone. (2026-12-23) → DevStore
- **Read the look before the first frame.** A store that answers a moment later flashes the wrong theme at every
  start; a small `SharedPreferences` file does not. (2026-12-23) → DevStore
- **A web page shown inside an app has to be told so.** The server's page saw a narrow screen, took itself for a phone's
  browser and drew its own bottom bar over the app's, with a cross that would have stopped the phone's own server. Before
  hiding anything, find what it was the only way to: the bar's "More" was the only menu. (2026-12-23) → DevStore
- **A page of the web inside the app reads as somebody else's, even when it runs on the phone.** File explorer on "This
  phone" was taken for the server's. Draw it, and say in words whose photos a screen is about. (2026-12-23) → DevStore
- **A step nobody watches must report.** Adding locations as photos arrived had nothing to go by on most phones, was
  refused each time, and the refusal was dropped. Keep the count and the reason where they are seen. (2026-12-23) → DevStore
- **A guess must not become evidence.** The phone's Timeline leaves the inbox out, because those photos got their
  locations from it. (2026-12-23)
- **Ask the real server what it answers before drawing it.** The bands editor was written from notes of the answer and
  found nothing in the real one; a test against the server said so in a minute. (2026-12-23) → DevStore
- **A screen test that hangs is asked what it waits for, before anything is changed.** It looked like a loop in the app,
  then like a photo fading in. The test's own idle check said: a changed state nobody announced, because Compose's queue
  outlives the main thread Robolectric gives each test (`WorkReady`). (2026-12-24) → DevStore
- **What Android can do already need not be built.** No HEIC decoder exists for Python there, and Android has had one
  since version 9: thirty lines hand it to the same tools. Its picture is turned already, so the note in the photo that
  says to turn it has to go. (2026-12-24) → DevStore
- **A test photo has to be made the way a phone makes it.** A large HEIC saved on a PC is one picture; a phone's is a
  grid of small ones, and only the second kind was decoded. (2026-12-24) → DevStore
- **An emulator without hardware help: the oldest Android that has the feature.** Android 11 ended itself over and over
  on it, Android 9 ran. (2026-12-24)
- **A check made for one way in belongs on every way in.** Cards asked the whole server what it had; the phone backup and
  the inbox asked only their own folder, and sent copies of photos sorted elsewhere. (2026-12-24) → DevStore
- **What a person types into another device has to stay the same.** The camera page showed whatever address the phone had
  that day, and the owner typed it into the camera again after each restart. (2026-12-24) → DevStore
- **Something switched on in the background needs a sign that it is on.** The hotspot started and no part of the phone said
  so, because Android's own icon is only for its own hotspot. (2026-12-24) → DevStore
- **A drawing that repeats in every row has to be plainer than one that stands alone.** The folder from the app icon, two
  colours and a white card, looked fine once and heavy in a list; without a picture it was a blank card. (2026-12-25) → DevStore
- **A page of every chart, open, is a page nobody reads.** With a real library Home was a dozen screens long. Fold each
  part under one line that already answers it, and keep how it was left. (2026-12-24) → DevStore
- **Try a bar chart with one large number and a few small ones.** Seven beside eighteen thousand was drawn as nothing;
  the sample library is too even to show it. (2026-12-24) → DevStore
- **What one device knows, the others need to be able to ask for.** Locations went to the server only with the same
  phone's photos, so a tablet that sent them left them without, while the phone that knew lay beside it. Ask of every
  piece of data which other device may be the one that needs it. (2027-01-02) → DevStore
- **When an answer cannot be taken back, wait for the sure one.** A photo placed from the phone's last word an hour before would
  have been pinned at home for good. Take only what is near while more may come, and the rest later. (2027-01-02) → DevStore
- **Look at a full-screen dialog on the newest Android with the three keys showing.** Its page was as tall as the whole
  screen while its window stopped at the bars and reported none, so the last key lay under the navigation keys. Say
  the window fills the screen and that the page keeps clear by itself, and test where the last key ends. (2027-01-02) → DevStore
- **What was chosen has to look like a thing in a box.** A folder shown as a bare path, cut at the end that told it
  apart, looked like text left over. Show its name large, the way to it small, and the key that removes it in the same
  row. (2027-01-02) → DevStore
- **Two devices need the value they last agreed on, not only the two they have.** With only the two, a star taken off on one
  looks like a star never given, and comes back. Keep the last common value and merge against it. (2027-01-02) → DevStore
- **A folder that is missing is not an empty folder.** A copy that mirrors a server must be told "not there", or a drive
  that did not come up empties every device. (2027-01-02) → DevStore
- **A page that lists every number it was sent has not answered anything.** The sort's list began with four paths and
  fifteen equal rows, eleven of them 0, and 422, 205 and 204 stood there unexplained. Say what will happen, to how
  many, where to and whether it can be undone; keep the rest one press away, with a count on it. Try it with the longest
  real path, not the sample's. (2027-01-02) → DevStore
- **Two counts of one thing have to be counted one way.** The server's folder headings counted a RAW file as a photo, so
  the folders came to more photos than the headline. Count what is shown from the rows shown. (2027-01-02) → DevStore
- **A failure shown only until the next success is not shown.** The camera page named the last photo that was cut off, and
  the next one that arrived wiped it out, so after a batch nobody knew which to send again. Keep a list until each is
  settled. (2027-01-02) → DevStore
