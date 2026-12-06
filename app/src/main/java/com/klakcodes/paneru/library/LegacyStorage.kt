package com.klakcodes.paneru.library

import android.content.Context
import java.io.File

/** Where [BookStore] finds data from before Room, so it can be imported once. */
interface LegacySource {
    /** True once the old data has been brought over (or there was none). */
    val isImported: Boolean

    fun read(): List<LegacyBook>

    /** Called after the import is safely in Room: marks it done, then deletes the old data. */
    fun finish()
}

/** The pre-Room storage on the phone: per-comic SharedPreferences keys and `filesDir/layouts/<bookId>.txt`. */
class LegacyStorage(context: Context, private val store: ReadingStore) : LegacySource {

    private val layoutDir = File(context.filesDir, "layouts")

    override val isImported: Boolean get() = store.importedToRoom

    override fun read(): List<LegacyBook> =
        LegacyImport.books(store.legacyBookPrefs(), LegacyLayoutFiles.readAll(layoutDir), store.lastBook)

    override fun finish() {
        // Mark it done first: if the app dies while deleting, the import is never run twice.
        store.importedToRoom = true
        store.removeLegacyBookPrefs()
        layoutDir.deleteRecursively()
    }
}
