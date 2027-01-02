# How the Android app looks, and why

**The light table** (3.0.0, owner 2026-12-23: "make it have a bit of character,
introduce some graphics, and make it feel like an app by me ... this must be
photography orientated"). Photos lie on a lit table as slides. A month is a
strip of film, a group of tools is a box of film, and a red grease pencil marks
whatever was picked, rejected or kept. By night the same room is a darkroom.

It keeps the family traits of the owner's other apps (calm greys, one signal
colour, drawn line icons, large light figures, flat objects drawn from plain
shapes) and takes nothing from them: every object here belongs to photography.
The web page has its own look ("the catalogue", `/DESIGN.md` at the root). The
two share the typeface and the five colours of the groups of tools.

## Where it is

| | |
|---|---|
| `ui/Theme.kt` | the colours by day and by night, `Table` (what Material has no role for), type, corners |
| `ui/Marks.kt` | the pencil: `Mark.LOOP`, `CROSS`, `TICK`, `LINE` |
| `ui/Art.kt` | film (`Rebate`, `FilmProgress`), the iris, the objects (`Thing`) |
| `ui/Icons.kt` | `Ico`, the one icon set (24 grid, 1.8 stroke) |
| `ui/Bits.kt` | keys, `Pick`, `PicTile`, `Slide`, `FolderWith`, `Empty`, `Trouble` |
| `ui/CheckList.kt`, `data/Glance.kt` | a tool's list, the wait for it and what came of it; what of a plan is said first |
| `ui/Shelf.kt` | `Shelf`, `PlaceRow`, `NoPlace`, `ShelfKey`: a chosen folder or file |
| `ui/WholeScreen.kt` | `WholeScreen`: a page over all the others, clear of the system's bars |
| `res/font/archivo.ttf` | Archivo, variable in weight and width (SIL OFL, `assets/licenses/Archivo-OFL.txt`, in the APK too) |

## Rules

- **Day or night is the phone's, unless Settings says otherwise** (3.2.0). It is
  read before the first frame, so nothing flashes white.
- **Whose photos these are is said in words and with a drawing**, a phone or a server, on the key at the top left, in
  its menu and in a tool's heading. The two libraries look alike, and a name alone was not read.
- **All the pages across the top fit an ordinary phone.** With six in large type, Search and Files lay past the
  edge and nothing said so. What is wanted everywhere is a key beside the name.

- **The pencil is the only red-orange, and it only marks**: where you are (the
  line under a page's name, the seat that is on), what is picked (a loop), what
  goes (a cross), what stays, is chosen or worked (a tick). It never fills a
  key and is never decoration. The main key of a screen is printed in ink.
- **Amber is film**: lettering on its edge, exposed frames, the step a run is on.
- **A group's colour is the server's** (`tone` in `/api/tasks`): on its box, and
  across the top of a tool that came out of it. Nothing else uses those colours.
- **Drop-downs for every choice** (`Pick`). No chips, pills or segmented rows.
- **A range is one name with From and To side by side** (`Between`), each a drop-down of
  usual values with "Type a number" at its end. Never two boxes with names of their own.
- **Panels are flat**, told from the table by tone. Corners are 4 (keys), 6
  (panels, slides) and 8 dp (the large slide). No shadows, no side stripes.
- **A chosen folder is a row on a shelf** (`PlaceRow`): a folder, its own name in full, the way to it beneath in small
  with its middle left out, a cross at the end. Pressing it changes it, and "Add a folder" is the last row. An empty
  shelf has the same shape and says so. A bare path on the panel read as text that had come loose (owner, 2027-01-02).
- **A page over the others is a `WholeScreen`**, never a `Dialog` told to be as wide as the screen.
- **A tool's list answers before it lists** (owner, 2027-01-02: "looks very bad and not easy to read"). From the top:
  what will happen and to how many, what the number is made of, whether it can be had back, what asks for attention;
  then the folders, each with a photo out of it and its count; then where from and where to, what is left alone by its
  reason, and Details. Noughts, notes that explain and folders nothing goes to are under Details, and nothing is only
  there without the row saying how much it holds. A report is the other way round: its figures come first, noughts too.
- **A path is said once**, by its last folder in ink with what it is to this run before it ("From **Inbox**"), the way
  there small beneath. Pressed, it is whole.
- **What opens is a white row with an arrow** (`Opens`), and what is inside lies on the table under it, set in by 12 dp.
- **The key of every step is in the same bar at the bottom**, Stop too. A wait shows the count large, the file it is at
  on one line that never grows, and how long it has been once that is ten seconds.
- **Figures are large and light, titles heavy and a little wide**, what is read
  is plain. One face does all three. Sizes come from the theme's type scale.
- **An object is drawn where it says something**: which box, which machine,
  which way photos come in, what an empty page would hold. It is drawn in code
  (`Thing`, on a 100 by 100 board), so it is sharp at any size and follows the
  theme. Stars & tags is a print marked in pencil, Cull a contact sheet. A new group of tools gets the archive box until `thingFor` knows it.
- **The Timeline's slider is the pencil going along a day** (`ui/WayMap.kt`): the way so far is in ink, the
  rest faint, and dashes stand where nothing was recorded. Streets come only when switched on.
- **The date bar is CrossedPaths', with its numbers** (`data/DateBar.kt`, `ui/DateScrubber.kt`): drag for the
  day, pull up for months and days. The bubble stays beside the finger, never under it.
- **A photo on the map is a small slide** with its number on the corner (`ui/MapScreen.kt`).
- **What repeats down a list stays plain.** A folder is one shape with its own photo in it, grey without one
  (`FolderWith`). The two-colour folder of 3.0.0 was too much drawing, row after row (owner, 2026-12-25).
- **Home is folded** (3.10.0, owner 2026-12-24). A section is a drawing, its name and
  one line that says what it comes to. Pressed, it shows the first few, then all. The
  drawing is on the header only (`thingOf`), and inside are plain bars and figures.
- **A graphic tells the truth.** The iris is open as far as the f-number says,
  the camera's lens opens while it is receiving, a lit frame is work done.
- **Motion is 180 to 600 ms, fast to leave and slow to settle** (`Settle`). The
  pencil drawing its mark is the one thing that performs. With animations
  switched off on the phone the marks are simply there.
- **The viewer is black by day and by night**: the photo is the screen.
- **Wide windows** (600 dp and up) seat the modes down the side. Photos take the
  whole width; what is read or filled in keeps to 720 dp.

## Looking at it

`PicturesTest` draws every screen into `app/build/screens/`: a phone by day and
by night, a tablet, and a small phone with large words. Run it with a server
holding the sample library, and look at the pictures after changing a screen:

```
PM_TEST_SERVER=http://127.0.0.1:8899 ./gradlew testDebugUnitTest --tests '*PicturesTest*'
```
