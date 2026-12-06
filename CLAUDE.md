# CLAUDE.md: Paneru

Android comic and manga reader that detects panels and shows them one at a time. See README.md for the
feature list, controls and roadmap.

## Commands

- Build: `./gradlew assembleDebug` (Windows PowerShell: `.\gradlew assembleDebug`)
- Unit tests: `./gradlew test`. Pure JVM and fast.
- Install on a connected phone: `./gradlew installDebug`
- Instrumented (Room) tests on the phone, **without** `connectedAndroidTest`, which uninstalls the app
  afterwards and wipes the user's reading data:
  `./gradlew assembleDebug assembleDebugAndroidTest`, then
  `adb install -r app/build/outputs/apk/debug/app-debug.apk`,
  `adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`,
  `adb shell am instrument -w com.klakcodes.paneru.test/androidx.test.runner.AndroidJUnitRunner`.
  On a clean checkout, build the app once before the test APK: the Room schema folder must exist first.

## Stack and build

- Kotlin 2.2.10 (built into AGP 9.4.1), Gradle 9.6.0, Jetpack Compose (BOM 2026.02.01), Material 3.
- compileSdk 37 (`compileSdk { version = release(37) }`), targetSdk 35, minSdk 26.
- AGP 9 built-in Kotlin: there is **no** `org.jetbrains.kotlin.android` plugin and no `kotlinOptions`.
  `android.disallowKotlinSourceSets=false` is in gradle.properties.
- The build setup mirrors the user's BearInMind and RecipeBox projects, which are known to build on this PC.
  When a library version is wrong, match the versions RecipeBox uses.
- Room 2.7.0 with KSP 2.2.10-2.0.2 (same as RecipeBox). Schemas are exported to `app/schemas` and checked
  in. No destructive fallback: a schema change needs a version bump, a Migration and a MigrationTestHelper
  test (add `room-testing`, as RecipeBox does).
- No icon library: icons are hand-written vector drawables in `res/drawable` (`ic_*.xml`, white fill).
- App ID and namespace: `com.klakcodes.paneru`. Release builds are signed with the debug key for now.

## Architecture

- `panels/PanelDetector.kt` is **pure Kotlin with no Android imports**. Keep it that way, so it stays
  unit-testable on the JVM. It works on `GrayImage` and returns `PageLayout` (panels as 0..1 fractions of
  the page, in reading order). Algorithm: recursive XY-cut on gutters, then a connected-blob pass for
  slanted or irregular panels. The tuning values live in `PanelDetector.Config`. `PageLayout.isEdited`
  marks layouts that came from hand edits.
- `panels/ReadingOrder.kt`: the one reading-order implementation (rows first, then left-to-right or
  right-to-left within a row), shared by the detector's blob pass and the editor's "Auto order".
- `panels/PanelEdits.kt` and `panels/PanelEditSession.kt`: pure Kotlin, no Android imports. `PanelEdits` has
  the operations (split, merge, delete, move, resize, clamp to the page, the 3% `MIN_SIZE`, handle and
  panel hit tests). `PanelEditSession` is the immutable state of an edit: working panels, selection, tool,
  ordering progress and undo history (capped at 50). Every action returns a new session.
- `panels/BitmapGray.kt` shrinks a page to 800px on its long side and converts it to greyscale for detection.
- `comic/ComicArchive.kt`: CBZ via `java.util.zip.ZipFile`. Pages are sorted with `NaturalOrder`, and junk
  (`__MACOSX`, dotfiles, ComicInfo.xml) is skipped. It sniffs the file's first bytes to name unsupported
  formats (RAR, 7z, PDF).
- `comic/ComicImporter.kt` copies the picked `content://` Uri to `filesDir/library/current.cbz` (ZipFile needs a
  real file, and filesDir survives cache clearing). It checks the file opens before replacing the previous
  comic. A comic's id is the first 8 bytes of the SHA-256 of its contents, so the same comic matches wherever
  it comes from.
- `library/db/`: Room, `paneru.db` (version 1). `books` (id, title, direction or null if never chosen,
  page, panel, lastOpenedAt), `page_layouts` (bookId + pageIndex, the direction the panels were ordered
  for) and `layout_panels` (bookId + pageIndex + position, rect in columns x0/y0/x1/y1, since LEFT and
  RIGHT are SQL keywords). Foreign keys cascade. `LibraryDao` is an abstract class so it can have
  `@Transaction` methods. `LayoutRows` converts layouts to and from rows (pure, JVM-tested).
- `library/BookStore.kt`: the repository for everything per comic. Every call goes through one Mutex, so
  writes land in the order they were asked for, and the first call imports data from before Room.
  `SavedLayout` keeps panels in the order they were edited for and re-sorts with `ReadingOrder` when the
  comic is read the other way. Zero or one panel means the page is shown whole.
- `library/ReadingStore.kt`: SharedPreferences, app-wide settings only: the comic kept for "Continue
  reading" (id + title), `wasReading` (set while a comic is open; if the app restarts with it set, the
  ViewModel reopens the comic), the last-used direction (the default for new comics), the whole-pages and
  outlines settings, and `importedToRoom`.
- Pre-Room data import: `LegacyImport` (pure, JVM-tested) turns the old per-comic prefs keys (`rtl_`,
  `page_`, `panel_` + id) and the old `filesDir/layouts/<bookId>.txt` files (read by `LegacyLayoutFiles`)
  into rows. `LegacyStorage` does the reading on the phone. `BookStore` inserts the rows in one transaction,
  then `importedToRoom` is set and the old data deleted. It can be removed once no install predates Room.
- `reader/ReaderViewModel.kt`: one `StateFlow<ReaderState>`. Decoded bitmaps go in an `LruCache` sized by
  bytes (1/8 of the heap). Detected layouts are cached by `(pageIndex, direction)`; saved layouts for the
  open comic come from `BookStore.open` and win over detection in `loadPage`. It prefetches the next page.
  Navigation runs panel by panel, then crosses to the next or previous page (landing on its last panel when
  going back). `ReaderState.editor` holds the `PanelEditSession` while editing; the UI changes it through
  `edit { … }`. `saveEdits` updates the page at once and writes to Room in the background. Saving panels
  identical to the detector's removes the page's saved layout. Position and direction writes failing are
  only logged (tag `Paneru`); a failed layout save shows an error.
- `reader/PageView.kt`: a Canvas "camera". `focus` (a `PanelRect`) is animated with `animateRectAsState`
  and fitted to the screen. The spotlight dims everything outside the camera. Optional numbered outlines.
- `reader/ReaderScreen.kt`: tap zones (outer 30%), horizontal swipes, and fading top and bottom bars. In
  manga mode the directions are swapped.
  Pages are shown through `AnimatedContent` keyed by (book, page): moving to another page slides the pages
  sideways (from the right in LTR, from the left in RTL), and each page has its own `PageView`, so the
  camera only glides between panels on the same page. While editing, it shows `EditPanelsScreen` instead
  (no tap zones or swipes).
- `reader/EditPanelsScreen.kt`: "Edit panels". The whole page fitted to the screen, numbered outlines
  (the shared `drawPanelOutline` from PageView), handles on a single selected panel (48dp touch targets),
  and a wrapping toolbar. Only transient gesture state (the drag in progress) lives in the composable.
  Back acts as Cancel and asks before discarding changes.

## Conventions

- Plain, friendly UI text in British English.
- No DI framework: the ViewModel creates what it needs. If this grows, use a small hand-rolled container
  like Folio's.
- Any new detection change gets a synthetic-page test in `PanelDetectorTest` (see the `TestPage` helper).
  Editing changes get tests in `PanelEditsTest`, `PanelEditSessionTest` and `ReadingOrderTest`. Storage
  logic that can be pure goes in JVM tests (`LayoutRowsTest`, `LegacyImportTest`, ...); anything touching Room
  goes in the instrumented `BookStoreTest` (in-memory database).

## Known gaps / next steps

See the README's Known limitations and Roadmap. Milestone 2 is done: hand-edited panels, with per-comic data
in Room. Next is milestone 3: the library (keep more than one comic; `books.lastOpenedAt` is there for
sorting), then more formats.
