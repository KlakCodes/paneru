# Paneru

*Paneru* (パネル) is Japanese for "panel".

A comic and manga reader for Android that finds the panels on each page and shows them one at a time,
gliding from panel to panel instead of making you pinch and zoom.

Stack: Kotlin · Jetpack Compose (Material 3) · Coroutines/StateFlow · Room. No native libraries: panel
detection is plain Kotlin.

## What works in this first version (0.1.0-alpha)

- **Open a CBZ** with the in-app picker, or with "Open with Paneru" from a file manager.
- **Automatic panel detection** on each page, run in the background and cached per page.
- **Panel-by-panel reading.** The view pans and zooms to each panel in turn, and dims the rest of the page.
  The last panel on a page leads to the first panel on the next.
- **Manga mode** (right to left): reverses panel order and swaps tap and swipe directions.
- **Whole-page mode**, and a **"Show detected panels"** overlay that draws numbered boxes, so you can see
  what the detector found.
- Splash pages, and pages where nothing useful is found, are shown whole.
- **Fix detection by hand** with **Edit panels**: split, merge, add, delete, move, resize and reorder the
  panels on a page. Fixes are saved per page of each comic and used from then on, also after a restart.
  The page line in the bottom bar ends in "· edited" on pages you've fixed.
- **Remembers where you were:** the page and panel in each comic, each comic's reading direction, and your
  view settings. Close the app mid-comic and it reopens there; from the home screen, **Continue reading**
  goes back to the last comic.

### Controls

| Gesture | Western (left to right) | Manga (right to left) |
| --- | --- | --- |
| Tap right third / swipe left | Next | Previous |
| Tap left third / swipe right | Previous | Next |
| Tap the middle | Show or hide the controls | Same |
| Back | Close the comic | Same |

### Editing panels

Show the controls (tap the middle), then tap **Edit panels**. The whole page appears with each panel
outlined and numbered in reading order.

| To | Do this |
| --- | --- |
| Select a panel | Tap it. Tap empty page to clear the selection. |
| Select several | Long-press each extra panel (long-press again to take one out). |
| Move or resize | Drag inside the selected panel to move it, or drag one of its eight handles. |
| Add a panel | **Add**, then drag on the page. |
| Split a panel | Select it, pick **Split across** or **Split down**, then tap where to cut. |
| Merge | Select two or more panels, then **Merge**. They become one box around all of them. |
| Delete | Select panels, then **Delete**. |
| Change the order | **Order**, then tap the panels in the order they're read. **Auto order** sorts them for you (rows first, right to left in manga mode). |
| Go back | **Undo** steps back one change at a time. **Reset** goes back to what the detector found. |
| Finish | **Save**, or **Cancel** / Back (it asks before throwing away changes). |

Panels smaller than about 3% of the page's width or height are ignored. A page saved with no panels, or
just one, is shown whole. Saving a page that matches what the detector found turns it back into an
automatic page.

## Getting started

1. Open the `Paneru` folder in Android Studio and let Gradle sync. The build versions are the same as
   BearInMind and RecipeBox (AGP 9.4.1, Gradle 9.6.0, Kotlin 2.2.10).
2. Run the unit tests: `./gradlew test` (on Windows: `.\gradlew test`).
3. Run the app, then copy `samples/test-pages.cbz` to the phone (or use any CBZ you own) and open it.
   Turn on **Show detected panels** to check what was found.

## App icon

"Paper spotlight": inked panel outlines on cream, with one red panel holding パ. The character is drawn as
shapes taken from Noto Sans CJK Black, so the icon needs no font. It's an adaptive icon
(`ic_launcher_foreground.xml` on a `#F7F3EA` background), with a single-colour `ic_launcher_monochrome.xml`
for Android 13+ themed icons.

## How panel detection works

`panels/PanelDetector.kt` uses a **recursive XY-cut**, which needs no machine learning:

1. Guess the gutter colour from the page border (white on most pages, black on some).
2. Find full-width horizontal strips with no ink, and cut the page into rows. Repeat inside each row.
3. If a region has no horizontal gutter, look for vertical ones and cut it into columns: left to right, or
   right to left for manga.
4. A region with no gutters left goes through a **blob pass**. Slanted or irregular panels have no straight
   gutter, but each one is its own connected shape. If the region splits cleanly into a few big shapes that
   fill most of it, each shape becomes a panel.

Rows are always cut before columns, so the order the recursion produces is already the reading order for
most layouts. Detection runs on an 800px copy of the page, which takes a few milliseconds.

The detector has no Android imports, so `PanelDetectorTest` runs as a plain JVM test and draws its own fake
pages.

## Known limitations

- **Only CBZ so far.** CBR, CB7 and PDF are recognised and give a clear message.
- **A speech bubble or piece of art that crosses a gutter** joins the panels on either side of it into one.
  This is the most common failure on real comics. Fix it with **Edit panels → Split**.
- **Borderless art on a white background** can be over- or under-split.
- Only the most recent comic is kept in the app. Positions and reading direction are remembered for every
  comic, so reopening an older one from the picker still picks up where you left it.
- Detection results aren't saved: pages without hand edits are detected again each time they're opened
  (it's fast). Positions, directions and hand-edited layouts are kept in a database in the app's storage,
  so they go if the app is uninstalled or its storage is cleared, and they aren't synced or exported yet.
- **Edit panels works on one page at a time** and on whole rectangles only: no slanted or polygon panels,
  no zooming while editing, and only one panel can be moved at a time.
- Panels are edited for the current reading direction. If you switch a comic between Western and manga
  after editing, the edited panels are kept but put back in automatic order for the new direction.

## Project layout

```
app/src/main/java/com/klakcodes/paneru/
├── MainActivity.kt          Picker, "Open with" intent, switches between home and reader
├── comic/                   CBZ reading (ComicArchive), copying picked files (ComicImporter), NaturalOrder sort
├── library/                 BookStore (per-comic data in Room: position, direction, edited panels),
│   │                        ReadingStore (app settings), the one-time import from pre-Room storage
│   └── db/                  Room database, entities and DAO
├── panels/                  PanelDetector, ReadingOrder, PanelEdits and PanelEditSession (all pure Kotlin),
│                            and Bitmap → greyscale conversion
├── reader/                  ReaderViewModel (state, navigation, caching), ReaderScreen (gestures, bars),
│                            PageView (the animated camera, spotlight and outlines), EditPanelsScreen
├── home/                    The start screen
└── ui/theme/                Dark Material 3 theme with dynamic colour
art/                         The app icon as an SVG and the 512px Play Store image
app/schemas/                 Exported Room schemas (checked in, for testing future migrations)
samples/test-pages.cbz       Five generated pages: a grid, mixed rows, slanted manga panels and a splash page
```

## Roadmap

- ~~**Milestone 2: fixing mistakes.** Edit panels by hand on a page: split, merge, redraw or reorder. Save the
  layouts and reading direction per book (Room).~~ Done.
- **Milestone 3: formats and library.** CBR (junrar), CB7, PDF (PdfRenderer), EPUB comics; a library grid
  with covers and reading progress.
- **Milestone 4: smarter detection.** Handle speech bubbles that cross gutters. Optionally add an on-device
  ML panel model (TensorFlow Lite or ONNX) for hard pages, with XY-cut as the fallback.
- **Later:** double-page spreads, reading-progress sync, and smoother page-turn animations between panels.
