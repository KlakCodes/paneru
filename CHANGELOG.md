# Changelog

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
