# Changelog

## 0.5.0-alpha — 7 December 2026

Smarter panel detection, double-page spreads and a two-page view.

This version installs over 0.4.0-alpha and keeps your places, panel fixes, folders and settings.

### New

- **Text pages are shown whole.** Essays, letters pages, credits and covers used to be cut into blocks of
  text, as if each were a panel. Paneru now spots pages that are mostly lettering and shows them whole.
- **Better at untidy gutters.** Panels are now found across gutters that slope a little, that are slightly
  staggered, or that thin pieces of art (a tentacle, a torn panel edge) run across. Pages you fixed by hand
  keep your fixes.
- **Double-page spreads.** A page that's wider than it is tall is treated as a spread: its panels are read
  across its whole width, in the comic's reading direction. When it's shown whole on an upright phone,
  Paneru suggests turning the phone (once per comic; close the hint with ✕).
- **Two-page view**, in the reader's bottom bar, for spreads split over two pages and for reading in
  landscape. Pages appear side by side in reading order (in manga, the first page on the right): the cover
  on its own, then 2–3, 4–5 and so on. If a spread comes out split, **Shift pairing by one page** pairs them
  1–2, 3–4 instead. Panel by panel reads across both pages, so a spread's panels follow on across the
  fold. Each comic remembers both choices, and they're kept in backups.
- **Developer options** (in Settings → About, tap the version 7 times) can export the pages you've fixed,
  and a sample of others, to a folder, for checking panel detection on a computer. You don't need this to
  read comics. The pages are from your comics, so keep them to yourself.

### Good to know

- **Edit panels works on one page at a time.** On two pages side by side it asks you to turn off Two-page
  view first.
- Two-page view pairs pages by number. If a comic has a spread already drawn as one wide page, the pages
  after it may pair up the wrong way round: tap **Shift pairing by one page** there.
- Zooming into two pages side by side doesn't sharpen the picture the way it does for one page.
- Panels whose borders touch, with no gap between them for part of the way, are still found as one panel.
  Fix those with **Edit panels**.
- Backups from this version can be restored by 0.4.0 (which ignores the two-page settings), and older
  backups restore fine here.

## 0.4.0-alpha — 7 December 2026

Paneru has its own look, a Settings screen, and can now back itself up.

This version installs over 0.3.0-alpha and keeps your places, panel fixes, folders and settings.

### New

- **A look of its own.** Cream paper, ink and red, taken from the app icon, in light or dark. All text
  is easy to read on its background, covers and folder tiles included. Headings use a bold, slightly
  narrow typeface. The reader stays black, since comics read best on black, but its bars and the
  end-of-comic panel now match the rest of the app.
- **Settings**, in the library's **⋮** menu:
  - **Theme**: follow the phone, or always light or dark. **Colours**: Paneru's own, or your wallpaper's
    (Android 12 and newer).
  - **Keep the screen on while reading** (on to start with).
  - **Turn pages with the volume buttons**: volume down goes forward, up goes back, in manga too. Only
    while a comic is open; the rest of the time they change the volume as usual.
  - **Animation speed** for the glide between panels and the page slide: slow, normal, fast or off.
    Android's "Remove animations" setting turns them off too.
  - **Tap zones**: as before (in manga the left side goes forward), or **left side always goes back**.
  - **Reading direction for new comics**: Western, manga, or the same as the last comic (as before).
  - **About**: the version, a link to Paneru on GitHub, and the licences of the fonts and libraries in it.
- **Automatic backups.** In **Settings → Backups**, turn on automatic backups and choose a folder.
  Paneru backs up daily or weekly, without needing to be open, but only when something has changed. It
  keeps the newest 5, 10 or 30 backups and deletes older ones. It only ever deletes its own automatic
  backups, never anything else in the folder. **Back up now** makes one straight away. Settings shows when
  the last backup was made, or why it couldn't be. If backups keep failing, you get one quiet
  notification. Choose a folder your cloud drive syncs to keep copies off the phone.
- **Restore from backup** now opens in the automatic backups' folder.
- Backups now include all your settings. Older versions of Paneru can still read new backups, and
  backups from earlier versions restore fine (your current settings are kept).

### Good to know

- On Android 13 and newer, Paneru asks to send notifications when you turn on automatic backups. It only
  uses them to tell you backups have failed several times; saying no is fine.
- Automatic backups run when Android finds it convenient, so a daily one can come a few hours late, and
  none is made while the battery is low.
- Restoring a backup brings back its settings, but not whether automatic backups are on or which folder
  they use: those stay as they are on this phone.

### Known limitations

- Nothing is synced between devices.
- RAR 5 CBRs can't be opened yet (re-saving them as CBZ works), nor can password-protected comics.
- Panels split by art running across the gutter, panels without borders that have speech bubbles across
  the gaps, and overlapping panels may be joined into one. Fix them with **Edit panels**.

### Installing

1. On your phone, download `Paneru-0.4.0-alpha.apk` from this release.
2. Open it. If Android asks, allow your browser or file manager to **install unknown apps**, then go back
   and tap **Install**. It installs over 0.3.0-alpha.

## 0.3.0-alpha — 7 December 2026

Your library now follows your folders, can be sorted, and offers the next comic when you finish one.

This version installs over 0.2.0-alpha and keeps your places, panel fixes and removed comics. Making a
backup first (**⋮ → Back up reading data**) is still a good idea.

### New

- **Folders in the library.** The library now follows the folders inside your linked folder, so series
  stay together. Tap a folder to open it; folders can be nested as deep as you like (Series → Arc →
  Volumes). The top bar shows where you are, and the back arrow or Back goes up a level. Each folder
  shows a cover, how many comics it has and how many are unread, and how much of it you've read. Folders
  with no comics in them aren't shown. When you close a comic, you're back in the same folder, scrolled
  to where you were.
- **More than one linked folder?** Each one is a folder at the top of the library. Comics you added on
  their own are at the top too.
- **Sorting.** The new sort button orders a folder by **Name** (Vol 2 before Vol 10), **Recently read**,
  **Date added** or **Unread first**, either way round. Folders always come first. Each folder remembers
  its own order: folders start on Name, the top of the library on Recently read.
- **Finishing a comic.** Reaching the last page (the last panel, panel by panel) marks a comic as
  finished, and unread counts and progress use that. Go forward once more and a small panel offers the
  **next comic in the same folder**, with its cover, or takes you **back to the library**. Back, or a
  tap outside it, leaves you on the last page. It works the manga way round in manga mode too.
- **Remove a whole folder** by long-pressing it. As with single comics, your places are kept and no
  files are deleted.
- Backups now include which comics you've finished and how each folder is sorted. Older versions of
  Paneru can still read new backups, and backups from 0.2.0 restore fine.

### Good to know

- Comics you'd already read to their last page count as finished. Comics already in your library count
  as added on the day you linked their folder.
- The first time Paneru starts after the update, it sorts your comics into their folders. This is quick
  (it doesn't read the comics again), but for a moment they may all appear at the top level.
- The same comic in two folders now shows in both, sharing one reading position.
- The next comic is the next one by file name, and only in the same folder. There's no "mark as unread"
  yet, and going back to the start of a finished comic doesn't make it unread.

### Known limitations

- Backups are only made when you ask for one, and nothing is synced between devices.
- RAR 5 CBRs can't be opened yet (re-saving them as CBZ works), nor can password-protected comics.
- Panels split by art running across the gutter, panels without borders that have speech bubbles across
  the gaps, and overlapping panels may be joined into one. Fix them with **Edit panels**.

### Installing

1. On your phone, download `Paneru-0.3.0-alpha.apk` from this release.
2. Open it. If Android asks, allow your browser or file manager to **install unknown apps**, then go back
   and tap **Install**. It installs over 0.2.0-alpha.

## 0.2.0-alpha — 6 December 2026

Comics open faster, and you can now back up your reading data.

### Important: uninstall 0.1.0 first

This version is signed with Paneru's new, permanent key, so Android **won't install it over
0.1.0-alpha**. You need to uninstall 0.1.0 first, and uninstalling removes its reading data: your
places, reading directions and panel fixes. 0.1.0 can't make backups, so that data can't be carried
over. Your comics themselves are never touched.

1. **Back up** if you can: only builds with the **⋮ → Back up reading data** menu (0.2.0 or later) can.
   Copy the backup file off the phone.
2. **Uninstall** Paneru 0.1.0.
3. **Install** 0.2.0 (see Installing below).
4. **Restore** if you made a backup: **⋮ → Restore from backup** in the library, then pick the file.
5. **Link your folders again:** after a restore, Paneru lists your backup's folders; tap **Link** next to
   each. Without a backup, use **Link a folder** as before.

From now on, updates install over this version with no uninstalling.

### New

- **Comics open much faster.** Comics in your library are now read straight from where they are, a page
  at a time, instead of being copied into the app first. A huge comic starts about as quickly as a small
  one. A few storage apps can only hand over a whole file at once; comics from those are still copied
  while they're open.
- **Back up and restore.** In the library's **⋮** menu, **Back up reading data** saves a small file with
  your place in every comic, each comic's reading direction, your panel fixes, the comics you removed
  from the library, and your view settings. Keep it somewhere other than your phone, such as a cloud
  drive or your computer. **Restore from backup** adds a backup to what's already on the phone: where
  both have a place in the same comic, the one you read more recently wins, and comics you haven't added
  yet pick up their data when they turn up.

### Known limitations

- Backups are only made when you ask for one, and nothing is synced between devices.
- RAR 5 CBRs can't be opened yet (re-saving them as CBZ works), nor can password-protected comics.
- Panels split by art running across the gutter, panels without borders that have speech bubbles across
  the gaps, and overlapping panels may be joined into one. Fix them with **Edit panels**.

### Installing

1. On your phone, download `Paneru-0.2.0-alpha.apk` from this release.
2. Open it. If Android asks, allow your browser or file manager to **install unknown apps**, then go back
   and tap **Install**.

## 0.1.0-alpha — 6 December 2026

The first release of **Paneru** (パネル, "panel"): a comic and manga reader for Android that finds the
panels on each page and shows them one at a time, gliding from panel to panel. No more pinching and
dragging around a page on a small screen.

This is an early alpha. It works well on the comics it's been tested with, but expect rough edges.

### What it does

- **Reads CBZ, CBR, CB7, PDF and EPUB comics.** CBRs made with RAR 4 or older, 7-Zip comics with the
  usual settings, and EPUBs made of page pictures (not text books). Files are recognised by what they
  really are, so a mislabelled comic still opens.
- **Your library.** Link one or more folders and Paneru finds the comics in them, including in folders
  inside them. Your files are read where they are, never copied, moved or changed. You can also add
  single comics, or use **Open with** from a file manager. Covers show your progress, and "New" marks the
  ones you haven't opened yet.
- **Panel by panel.** Paneru finds the panels on each page and moves from one to the next, dimming the
  rest of the page. Tap the right side (or swipe left) for the next panel, the left side for the previous
  one. Splash pages are shown whole.
- **Manga mode** reads right to left: panels in manga order, and taps and swipes swapped.
- **Whole pages** if you'd rather read a page at a time.
- **Zoom.** Pinch to get a closer look at small lettering, or (panel by panel) to see more of the page
  around a panel. Double-tap the middle to zoom in, and again to go back. Moving on resets the zoom.
- **Full screen.** The status and navigation bars are hidden while you read. Tap the middle to bring back
  the controls and the bars together. Pages are kept clear of the camera hole.
- **Fix the panels yourself.** If Paneru gets a page wrong, tap the middle, then **Edit panels**: split,
  merge, add, delete, move, resize or reorder panels. Your fixes are kept for that page.
- **Remembers your place** in every comic, and whether you read it as manga. Close the app mid-comic and
  it opens right where you were. A renamed or moved comic is still recognised.

### Known limitations

- RAR 5 CBRs can't be opened yet (re-saving them as CBZ works), nor can password-protected comics.
- Panels split by art running across the gutter, panels without borders that have speech bubbles across
  the gaps, and overlapping panels may be joined into one. Fix them with **Edit panels**.
- Every PDF in a linked folder shows up in the library, comic or not. Long-press one to remove it.
- Opening a comic copies it into the app first, so a big comic takes a moment to open.
- The first scan of a big folder takes a while. Later scans only look at new or changed files.
- Your reading positions and panel fixes stay on the phone: they aren't synced or backed up, and they go
  if the app is uninstalled.
- A swipe that starts right at the edge of the screen doesn't turn the page (with gesture navigation, the
  side edges are Android's Back). Start a little way in.

### Installing

1. On your phone, download `Paneru-0.1.0-alpha.apk` from this release.
2. Open it. If Android asks, allow your browser or file manager to **install unknown apps**, then go back
   and tap **Install**.
3. This alpha is signed with a development key. If you have a copy of Paneru signed with a different key,
   Android won't install this one over it: uninstall that copy first (which removes its library and
   reading positions).
