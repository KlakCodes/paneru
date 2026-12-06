# CLAUDE.md: Paneru

Android comic and manga reader that detects panels and shows them one at a time. See README.md for the
feature list, controls and roadmap.

## Commands

- Build: `./gradlew assembleDebug` (Windows PowerShell: `.\gradlew assembleDebug`)
- Unit tests: `./gradlew test`. `PanelDetectorTest` and `NaturalOrderTest` are pure JVM and fast.
- Install on a connected phone: `./gradlew installDebug`

## Stack and build

- Kotlin 2.2.10 (built into AGP 9.4.1), Gradle 9.6.0, Jetpack Compose (BOM 2026.02.01), Material 3.
- compileSdk 37 (`compileSdk { version = release(37) }`), targetSdk 35, minSdk 26.
- AGP 9 built-in Kotlin: there is **no** `org.jetbrains.kotlin.android` plugin and no `kotlinOptions`.
  `android.disallowKotlinSourceSets=false` is in gradle.properties.
- The build setup mirrors the user's BearInMind and RecipeBox projects, which are known to build on this PC.
  **This project has never been compiled yet.** It was written in a chat with no Android SDK, so expect a
  first round of small fixes. When a library version is wrong, match the versions RecipeBox uses.
- App ID and namespace: `com.klakcodes.paneru`. Release builds are signed with the debug key for now.

## Architecture

- `panels/PanelDetector.kt` is **pure Kotlin with no Android imports**. Keep it that way, so it stays
  unit-testable on the JVM. It works on `GrayImage` and returns `PageLayout` (panels as 0..1 fractions of
  the page, in reading order). Algorithm: recursive XY-cut on gutters, then a connected-blob pass for
  slanted or irregular panels. The tuning values live in `PanelDetector.Config`.
- `panels/BitmapGray.kt` shrinks a page to 800px on its long side and converts it to greyscale for detection.
- `comic/ComicArchive.kt`: CBZ via `java.util.zip.ZipFile`. Pages are sorted with `NaturalOrder`, and junk
  (`__MACOSX`, dotfiles, ComicInfo.xml) is skipped. It sniffs the file's first bytes to name unsupported
  formats (RAR, 7z, PDF).
- `comic/ComicImporter.kt` copies the picked `content://` Uri to `filesDir/library/current.cbz` (ZipFile needs a
  real file, and filesDir survives cache clearing). It checks the file opens before replacing the previous
  comic. A comic's id is the first 8 bytes of the SHA-256 of its contents, so the same comic matches wherever
  it comes from.
- `library/ReadingStore.kt`: SharedPreferences. It stores the last comic (id + title), `wasReading` (set while
  a comic is open; if the app restarts with it set, the ViewModel reopens the comic), page + panel and
  direction per comic id, the last-used direction (the default for new comics), and the whole-pages and
  outlines settings.
- `reader/ReaderViewModel.kt`: one `StateFlow<ReaderState>`. Decoded bitmaps go in an `LruCache` sized by
  bytes (1/8 of the heap). Layouts are cached by `(pageIndex, direction)`. It prefetches the next page.
  Navigation runs panel by panel, then crosses to the next or previous page (landing on its last panel when
  going back).
- `reader/PageView.kt`: a Canvas "camera". `focus` (a `PanelRect`) is animated with `animateRectAsState`
  and fitted to the screen. The spotlight dims everything outside the camera. Optional numbered outlines.
- `reader/ReaderScreen.kt`: tap zones (outer 30%), horizontal swipes, and fading top and bottom bars. In
  manga mode the directions are swapped.
  Pages are shown through `AnimatedContent` keyed by (book, page): moving to another page slides the pages
  sideways (from the right in LTR, from the left in RTL), and each page has its own `PageView`, so the
  camera only glides between panels on the same page.

## Conventions

- Plain, friendly UI text in British English.
- No DI framework: the ViewModel creates what it needs. If this grows, use a small hand-rolled container
  like Folio's.
- Any new detection change gets a synthetic-page test in `PanelDetectorTest` (see the `TestPage` helper).

## Known gaps / next steps

See the README's Known limitations and Roadmap. The first priorities: make the app compile and run on the
phone; check detection on real CBZs with "Show detected panels"; then milestone 2 (manual panel editing,
plus saving layouts and reading direction with Room).
