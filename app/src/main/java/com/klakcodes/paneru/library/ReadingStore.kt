package com.klakcodes.paneru.library

import android.content.Context
import com.klakcodes.paneru.library.backup.Backup
import com.klakcodes.paneru.library.backup.Json
import com.klakcodes.paneru.panels.ReadingDirection

/**
 * App-wide reader settings, in SharedPreferences: the comic kept for "Continue reading", whether a comic
 * was open, the view settings and the direction new comics start with.
 *
 * Everything about a single comic (position, direction, edited panels) lives in Room; see [BookStore].
 */
class ReadingStore(context: Context) {

    private val prefs = context.getSharedPreferences("reading", Context.MODE_PRIVATE)

    /** [uri] is the library document it was read from, or null for the kept "Open with" copy. */
    data class LastBook(val id: String, val title: String, val uri: String? = null)

    /** The comic for "Continue reading". */
    var lastBook: LastBook?
        get() {
            val id = prefs.getString(KEY_LAST_ID, null) ?: return null
            return LastBook(id, prefs.getString(KEY_LAST_TITLE, null) ?: "", prefs.getString(KEY_LAST_URI, null))
        }
        set(value) {
            prefs.edit().putString(KEY_LAST_ID, value?.id).putString(KEY_LAST_TITLE, value?.title).putString(KEY_LAST_URI, value?.uri).apply()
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

    /**
     * Linked folders from a restored backup that haven't been linked again here yet, so the library can
     * ask for them. Kept as JSON.
     */
    var foldersToRelink: List<Backup.Folder>
        get() = try {
            (Json.parse(prefs.getString(KEY_RELINK, null) ?: "[]") as List<*>).map {
                val f = it as Map<*, *>
                Backup.Folder(f["uri"] as String, f["name"] as String)
            }
        } catch (e: Exception) {
            emptyList()
        }
        set(value) = prefs.edit().putString(KEY_RELINK, Json.write(value.map { mapOf("uri" to it.uri, "name" to it.name) })).apply()

    /** True once the per-comic data stored here before Room has been moved into Room. */
    var importedToRoom: Boolean
        get() = prefs.getBoolean(KEY_IMPORTED_TO_ROOM, false)
        set(value) = prefs.edit().putBoolean(KEY_IMPORTED_TO_ROOM, value).apply()

    /** The per-comic keys kept here before Room (`rtl_<id>`, `page_<id>`, `panel_<id>`). */
    fun legacyBookPrefs(): Map<String, Any?> = prefs.all.filterKeys(LegacyImport::isLegacyKey)

    fun removeLegacyBookPrefs() {
        val editor = prefs.edit()
        legacyBookPrefs().keys.forEach(editor::remove)
        editor.apply()
    }

    private companion object {
        const val KEY_LAST_ID = "last_id"
        const val KEY_LAST_TITLE = "last_title"
        const val KEY_LAST_URI = "last_uri"
        const val KEY_WAS_READING = "was_reading"
        const val KEY_WHOLE_PAGES = "whole_pages"
        const val KEY_OUTLINES = "outlines"
        const val KEY_LAST_RTL = "last_rtl"
        const val KEY_IMPORTED_TO_ROOM = "imported_to_room"
        const val KEY_RELINK = "folders_to_relink"
    }
}
