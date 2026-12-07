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
  If the phone has a **release** install (the user's own phone does), a debug APK won't install over it. Run them
  against a release build instead: `./gradlew assembleRelease assembleReleaseAndroidTest -Ppaneru.testBuildType=release`,
  `adb install -r` both APKs (`apk/release/app-release.apk`, `apk/androidTest/release/app-release-androidTest.apk`;
  uninstall `com.klakcodes.paneru.test` first if it was debug-signed: it holds no data), then the same `am instrument`.
  In PowerShell, quote `-P` arguments with dots (`'-Ppaneru.testBuildType=release'`).
- Detection report on the user's private test set: `./gradlew detectionReport` (see "Detection test set").

## Stack and build

- Kotlin 2.2.10 (built into AGP 9.4.1), Gradle 9.6.0, Jetpack Compose (BOM 2026.02.01), Material 3.
- compileSdk 37 (`compileSdk { version = release(37) }`), targetSdk 37, minSdk 26.
- AGP 9 built-in Kotlin: there is **no** `org.jetbrains.kotlin.android` plugin and no `kotlinOptions`.
  `android.disallowKotlinSourceSets=false` is in gradle.properties.
- The build setup mirrors the user's BearInMind and RecipeBox projects, which are known to build on this PC.
  When a library version is wrong, match the versions RecipeBox uses.
- Room 2.7.0 with KSP 2.2.10-2.0.2 (same as RecipeBox). Schemas are exported to `app/schemas` and checked
  in. No destructive fallback: a schema change needs a version bump, a Migration and a MigrationTestHelper
  test (add `room-testing`, as RecipeBox does).
- No icon library: icons are hand-written vector drawables in `res/drawable` (`ic_*.xml`, white fill), except
  `ic_pa_mark.xml` (the icon's red panel with パ, fixed colours, next to "Paneru" in the library title) and
  `ic_notification.xml` (that panel with パ cut out, even-odd fill).
- WorkManager 2.10.0 (same as BearInMind), for automatic backups.
- App ID and namespace: `com.klakcodes.paneru`. Release builds are signed with Paneru's release key (see Releasing).

## Architecture

- `panels/PanelDetector.kt` is **pure Kotlin with no Android imports**. Keep it that way, so it stays
  unit-testable on the JVM. It works on `GrayImage` and returns `PageLayout` (panels as 0..1 fractions of
  the page, in reading order). Algorithm: recursive XY-cut on gutters, then a connected-blob pass for
  slanted or irregular panels. The tuning values live in `PanelDetector.Config`. `PageLayout.isEdited`
  marks layouts that came from hand edits.
- Bubble-crossed gutters (`bubbleGutters`), tried only when no clean gutter exists; order per region is
  clean rows → bubble rows → clean columns → bubble columns (bubble rows before clean columns keeps
  rows-first reading order). Two page masks are built once per page: `outside` (background flood-filled
  from the page edge) and `open` (`outside` plus walled-in background at most `maxGutterFraction` thick,
  i.e. gutter trapped between bubbles). A band qualifies if each line is ≤ `maxBubbleBlock` non-open with
  `outside` at both ends (this is what keeps out a panel's white sky), the lines either side are
  ≥ `borderSolidFraction` non-open (panel borders, counting bubble-covered stretches), both sides are
  ≥ `minBubbleSideFraction`, and no blocked run's edge is a border with `outside` alongside it for more than
  `maxBubbleEdgeFraction` (that's another panel). Measure before tuning: on the user's real library it
  fixed the target case and changed nothing else for the worse (137 pages).
- Tilted gutters (`tiltedGutters`, 0.5.0), the last cut tried per region (after bubble columns): rows then
  columns along straight lines whose ends differ by ≤ `maxTilt` (2.5%) of the length, blocked (not `open`)
  for ≤ `maxTiltBlock` with no blocked run > `maxTiltRun` (both 10%). Guards, each from a real regression:
  only lines ≥ a quarter of the page's long side (`minTiltLength`; short ones pass through light art), only
  `open` background (with `outside` alone, the stretch between two strokes across a gutter is walled in),
  and the band of good start lines ≤ `maxThin` thick (a wide band of the page colour inside a splash isn't
  a gutter). The part before a gutter ends at its first line's lowest point, the part after starts at its
  last line's highest, so tilted neighbours overlap slightly rather than being clipped.
- Text pages (0.5.0): `solid` = not `outside`, eroded (square, `erodeFraction` 1% of the long side,
  `erode` is two O(n) passes, off-page counts as set). A region "has a core" if ≥ `minSolidShare` (5%) of
  it survives. If at most one region has a core, the page is shown whole (lettering is thin strokes). 0.2
  was too high: a real panel on white scored 0.17. An erosion-based split into "cores" was tried for art
  across gutters and removed: it changed nothing on the test set.
- Measured on the test set (0.5.0): hand-fixed pages perfect 2 → 10 of 31, matched panels 22 → 38 of 101;
  samples unchanged except two improvements. 23 of the 31 fixed pages are one comic (`#1_7fbb5c`), and the
  tilted-gutter gain is all from it, so treat it as one artist. The main failure left is panels whose
  borders touch (no gutter for part of the way); edge-following would be needed, and looked fragile.
- `panels/ReadingOrder.kt`: the one reading-order implementation (rows first, then left-to-right or
  right-to-left within a row), shared by the detector's blob pass and the editor's "Auto order".
- `panels/PanelEdits.kt` and `panels/PanelEditSession.kt`: pure Kotlin, no Android imports. `PanelEdits` has
  the operations (split, merge, delete, move, resize, clamp to the page, the 3% `MIN_SIZE`, handle and
  panel hit tests). `PanelEditSession` is the immutable state of an edit: working panels, selection, tool,
  ordering progress and undo history (capped at 50). Every action returns a new session.
- `panels/BitmapGray.kt` shrinks a page to 800px on its long side and converts it to greyscale for detection.
  `toGrayImage(maxSide)` takes a size; `detectionSizeForPair()` gives a wide image (a spread or a joined pair)
  about 800px of height, up to 1600 wide, so each page keeps its usual detail.
- Detection test set (0.5.0). `detection/TestPageFile.kt` (pure): `TestPage` (kind Edited or Sample, bookId,
  title, 0-based `pageIndex` written as 1-based `page`, pageCount, direction, panels as [l,t,r,b] in order,
  image file name), `baseName` `edited-<bookId>-p<page>`, and `pickSamples` (spread across comics, edited
  pages skipped). `detection/DetectionExport.kt` (Android, in `AppContainer`): Settings → About, tap the
  version 7 times (`ReadingStore.developerMode`) → Developer → Export: a folder from OpenDocumentTree
  (persisted read+write only during the export), a new `paneru-detection-YYYY-MM-DD-HHmm` subfolder, each
  page a 1600px JPEG (92) + JSON; samples are up to 100 pages of read comics with the detector's output
  then. Comics are opened through `ComicOpener.fromLibrary`, so "Open with" comics are skipped.
  The JVM side is in test sources: `DetectionScore` (`DetectionScoreTest`: ≤1 panel = full page; greedy
  one-to-one matching at IoU ≥ 0.8; merged = an unmatched detection holding ≥ 2 expected panels (75% of
  each), split the other way; order = pairwise concordance of matched panels) and `DetectionReport`
  (skipped unless `paneru.testset` is set; loads JPEGs with ImageIO, bilinear to 800px, the same grey
  formula; writes `detection-report/` (index.html with SVG boxes, summary.txt, results.json, baseline.json
  with `-Ppaneru.saveBaseline`) next to the test set). The `detectionReport` Gradle task runs it, passing
  `paneru.testset` from the user-level gradle.properties (or `-P`, or a gitignored `detection-testset/`).
  The PC and the phone shrink images slightly differently, so ~3% of samples differ from the phone's output
  before any change; compare against a baseline made on the PC. Samples are the old detector's output, not
  the truth: look at changed samples before calling them regressions.
  The user's test set is at `C:\Users\HarrisonClark\paneru-testset` (its path is in
  `~/.gradle/gradle.properties` as `paneru.testset`).
  **Never commit test pages or reports**: they're the user's own comics. `.gitignore` covers
  `/detection-testset/`, `paneru-detection-*/`, `detection-report/` and `detection-testset.properties`;
  check `git status` before every commit. Synthetic pages in `PanelDetectorTest` stay the committed tests.
- `comic/ComicSource.kt` (pure, `ComicSourcesTest`): a `ComicSource` is a comic's bytes with random access
  (`size`, positional `read`, `openChannel()` giving each reader its own `SeekableByteChannel` position).
  `FileChannelSource` wraps a `FileChannel` (optionally deleting its file on close). `ComicSources` has
  `canReadInPlace` (size known and matching the provider's, first and last byte readable: pipes fail),
  `hash` (the comic id from a source) and `head`.
- `comic/PageArchive.kt` (pure, JVM-tested in `PageArchivesTest`): the one archive layer, used by the reader
  and the library. `PageArchives.open(source, workDir, pdf)` **takes over the source** (the archive closes
  it, or it's closed if opening fails; a `File` overload wraps one). It picks the format from the first
  bytes, never the extension: zip → `ZipPageArchive` (Commons Compress `ZipFile` over a channel), RAR 4 → `RarPageArchive` (junrar 7.5.5, pure Java, through its
  own `VolumeManager` over the channel), 7z →
  `SevenZipPageArchive` (Commons Compress 1.27.1 `SevenZFile`, with XZ for Java 1.10 for LZMA/LZMA2), PDF →
  the `pdf` opener, and RAR 5 gets a clear `ComicFormatException`. Pages come out in `NaturalOrder` with junk
  (`__MACOSX`, dotfiles, ComicInfo.xml) skipped and `\` turned into `/`, except EPUBs (below).
- EPUB: a zip with `META-INF/container.xml` (checked in `ZipPageArchive.open`). `comic/EpubPages.kt` (pure,
  `EpubPagesTest`) follows container.xml → OPF → spine; each spine item is an image or an XHTML page whose
  `<img src>` / SVG `<image href>` images are the pages, resolved relative to their file (`%`-decoding, `../`,
  `#fragment`). It uses tolerant regexes, not an XML parser (XHTML entities such as `&nbsp;` break strict
  parsers, and Android's and the JVM's parsers differ). Refused with a message: text books (more than half
  the spine documents show no image), DRM (a page image listed in `META-INF/encryption.xml`; obfuscated
  fonts alone are fine), and a missing OPF or empty spine.
- PDF: drawing pages needs Android (`PdfRenderer`), so the pure layer takes a `PdfOpener` (`(ComicSource) ->
  PageArchive`) and refuses PDFs without one; JVM tests pass fakes. Android code always passes
  `PdfPageArchive.opener` (`ComicArchive.open`, `Library.inspect`). `comic/PdfPageArchive.kt` is a
  `RenderedPageArchive`: `render(index, maxSide)` draws a page on white at the size asked for, which
  `ComicArchive.decodePage` uses directly; `readPage` gives a 1000px JPEG, used only for covers.
  `PdfRenderer` opens one page at a time, so both are `@Synchronized`. A password gives a SecurityException,
  turned into a message. A `DescriptorSource` (from `comic/ComicFiles.kt`) gives PdfRenderer a `dup()` of its
  descriptor; a file-backed source opens the file; any other source is refused.
- Solid archives (some RARs, nearly all 7z) can only be unpacked in archive order. `InOrderUnpacker` walks
  the archive once, writing each page to `workDir` as it passes, so every page is unpacked once and
  reading backwards is a file read; `workDir` is deleted on close. RAR uses it only for solid archives,
  7z always. junrar and Commons Compress aren't thread-safe: `readPage` is `@Synchronized`.
- Format quirks handled: junrar reads a cut-off RAR as empty (reported as damaged); a 7z with only its
  contents encrypted opens fine, so `SevenZipPageArchive.open` reads one byte through a second handle to
  hit the password check early; 7z decoder memory is capped at 128 MB (`MAX_MEMORY_KB`) so a huge
  dictionary gives a message instead of an OutOfMemoryError; PPMd and other unsupported methods say so.
- `comic/ComicArchive.kt`: a `PageArchive` plus Android image decoding (sampled down to the screen size),
  or drawing for PDFs. The reader's `workDir` is `cacheDir/pages`. For zoom: `detailScale` (how much more
  detail the page has than its decoded copy: 1 if full size, infinite for PDFs) and `renderRegion` (part
  of a page from the full-size image via `BitmapRegionDecoder`, or drawn by `PdfPageArchive.renderRegion`
  with a transform `Matrix`).
- Reading in place vs copying. `comic/ComicFiles.kt` (Android) opens a `content://` Uri read-only as a
  `DescriptorSource` (`AutoCloseInputStream(pfd).channel`), with **no copy**, if `canReadInPlace` says the
  descriptor can seek. Otherwise (some cloud drives and file managers hand out pipes) it copies the comic to
  `cacheDir/reading/<session>/` and the copy is deleted when the comic closes; folders left by killed runs
  are deleted on the next start. `library/ComicOpener.kt` decides per path:
  - **Library comics** (linked folders and single added comics): read in place through `ComicFiles`. The id
    comes from the `library_files` row when the file's size and lastModified still match (no extra read);
    otherwise the comic is hashed through the source.
  - **"Open with"**: always copied, to `filesDir/opened/comic` (the one kept copy, hashed while copying and
    checked to open before it replaces the last one), because the Uri's permission ends with the intent and
    Continue reading needs the comic later. Opening a library comic deletes it.
  - **Library scans** (`Library.inspect`): read in place through `ComicFiles` too.
  - `ComicOpener.tidyUp` (run when the reader starts) moves 0.1.0's `filesDir/library/current.cbz` to the
    kept copy (so Continue reading survives the update), and deletes old scratch folders.
  `ReadingStore.lastBook` keeps the library Uri, if any, so Continue reading reopens in place.
- `comic/ComicPages.kt` (pure): which entries are pages, which files are comics (`.cbz`, `.cbr`, `.cb7`, `.pdf`, `.epub`), titles
  from file names, and the comic id: the first 8 bytes of the SHA-256 of the whole file, so the same comic
  matches wherever it is. **Don't change the id scheme**: all reading data is keyed by it.
- `comic/ComicInspector.kt` (pure, JVM-tested): gives a comic's id, page count and first page's bytes. It
  hashes the source, then opens it with `PageArchives` (two reads, no copy). **Don't use
  `ZipInputStream`**: many CBZs store pages uncompressed with data descriptors, which a stream can't follow,
  and on Android it fails silently (an empty first entry, then nothing).
- Test archives: `TestArchives` (test sources) builds CBZs, the data-descriptor CBZ above, RAR 4 archives
  (stored, optionally solid) byte by byte since there's no RAR tool, and CB7s with Commons Compress's own
  `SevenZOutputFile` (LZMA2, optionally encrypted; it can't write solid 7z, so the solid path is covered by
  the RAR tests), minimal PDFs (one DCTDecode JPEG per page, written by hand with an xref table), and
  fixed-layout EPUBs (one XHTML page per image, spine order independent of file names).
  `samples/test-pages.cbr`, `.cb7`, `.pdf` and `.epub` were written with it. The `samples/` folder is also the
  androidTest assets, and `SampleComicsTest` checks every sample reads the same as the CBZ on the phone (PDF
  pages by shape and colour, since they're drawn rather than decoded).
- `library/db/`: Room, `paneru.db` (version 5; each migration is tested in `MigrationTest`). `books` (id,
  title, direction or null if never chosen, page, panel, lastOpenedAt, pageCount, hideWhenFound, finished,
  twoPage, shiftPairs; migration 4 → 5 adds the last two, off), `page_layouts` (bookId +
  pageIndex, the direction the panels were ordered for, editedAt: 0 for edits before version 3), `layout_panels` (bookId + pageIndex + position, rect
  in columns x0/y0/x1/y1, since LEFT and RIGHT are SQL keywords), `folders` (tree Uri, name, addedAt),
  `library_files` (document Uri, folderUri or null for a single added comic, name, size, lastModified,
  bookId or null when not a readable comic, hidden, path, addedAt) and `folder_sorts` (folderUri + path,
  mode, descending; ("", "") is the top level; no foreign key, so a sort survives unlinking). Deleting a
  folder cascades to its files; books are never deleted. `LibraryDao.libraryEntries()` gives every visible
  comic file with its book's reading data (`LibraryEntry`), which `LibraryTree` builds the library from;
  `entriesIn(folderUri, path)` is one folder, for Read next. `LibraryDao` is an abstract class so it can
  have `@Transaction` methods. `LayoutRows` converts layouts to and from rows (pure, JVM-tested).
  Migration 3 → 4: `path` starts as "" (the next scan fills it in as a move, without re-reading), file
  `addedAt` is the folder's `addedAt` (single comics: migration time), and a comic left on its last page
  with `lastOpenedAt` > 0 becomes `finished`.
- `library/LibraryTree.kt` (pure, `LibraryTreeTest`): the library as folders. `FolderKey(folderUri, path)`,
  `FolderKey.Top` = ("", ""). `build(entries, linked)`: folders exist only where comics are (so empty ones
  never show); one linked folder → its contents are the top level; several → each is a top-level folder;
  single added comics are always at the top; a comic is shown once per folder (deduped by bookId), but in
  every folder it's in. A `Folder` has its subtree stats (distinct comics, unread = not finished, progress
  = mean of `readFraction`, last read, newest). `SortMode` (Name with `NaturalOrder`, RecentlyRead,
  DateAdded, UnreadFirst: not started → in progress → finished) and `FolderSort(mode, descending)`;
  `descending` reverses the primary key only, ties always go by name A to Z. Picking a mode starts it at
  `defaultDescending` (Recently read and Date added newest first). Defaults: Top is Recently read
  descending, every other folder Name ascending. `cover` is the folder's first comic in its own sort, else
  its first subfolder's cover (in the folder's sort). `listing` gives sorted folder tiles then comics.
  `stackFor`/`resolve` build and repair the back stack. `nextByName` is Read next: same folder only, name
  order whatever the folder's sort.
- Sort names (`SortMode`) are stored by name in Room and backups: don't rename them.
- `library/Library.kt`: linked folders via the Storage Access Framework (persistable read permission on
  the tree; files are read in place, never copied or changed), single comics (persistable permission on
  the document), scanning, and covers (`filesDir/covers/<bookId>.jpg`, 300px wide, plus a 16 MB LruCache).
  A scan walks each tree (subfolders up to 8 deep, hidden ones skipped), and `LibraryScan.plan` (pure)
  decides which files are new or changed (by size and lastModified), which comics lack a cover (re-read to
  repair them; an empty cover file marks one that can't have a cover), which files are gone, and which known,
  unchanged files have a new `path` or name (`moved`: updated without reading). The walk records each file's
  folder path relative to the linked folder ("Series/Arc"), so the tree is built from Room, never by walking
  SAF when the screen opens. A new file's `addedAt` is when it was first found. Each new file is
  read once by `ComicInspector`. Scans run one at a time in the Library's own app-wide scope, and book rows go
  through `BookStore.withLock` so they come after the pre-Room import. Removing a comic hides folder files
  (`hidden`, kept across scans) and forgets single files; `removeAll` does that for every comic in a folder.
  A new file of a book with `hideWhenFound` (set by a restore) starts hidden, and the flag is cleared.
  `folderOf(uri)` and `nextInFolder(uri, bookId)` serve "Back to library" and Read next.
- Backup and restore. `library/backup/` is pure (JVM-tested): `Json` (a small reader and writer; org.json is
  stubbed in JVM tests and no serialisation library was added), `BackupFormat` (the `Backup` model, built
  from all the rows by `fromRows`; `write`; `parse`, which checks the whole file first: not a backup, a newer
  `format`, or any bad field refuses it with a message) and `BackupMerge` (the merge rules: the more recently
  read position wins; a page edited on both sides keeps the later `editedAt`, a tie keeps the phone's;
  comics not in the library are kept for later; removed comics get `hideWhenFound`; finished on either
  side is finished; the backup's folder sorts are written over the phone's, like the other settings).
  `finished` (per comic) and `sorts` (top-level list) are optional fields added in 0.3.0, format still 1;
  `twoPage` and `shiftPairs` (per comic, 0.5.0) are optional too (missing = off, wrong type = DAMAGED) and
  merge with the position: the more recently read side's values win;
  a pre-0.3.0 book without `finished` counts as finished if it was left on its last page, and a sort with
  an unknown mode is skipped. `LibraryDao.restore` plans and writes in one transaction. `library/Backups.kt` (in `AppContainer`) does the file I/O through
  the pickers in MainActivity, restores the view settings into `ReadingStore`, and keeps the backup's
  folders that aren't linked here (`ReadingStore.foldersToRelink`) for the home screen's re-link card.
  `Backups.snapshot()` builds the current backup (manual and automatic use it). The format is still
  `VERSION` 1: the Settings screen's settings (0.4.0) are optional keys in `settings` (`Backup.Preferences`,
  all nullable; a missing or unknown value keeps the phone's, a wrong type is DAMAGED; `applyTo`). Automatic
  backups' on/off and folder are never in a backup.
  **Bump `BackupFormat.VERSION`** only for changes old versions can't read; new optional fields are ignored by
  older readers. A new per-comic field or setting should go in the backup too.
- `PaneruApp.kt`: the Application and `AppContainer`, a small hand-rolled container holding the database,
  `ReadingStore`, `BookStore`, `Library`, `ComicOpener`, `Backups` and `AutoBackups`. ViewModels get it with `app.container`.
- `library/BookStore.kt`: the repository for everything per comic. Every call goes through one Mutex, so
  writes land in the order they were asked for, and the first call imports data from before Room.
  `SavedLayout` keeps panels in the order they were edited for and re-sorts with `ReadingOrder` when the
  comic is read the other way. Zero or one panel means the page is shown whole.
- `library/ReadingStore.kt`: SharedPreferences (file "reading"), app-wide settings only: the comic kept for "Continue
  reading" (id, title, and its library Uri if it has one), `wasReading` (set while a comic is open; if the app restarts with it set, the
  ViewModel reopens the comic), the last-used direction, the whole-pages and
  outlines settings, the folders to link again after a restore, `importedToRoom`, the Settings screen's
  `settings` (`StateFlow<AppSettings>`, changed with `updateSettings`, enums stored by name), `developerMode`,
  the comics that have had the spread hint (`isSpreadHinted`/`markSpreadHinted`, the newest 500, not backed
  up), and `autoBackup`
  (`StateFlow<AutoBackupState>`: folder, last backup, fingerprint, last check, failures; written with
  `commit()` since the worker can be stopped any time). No DataStore: prefs were enough.
- Settings. `settings/AppSettings.kt` (pure, `AppSettingsTest`): `ThemeMode`, `ColourChoice` (Paneru /
  Wallpaper), `AnimationSpeed` (`scale`; `durationScale(systemAnimationsOff)`, and `scaledMillis`),
  `TapZones.isForward(right, rtl)`, `NewComicDirection.resolve(last)`, `BackupFrequency`, keep limits
  (`KEEP_CHOICES` 5/10/30). **Enum names are stored (prefs and backups): don't rename them.**
  `settings/AutoBackupState.kt` (pure): the state and `BackupStatusText` (the Settings screen's wording,
  "today 09:12"). `SettingsScreen`/`SettingsViewModel`: shown by MainActivity instead of the library while
  `showSettings` (saved in the instance state; the notification's `ACTION_SHOW_SETTINGS` intent sets it).
  About lists font and library licences; the OFL text is `res/raw/ofl.txt` (Roboto Flex's, also covering
  the Noto Sans CJK shapes in the icon). Tapping the version 7 times shows the Developer section (the
  detection export, with progress); its notices share the screen's one notice line.
- Reader settings: `ReaderScreen` takes `AppSettings`. Keep screen on: `FLAG_KEEP_SCREEN_ON` in a
  DisposableEffect, only while ReaderScreen is composed. Volume buttons: `MainActivity.onKeyDown/onKeyUp`
  (not `dispatchKeyEvent`, which lint flags as restricted on ComponentActivity) consume volume keys only while
  `reader.state.isOpen` and the setting is on; repeats are ignored. Animation speed: `motion` scales
  `PageView`'s camera (`CAMERA_MILLIS`) and spotlight, the page slide, and `ReaderZoom.motionScale`;
  `ValueAnimator.areAnimatorsEnabled()` false means Off (other system scales Compose applies itself).
- Automatic backups. `library/backup/BackupFiles.kt` (pure, `BackupFilesTest`): names
  `paneru-backup-YYYY-MM-DD-HHmm.json`; `toDelete(names, keep)` only ever picks names matching that exactly
  (never hand-saved backups or other files), oldest first by name; `fingerprint` (SHA-256 of the backup
  written with createdAt 0 and rows sorted) and `hasChanged`. `library/AutoBackups.kt`: `AutoBackups`
  (folder via OpenDocumentTree with persisted read+write; an old folder's permission is released, keeping
  read if it's a linked comic folder), the unique periodic job `automatic-backup` (`BackupWorker`, a
  CoroutineWorker; battery-not-low; re-scheduled with UPDATE whenever on/off, frequency or folder change, and
  `ensureScheduled` with KEEP from MainActivity.onCreate), one Mutex for scheduled runs and "Back up now".
  A run lists the folder first (so an unreachable one is reported), skips writing if the fingerprint is
  unchanged (records `lastCheckedAt`), writes via `DocumentsContract.createDocument` (or over a same-name
  file), deletes a half-written file, then prunes. Failures are recorded as text; after 3 in a row one
  low-importance notification on channel "backups" (needs POST_NOTIFICATIONS, asked for when turning
  backups on; a success cancels it). The worker always returns success.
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
  Finished: `ReaderState.isAtEnd` (last page, and its last panel in panel mode or any full-page layout); a
  state collector calls `BookStore.setFinished` once per comic (`knownFinished`); it's never cleared.
  Two-page view (0.5.0): `ReaderState.twoPage`/`shiftPairs` (per comic, from `BookStore.open`, saved with
  `setPageView`); `pageIndex` is then the view's first page and `shownPages` is 1 or 2. `reader/PagePairs.kt`
  (pure, `PagePairsTest`): views (cover alone then 2+3..., or shifted 1+2...; `viewStart`, `pagesOf`,
  `next`, `previous`), `isSpread` (wider than 1.15 × tall) and `join` (two layouts into one, first page's
  panels first, a full page counting as one panel). `loadView` joins a pair into one bitmap (`joinPages`:
  same height, ≤ `maxPageSide` long side; in manga the first page on the right), cached by
  `PageKey(index, joined = direction)` next to single pages; detected as one image unless either page has
  a saved layout, then `PagePairs.join` of each page's own. A pair's `pageDetail` is 1 (no sharper redraw).
  `isAtEnd` counts the pages on screen. Edit panels on a pair sets `ReaderState.notice` instead (the screen
  clears it after 3.5 s). `wideSpread`: one page wider than tall; ReaderScreen shows "Turn your phone for
  this spread" when it's shown whole, upright, and not yet hinted for the comic (`spreadHintShown`). The
  page key (zoom, AnimatedContent) is (title, pageIndex, shownPages).
  `next()` past the end calls `showEnd()`, which looks up `Library.nextInFolder` for the comic's
  `libraryUri` and sets `ReaderState.end` (`EndOfComic(next: NextComic?)`); `next`, `previous` and editing
  do nothing while it's up. `readNext()` opens the next comic with `startOpening(stayInReader = true)`, so
  the reader stays on screen (spinner) instead of flashing the library.
- `reader/ReaderScreen.kt` end panel: `EndPanel` over the page (dimmed, padded by `controlsOverPage`, bars
  stay hidden and the controls are hidden when it opens). Its full-screen scrim consumes every gesture
  (so `readerGestures` ignores them) and a tap closes it; a `BackHandler` registered after the zoom one
  closes it first. "Back to library" is `onBackToLibrary`: MainActivity awaits
  `LibraryViewModel.showFolderOf(libraryUri)` and then closes the reader, so the library opens at that folder.
- `home/`: `LibraryViewModel` and `HomeScreen`. The ViewModel builds the `LibraryTree` from
  `libraryEntries`, `folders` and `folderSorts` (on `Dispatchers.Default`), and holds the folder stack
  (`openFolder`, `goUp`, `showFolderOf`; resolved against the tree, so a folder that's gone falls back to
  its nearest parent) and each folder's grid scroll position, so both survive reading a comic (the home
  screen is disposed then). `HomeScreen`: a top bar with the folder name and back arrow (and a
  `BackHandler` going up while not at the top), the sort menu (four modes, then ascending/descending with
  labels per mode), one `LazyVerticalGrid` per folder (`key(listing.key)`; it saves its scroll on dispose),
  folder tiles (cover on stacked cards, folder badge, "N comics · N unread", progress), then comic tiles,
  Add menu, Folders dialog, the ⋮ menu with backup and restore, the re-link and Continue cards (top level
  only), long-press to remove a comic or a whole folder, and an empty-library welcome. Opening goes through
  `ReaderViewModel.openFromLibrary` (`ComicOpener.fromLibrary`). "Continue reading" only shows for a last
  comic that isn't in the library.
- `reader/PageView.kt`: a Canvas "camera". `focus` (a `PanelRect`) is animated with `animateRectAsState`
  and fitted to the screen; the reader's `Zoom` goes on top through `ZoomGeometry` (`Zoom.None` draws
  exactly the camera's view). The spotlight dims everything outside the camera (the panel, even when
  zoomed out). Optional numbered outlines, and an optional `SharperArea` drawn over the page.
- `reader/ReaderScreen.kt`: the page, and fading top and bottom bars. In manga mode the directions are
  swapped. All touch input on the page goes through one handler, `readerGestures` in
  `reader/ReaderGestures.kt` (`awaitEachGesture`), which makes each gesture exactly one of: pinch (two
  fingers; a finger left behind keeps panning), pan (one finger past touch slop while zoomed), drag (not
  zoomed; a swipe if it went more than 64dp sideways), or tap. Edge taps (outer 30%) fire at once; only
  middle taps wait for the double-tap timeout, since a double tap is only recognised there (so edge
  taps never wait). Gestures whose down or later events were consumed by a bar, button or the slider
  are ignored.
  Pages are shown through `AnimatedContent` keyed by (book, page): moving to another page slides the pages
  sideways (from the right in LTR, from the left in RTL), and each page has its own `PageView`, so the
  camera only glides between panels on the same page. While editing, it shows `EditPanelsScreen` instead
  (no tap zones or swipes).
- Zoom: `reader/ZoomGeometry.kt` is **pure Kotlin** (JVM-tested in `ZoomGeometryTest`): `Zoom(factor, panX,
  panY)` maps a point p of the camera's view to p * factor + pan; `ZoomGeometry` combines it with the
  camera fit, zooms around a focal point, limits (max 5x, less past `MAX_SOURCE_MAGNIFICATION` = 4 screen
  px per source px, never below 2x; min: the whole page), clamps the pan (page covers the screen, or is
  centred if smaller; the camera's own view is always allowed, fading out when zooming out past it), and
  snaps to `Zoom.None` within 4% of 1x. `reader/ReaderZoom.kt` is the Compose holder, UI state only
  (never in the ViewModel or Room): the zoom belongs to one page key (`owner`), other pages draw
  unzoomed, so a page sliding in starts normal. The current PageView reports its geometry while drawing
  (where the animated camera lives). `LaunchedEffect(pageKey, focus)` glides the zoom back (380ms, like
  the camera) on any panel or page change; a second `BackHandler` resets zoom before Back closes. When
  the zoom rests (`restCount`), ReaderScreen asks `ReaderViewModel.renderSharper` for the visible area,
  only if the page bitmap is being enlarged and `pageDetail` > 1.
- Full screen: all of it is in `reader/FullScreen.kt`. `FullScreenReading(showSystemBars)` is called at
  the top of `ReaderScreen` (before the Edit panels branch, so it stays composed while editing), with
  `showControls && editor == null`. It uses `WindowInsetsControllerCompat` (never `systemUiVisibility`):
  hides `systemBars()` with `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`, light bar icons, and a dark
  navigation bar colour below Android 15. It re-applies the hidden state on window focus (dialogs,
  keyboard, sheets) and `ON_RESUME` (other apps, screen off), and on dispose (comic closed) puts back the
  behaviour, icon appearance and colour that `enableEdgeToEdge` set, except while rotating. MainActivity
  calls `window.drawIntoShortEdgeCutouts()` after `enableEdgeToEdge()` (which already sets short edges or
  always on newer versions; this only upgrades `DEFAULT`).
- Insets in the reader: controls over the page (reader bars, Edit panels' page and toolbar) pad with
  `WindowInsets.controlsOverPage` = `safeDrawing` ∪ `systemBarsIgnoringVisibility`, so they don't jump
  as the bars come and go and a briefly swiped-in bar never covers them. `PageView` passes
  `WindowInsets.displayCutout` to `ZoomGeometry` as `EdgeInsets` (`safe`): the camera fit, zoom-out
  limit and pan limits use the area clear of the cutout; the page may still draw under it.
- Gesture insets: `readerGestures` gets `edgeZones` = `systemGestures` ∪ `systemBarsIgnoringVisibility`.
  A one-finger drag whose down is inside them neither swipes nor pans (it's the system's Back, or a bar
  swipe-in; when Back pilfers the pointers Compose ends the gesture, which must not count as a swipe).
  Taps, double taps and pinches there are unaffected. No `setSystemGestureExclusionRects`.
- Look. `ui/theme/Colours.kt`: `PaneruColours` (Cream `#F7F3EA`, Ink `#141413`, Red `#D7263D` for fills
  only; `light` uses `#B81D33` as primary because the icon red is 4.48:1 on cream; `dark` uses soft red
  `#FF8088`; `ReaderBar` is Ink at 92%). **Every text pair is checked for 4.5:1 in `PaneruColoursTest`**
  (including reader bars over black and white pages): run it after any colour change. `Type.kt`:
  Roboto Flex (`res/font/roboto_flex.ttf`, the same file as RecipeBox) at width 84, Bold to Black, for
  display, headline and titleLarge; everything else the system sans. `Theme.kt`: `PaneruTheme(dark,
  colours)` (dynamic colour only when Wallpaper and Android 12+), `ReaderTheme` (always `PaneruColours.dark`;
  ReaderScreen wraps itself in it, so its bars, end panel, Edit panels and their dialogs match), shapes
  4/8/12/16/28dp. MainActivity re-runs `enableEdgeToEdge` with the app's dark/light (a DisposableEffect
  composed before the reader, so FullScreenReading captures the right values). Window background
  (start-up only): cream, ink in `values-night`; `values-v31` adds the cream splash with the icon.
- `reader/EditPanelsScreen.kt`: "Edit panels". The whole page fitted to the screen, numbered outlines
  (the shared `drawPanelOutline` from PageView), handles on a single selected panel (48dp touch targets),
  and a wrapping toolbar. Only transient gesture state (the drag in progress) lives in the composable.
  Back acts as Cancel and asks before discarding changes.

## Releasing

Releases are GitHub pre-releases with an APK attached, like BearInMind.

1. In `app/build.gradle.kts`, bump `versionCode` by 1 and set `versionName` (e.g. `0.2.0-alpha`).
2. Add a section to `CHANGELOG.md` (`## <versionName> — <date>`), written for people installing the app.
3. Run `./gradlew test`, `./gradlew lintRelease` and `./gradlew assembleRelease`; fix failures and lint
   errors (warnings only if they affect users).
4. Check the APK is signed with the release key: `apksigner verify --print-certs` (build-tools) must show
   `CN=Paneru` and the SHA-256 below, never `CN=Android Debug`.
5. Copy `app/build/outputs/apk/release/app-release.apk` to `build/Paneru-<versionName>.apk` (not committed).
6. Commit, then tag `vX.Y.Z[-alpha]` as an annotated tag (`git tag -a v0.2.0-alpha -m "..."`).
7. Push `main` and the tag, then publish a pre-release with the APK, its notes being just that version's
   CHANGELOG section: `gh release create <tag> build/Paneru-<versionName>.apk --repo KlakCodes/paneru
   --prerelease --title "Paneru <versionName>" --notes-file <notes>`.

### Signing

Since 0.2.0-alpha, releases are signed with Paneru's own **release key**:

- Keystore: `C:\Users\HarrisonClark\keystores\paneru-release.jks` (PKCS12, RSA 4096, alias `paneru`, CN=Paneru),
  outside the repo. Certificate SHA-256:
  `74:6F:6B:BA:F5:55:1D:51:1A:66:4F:CE:CC:95:5F:4F:CC:EF:EE:DE:41:A4:A7:7B:9B:42:05:36:8F:85:9C:D6`.
- `app/build.gradle.kts` reads `PANERU_STORE_FILE`, `PANERU_STORE_PASSWORD`, `PANERU_KEY_ALIAS` and
  `PANERU_KEY_PASSWORD` only from the **user-level** `~/.gradle/gradle.properties`. If any is missing (or
  they're put in the project's gradle.properties), `assembleRelease` fails with a message; debug builds don't
  need them. Never commit a keystore or a password: `.gitignore` covers `*.jks`, `*.keystore`, `*.p12`.
- **The key must be backed up**: the keystore file and its password, somewhere other than this PC (e.g. a
  password manager plus an offline copy). If it's lost, no update can ever install over the released app:
  every user would have to uninstall, losing their data unless they made a backup.
- **The debug key must never sign a release again.** Debug builds keep the debug key, so a debug build and a
  release can't be installed over each other: uninstall (after a backup) to switch between them on a phone.

## Conventions

- Plain, friendly UI text in British English.
- No DI framework: shared objects live in `AppContainer` (`PaneruApp.kt`).
- Never write to the user's linked folders, and never delete their files.
- **Never commit detection test pages, exports or reports** (the user's own comics). Keep them outside the
  repo; check `git status` before every commit.
- Detection changes are measured on the test set before and after (`detectionReport`, against a saved
  baseline), with timings; say when a gain comes from one or two comics.
- Any new detection change gets a synthetic-page test in `PanelDetectorTest` (see the `TestPage` helper).
  Editing changes get tests in `PanelEditsTest`, `PanelEditSessionTest` and `ReadingOrderTest`;
  zoom maths changes in `ZoomGeometryTest`; library tree and sorting changes in `LibraryTreeTest`; settings
  rules and backup status wording in `AppSettingsTest`; automatic-backup names, pruning and change detection in
  `BackupFilesTest`; colour changes must keep `PaneruColoursTest` passing. Storage
  logic that can be pure goes in JVM tests (`LayoutRowsTest`, `LegacyImportTest`, ...); anything touching Room
  goes in the instrumented tests (`BookStoreTest`, `LibraryDaoTest`, in-memory databases). Every schema
  change gets a migration and a `MigrationTest` case.

## Known gaps / next steps

See the README's Known limitations and Roadmap. Milestone 3 (library and formats: CBZ, CBR as RAR 4, CB7, PDF,
EPUB) is done; only RAR 5 is left. An archive format means a `PageArchive` implementation, a branch in `PageArchives.Format`, and
the extension in `ComicPages.isComicFile`. RAR 5 has no pure-Java reader; it would need a native library
(e.g. libarchive), which the README advertises not having, so ask first.

Milestone 4 so far: bubble-crossed gutters (bordered panels); text pages, tilted gutters and thin art across
gutters (0.5.0, measured on the test set). Still open: touching panels (no gutter for part of the way, the
main failure on the test set), borderless panels with bubbles across, big art bleeding across gutters,
overlapping panels, and the optional ML model (a native runtime and a
trained model with a suitable licence; ask before adding either).

Spreads (0.5.0): wide pages and two-page view are done. Left out: spotting split spreads to suggest
two-page view (no split spreads in the test set to measure it on), and pairing around a page that's already
a spread.

Library (0.3.0): folders, sorting, finished and Read next are done. Left out on purpose for now: mark as
unread, read again, and moving on to the next comic without asking.
