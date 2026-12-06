# Paneru

*Paneru* (パネル) is Japanese for "panel".

A comic and manga reader for Android that finds the panels on each page and shows them one at a time,
gliding from panel to panel, so you rarely need to pinch and zoom.

Stack: Kotlin · Jetpack Compose (Material 3) · Coroutines/StateFlow · Room. No native libraries: panel
detection is plain Kotlin.

## Install

Download the APK from the [Releases page](https://github.com/KlakCodes/paneru/releases) on your phone,
open it and allow the install. Paneru needs Android 8.0 or newer. Releases are early alphas, signed
with a development key; see [CHANGELOG.md](CHANGELOG.md) for what each one brings.

## Features

- **CBZ, CBR, CB7, PDF and EPUB comics.** CBR support covers RAR 1.5 to 4.x archives, solid ones included; CB7 covers
  7-Zip archives with the usual compression (LZMA, LZMA2, Deflate, BZip2). PDF pages are drawn with Android's
  own PDF renderer at screen resolution, and drawn again for the part on screen when you zoom in, so they
  stay sharp. EPUB comics (the
  fixed-layout kind, one picture per page) are read in the book's own page order. A file is read
  by what it really is, so a CBR that is secretly a zip (or any other mix-up) still opens.
- **A library of your comics.** Link one or more folders and Paneru finds the comics in them (and in
  the folders inside them), reading them where they are: nothing is copied into the app, moved or changed.
  You can also add single comics, or use "Open with Paneru" from a file manager.
- **Cover grid** on the home screen, most recently read first, with a progress bar on each comic and
  "New" on ones you haven't opened. The folders are checked for new comics each time the app starts.
- **Automatic panel detection** on each page, run in the background and cached per page.
- **Panel-by-panel reading.** The view pans and zooms to each panel in turn, and dims the rest of the page.
  The last panel on a page leads to the first panel on the next.
- **Manga mode** (right to left): reverses panel order and swaps tap and swipe directions.
- **Full screen while reading.** The status and navigation bars are hidden while a comic is open (Edit
  panels too), and come back with the reader's controls. Pages and panels are fitted clear of the
  camera hole or notch, while the dark background fills the whole screen.
- **Pinch to zoom** for a closer look at small lettering or detail, or (in panel-by-panel mode) to see
  more of the page around a panel. Up to 5x, drag to look around, double-tap to zoom in or back out.
  Moving to another panel or page glides back to the normal view.
- **Whole-page mode**, and a **"Show detected panels"** overlay that draws numbered boxes, so you can see
  what the detector found.
- Splash pages, and pages where nothing useful is found, are shown whole.
- **Fix detection by hand** with **Edit panels**: split, merge, add, delete, move, resize and reorder the
  panels on a page. Fixes are saved per page of each comic and used from then on, also after a restart.
  The page line in the bottom bar ends in "· edited" on pages you've fixed.
- **Remembers where you were:** the page and panel in each comic, each comic's reading direction, and your
  view settings. Close the app mid-comic and it reopens there. Comics are recognised by their contents, so
  a renamed or moved comic, or the same comic in two folders, keeps one reading position.
- **Opens big comics quickly.** Comics in the library are read straight from where they are, a page at a
  time, so a 500 MB comic starts about as fast as a small one.
- **Back up and restore** your places, reading directions, edited panels and settings to a small file
  you keep wherever you like. Restoring adds the backup to what's on the phone (the more recently read
  place wins), and offers to link your folders again.

### Library

| To | Do this |
| --- | --- |
| Link a folder | **Link a folder** (or **Add → Link a folder**), then choose a folder and allow access. |
| Add one comic | **Add → Add a single comic**. |
| Read | Tap a cover. |
| Remove a comic | Long-press its cover. Your place in it is kept and the file isn't deleted. |
| Look for new comics | The refresh button at the top (it also happens when the app starts). |
| Unlink a folder | The folder button at the top, then **Unlink**. |
| Back up | **⋮ → Back up reading data**, then choose where to save the file. Keep a copy off the phone. |
| Restore | **⋮ → Restore from backup**, then pick a backup file. Link your folders again if asked. |

### Controls

| Gesture | Western (left to right) | Manga (right to left) |
| --- | --- | --- |
| Tap right third / swipe left | Next | Previous |
| Tap left third / swipe right | Previous | Next |
| Tap the middle | Show or hide the controls (and the status and navigation bars with them) | Same |
| Swipe in from the top or bottom edge | Show the status and navigation bars briefly, over the page | Same |
| Zoom | Pinch, or double-tap the middle. While zoomed, drag with one finger to look around; double-tap again to go back | Same |
| Back | Close the comic (when zoomed, back to the normal view first) | Same |

While zoomed, tapping the left or right third still moves to the previous or next panel, and the view
glides back to normal. Showing or hiding the controls with a tap in the middle waits a moment, to tell
it apart from a double tap; taps on the sides don't wait.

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

## Building from source

1. Open the `Paneru` folder in Android Studio and let Gradle sync. The build versions are the same as
   BearInMind and RecipeBox (AGP 9.4.1, Gradle 9.6.0, Kotlin 2.2.10).
2. Run the unit tests: `./gradlew test` (on Windows: `.\gradlew test`).
3. Run the app, copy the `samples/test-pages` comics (CBZ, CBR, CB7, PDF and EPUB) or comics you own into a folder on the phone, and link that
   folder. Turn on **Show detected panels** to check what was found.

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
4. **Speech bubbles across gutters.** A bubble or caption box lying across a gutter puts ink on every line
   of it, so the gutter isn't clean. When no clean gutter is found, Paneru looks again for gutters that are
   partly blocked, as long as they:
   - are page background that reaches the page edge at both ends, so a white sky inside a panel never
     counts. Bits of gutter walled in between two bubbles still count;
   - run between panel borders;
   - aren't crossed by anything with a long straight border running alongside the gutter, which would be
     another panel rather than a bubble.

   Bubble-crossed rows are tried before clean columns, so a grid still reads row by row.
5. A region with no gutters left goes through a **blob pass**. Slanted or irregular panels have no straight
   gutter, but each one is its own connected shape. If the region splits cleanly into a few big shapes that
   fill most of it, each shape becomes a panel.

Rows are always cut before columns, so the order the recursion produces is already the reading order for
most layouts. Detection runs on an 800px copy of the page, which takes a few milliseconds.

The detector has no Android imports, so `PanelDetectorTest` runs as a plain JVM test and draws its own fake
pages.

## Known limitations

- **EPUBs must be comics:** ones made of page images. Text books (novels, mostly text with the odd picture)
  are refused with a message, as are DRM-protected EPUBs from stores. Text, captions or layout drawn by the
  EPUB itself rather than baked into the page image isn't shown, only the images.
- **Every PDF in a linked folder joins the library,** comic or not, since a PDF doesn't say whether it's a
  comic. Long-press any that aren't to remove them. Paneru also offers itself in "Open with" for PDFs.
- **PDFs:** password-protected ones can't be opened (they get a message). Pages are drawn as they're read,
  which is a little slower than showing a stored image; the next page is drawn ahead. Text-heavy PDFs
  (not comics) have no panels to find, so they're best read in whole-page mode.
- **Some CB7s can't be read:** ones compressed with PPMd (an unusual 7-Zip setting), password-protected or
  split into parts, and ones packed with settings that need more than 128 MB of memory to unpack (7-Zip's
  "ultra" setting needs about 64 MB, so normal comics are fine). Each gives a clear message.
- **RAR 5 CBRs can't be read yet** (junrar, the pure-Java RAR reader Paneru uses, stops at RAR 4). They
  give a clear message; re-saving them as CBZ works. Password-protected and multi-part RARs can't be read
  either.
- **Solid CBRs and CB7s** (CB7s nearly always are) have to be unpacked in order, so jumping far ahead in
  one takes a moment the first time.
  Unpacked pages are kept in the app's cache while the comic is open, then deleted.
- **Speech bubbles across gutters** are handled between bordered panels. Between **borderless** panels, or
  when a piece of art (not a bubble) bleeds across the gutter, the panels on either side are still joined
  into one. Fix those with **Edit panels → Split**.
- **Overlapping panels** (one panel's corner drawn over another, with no gutter between them) are found as
  one panel.
- **Borderless art on a white background** can be over- or under-split.
- **Some storage apps can't be read in place** (a few cloud drives and file managers only hand over a
  stream). Comics from those are copied into the app's cache while open, so a large one takes a moment
  to open; the copy is deleted when you close it. Comics opened with "Open with" from a file manager are
  always copied, so Continue reading can reopen them later.
- **The first scan of a big folder takes a while:** each new comic is read once, all the way through, to
  recognise it and make its cover. Later scans only read new or changed files.
- Only `.cbz`, `.cbr`, `.cb7`, `.pdf` and `.epub` files are picked up from folders. Comics on cloud drives can be slow, or may not appear,
  depending on the app that provides the folder.
- A comic removed from a linked folder's library stays hidden while the folder is linked. To get it back,
  unlink the folder and link it again, or add the file on its own.
- Comics opened with "Open with" from a file manager aren't added to the library (unless they're also in a
  linked folder); they appear under **Continue reading** until you open another comic.
- Detection results aren't saved: pages without hand edits are detected again each time they're opened
  (it's fast). Positions, directions and hand-edited layouts are kept in a database in the app's storage,
  so they go if the app is uninstalled or its storage is cleared: make a backup (**⋮ → Back up reading data**)
  and keep it off the phone. Backups aren't made automatically, and nothing is synced between devices.
- **Swipes from the very edge of the screen don't turn the page.** With gesture navigation, a swipe in
  from the left or right edge is Android's Back (which leaves the zoom or closes the comic), and a swipe from the top or
  bottom edge brings in the system bars. Start a page-turning swipe a little way in from the edge. Taps
  right at the edge still work.
- **Zoom isn't kept:** it goes back to normal on the next panel or page, and when the screen rotates.
  Zooming goes as far as 5x, or less on low-resolution pages (no more than 4 screen pixels for each
  pixel of the page image, but always at least 2x), so they don't go blurry. A page is never sharper than its image: deep zoom
  on a low-resolution scan still looks soft, and PDF pages that are themselves pictures (most comic
  PDFs) are only as sharp as those pictures. Drags while zoomed don't glide on after the finger lifts.
- **Edit panels works on one page at a time** and on whole rectangles only: no slanted or polygon panels,
  no zooming while editing, and only one panel can be moved at a time.
- Panels are edited for the current reading direction. If you switch a comic between Western and manga
  after editing, the edited panels are kept but put back in automatic order for the new direction.

## Project layout

```
app/src/main/java/com/klakcodes/paneru/
├── MainActivity.kt          Folder and file pickers, "Open with" intent, switches between home and reader
├── PaneruApp.kt             Application and the small AppContainer (database, BookStore, Library)
├── comic/                   Comic files (PageArchive: ZipFile, junrar, Commons Compress; EpubPages: EPUB page order;
│                            PdfPageArchive: PdfRenderer;
│                            ComicArchive decodes or draws pages),
│                            one-pass reading for the library (ComicInspector),
│                            ComicSource (random access, read in place), ComicFiles (opening content Uris),
│                            page rules (ComicPages), NaturalOrder
├── library/                 BookStore (per-comic data in Room: position, direction, edited panels),
│   │                        Library (linked folders, scanning, covers), ComicOpener (which comic to open, and how),
│   │                        Backups, ReadingStore (app settings), the one-time import from pre-Room storage
│   ├── backup/              The backup file (JSON) and the restore merge rules (pure Kotlin)
│   └── db/                  Room database, entities and DAO
├── panels/                  PanelDetector, ReadingOrder, PanelEdits and PanelEditSession (all pure Kotlin),
│                            and Bitmap → greyscale conversion
├── reader/                  ReaderViewModel (state, navigation, caching), ReaderScreen (bars), ReaderGestures,
│                            FullScreen (hiding the system bars while reading),
│                            ReaderZoom and ZoomGeometry (pinch-to-zoom; the maths is pure Kotlin),
│                            PageView (the animated camera, spotlight and outlines), EditPanelsScreen
├── home/                    The library screen (cover grid) and its LibraryViewModel
└── ui/theme/                Dark Material 3 theme with dynamic colour
art/                         The app icon as an SVG and the 512px Play Store image
app/schemas/                 Exported Room schemas (checked in, for testing future migrations)
samples/test-pages.cbz       Five generated pages: a grid, mixed rows, slanted manga panels and a splash page
samples/test-pages.cbr       The same five pages as a solid RAR 4 CBR (written by TestArchives.rar4)
samples/test-pages.cb7       The same five pages as an LZMA2 CB7 (written by TestArchives.cb7)
samples/test-pages.pdf       The same five pages as a PDF, one JPEG per page (written by TestArchives.pdf)
samples/test-pages.epub      The same five pages as a fixed-layout EPUB (written by TestArchives.epub)
```

## Roadmap

- ~~**Milestone 2: fixing mistakes.** Edit panels by hand on a page: split, merge, redraw or reorder. Save the
  layouts and reading direction per book (Room).~~ Done.
- **Milestone 3: formats and library.** ~~A library grid with covers and reading progress, from linked
  folders.~~ Done. ~~CBR (junrar).~~ Done, RAR 4 only. ~~CB7.~~ Done. ~~PDF (PdfRenderer).~~ Done.
  ~~EPUB comics.~~ Done. Still to do: RAR 5 (which needs a native library such as libarchive, or a
  different Java decoder).
- **Milestone 4: smarter detection.** ~~Handle speech bubbles that cross gutters.~~ Done (bordered panels).
  Optionally add an on-device ML panel model (TensorFlow Lite or ONNX) for hard pages, with XY-cut as the
  fallback.
- **Later:** double-page spreads, reading-progress sync, and smoother page-turn animations between panels.
