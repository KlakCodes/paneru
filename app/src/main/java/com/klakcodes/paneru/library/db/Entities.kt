package com.klakcodes.paneru.library.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.klakcodes.paneru.library.SortMode
import com.klakcodes.paneru.panels.ReadingDirection

/**
 * One comic the reader has opened. [id] is the hash of the file (ComicPages.idFromSha256), so a comic matches wherever its
 * file comes from.
 */
@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    /** Null until a direction is chosen for this comic; until then it uses the last direction chosen for any comic. */
    val direction: ReadingDirection? = null,
    val page: Int = 0,
    val panel: Int = 0,
    /** Milliseconds since 1970. 0 for comics that haven't been opened yet (or not since the old storage). */
    val lastOpenedAt: Long = 0,
    /** 0 until the comic has been scanned or opened. Added in version 2. */
    @ColumnInfo(defaultValue = "0") val pageCount: Int = 0,
    /**
     * Set by a restored backup for a comic removed from the library there: the first time its file turns up
     * in a scan, it's hidden. Added in version 3.
     */
    @ColumnInfo(defaultValue = "0") val hideWhenFound: Boolean = false,
    /**
     * True once the reader has reached the last page (its last panel, panel by panel). It stays set when
     * they go back. Added in version 4.
     */
    @ColumnInfo(defaultValue = "0") val finished: Boolean = false,
    /** Read two pages side by side (two-page view). Added in version 5. */
    @ColumnInfo(defaultValue = "0") val twoPage: Boolean = false,
    /**
     * In two-page view, pair pages starting with the first (1+2, 3+4) rather than showing it alone first
     * (1, 2+3, 4+5). Added in version 5.
     */
    @ColumnInfo(defaultValue = "0") val shiftPairs: Boolean = false,
)

/** A folder the reader linked. Paneru holds a persistent read permission for [uri] (a document tree Uri). */
@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val uri: String,
    val name: String,
    val addedAt: Long,
)

/**
 * A comic file the library knows about: found in a linked folder, or added on its own ([folderUri] null).
 * Files are keyed by their document Uri; [bookId] ties them to the comic's reading data, so the same comic
 * in two places shares one position.
 */
@Entity(
    tableName = "library_files",
    foreignKeys = [
        ForeignKey(entity = FolderEntity::class, parentColumns = ["uri"], childColumns = ["folderUri"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("folderUri"), Index("bookId")],
)
data class LibraryFileEntity(
    @PrimaryKey val uri: String,
    val folderUri: String?,
    val name: String,
    val size: Long,
    val lastModified: Long,
    /** The comic's content id, or null when the file couldn't be read as a comic. */
    val bookId: String?,
    /** True when the reader removed it from the library. The file itself is never touched. */
    val hidden: Boolean = false,
    /**
     * The folder the file is in, relative to its linked folder: "" for the top of it, else folder names
     * joined by "/" (e.g. "Series/Arc"). Always "" for a comic added on its own. Added in version 4.
     */
    @ColumnInfo(defaultValue = "''") val path: String = "",
    /** When a scan first found the file, in milliseconds since 1970. Added in version 4. */
    @ColumnInfo(defaultValue = "0") val addedAt: Long = 0,
)

/** One comic file shown in the library (readable and not removed), with its comic's reading data. */
data class LibraryEntry(
    val uri: String,
    /** The linked folder it's in, or null for a comic added on its own. */
    val folderUri: String?,
    /** Its folder within [folderUri] (see [LibraryFileEntity.path]). */
    val path: String,
    val addedAt: Long,
    val bookId: String,
    val title: String,
    val page: Int,
    val pageCount: Int,
    val lastOpenedAt: Long,
    val finished: Boolean,
)

/**
 * How one library folder is sorted: a linked folder's Uri and a [path] within it, or ("", "") for the
 * top level of the library. Kept when a folder is unlinked, so linking it again finds its sort.
 */
@Entity(tableName = "folder_sorts", primaryKeys = ["folderUri", "path"])
data class FolderSortEntity(
    val folderUri: String,
    val path: String,
    val mode: SortMode,
    val descending: Boolean,
)

/** A page whose panels were fixed by hand. Its panels are in [LayoutPanelEntity]; none means the page is shown whole. */
@Entity(
    tableName = "page_layouts",
    primaryKeys = ["bookId", "pageIndex"],
    foreignKeys = [
        ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class PageLayoutEntity(
    val bookId: String,
    val pageIndex: Int,
    /** The direction the panels were put in order for. */
    val direction: ReadingDirection,
    /** When the page was last saved, in milliseconds since 1970; 0 if before version 3. A restore keeps the newer. */
    @ColumnInfo(defaultValue = "0") val editedAt: Long = 0,
)

/** One hand-edited panel, as 0..1 fractions of the page. [position] is its place in reading order. */
@Entity(
    tableName = "layout_panels",
    primaryKeys = ["bookId", "pageIndex", "position"],
    foreignKeys = [
        ForeignKey(
            entity = PageLayoutEntity::class,
            parentColumns = ["bookId", "pageIndex"],
            childColumns = ["bookId", "pageIndex"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class LayoutPanelEntity(
    val bookId: String,
    val pageIndex: Int,
    val position: Int,
    // LEFT and RIGHT are SQL keywords, so the columns get plainer names.
    @ColumnInfo(name = "x0") val left: Float,
    @ColumnInfo(name = "y0") val top: Float,
    @ColumnInfo(name = "x1") val right: Float,
    @ColumnInfo(name = "y1") val bottom: Float,
)
