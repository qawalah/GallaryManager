# The app icon: designs kept

**In use: P, Drawn from the index** (owner, 2026-12-22). S is kept in case the owner changes their mind. Both came out of
seven rounds in the style of SunWhere's icon (paper ground, night blue, flat shapes).

| Design | Files | What it says |
|---|---|---|
| **P, Drawn from the index** | `drawn-from-the-index.svg`, `-themed.svg` | Two folders, one photo drawn up between them. The bolder one, clearest at 16 px |
| **S, The loose tile folder** | `loose-tile-folder.svg`, `-themed.svg` | A grid of photos on a folder's face, one lifted out. The busier one, closest to "gallery and file manager" |

Colours: paper `#ECEBE7`, night `#1F2140`, green `#0D7F62`, mint `#7FE0BE`, orange `#D9640A` (SunWhere's).

The files are Android adaptive icon canvases (108 x 108, the middle 72 shown). For a plain icon, crop the viewBox to
`18 18 72 72` and round the corners 22%. The `-themed` files only preview Android's one-colour icon: the gaps are painted,
so a real monochrome drawable needs them cut out.

`folder-and-photo-2026-12-22.png` is the sheet they were chosen from (P, Q, R, S), with small sizes and SunWhere beside them.

Where the icon in use is drawn, to change together:

- `tools/make_icon.py`, then run it: it writes `app/icons.py`, `windows/PhotoManager.ico`, `icon.ico` and `store/icon.png`.
  At 16 to 24 px it draws a simpler version (larger, no hills or shadow).
- `android/app/src/main/res`: `drawable/ic_launcher_foreground.xml`, `drawable/ic_launcher_monochrome.xml` and the ground in
  `values/colors.xml`.
