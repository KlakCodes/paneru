package com.klakcodes.paneru.library

import com.klakcodes.paneru.library.db.LibraryFileEntity

/**
 * Decides what a scan has to do, by comparing the files found in a folder with what's already known.
 * Pure Kotlin, so it's covered by JVM tests.
 */
object LibraryScan {

    /** A comic file as the folder listing reports it. [uri] is its document Uri as a string. */
    data class Found(val uri: String, val name: String, val size: Long, val lastModified: Long)

    /** [inspect]: new or changed files, and comics without a cover, which need reading. [remove]: known files that are gone. */
    data class Plan(val inspect: List<Found>, val remove: List<String>)

    /** @param hasCover whether a comic already has its cover (or a marker saying it can't have one). */
    fun plan(existing: List<LibraryFileEntity>, found: List<Found>, hasCover: (String) -> Boolean = { true }): Plan {
        val known = existing.associateBy { it.uri }
        val inspect = found.filter { f ->
            val e = known[f.uri]
            e == null || e.size != f.size || e.lastModified != f.lastModified || (e.bookId != null && !hasCover(e.bookId))
        }
        val foundUris = found.mapTo(HashSet()) { it.uri }
        return Plan(inspect, existing.filter { it.uri !in foundUris }.map { it.uri })
    }

    /**
     * The row for a file after reading it. [bookId] is null when it isn't a readable comic, so it isn't
     * read again until it changes. A file the reader removed stays hidden when it changes. A new file of a comic
     * removed in a restored backup ([hideIfNew]) starts hidden.
     */
    fun row(found: Found, folderUri: String?, bookId: String?, previous: LibraryFileEntity?, hideIfNew: Boolean = false) = LibraryFileEntity(
        uri = found.uri,
        folderUri = folderUri,
        name = found.name,
        size = found.size,
        lastModified = found.lastModified,
        bookId = bookId,
        hidden = previous?.hidden ?: hideIfNew,
    )
}
