package com.klakcodes.paneru.library.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import com.klakcodes.paneru.panels.ReadingDirection

/**
 * One comic the reader has opened. [id] is the hash from ComicImporter, so a comic matches wherever its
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
    /** Milliseconds since 1970. 0 for comics brought over from the old storage and not opened since. */
    val lastOpenedAt: Long = 0,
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
