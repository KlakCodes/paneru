# Changelog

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
