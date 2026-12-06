package com.klakcodes.paneru.library

import android.content.Context
import com.klakcodes.paneru.panels.ReadingDirection

/**
 * Remembers where the reader is, using SharedPreferences: the last comic, the page and panel reached in
 * each comic, each comic's reading direction, and the reader's view settings.
 *
 * Comics are identified by a hash of their contents (see ComicImporter), so a comic opened again from
 * anywhere picks up where it was left, even if the file was renamed or moved.
 */
class ReadingStore(context: Context) {

    private val prefs = context.getSharedPreferences("reading", Context.MODE_PRIVATE)

    data class LastBook(val id: String, val title: String)
    data class Position(val page: Int, val panel: Int)

    /** The comic kept in the app for "Continue reading". */
    var lastBook: LastBook?
        get() {
            val id = prefs.getString(KEY_LAST_ID, null) ?: return null
            return LastBook(id, prefs.getString(KEY_LAST_TITLE, null) ?: "")
        }
        set(value) {
            prefs.edit().putString(KEY_LAST_ID, value?.id).putString(KEY_LAST_TITLE, value?.title).apply()
        }

    /** True while a comic is open. If the app is closed in that state, it reopens straight into the comic. */
    var wasReading: Boolean
        get() = prefs.getBoolean(KEY_WAS_READING, false)
        set(value) = prefs.edit().putBoolean(KEY_WAS_READING, value).apply()

    /** True when the reader shows whole pages rather than panel by panel. */
    var wholePages: Boolean
        get() = prefs.getBoolean(KEY_WHOLE_PAGES, false)
        set(value) = prefs.edit().putBoolean(KEY_WHOLE_PAGES, value).apply()

    var showOutlines: Boolean
        get() = prefs.getBoolean(KEY_OUTLINES, false)
        set(value) = prefs.edit().putBoolean(KEY_OUTLINES, value).apply()

    /** The direction last chosen for any comic. New comics start with it, since people tend to read runs of manga. */
    var lastDirection: ReadingDirection
        get() = if (prefs.getBoolean(KEY_LAST_RTL, false)) ReadingDirection.RightToLeft else ReadingDirection.LeftToRight
        set(value) = prefs.edit().putBoolean(KEY_LAST_RTL, value == ReadingDirection.RightToLeft).apply()

    /** The direction chosen for this comic, or null if it was never set. */
    fun direction(bookId: String): ReadingDirection? {
        val key = "rtl_$bookId"
        if (!prefs.contains(key)) return null
        return if (prefs.getBoolean(key, false)) ReadingDirection.RightToLeft else ReadingDirection.LeftToRight
    }

    fun setDirection(bookId: String, direction: ReadingDirection) {
        val rtl = direction == ReadingDirection.RightToLeft
        prefs.edit().putBoolean("rtl_$bookId", rtl).putBoolean(KEY_LAST_RTL, rtl).apply()
    }

    fun position(bookId: String) = Position(prefs.getInt("page_$bookId", 0), prefs.getInt("panel_$bookId", 0))

    fun setPosition(bookId: String, page: Int, panel: Int) {
        prefs.edit().putInt("page_$bookId", page).putInt("panel_$bookId", panel).apply()
    }

    private companion object {
        const val KEY_LAST_ID = "last_id"
        const val KEY_LAST_TITLE = "last_title"
        const val KEY_WAS_READING = "was_reading"
        const val KEY_WHOLE_PAGES = "whole_pages"
        const val KEY_OUTLINES = "outlines"
        const val KEY_LAST_RTL = "last_rtl"
    }
}
