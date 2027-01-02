# Changelog

What changed in each release, newest first. The release number is `RELEASE`
in `app/version.py`, and the page header shows it.

## 4.10.0 and Android 3.16.0 - 2027-01-02

### Added

- **Synced folders** in the Android app, under Transfer. Each phone or tablet keeps the folders
  switched on for it: Previews and Develop are copied to it, and edits saved in Developed go to the server.
  Previews can be on the tablet and not on the phone.
- **Stars, colours and tags are the same on every device.** A rating reaches the server soon after it is
  given, and the other devices when they next sync. Where two changed the same photo, the newer one wins.
  The phone's own photos are matched to the library by name and the second they were taken.
- **Synced devices** on the server's Activity page: what each device keeps, whether it is in sync, and
  a switch for each folder.
- **Get started offers the other folders**: Inbox, Raw, Previews, Video, Develop and Developed, beside the
  library. Each can be changed or left out before it is saved.
- **The Inbox has its own folder in Setup.** Until now it shared one with Lightroom's exports. Left blank,
  that one folder still does both.

### Changed

- "Lightroom's export folder" is now called **Developed**, everywhere.
- A rating also reaches the copy in the develop tree.

## 4.9.1 and Android 3.15.0 - 2027-01-02

### Changed

- **The Check step of every tool in the Android app reads at a glance.** First what will happen and
  what the number is made of, then the folders it fills, each with a photo and a count. Press a
  folder for its photos. Figures at 0 and explanations are under Details; nothing is gone.
- What was left alone is gathered by its reason.
- While the list is made, the app shows how many of how many, and the file it is at.
- The result says where the photos are, and shows failures without a press.

### Fixed

- **Sort into folders no longer takes an hour over a few new photos.** It opened every RAW
  file in the RAW tree, every time, to find the ones that belong to the photos being sorted.
  It now opens only those with the same name, and remembers what it read.
- It says which folder it is listing and how many files are left, and Stop works from the start.
- Find blurry, Find brackets, Thin brackets and Fix the clock look for RAW files in the same
  quicker way.

## 4.9.0 and Android 3.14.0 - 2027-01-02

### Added

- **RAW files in the Android app**, with the switch Show RAW files in App settings and in Filter.
  Photos, Albums and Folders then show them with the word RAW in the corner, each after its photo.
  It is off until asked for.
- RAW files kept in a folder of their own are shown too. This needs the server at 4.9.0.
- **Tools for the folder that is open**, in Files and in Folders of the Android app. The tool opens
  with that folder filled in, and Back returns to the folder. In Files it also takes several picked folders.

### Changed

- A chosen folder in the Android app is a row with its name, where it is, and a cross to remove it.
  Press it to change it. Transfer and Phone backup show folders the same way.

### Fixed

- The button that uses a folder lay under the phone's navigation keys and could not be pressed.
- The clock and battery could not be read above a sheet when the app's look differed from the phone's.
- RAW files of Pentax, Samsung, Minolta, Kodak, Hasselblad and older Canon and Nikon cameras had no preview.
- Zooming in on a RAW in the app asked for a file the server does not show as a photo.

## Android 3.13.0 - 2027-01-02

Only the Android app changes. The server stays at 4.8.1.

### Added

- **Did not all arrive**, on the Camera page: every photo the camera began to send and did not
  finish, with when and why. Each stays listed, also after the app was closed, until it arrives.
- **Possibly missing**, apart from it: numbers left out between the photos that came, such as
  DSC04571 to DSC04573. It is only a guess, and says so, because a deleted photo leaves the same gap.
- Photos that a look at the card finds on the server leave both lists.

### Fixed

- The page named only the last photo that failed, and the next one to arrive wiped it out.
- A photo whose connection never opened was not mentioned at all.

## 4.8.1 - 2027-01-02

### Fixed

- **A container with a password no longer reports itself as unhealthy.** Its health check
  asked without the password and took being asked for one as a failure.

## 4.8.0 and Android 3.12.0 - 2027-01-02

### Added

- **The server shows what a phone is doing.** Photos on their way from the Android app are in
  the bar at the top: how many of how many, the file, the speed and the phone's name. So are
  files being copied in the File explorer and the library being read. An older app shows
  what has arrived, without the total.
- **Activity, a page of its own.** How fast the disk reads and writes, how busy it is, and how
  much of that is this app. Below it: what is being done now, what arrived lately, whether
  the library can be written, and what the server runs on. The disk is in the header too.
- **Share, in the Android app.** From an open photo, a selection, or the File explorer, to any
  other app. The file goes as it is, with its location if it has one.
- **New folder while choosing a folder** in the Android app: where camera photos or a backup
  go, where to copy or move, and in every tool.
- The app's Runs page shows the same work and the disk.

## Android 3.11.0 - 2027-01-02

Only the Android app changes. The server stays at 4.7.1 (4.4.0 or later is enough).

### Added

- **The phone can write down where it is all the time.** Under Locations, choose All the
  time, every minute. It goes on with the app closed and after a restart, and a
  notification shows that it is on. All day is still there and leaves the moments to Android.
- **Send them to the server.** Off until you turn it on. The phone then hands the server
  its positions every hour, from that day on. Photos another device sent, such as a tablet,
  get their location from them.
- Locations is on the Timeline page as well.

### Changed

- **Photos sent from the camera inbox or a card get their location on the server**, also
  when the device that sent them knows nothing. What has no position near its time is
  tried again for three days, and the Locations page says what came of it. Turn off
  Put them into new photos to leave them alone.

## Android 3.10.0 - 2026-12-25

Only the Android app changes. The server stays at 4.7.1.

### Changed

- **Home is folded.** Every section begins as a drawing, its name and one line, such as
  "Most often under 24mm". Press it for the first few, then Show all. The app remembers
  what you left open.
- Drawings are on the headers only. Apertures and How far along are plain bars inside.

### Fixed

- A small number beside a very large one had no bar at all.
- Large counts are written with a separator, such as 18,696.

## Android 3.9.0 - 2026-12-25

The Android app alone. The server stays at 4.7.1.

### Added

- **Map, a fourth seat on the bottom bar.** Timeline moved there from under Transfer, which
  still links to it. Either page can be the one the app opens on.
- **Photo map.** The library's photos where they were taken, on a server or on this phone.
  Press a pin to see its photos; Back returns to the map.
- **The date bar from CrossedPaths.** Drag along it for the day and slide the finger up to go
  from years to months to days. Let go to open the day. It took the place of the
  Year, Month and Day lists. A short lesson shows it the first time.
- Settings, Date bar: zoom by sliding, by holding still, or both.

### Changed

- The maps ask once whether to show streets. They come from OpenStreetMap, which then
  learns which area you look at, so they stay off until you say yes.

## Android 3.8.1 - 2026-12-25

The Android app alone. The server stays at 4.7.1.

### Changed

- **Simpler folders.** Under Folders, a folder is one plain shape filled with its own
  photo, and plain grey when there is no picture to show. The two-colour drawing went.

### Fixed

- **A folder whose photos have no date** no longer says "newest 0000-00 20", and one
  photo is "1 photo". A long line under a folder's name no longer breaks inside a date.

## Android 3.8.0 - 2026-12-24

The Android app alone. The server stays at 4.7.1.

### Changed

- **The app decides the folder, not the camera.** Photos go straight into the folder the
  Camera page names, whatever folder is set in the camera. Before, the camera's folder was
  made inside it. Turn on Keep the camera's folders for that.
- The notification and the Camera page say when the hotspot is on, and the page how many
  devices joined. Android shows no icon for this hotspot.

### Fixed

- A photo the camera sent again, after a location was written into it, was kept twice.

## Android 3.7.0 - 2026-12-24

The Android app alone. The server stays at 4.7.1.

### Added

- **A hotspot for the camera, started with receiving.** The network, its password and the
  address (192.168.49.1) are the same every time, so the camera is set up once. It is a
  hotspot of the app's own: Android lets no app start the phone's, and changes that one's
  address. Wi-Fi has to be on. Turn it on under Camera, Start a hotspot for the camera.

## 4.7.1 - 2026-12-24

The phone's own library shows HEIC photos, runs its flows with the app closed, and plays
back a day of its Timeline, with Android app 3.6.0. On the NAS and the PC nothing changes.

### Added

- **Android: HEIC photos have a picture on "This phone".** Android's own decoder reads
  them, so thumbnails and the viewer show them, and Find blurry, Check exposure and Make
  previews look at them too. Needs Android 9 or later.
- **Android: flows run with the app closed.** Android wakes the app when one is due, at most
  every 15 minutes. One that needs more than nine minutes goes on while the phone charges.
  A flow that fails says so once in a notification.
- **Android: go through a day on the Timeline**, as in CrossedPaths. Pick a year, month and
  day, drag the slider or press Play, and a dot follows the way the phone went. Dashes show
  where nothing was recorded. A street map can be switched on under it; it is off at first,
  because OpenStreetMap then learns which area you look at.

## 4.7.0 - 2026-12-24

A phone backup that sends nothing twice, keeps to its hours and goes on where it
stopped, with Android app 3.5.0.

### Added

- **A long video goes on where it stopped.** Files of 16 MB or more, from the phone or
  from a card, used to start over when the connection was lost. The server now keeps the
  first part for two weeks, hidden, and checks the whole file when the rest is there.
  It needs both this server and Android app 3.5.0.
- **Android: a photo the server already has is not sent again, whatever folder or name it has there.**
  Phone backup and the camera inbox now ask before copying, as a card always did. Both
  sides read two megabytes of a possible match, where the server used to read all of it.
- **Android: backup during certain hours only**, such as 23:00 to 07:00. Phone backup and the camera
  inbox each have their own hours, Wi-Fi and charging choices.
- **Android: Send picks up by itself** when the connection was lost in the middle of it.

### Changed

- **Android: the inbox can be sent on mobile data or only while charging.** It was always any time
  on Wi-Fi, and still is until you change it.

## 4.6.1 - 2026-12-23

The Android app does its work on the phone, and Geotag says why it could not, with
Android app 3.4.0.

### Added

- **Android: a Timeline made from the phone's own photos.** The locations its camera
  wrote, with the positions the app wrote down, a day at a time. It is made by itself,
  and Geotag on the phone uses it.
- **Android: each shoot from the camera gets its own folder** in the inbox, by date and
  time and a name if you give one. One folder a day or none are choices too, and a new
  one can be started with the camera connected. The inbox buttons work on one or all.
- **Android: a photo the camera sends a second time is recognized** in an earlier folder
  and not kept twice.
- **Android: Files copies, moves, renames, deletes and makes folders**, with Undo, and
  lists every file. Press and hold to pick.

### Changed

- **Android: the editors are screens of the app**: flows, chart bands, camera names,
  renaming folders, File explorer and Search. They were the web page inside the app. The
  full page is one key away, and is where a flow's steps are edited.
- **Android: whose photos these are is said in words and with a drawing**, on the key at
  the top, in its menu and on every tool: this phone, or the server by name.
- **Search on Android goes to what it found**, which began under the whole form.
- **Android: the full page opens in the app's own light or dark look.**

### Fixed

- **Android: Geotag on the phone was refused** with "Nothing to match against", though
  the phone's photos had locations. It only worked for days it had written down.
- **Android: adding locations as photos arrive says what came of it**: how many got one,
  and why the others did not. It used to say nothing.
- **Android: "Forget them" forgets the positions in the phone's own library too.**
- **Geotag says how far off the closest position is** when no photo matched, and that a
  camera clock in another time zone looks like that.

## 4.6.0 - 2026-12-23

Ranges that are easy to ask for, and chart bands without the typing, with Android
app 3.3.0.

### Changed

- **Chart bands are rows, not a box of text.** Each band is a name and the number it
  goes up to. Where it starts is worked out and shown, the last one takes the rest,
  and rows put themselves in order. A name left empty is made from the numbers.
- **Every range is one thing**: a name with From and To side by side, in the filter
  over the photos, the album maker, Search and Setup's bracket sizes. Each end offers
  the usual values (f-stops, ISO, focal lengths, shutter speeds, stars, your years)
  and still takes anything typed.
- **The photo filter and the album maker have shutter speed.** Only Search had it.
- **Android: Search and the filter have stars, focal length, aperture, ISO and shutter
  speed**, picked from a list or typed on a number pad. A tool's ranges are drawn as
  pairs too.

### Fixed

- **The web page's own bottom bar no longer shows inside the Android app**, nor its
  Sign out, nor the cross that stopped the phone's own server. The menu key at the top
  left goes everywhere the bar went.
- **A range typed the wrong way round finds photos**: ISO 800 to 100 is 100 to 800.
- **A decimal comma is a decimal point** in a number box. "2,8" was dropped.
- **A shutter band ending at 0.7 seconds** came back as 1/1.

## 4.5.0 - 2026-12-23

The app has settings of its own, Home is yours to arrange, and the menu is split by
what each tool is for. With Android app 3.2.0.

### Added

- **Settings is a screen.** This browser comes first: colours, the screen it opens on,
  photo size, movement and notices. The server's settings follow, in sections.
- **App settings** holds what is about the program: its name on the network, the
  viewer's keys, quick tags, thumbnails and the developer switch. They were in Setup.
  Nothing has to be set again.
- **Edit Home.** Choose what Home shows and in what order. Latest photos can go.
- **Hide either side.** A key at each end of the header puts the menu, or the list
  beside a tool, away and brings it back. Each is remembered.
- **Read folder sizes**, under View in File explorer, reads every folder's size in turn.
- In the Android app: a Settings screen with look, opening page, photo size, saved
  previews and what Home shows, and the library's settings under it.

### Changed

- The tools are in seven groups: Organize, Time & place, Stars & tags, Cull, Develop,
  Overview and Maintain. Metadata and Review each held two jobs. Your own
  arrangement on All tools is kept.
- A password is saved in one press, and removing it is asked about first.
- In the Android app, Search and Settings are keys at the top of every library page.
- On the command line, `setup --server_name` and its neighbours moved to `app`.
- **Stars, tags and phone backups write far less to the app's own files**: once in
  half a minute, not once per photo.

### Fixed

- File explorer on a tablet: the path was cut to two letters a folder, the pin was a
  blank disc, and "size?" stood in a box on every row.
- **A power cut while photos move to another drive cannot lose them.** Each copy is
  on the disk before its original is deleted, and an edited photo before it takes
  the old one's place. Large moves between drives and edits to many photos take a
  little longer for it.
- **Photos no longer vanish from the page for a moment** when one folder cannot be
  read, or when a reading of the library is stopped part way. A folder that could
  not be read is named beside Photos and in the Checklist.
- **Re-read library reads every photo again.** It was answered from saved notes.
- **A first reading of the library that is cut off goes on from where it was**, give
  or take a minute or two, instead of from the start.

## 4.4.0 - 2026-12-23

A camera's card straight to the server, and locations from the phone, with Android
app 3.1.0.

### Added

- **Card or USB camera, in the Android app.** Connect a card reader, a drive, or
  the camera on its own cable (PTP or MTP). The app finds what is not backed up
  yet, shows it by day, and sends only that. The photos go straight from the card
  to the server. Nothing on the card is changed or removed.
- **What came over Wi-Fi is recognized on the card**, also when it was given a
  location or stars on the phone before it was sent. So is what a computer or
  another phone sent, after it was sorted, renamed, rated or culled here.
- **A card is not called backed up on an old record.** Photos sent before that the
  server does not have now are counted and named so, and sent again only when asked.
- **Then, on the server**, under both ways a camera's photos arrive: see and rate
  them, find blurry photos and duplicates, cull, and sort into folders.
- **Locations from the phone, by themselves.** The phone writes down where it is:
  never, while receiving from a camera, or all day. It does so every 15 seconds while
  a camera is connected. New photos get their location from it, on the phone when they
  come over Wi-Fi and on the server when they come from a card. The positions stay on
  the phone, a year of them, and only the days of the photos sent go with them.
- `POST /api/positions` adds a phone's positions to the Timeline that Geotag uses.
- `POST /api/upload/known` says which photos of a card are on the server, by
  what they are and not by their name. `/api/client` lists it as `known`.

### Changed

- In the Android app, new photos get a location without being asked for. It was a
  switch that began off. It is under Locations now, on both pages.

### Fixed

- Importing a new Timeline export no longer removes the positions a phone wrote down.

## 4.3.0 - 2026-12-23

A guided first hour on the sample library.

### Added

- **Take a tour.** Ten steps through the main tools on the sample library, in the
  order real photos need them: fix the clock, geotag, import place names, sort by
  place, see the map, sort the rest by date, find duplicates, rate, cull, and put
  the cull back. A card says why each step comes when it does, opens the tool
  with its boxes filled in, and follows along. It is on Get started, at the foot
  of the menu, and offered when the sample has been built.
- The sample library has a walk photographed on two devices, one with its clock a
  day behind, and a short list of towns. The towns are removed with the sample.

## 4.2.0 - 2026-12-23

A phone's backup that can be trusted when the phone is cleared (Android app 2.1.0).

### Added

- **The server can be asked what it still has.** `POST /api/upload/still` answers
  for each file a phone sent: here, culled or in the Recycle Bin, or not found. It
  reads the copies as they are now, wherever a run or another program moved them.
  `/api/client` lists it as `still`.
- **HEIF photos from cameras** (`.hif`: Sony, Canon, Fujifilm) are read, shown and
  received like HEIC.
- Phone app: **Check the server's copies**, which offers to send again what is no
  longer there. A notification when a backup that runs by itself has not finished
  for three days. Files of a kind that is not sent are counted and named.

### Fixed

- **"Remove sent photos" on the phone trusted an old record.** It could remove the
  last copy of a photo deleted on the server since. It now asks the server first,
  and removes a shot only when the server has all of it.
- **Joining a photo marked on both sides dropped its other metadata.** A caption
  or develop settings from the phone were lost while the answer said all was well.
  They are kept; two sets of develop settings keep the later one, with the other in
  the Recycle Bin, or say what was left out where there is no bin.
- A photo waiting for its name could be swept away by a second upload into the
  same folder. It was reported and sent again, never lost.
- The phone said "Everything is on the server" when a chosen folder could not be
  read, such as a memory card taken out.
- One long video that could not finish kept every newer photo on the phone.

## 4.1.0 - 2026-12-22

What stopped a first-time user, a server the phone can back up to (Android app
2.0.0), and a second sweep of every link between two features: 145 more
findings, 144 of them fixed.

### Added

- **Receiving files.** `POST /api/upload` saves one file into a folder of the
  library, checks its SHA-256 as it lands, and never replaces a different file
  that has the same name: that one gets a number. A file that is already there
  is said to be there and not written again. `POST /api/upload/have` answers
  which of a list are there already. Only photos, RAWs, videos and the small
  files cameras put beside them are taken, only into the folders the page may
  use, and only from somebody signed in. `/api/client` lists it as `upload`.
- **Get started builds the sample in one press**, in a folder of its own, and
  shows it.
- **Home and Photos say how many photos wait in the Inbox.**
- **Put it back** and **See the photos** on the result of a run that moved files.
- **Ready-made flows** on the Flows page: sort the Inbox, look for duplicates,
  make previews, the developing loop. Each is added switched off. A step's boxes
  have their help and a Browse button.
- A filtered grid says "Showing 16 of 316 photos", with Show everything.
- Places offers town names. Without them a place is named after its folder.
- The guide has a page of the words used in the app.

### Changed

- **A shot moves as one.** Photo, RAW, sidecar, preview and finished edits go
  together, stop together, and come back together. One number for all of them
  where a name is taken.
- **A list that has gone stale is refused, row by row.** A photo rated, renamed
  or replaced since Check the list stays where it is.
- **Forms ask only what your answers use.** Fix the clock shows the shift boxes
  for a fixed amount and the real time for a photo, Tag photos the one box its
  rule reads. The trees that come from Setup are named under the folder rather
  than asked for. Turn off Trees from Setup to type others. The steps of a flow
  do the same, and always show what was set on them.
- **Search from Photos keeps the folder**, and has Photos and videos, which is
  what Photos and the charts count. What it has no box for is named.
- **See the photos** shows the photos of that run when they went to several folders.
- Back answers an open question with no. Reload page keeps your place.
- Pages of tools that write into files say there is no undo.
- **Sort into folders opens on the Inbox** when photos wait there, with the
  library as the destination. The folder you last used still comes first. The
  plan says where the new folders are built.
- **Cull by rating asks its two questions in the open**, in words: which RAW
  files to move, and which photos. The defaults are the same.
- After Check the list, the page moves to the answer, and the button to apply it
  is above the list.
- History lists its runs when it opens.
- **Photos with no date come last**, under "No date", rather than as this month's.
- The charts on Home are folded under Library details.
- The viewer's tag list starts with the tags your library uses most.
- On a phone: one row for the selection bar and one for search, the date under
  the photo's number, Setup folded to its trees, larger touch areas, and Flows in
  the header only while one is on. What left a bar is in its More menu.

### Fixed

- **A phone's backup never replaces another photo of the same name.** Stars and
  tags given on both sides are joined.
- Photos rated out of a filter no longer make the viewer skip the next ones.
- Undo from the viewer, the grid and File explorer brings the whole shot back,
  and says what it had to leave and why.
- Removing the sample no longer clears a library chosen after it.
- Flows and Skip everywhere follow a folder that is renamed, and the trees
  follow Setup.
- Geotag finds the positions Location timeline kept, and Fix the clock corrects
  previews too.
- Separate RAWs says copy when it copies, and names the sidecar a photo keeps.
- A folder left out of Photos says so when you stand in it.
- Places counts a photo once. Everything below has one heading for each folder.
- Save flows says "Saved." The word was wiped as it was written.
- A long path in a box shows its end.

## 4.0.6 - 2026-12-22

Every medium and low bug of the December audit: 133 findings.

### Changed

- **Back and Forward work everywhere.** A filter, a folder and a jump are steps
  of their own, Forward goes forward, and Back closes an open photo or the folder
  picker first. A reload keeps your place and the way back.
- **The viewer walks the whole library**, not only the photos loaded so far.
- After a jump to a month, **Newer photos** loads what is above it. Select all on
  a month takes the whole month.
- **Tag** is on the selection bar. The map can be dragged and pinched by touch.
- The buttons of the folder picker can be used from the keyboard.
- Counts read as words: "1 file", "12 copies".
- The sample library has a bracket inside the library, so Thin brackets has
  something to show.
- A backup also holds the Wording edits, Hijri month starts and window setting.

### Fixed

Photos, albums and places:

- Keep as an album keeps what the open Filters panel says, and Enter no longer
  asks for the name twice.
- A card on Albums, People and Places counts what it opens.
- Geotag opened from a photo gets its folder. A selection is still there after
  Back. A new screen opens at its top.
- The folder table on Home has the full width of a phone.

Files:

- Sort into folders takes a window of 0 hours as none, moves `a.JPG.xmp` with its
  photo, and refuses a pattern that begins in a pile.
- Power rename can swap two names. Undo puts back folders inside folders.
- File explorer: a move onto the same folder changes nothing, the library itself
  cannot be renamed or deleted, and names the app would hide are refused.
- Separate RAWs with Copy, and File developed with Keep exports, make one copy
  however often they run. Undo of File developed unmarks the photo.
- A stopped or failed run no longer says everything was done.

Review and Maintain:

- Cull leaves a photo you rated after the list was made. A bracket is kept or
  culled whole.
- Find duplicates moves an exact copy that has a re-saved version beside it, says
  when only the copy is rated, and leaves empty files alone.
- Clean up counts nothing as freed until it leaves the Recycle Bin.
- Library, Storage and Compare count the same photos as Search.
- Put a run back says when it is partial, and shows From and To the right way.

Metadata:

- Sidecars in UTF-16, Latin-1 or with single quotes survive an edit.
- Fix the clock keeps the order of a burst, and moves the XMP dates too.
- Pin reads more kinds of map link. Import timeline survives one odd entry.
- A photo rejected in Lightroom says so in the viewer.

Server, flows and settings:

- A flow keeps its interval over a restart, two tabs cannot save over each other,
  and pairs such as Cull and Thin brackets are no longer called a loop.
- A run cut off by a restart is in History.
- File explorer and the viewer wait for a run that is writing in the same folder.
- One wrong value in a settings file no longer stops the app.
- Sign out everywhere needs you to be signed in. A password changed on the
  command line counts at once.

## 4.0.5 - 2026-12-22

Every remaining high bug of the December audit.

### Changed

- **The search box in Photos finds words anywhere**: file name, folders, camera,
  lens, tags and place. "canon cape town" works. Search has the same, as Words.
- **Renaming a photo renames its RAW, preview and sidecars**, and a folder takes
  the same folder in the other trees. File explorer, the viewer and Power rename
  all do it, and Undo puts every one back.
- Clean up can empty `_BeforeRetime`, the originals Fix the clock keeps. Off by
  default.
- Emptying Exposure's or Find blurry's tag box makes a report, as the help said.

### Fixed

Files:

- **A JPEG and a RAW side by side share one sidecar.** Moving, culling or deleting
  one took it from the other. The one that stays now keeps it.
- **A RAW is no longer moved on its file name alone.** Cull, Thin brackets, Find
  blurry, Re-mirror and File developed list it instead. A RAW that two photos
  share stays while one of them does.
- Videos and previews moved to their place bring their sidecar.
- Sort into folders brings the preview of a photo ending in `.JPG`, and puts the
  RAWs of an Inbox outside the library where the photo went.
- A move refused half way leaves no copy behind.
- File developed refuses an exports folder that holds the library.

Metadata:

- **Removing the location removes it everywhere**, from the photo's own XMP too.
  Geotag and Pin see a location held only there, or in the sidecar.
- Removing the last tag, or adding a tag of one character, wrote a garbage tag.
- An empty or unusual sidecar is written or refused, never "saved" for nothing. A
  full disk no longer cuts one short.
- Two edits to one photo at the same moment both count.
- Apply label leaves the colour a RAW or preview has, unless Replace is on.
- Copy ratings works on a photo whose sidecar already holds a rating.

Time and place:

- **Fix the clock, stopped half way, can be finished.** Running it again moved the
  first photos twice. Its kept originals are never written over.
- Geotag places photos taken during a long stay, and across the 180th meridian.
  Import your timeline again for the long stays.
- An iPhone Timeline export can be imported. An old Takeout is called by its name.
- A HEIC whose clock was fixed is placed by the new time.

Everywhere else:

- **Undo can be seen and pressed** over an open photo and on a scrolled page.
- **An emptied box on Setup or Colour meanings stays empty.**
- **Automation shows in the list of runs**, can be stopped, and waits its turn. It
  ran where nothing else could see it.
- Automation runs only the flow it showed you, as it was then.
- A damaged password file locks the app instead of opening it.
- "Taken on or before 2022" means all of 2022.
- Library and Storage count the RAWs, previews and videos as they are now.
- History says when a pile was deleted for good.

## 4.0.4 - 2026-12-22

What one screen does now shows on the others.

### Fixed

- **A star, colour, tag, rename, delete or Undo shows in Photos at once**, on
  the photo, in the side panel, in filters, albums and counts. It took up to six
  minutes, and a photo then moved kept its old stars for good.
- Photos catches up after any run without being left and reopened. It keeps
  your scroll position and your selection.
- **A person, a place or a filter shows the whole library**, not the last folder
  Photos stood in. A folder on Home opens that folder, with all below it.
- Search in one folder, then Show in Photos, stays in that folder.
- Filters and the search box now work inside an album. The Filters panel keeps
  what it has no box for, such as a place, and shows it as a chip.
- Editing an album made from a place keeps the place. Search a folder instead
  takes the album and the search text with it.
- A kept search or album of unrated photos is no longer kept as every photo.
- **A selection in several folders** sent to a tool that takes one says which
  one it has, and offers the others.
- **Typing in Tags no longer rates or deletes the photo.** On a phone, the menu
  in the viewer no longer sits under the stars.
- Home's Latest opens the photo you pressed.
- Back to a tool finds its form and its list as you left them.
- **A flow with Sort into folders or Tag photos now runs.** A step with folders
  of its own watches those. A step with none says where to choose one.

## 4.0.3 - 2026-12-22

No more ways to lose something, a sample library worth learning on, and a limit
on which folders the app may touch.

### Changed

- **The sample library is big enough to learn on, and its photos are of
  things.** About 400 photos over seven years of trips, each one a drawing you
  can name (a lighthouse, a camel, a birthday cake) with tags, stars, colour
  labels, places and three people. It was 32 coloured gradients. The old size
  is still there: Sample size, Small.

### Fixed

- **Removing the sample library deleted everything in its folder**, your own
  photos included, while saying nothing of yours was in it. It now deletes only
  the files the sample made and lists what it leaves. It is also only built in
  a new or empty folder.
- The sample shows up once it is built: Point Setup at it starts on. It has a
  Recycle Bin of its own, so deleting can be practised too.
- Building the sample a second time with Point Setup at it on no longer
  forgets where your own folders were.

Ways to lose something, found by the audit in `docs/AUDIT.md`:

- **Clean up** deleted photos culled a minute ago when an age was set, because it
  read each photo's own date. It also went into skipped folders, and deleted
  files that arrived after the list was made.
- **Send to develop** deleted anything in the develop tree it did not expect:
  finished edits, notes, the last copy of a photo. It now removes only an
  unchanged copy it sent, whose original is still there.
- **Make previews** wiped ratings made on a preview when it was remade.
- **Sort into folders and File explorer** could give one photo's rating and RAW
  file to another photo of the same name. A shot now takes one number.
- **Find duplicates** put a real photo aside and kept a link to it.
- **New .xmp files could not be read by other programs.** Ratings, colours,
  places and dates are now where Lightroom and others look. A value with & or
  quotes in it reads back as typed.
- **The command line** read `--recycle Y` as no and `--older_than 30d` as no
  limit. A value or word it cannot read now stops it, and `setup --apply` saves.
- **Settings** saved twice at the same moment could be lost whole. A damaged
  settings or flows file is now kept and mentioned, not replaced in silence.
- The **Also allowed** box on Setup was never saved.

### Added

- **Repair sidecars**, under Maintain: repairs .xmp files made before this
  release, so other programs can read them. Run it once.

### Changed: which folders the app may touch

- Without `ALLOWED_ROOTS`, every copy is now limited to the folders in Setup and
  Also allowed, not only on a PC. The command line and flows obey the same limit.
  A scheduled command that uses another folder needs it added once:
  `setup --also_allowed <folder> --apply`. `ALLOWED_ROOTS=/` allows everything.

## 4.0.2 - 2026-12-22

### Changed

- **The app is called Gallery Manager.** It was Photo Manager. The name
  changes on the page, the sign-in screen, the tray and the shortcuts, as it
  does in the Android app (1.3.1). Settings, folders and addresses stay where
  they are. A shortcut with the old name is replaced when a new one is made.

## 4.0.1 - 2026-12-22

First-time setup, on Windows and on the NAS, and a new icon.

### Added

- **Get started**, the screen a new install opens on: choose the photo folder
  (required), set a password (recommended), connect a phone (optional), and a
  list of what can wait. It suggests a folder that looks like a photo library.
- Setup marks **Library** as required and says that nothing else is.

### Changed

- **A new app icon**: one photo drawn up between two folders.
- **Checklist** calls a part that was never set up "Optional", not "Worth a
  look", so what is left as a warning is one.
- **The NAS compose file has one line to edit**, down from two that had to
  match, and one port number, down from two. A path that does not exist now
  stops the project and is named.
- **Install.bat** finds Python when it is not on the PATH, and says so when the
  Python it finds is too old.

### Fixed

- **The phone app can find the NAS.** "Find on this network" never reached a
  container with a mapped port; the compose file now uses the NAS's own network.
  An installed NAS needs the new compose file for this.
- A container no longer introduces itself to a phone by its Docker id.

## 4.0.0 - 2026-10-21

A new look: the page is printed like an exhibition catalogue, with the
photographs leading. Nothing was removed; every tool, option and setting is
where it was, and the look before this one is still under Appearance.

### Changed

- **Black stock by default, white stock in the light.** Hairline rules
  instead of shadows and boxes, square corners on everything (chips and
  filters included: a filter that is on fills with ink), and the primary
  button printed in the page's own ink (bone on black, black on white). In
  the light the ground and the cards are the same white, told apart by their
  hairlines. The header and the phone's bottom bar are solid, so words
  scrolling under them no longer show through. A browser that has never
  chosen opens dark; Auto, Light and Dark are all still on the theme button.
- **One typeface, one scale.** Archivo, served by the app itself (no internet
  needed), on eight sizes: 12, 13, 14, 16, 20, 28, 40 and 64 pixels. Counts
  line up in columns.
- **Five section inks.** Each group of tools (Organize, Metadata, Review,
  Develop, Maintain and Settings) keeps its colour, now strong enough to read
  as text on both stocks. A tool's page opens under a band of its group's ink,
  the step you are on is ruled in it, and the rail marks each group with it.
- **Home opens on the photos.** The newest photos hang as plates, the newest
  one twice the size and six round it in two whole rows, each with a label
  naming its folder, file and day on lines of their own. The four figures
  follow as a ruled row of large numbers in ink, then the dashboard. On a
  phone the plates are one row you swipe along.
- **Check the list leads with the decision.** What a run found and what it
  would do are printed on the page under rules of ink rather than in boxes.
  The approval prints the operation as one line, "Move 412 files" with the
  count at 64 pixels, then the facts in ruled columns, then the button that
  names what it will do.
- **Tools is a contents page.** Each group opens under a band of its ink and
  a large title, and its tools are ruled entries under it, without boxes or
  tinted squares round the icons.
- **The four steps** are a ruled row whose rule fills in as a run moves on,
  with all four labels kept on a phone.
- **Tools and Settings have more room:** wider gaps between groups, roomier
  entries and taller controls.
- **Drawn marks.** Closing crosses, the viewer's arrows and the fold and sort
  arrows are drawn from the app's icon set instead of typed characters, which
  each font drew at its own size.
- **Motion.** A screen slides in from the side you are going to, and back the
  other way; the newest photos arrive a beat apart; the count on the list
  settles into place. All of it is off for anybody whose machine asks for less
  motion.
- **The viewer's side panel is always dark,** like the stage beside it.
- **The sign-in page** wears the same look and follows the theme you chose.
- The old look is the **Original** theme with the **Blue** accent, under
  Appearance. The new default accent is **Ink**.

### Accessibility

- A live region reads out a list as it arrives ("Nothing has been written
  yet. Move 412 files"), a run's result, and every toast. A toast with Undo
  stays six seconds rather than two and a half.
- A **Skip to the page** link is the first thing the keyboard reaches.
- On a phone, the header buttons, filter chips, rail rows, fold rows and the
  buttons that run something are at least 44 pixels tall; the help bubble is
  larger and answers a 44-pixel tap.
- Fixed contrast: the lit rail row (was 3.9:1), the switched-off chart legend
  (was 2.6:1, now struck through instead of faded), the sign-in button in the
  dark (was 2.4:1), and the browser's own placeholder text.
- The Guide's title is a level 2 heading, so the page's headings no longer
  skip a level.

### Tests

- `test_design.TheCatalogue`: every font size is on the scale, the typeface is
  the app's own, each section ink reads at 4.5:1 on both stocks, Ink is the
  default accent and the Original look is kept, nothing is striped down its
  side, the new motion stops under reduced motion, and the live region and
  skip link are in place.
- `test_server.TheTypeface`: the font is served before the login gate, an
  unknown font is not found, and the page, sign-in page and service worker all
  ask for it.
- `test_page_behaviour`: a tool carries its group's ink and its list is read
  into the live region; nothing slides under reduced motion.

## 3.15.0 - 2026-10-19

Each tool opens on a page of its own, with the rest of its group beside it.

### Changed

- **No tab row on a tool.** Sort into folders no longer carries Place names
  as a tab, Cull by rating no longer carries five more, and so on. Every tool
  is its own page.
- **The group, down the right.** Beside the form is the group the tool is
  in (Organize, Metadata, Review, Develop, Maintain, Automation or
  Settings) with every tool in it and the open one lit. It is read from the
  same arrangement as All tools and the rail, so a tool moved to another
  group on All tools is listed with its new group. The heading opens that
  group on All tools.
- Below 1060 pixels wide, and on a phone, the list goes under the form.
- The NAS pair stays one line beside Setup, with Reindex and Permissions
  under it while you are in one. Put a run back and Clear the history, which
  are in no group, are listed under History on History's page.

### Tests

- `test_page_behaviour` checks that no tool draws a tab row, that the list is
  the tool's group with it lit, and that it follows an arrangement saved on
  All tools. The tests that drove the old tab row drive the list instead.
  `test_web.OnePagePerTool` holds the same in the source.

## 3.14.2 - 2026-10-19

The audit's glossary table, applied everywhere a person reads. 3.14.0 applied
it to the tools' names and option text, which is what the test checked; the
rest kept the old words.

### Changed

- **Plan notes, rows and results** say photo, RAW file, video, tool and move
  aside instead of photograph, picture, negative, clip, feature, task and put
  aside: about 270 strings across 60 files, with the tests that quoted them.
- **The page's own text** that still said photograph, picture, clip,
  negative, shot details, marks, plan or go ahead now says it in the table's
  words, and 43 of those sentences moved into `page/strings.json`, so Setup >
  Wording can edit them. The video badge on a tile says "video", the menu
  button is "Tools", the viewer's exposure button is "Exposure details" (and
  its Setup key), and the grid view is "As thumbnails".
- **A few tool texts**: Thin brackets moves the spares aside, Unpair takes
  RAWs out of the library folders, the Guide's cull page says blurry photos,
  and the Library's help says columns.

### Tests

- `core/wording.BANNED` is now the whole "do not use" column of the table,
  and `tests/test_wording.TheGlossaryEverywhere` holds it against every string
  the Python can print (app, core, Windows, NAS, doctor) and every piece of
  text the page's scripts and HTML show, not only the option text.

## 3.14.1 - 2026-10-18

- The Cameras tile on Home said 6 for any library with more than six cameras.
  It counted the overview's short list of the six biggest; it now counts the
  camera chart's own rows, so the tile and the chart beside it agree.
- The same tile on the Library tab counted "not said" as one more camera. It
  leaves it out now, as the Years tile already did. Both use one count,
  `Counted.named()` in `core/stats.py`.

## 3.14.0 - 2026-10-18

The third audit (`audit/AUDIT-2026-10-17.md`), fixed in five phases and
merged as one release: data safety, security and the fence, the index and
the tools, the page, and the wording, with a Setup > Wording editor to
change any of it in place. Each phase was a pull request of its own
(#30, #32, #29, #35, and #28 to #42 for the wording); their notes follow.

### Phase 1: data safety

Data safety: nothing near a share root is removed that should not be, and
every move can be put back from History.

#### Fixed

- **Tidying no longer removes the share's Recycle Bin.** After a run emptied
  a folder, the tidy-up walked upward with no stopping point and counted
  `#recycle` and `@eaDir` as litter, so a folder near the share root holding
  only those was removed with everything in the bin. It now stops at the
  folder the task was run on and at every Setup tree, a folder holding the
  Recycle Bin or `@eaDir` is never empty, and only litter files such as
  `Thumbs.db` are removed. Clean up no longer walks into either.
- **Clean up says when it deletes.** With *Use the recycle bin* ticked, a
  tree on a share without a bin is refused and named, instead of deleted
  outright while the plan said "the recycle bin". Each row says where it
  goes.
- **Put it back works for the file manager, the viewer and Power rename.**
  Their moves, deletes and renames now reach History with the files they
  moved. File developed and Separate RAWs record theirs too.
- **A delete that cannot finish moves nothing.** A photo whose RAW is on a
  share with no Recycle Bin is refused before anything moves; a delete that
  fails part-way still records what it had moved. The viewer says which
  copies it left because their share has no bin.
- **Renaming never writes over a sidecar.** Renaming a photo to a name whose
  `.xmp` already exists is refused. Power rename now renames a picked
  file's sidecar and updates the index.
- **Moving a folder in the file manager moves its RAW and previews folders**,
  as renaming and Delete folder already did.
- **Send to develop takes back only what it was asked about.** A run on one
  shoot, or one colour, used to take every other shoot and colour off the
  tablet.
- **Lightroom's ratings and packets are kept.** The rating in a JPEG's own
  XMP packet is read, and writing a rating updates it too. A packet behind a
  large ICC profile is found instead of being replaced by a new one, and
  adding or removing a tag keeps the keywords already inside the photo. Each
  JPEG is read once more so ratings and tags made in Lightroom show up.

### Phase 2: security and the fence

Security and the fence, from the third audit (phase 2).

#### Added

- **Also allowed** in Setup, on a PC only. A PC program now reaches the
  folders chosen in Setup and nothing else on the disk; a folder added here
  is let in too, for a GeoNames download or a folder to export into.
- `PM_HOSTS` and `PM_TRUSTED_PROXY`, for a NAS behind a reverse proxy
  (nas/README.md).

#### Fixed

- **A page on another website can no longer drive the app.** A change whose
  browser says it came from somewhere else is refused, and with no password
  so is one sent under a name nobody here chose.
- **Wrong passwords sent by a script count.** HTTP Basic goes through the
  same lockout as the sign-in page, and behind a trusted proxy each phone is
  counted on its own instead of the proxy locking everybody out.
- **The PC no longer serves the whole disk to the Wi-Fi.** Downloads, file
  lists, "is it there" and every folder or file box are fenced to Setup's
  folders. Setup's folder boxes can be changed from the PC itself, or from
  another device once a password is set.
- A folder box with a comma in it, a file box (Reference photo, Backup to
  restore, the GeoNames files) and New folder with no folder chosen can no
  longer reach past the fence. The folder picker lists file names only inside
  it.
- An album or dashboard arrangement with an apostrophe in its name opens
  again, and a name can no longer run as script on the page.
- A password with a slash in it is no longer written to the run log.
- A file named in Arabic, Chinese or with an emoji downloads instead of
  failing silently.
- A password, or a name, outside plain ASCII works over HTTP Basic and in
  `PM_PASSWORD`; it used to be an error on every try.

### Phase 3: the index and the tools

The index and the tools, from the third audit (phase 3).

#### Fixed

- **Clips have a capture time in the index.** Videos were all "undated" on
  Home and sorted by file time. The index now reads a clip's own header (as
  Separate video does), then ffprobe when it is installed, then the file's
  time.
- **Photographs added outside the app are found.** A card copied over SMB or
  a phone backup now shows up within five minutes without running a task.
- **A rating changed in place shows on the Library tab**, and a move made in
  the explorer while the index is reading keeps the index marked stale.
- **The command line refuses what it does not understand.** A misspelt
  option, or `automation --which` naming a flow that does not exist, now
  exits with status 2 and runs nothing, instead of running on Setup's
  defaults or the first flow. `--list` and `--help` exit with status 0.
- **Re-mirror video** files by year, month and day when asked, and leaves
  emptied folders when Tidy is off.
- **The confirmation button counts the right thing**: photographs, frames,
  copies or steps rather than every file row. Blur's tag mode says Tag.
  Send to develop says Copy, Take back or both.
- **Find duplicates** checks the RAW tree on its own and builds `_Duplicates`
  at the top of the tree, not inside the folder scanned.
- **Fix the clock** accepts a reference photo picked as a whole path.
- **Stop on Automation** stops the pass, not only the bar.
- **NAS**: a scheduled `docker exec ... app.cli previews --apply` finds
  Pillow, and phones that find the app are sent to the mapped port.
- **Windows**: Install.bat no longer runs its install block twice.
- The top-level README is this project's own.

### Phase 4: the page

The page keeps its promises: phase 4 of the third audit (`AUDIT-2026-10-17.md`,
PG1, PG2, PG4 to PG14, PG15, PG17 to PG19, PG21, PG22, UI1, UI4, UI6, UI8 to
UI12, UI14, UI16).

#### Fixed

- **Deleting a selection offers Undo.** The dialog said so and the toast had
  nothing to press; it now puts the files back. It no longer says "NAS" on a
  PC, and says that nothing is deleted where there is no Recycle Bin.
- **A help bubble opens with one tap.** The selection bar bound the bubble's
  listeners again on every redraw, so after an even number of redraws a tap
  opened and shut it at once.
- **The newest search wins.** Typing while the last answer was on its way
  dropped the new text; now every ask is numbered and only the newest draws.
- **Screens that cannot reach the app say so.** Photos, Places, Albums and
  People showed "Reading..." for ever; they show "Could not reach the app"
  with Try again, as Home does.
- **Home's Re-read library button shows its own "Reading...".** It changed
  the rail's button instead, or "Open Setup" on a new install.
- **Back works after opening a tool from the header, a job row, the guide or
  a notification**, and the page's Back arrow and the browser's Back are one
  history: pressing one no longer leaves entries for the other to do nothing
  with.
- **No browser pop-ups.** Keep as an album, Forget album and Remove flow ask
  in the app's own dialog (an installed iOS app suppressed the old prompt).
- **Keyboard and screen readers.** The viewer and dialogs keep Tab inside and
  give focus back when they close; the Keys card closes with Escape and its
  Close sits at the top; a pinned tool's cross is a real button that Tab
  reaches; grid tiles say their name, stars and colour; menus no longer claim
  to be a `menu` they are not.
- **The offline copy is always the app**, never the sign-in page; Reload no
  longer keeps a copy per press, thumbnails are capped and cleared when the
  pictures change.
- **One way of saying things.** Counts say "1 photograph" and "12
  photographs", not "photograph(s)" (Home said "1 minutes ago"); times are
  "17 Oct 20:24" everywhere; the Country and Near town notes sit under their
  labels.

#### Changed

- **More settings (N).** Setup's "More" and every other form's "Advanced · N
  settings" are one fold, and group headings are in sentence case.
- **Primary buttons in dark mode have dark text** on the light accent (white
  was 2.6:1); the light Teal, Green and Amber accents are a shade deeper so
  white text on them passes 4.5:1.
- **One set of label colours, one chip shape, one breakpoint (860px).** The
  Flows pill has a chevron because it opens Automation. Unused markup and
  styles (`library/shell.html`, `#detail`, `.backbar`, `.btnlink`,
  `.fmgroup`, `body.installed`) are gone.

### Phase 5: one name for each tool and each button

One name for each tool and each button, wherever it appears (audit UI2, UI3,
UI13, PG16).

#### Changed

- **A tool has one name.** The rail used to call nine tools something other
  than the Tools cards, History and search did. Each now has one name: Find
  brackets, Clear the history, Geotag, Rating & tags, Storage, Fix the clock,
  Clean-up status (was "What can be cleaned up"), Location timeline, Power
  rename and Put a run back. A tab only shortens its title (File explorer is
  Explorer in the rail).
- **"Tool", not "feature".** The Tools search box, History's and Clear the
  history's tool pickers, the flow messages and the Guide say "tool".
- **File explorer is File explorer.** The Guide said "Files", the buttons "Open
  the explorer" and "Show in the file explorer".
- **Re-read library is one button.** Home and the rail draw it from one
  function, and the copy you press is the one that says "Reading...". People's
  two buttons for the same thing both say "Tag a folder".

### Phase 5: the Setup > Wording editor (WD1)

The wording of every tool can be edited inside the app (audit WD1).

#### Added

- **Setup > Wording.** Turn on Setup > Developer mode (or set
  `PM_DEVELOPER=1`) and a Wording tab appears under Setup. Pick a tool and
  every piece of its text is a box: title, tab, summary, each option's label
  and help, each choice and each group heading. A box saves when you leave
  it, and the tool's own form says the new words at once. Each card counts
  words or sentences and warns about what the style guide warns about
  (dashes as full stops, capitals for emphasis, long sentences, words the
  glossary replaces). A label of five words is refused, as the tests refuse
  it. Reset to shipped puts one box back; Reset everything puts them all back.
- **Download and upload wording.json.** The download is every edit with the
  text it replaces and the file and line it belongs on. Upload merges a file
  back in, or replaces your edits with it.
- **tools/merge_wording.py** writes a downloaded file into the source,
  checks each line still says what the export says it replaced, and loads
  the app again to prove every merged line now ships.
- `python -m app.cli wording` lists what has been edited; `--help` for any
  tool reads the edited text.

### Phase 5: Organize tools (WD2)

The approved rewrites for the Organize tools are in the source (audit WD2,
first family).

#### Changed

- **Organize wording.** Sort by date, Places, Unpair, Mirror RAWs, Videos,
  Mirror videos, File explorer and Power rename say what each option does in
  the approved words: labels of four words at most, help that opens with what
  the box is for and states its range and default, choices named for what
  they do, and group headings such as "Companion folders". The shared
  "Folders to skip" help now says Setup's list is always left out as well.
- Power rename's plan and table call the depth "Levels to list" and the start
  "Start at level", as its form does. The explorer's View menu says "RAW files
  follow", as the option does.

### Phase 5: Metadata tools (WD2, TK13)

The approved rewrites for the Metadata tools are in the source (audit WD2),
and Geotag and Pin stop promising a copy they do not keep (TK13).

#### Changed

- **Metadata wording.** Geotag, Location timeline, Fix the clock, Import
  Google Timeline, Pin a place by hand, Strip location, Rating & tags, Apply
  label and Tag photos read in the approved words. "Clock fast by (minutes)" fits in four
  words, so the one long label the tests allowed is gone.
- Plan figures follow their options: Apply label says "Colour label" and
  "Photos to mark"; Location timeline counts "From your photos".

#### Fixed

- **Geotag and Pin said the un-located original was kept aside** even though
  Keep originals is off by default and nothing was kept. The confirmation now
  says Strip location takes the location out again, and only says the copy in
  _NoLocation is the undo when Keep originals is on for that run.

### Phase 5: Review tools (WD2, TK12, TK14)

The approved rewrites for the Review tools are in the source (audit WD2), with
the two findings they flagged fixed in the code (TK12, TK14).

#### Changed

- **Review wording.** Library, Search, Compare, Find brackets, Check exposure,
  Thin brackets, Cull by rating, Find blurry and Find duplicates read in the
  approved words. Library's "Trees from Setup" help says it only changes what
  is compared, since Library writes nothing.
- Compare's plan names its axes "Rows" and "Columns", and Find blurry's last
  column "What to do", as their options do.
- Enter in Tools > Find a tool opens the tool whose name holds the word before
  one that only mentions it ("cull" opens Cull by rating, not Thin brackets).

#### Fixed

- **Check exposure had its own "Folders to skip" box** under Tags, a second
  name for the box every other tool calls "Skip these folders". It now has the
  shared one, which also says Setup's list is always left out (TK12).
- **Thin brackets' "Include probable sets" did nothing** unless Setup > Include
  hand-bracketed was on too, because only Setup reached the bracket finder.
  The box now asks for probable sets itself (TK14).

### Phase 5: Develop tools (WD2)

The approved rewrites for the Develop tools are in the source (audit WD2).

#### Changed

- **Develop wording.** Make previews, Re-mirror previews, Send to develop and
  File developed read in the approved words. The preview sizes are named
  "Small: 1280 px, quality 80" and so on, in Make previews and Setup alike;
  Send to develop's thresholds are "Send RAW from (stars)" and "Send JPEG from
  (stars)", grouped under "What to send", "Colour labels" and "Trees".
- The note under a folder box says "2022/Spain: the RAW tree and the previews
  tree followed to the same place", now that the tree labels are names
  without "The" in front.

### Phase 5: Maintain tools (WD2)

The approved rewrites for the Maintain tools are in the source (audit WD2).

#### Changed

- **Maintain wording.** Storage, Clean-up status, Clean up, Delete folder,
  History, Put a run back and Clear the history read in the approved words.
  Clean up names its piles "Culled photos (_Culled)", "Duplicate copies
  (_Duplicates)" and "Originals (_NoLocation)".
- Clean-up status calls the piles by the same names as Clean up, and counts
  "Photos in them".

### Phase 5: Automation tools (WD2)

The approved rewrites for the Automation tools are in the source (audit WD2).

#### Changed

- **Automation wording.** Automation, Flows and Automation runs read in the
  approved words. Automation runs offers "Passes that did something" or
  "Every pass", and "Passes to show".

### Phase 5: Setup and the settings screens (WD2)

The approved rewrites for Setup and the other settings screens are in the
source (audit WD2, last family of tool text).

#### Changed

- **Settings wording.** Setup, Checklist, Permissions check, Reindex, Colour
  meanings, Camera names, Chart bands, Password, Backup and Sample library
  read in the approved words. Setup's groups are "Trees", "Skipped folders",
  "Network" and "Viewer keys"; each colour on Colour meanings has "Meaning",
  "Extra tags", "Develop subfolder" and "Send the RAW file". Setup's copies of
  the develop and filing settings use the same names and choices as Send to
  develop and File developed.
- Setup > Include hand-bracketed says Thin brackets can also find
  hand-bracketed sets with its own box (TK14 in 3.13.3).
- Every option of every tool now has help.
- The NAS and Windows guides, DESIGN.md and ROADMAP.md use the new names
  (Setup > Network, Library, RAW tree, Previews tree, Destination folder).

#### Fixed

- **tools/merge_wording.py** no longer writes one key's text into a line of
  source that several keys share (Colour meanings declares all five colours in
  one loop). It leaves the line and names every key on it, so it is edited by
  hand.

### Phase 5: the style guide as a test

The style guide the rewrites were written to is now a test (audit 10.7).

#### Changed

- **tests/test_wording.py holds every piece of tool text to the style guide**:
  every option has help; no title, tab, line, summary, label, help, choice or
  group heading uses a dash as a full stop, capitals for emphasis, a sentence
  over 25 words, a semicolon or a word the glossary replaced; every number box
  names its unit in the label or the help. The rules are the ones Setup >
  Wording already warns about, in `core/wording.py`, which now knows a few
  more names (IPTC, DLNA, VPN, QGIS, LUMIX) and that "Task Scheduler" and "a
  negative number" are not banned words.
- The one-line descriptions on the Tools cards follow the glossary too
  ("photos", "videos", no dashes). Three helps that ran over 25 words in one
  sentence are split.

### Phase 5: page text and the Guide in the editor (WD2, part 2)

The page's own words and the Guide can be edited on Setup > Wording too
(audit WD2, the STRINGS table, phase 2 of the editor).

#### Added

- **app/web/page/strings.json**: the toasts, dialogs, counts and badges the
  page used to write inline, about a hundred of them, in one table. The script
  reads it as `S` and counts with `say()`, which picks "1 file" or "3 files"
  instead of "3 file(s)" and writes numbers the reader's way ("1,000").
- **Setup > Wording lists "Page text" and "Guide"** after the tools. Their
  edits reach the page as it is served (`app/pagetext.py`), the export names
  the line in strings.json or app/page.py, and `tools/merge_wording.py` writes
  them back like any other.

#### Changed

- The Guide is rewritten to the style guide: no capitals for emphasis, no
  dashes or semicolons, "photo", "RAW file" and "video" as the glossary says.
- The Photos and album filters use the names Search uses for the same facts
  ("Taken on or after", "City or town", "Which files", "Missing fact").

## 3.12.1 - 2026-10-14

The Library tool follows a new library too.

### Fixed

- **A tool no longer opens on the old library after Setup changes it.** The
  Library tool (and any other) could still say "last used" beside the
  library you had moved away from. Older versions remembered running a tool
  on Setup's own library as your pick, and a pick like that could outlive
  the library moving. Each remembered folder now carries
  what Setup said when you picked it and is checked against what Setup says
  now, however the settings were changed. A folder of the old library falls
  back to Setup's; a folder you picked outside the library, such as an
  Inbox, stays. A folder remembered by 3.12.0 or earlier is only used if it
  is inside today's library; pick it once more and it is remembered
  properly.

## 3.12.0 - 2026-10-12

A search of thousands lists every one of them, and the explorer keeps up.
Two things went, by request: the Lately list in the rail, and Install as an
app.

### Fixed

- **"Send these to Files" keeps what you searched for.** Opening the Files
  tab starts a read of the library folder, and the matches used to land on
  top of it without claiming the pane - so on a big library the folder came
  back a second later and replaced them with every photograph. The set now
  claims the pane the way a folder read does, and a late folder answer is
  thrown away.
- **Re-read library reads it again.** The button asked for the ordinary pass,
  which on an unchanged library opens nothing and finishes in a second looking
  as if it never ran - and while the minute's own pass was running it was
  refused and did nothing. It now asks for the deep pass (every file opened
  again), and a pass already running is stopped to make room for it.

- **Search counts every match.** "Found 5,000" for a chart row that said
  6,000 was the cap on what Search kept, said as if it were the answer. The
  count is now every match; what is kept and listed goes up to 20,000, and a
  note says when a search went past that.
- **Search lists what it found.** Before, the first 400 matches were listed
  and the rest only counted. Now every kept match goes to the page.
- **A chart on Home searches what Home counted.** Home counts the library and
  the video tree together; pressing a row used to search the library alone, so
  the search came up short by the clips.

### Changed

- **Long tables are drawn 500 rows at a time.** Any plan's table draws the
  first 500 rows, with *Show the next 500* and *Show all* under it. The count
  in the heading, the confirmation and the sort are always the whole list.
- **The file explorer draws 400 rows at a time.** A listing of thousands -
  what *Send these to Files* hands over - draws the first 400, in list or grid
  view, and draws the next 400 as you reach the bottom or press for them. The
  counts, *Select everything* and the viewer still work on the whole listing.
  Before, every pick redrew every row, which is what made the page sluggish.
- **The found card holds its paths once** instead of writing all of them into
  its two buttons.
- **Files takes as many paths as a search keeps** (20,000, was 5,000).

### Removed

- **Install as an app.** The rail's button, the install prompt and the web
  manifest behind them. The page still works on a phone as a page; the
  service worker that keeps the shell and thumbnails stays.
- **Lately.** The list of the features you opened lately, under the pinned
  ones in the rail. Nothing notes what was opened any more.
## 3.11.2 - 2026-10-12

Separate video and Re-mirror video say what they are doing.

### Fixed

- **Separate video with "File by shoot" finishes.** To know which shoot a clip
  was taken among, it read the capture time of every photograph in the
  library, opening each one on the first run. Over a network share that took
  long enough that it looked as if it never finished, while the same run
  without "File by shoot" was quick. It now takes those times from the index,
  which already holds them, and reads the photographs only for a library the
  index has not read yet. Re-mirror video asks the same question and gets the
  same answer.
- **Separate video no longer looks stuck while it moves big clips.** When the
  video tree is on another drive from the library (on Windows, a library on
  one share and the video tree on another), each clip is copied through the
  PC, and a few gigabytes took minutes with the bar at "0 of N" and no name
  under it. Each clip is now named before it moves, the line under the bar
  counts the gigabytes as it copies, and Stop works part-way through a clip:
  the clip stays where it was and no half copy is left. A clip that cannot be
  removed after copying (open in another program) is not left in two places.
  Re-mirror video moves through the same code.
- **Looking says it is listing the library.** Before the first count there was
  an empty bar that only said "reading"; it now says which folder is being
  listed.
- **Re-mirror video says where the clips are when its tree is empty.** It only
  rearranges clips already in the video tree, so with every clip still in the
  library it found nothing to do and said only that. It now says how many
  clips are still in the library and that Separate video moves them out.
- **The page says when the app stops answering.** A run whose progress could
  not be read retried in silence for ever; after a few seconds the card now
  says the app is not answering.

## 3.11.1 - 2026-10-12

Changing the library reaches everything now.

### Fixed

- **Search no longer opens on the old library after Setup changes it.**
  Running Search (or any tab) on the library as the box opened was
  remembered as "the folder you last worked in", and a remembered folder
  wins over Setup, so the old library came back even after a reload. Setup's
  own value is not remembered any more, and when a tree in Setup moves, the
  folders remembered inside the old one are forgotten with it. A folder
  remembered from somewhere else stays. One left over from before this
  release goes the first time you run that tab on the new library.
- **A tab you had already opened follows a new library.** Change the library
  in Setup and Search, Cull and every other tab with a library box opened on
  the new one only if you had not visited them yet; one you had came back
  with the old folder still in its box, so Search went on searching the old
  library. A box follows Setup whenever it still holds what Setup used to
  say. A folder you typed into a form yourself stays as you typed it, and
  the old result on that tab is cleared, because it was about the old folder.
- **A change made anywhere reaches the open page.** The sample library
  pointing Setup at itself (and handing your folders back), the command line
  or another browser changed the settings without this page knowing until a
  reload. The page now notices within a few seconds and follows, including
  the viewer keys and quick tags.
- **Photos shows the new library straight away.** The index waited up to a
  minute to notice the library had moved, and the old library's photographs
  stayed in Photos, Home, Places and the counts until the new one had been
  read all the way through. They leave the moment Setup is saved, and the new
  library is read at once. A pass still reading the old library is stopped.
- **No library means an empty index.** Clearing the library in Setup (or
  removing the sample library when you had none of your own) left the last
  library on show for good. A library that is set but not mounted this
  minute keeps its index, so a share that drops out is not read again from
  scratch.
- **Home's folder board and the camera and place menus keep up.** They were
  read once per visit and kept, so they went on listing what was there when
  the page opened. They are read again whenever the index changes.

## 3.11.0 - 2026-10-12

HEIC photographs, the format every iPhone saves in, are read like JPEGs.

### New

- **HEIC and HEIF files have a date, a camera and a place.** The capture
  time, timezone, camera, lens, exposure and GPS position are read from
  inside the file, so a phone's photographs sort by date, show on the map,
  pair with their brackets and count as dated and located on the dashboard.
  This needs nothing installed.
- **Thumbnails and previews of HEIC files.** Pillow opens them through
  pi-heif. The Windows program ships it beside Pillow in `windows/wheels/`
  and Install.bat installs it without the internet, also on a PC that
  already had Pillow. The NAS installs it into the config folder on its next
  start. Without it, HEIC files still have their dates and places; only the
  pictures are missing, as before.
- **The Checklist and `scripts/doctor.py` say whether the HEIC reader is
  there.**

### Changed

- **Geotag and Pin a location write a HEIC's position into a sidecar**,
  as they do for any file that is not a JPEG, instead of failing on it. A
  HEIC whose phone already recorded a position is left alone even with
  *Include already located* on, and says why.
- **Remove location names a HEIC that carries its own position** rather
  than skipping it silently, the way it already does for a RAW.
- Photographs already in the index or the read cache as HEIC are read again
  once, so the dates they were missing appear. Nothing else is re-read.

## 3.10.1 - 2026-10-12

A Windows install no longer nags about Synology jobs it does not have.

### Changed

- **No permissions banner on a PC.** The red "new folders waiting for the
  permissions job" line in Setup is gone on a Windows install: there is no
  permissions job, DSM or Synology Drive there to wait for. It still shows
  on the NAS.
- **No "Repair job" line in the Checklist on a PC**, and a folder it cannot
  write to no longer points at Permissions there. Both are unchanged on the
  NAS.
- **A missing folder on a PC is explained for a PC.** It says the folder is
  not there and to check the drive is connected, instead of talking about a
  container and its compose file.
- Permissions and Reindex still run by hand from the command line on a PC.

## 3.10.0 - 2026-10-12

The "not said" rows on the dashboard lead somewhere now.

### New

- **Press "not said" to list the photographs that do not say.** On Home and
  the Library tab, the "not said" row of Year, Camera, Lens, Focal length,
  Aperture, ISO and Shutter (and "no tags" and "no label") opens Search
  with those photographs, the same as pressing any other row. Before, those
  rows did nothing.
- **Search has a "Not said" box** (under *What it is*) that does the same
  by hand: type taken, camera, lens, focal, aperture, iso, shutter, colour
  or tags, or several separated by commas. Photos and albums have it as a
  filter too, and kept searches keep it. From the command line it is
  `--missing`.
- **Press "everything else" to open the chart out.** A folded tail is many
  values, so it now shows all the rows it held, each of which can be
  pressed. Before, it did nothing.

## 3.9.1 - 2026-10-12

Clean-up. Code nothing could reach is gone; every feature, option, setting
and command line works as before.

### Removed

- **The hidden 2.x screens.** The old phone home screen, its switch in the
  header, the side menu with its search box, and the code that drew the old
  bottom bar. The library shell has hidden all of them since 3.0, and the
  bar along the bottom of a phone was already drawn by the shell (Home,
  Photos, Places, Tools, More).
- **Unused code (audit N1-N4).** The `GET /api/overview` route, six page
  functions, the `i-heart` icon and nine Python functions that nothing
  called.

### Moved

- **What only the old side menu drew is in the rail now.** The features you
  opened lately (shown once there are three), *Tell me when a run finishes*
  at the foot of the rail, and *Install as an app* there too when the
  browser offers it. These were out of sight since 3.0.

### Kept

- **`GET /api/gate`.** The audit asked to fold it into `/api/client` once
  the client contract was checked for it. The contract could not be found,
  so it stays; `docs/DESIGN.md` says why.

## 3.9.0 - 2026-10-12

Easier to find your way. Nothing was removed: every feature, option, setting
and command line works as before. Some tools moved to a different tab row, and
two are left off the page on a PC (they still run from the command line).

### Easier to start

- **A fresh install opens on the Checklist.** With no library set yet, the app
  opens on the list of what is missing instead of an empty Home. Home and the
  foot of the rail offer **Open Setup** and **Build a sample library**.

### Easier to find

- **Tabs sit with the tools they belong to.** Cull by rating now heads the
  Review tools: Find blurry, Find duplicates, Check brackets, Thin brackets
  and Check exposure are its tabs. Space and Clean-up status moved under Clean
  up. Before, Cull by rating and those Review tools were tabs of Clean up, and
  Space and Clean-up status were tabs of the Library.
- **Search and Photos lead to each other.** The Photos filter panel has
  **Search a folder instead**, which opens Search with the same filters filled
  in. A search of folders inside the library has **Show in Photos**, which
  opens the grid with the same filters. Each screen says which one reads the
  library index (Photos) and which reads the folders themselves (Search).
- **Long forms start folded.** The 14 features with more than eight options
  (Sort into folders, Fix the clock, Geotag, Make previews, Cull by rating and
  others) open with their option groups folded and the folder in view. A
  group you have changed opens itself and says how many boxes in it are set.
  Setup and the colour labels stay open. What a run is asked to do is exactly the same as before.

### Clearer

- **Deleting a folder in the explorer goes through Delete folder.** It opens
  with the folder filled in, so you see the plan first, and the folder's RAW
  and preview copies go with it. Before, the explorer deleted only the folder
  itself and left its mirror folders behind. Deleting files is unchanged.
- **Buttons say what they do.** The header's Refresh is now **Reload page**.
  The two buttons that read the library again (on Home and at the foot of the
  rail) are now **Re-read library**. Three buttons with one name did two
  different things.
- **Reindex and Permissions are left out on a PC.** Both only mean something
  on a Synology NAS. On a PC, Setup says so in one line. The command line still
  runs them.
- **A lost password can be reset.** The sign-in page, the NAS guide and the
  Windows guide say how: remove `access.json` from the app's settings folder
  (`PM_DATA`), or set `PM_PASSWORD`, then restart the app.

## 3.8.0 - 2026-10-12

Safety and speed. Nothing was removed or renamed: every screen, option,
setting and command line works as before.

### Safer

- **Errors come back as a message, not "Could not reach the app".** A request
  the app cannot read (bigger than 8 MB, or not valid JSON) is refused with a
  sentence saying why. A fault inside the app answers with a one-line error,
  and the full details go to the log.
- **Refresh now works again.** The button at the foot of the rail started a
  library refresh that crashed before it began.
- **Two runs can no longer write to the same folders at once.** While one run
  is moving or rewriting photographs in a tree, pressing Apply on another
  run that writes to that tree is refused, with a sentence naming the
  run still going. A run started by Automation waits its turn instead. Runs
  that only look, and every preview, are not affected.
- **Files the index could not read are named.** The foot of the rail says how
  many there were ("1 file could not be read"), and the Checklist gains a
  Library index line naming the first few and why. Before, they were simply
  missing from Photos, Places and the counts.
- **Windows: rating, tagging and geotagging survive a file held open for a
  moment.** When Explorer, an antivirus scan or a backup tool has a photo
  open, the write is tried again for a few seconds before it gives up. When
  it does give up, the error names the file. Sidecar (.xmp) files are written
  differently and are not covered yet.
- **The photo-facts cache is shared, and written once per run.** Every
  feature now shares one copy of what is known about each photo. Two runs
  at once no longer write over each other's notes, and a flow of several
  steps writes the file once instead of once per step. A changed photo is
  still always read again.

### Faster

- **The page is about 70% smaller to download.** The page and the larger
  answers are sent compressed (701 KB becomes about 203 KB), which matters
  most on a phone over Wi-Fi. Photos, clips and downloads are sent as they
  are. Offline, the installed app still opens from its saved copy.
- **The page asks the NAS less often.** It checks for running jobs every 0.7 s
  only while something is running, every 2.5 s otherwise, and not at all in a
  tab you are not looking at (it catches up when you come back). The bar
  and badges are no longer redrawn when nothing has changed.
- **Scrolling a filtered grid is quicker.** A filter is worked out once and
  each page is cut from that result, instead of the whole library being
  filtered again for every page. Map pins are kept for each zoom level. The
  answers are exactly the same as before.
- **Thumbnails are made faster, and the newest ahead of time.** Up to four
  are made at once on a machine with the cores for it (it was always two).
  After the library finds new photos, the 300 newest get their thumbnails
  made in the background, so Photos opens on pictures instead of grey
  squares. Without Pillow, nothing changes.
